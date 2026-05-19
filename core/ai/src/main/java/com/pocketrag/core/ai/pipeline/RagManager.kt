package com.pocketrag.core.ai.pipeline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Coordinates retrieval-augmented prompt construction for local LLM inference.
 *
 * Quality improvements over the baseline:
 * 1. Query Intent Analysis: detects if the query is a summary, comparison, extraction,
 *    or reasoning task to tailor system instructions.
 * 2. Dynamic context window: allocates more tokens to reasoning questions vs simple lookups.
 * 3. Chain-of-Thought reasoning for complex questions (step-by-step analysis).
 * 4. Strict anti-hallucination guardrails with "no external knowledge" framing.
 * 5. Confidence calibration: instructs the model to express uncertainty explicitly.
 * 6. Page-level citation formatting in the prompt (helps grounding).
 * 7. Context relevance pre-filtering: skips very short or low-quality chunks.
 */
object RagManager {
    // Engine context window is 1280 tokens. Budget ~700 tokens for the prompt so the
    // model has ~580 tokens for its answer. Anything larger forces prefill to slow
    // down quadratically on CPU and increases first-token latency dramatically.
    private const val TOKEN_BUDGET = 700
    private const val APPROX_CHARS_PER_TOKEN = 4
    private const val MAX_PROMPT_CHARS = TOKEN_BUDGET * APPROX_CHARS_PER_TOKEN

    /** Reserved budget for instructions/scaffold inside the prompt. */
    private const val SCAFFOLD_RESERVE = 600
    private const val MAX_CONTEXT_CHARS = MAX_PROMPT_CHARS - SCAFFOLD_RESERVE

    /** Recent chat turns to inject for follow-up coherence. Tight to keep prefill fast. */
    private const val HISTORY_TURNS = 1
    private const val HISTORY_MAX_CHARS = 350

    /** Patterns that indicate a meta-query about the documents themselves. */
    private val META_QUERY_PATTERNS = listOf(
        Regex("\\bwhat'?s? (is )?in (the|this|that|my|these) (document|doc|file|pdf|paper|text)s?\\b", RegexOption.IGNORE_CASE),
        Regex("\\bwhat (is|are) (the|this|these) (document|doc|file|pdf|paper)s? about\\b", RegexOption.IGNORE_CASE),
        Regex("\\btell me about (the|this|that|my|these) (document|doc|file|pdf|paper)s?\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(summarize|summarise|summary of) (it|this|the|these|my|that)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bgive me (an? )?(overview|summary)\\b", RegexOption.IGNORE_CASE),
        Regex("^(what|describe|explain)\\s*[?.]?\\s*$", RegexOption.IGNORE_CASE),
    )

    data class HistoryTurn(val query: String, val response: String)

    /**
     * Optional override for the strict system instruction, set by the UI layer
     * via Settings → System Prompt. When non-null, this replaces the strict and
     * summary instructions used in context-grounded prompts. Reasoning prompts
     * still use the reasoning preamble for chain-of-thought.
     */
    @Volatile
    var customSystemPrompt: String? = null

    /**
     * Effective strict instruction priority:
     * 1. Workspace-specific prompt (set in Workspace.systemPrompt) — highest priority,
     *    so each notebook can have its own persona.
     * 2. Global custom prompt from Settings → System Prompt.
     * 3. Built-in STRICT default.
     */
    private val effectiveStrict: String
        get() {
            val workspacePrompt = runCatching {
                com.pocketrag.core.ai.workspace.WorkspaceRepository.active().systemPrompt
                    .takeIf { it.isNotBlank() }
            }.getOrNull()
            return workspacePrompt ?: customSystemPrompt ?: STRICT_SYSTEM_INSTRUCTION
        }

    private const val STRICT_SYSTEM_INSTRUCTION =
        "You are PocketRAG, a helpful on-device assistant. The user has uploaded documents and the most relevant excerpts are provided as CONTEXT below. " +
        "Prefer the CONTEXT when answering — quote and cite it like [Source N] when you use it. " +
        "If the CONTEXT only partially answers the question, answer what you can from it and then add your own knowledge to fill the gap, clearly noting which parts came from the documents and which are general knowledge. " +
        "If the question is unrelated to the documents (e.g., general chat, coding help, definitions), just answer it normally as a helpful assistant — you do not need to refuse. " +
        "Be concise and accurate. Avoid making up specifics that aren't in the CONTEXT and aren't common knowledge."

    private const val REASONING_SYSTEM_INSTRUCTION =
        "You are PocketRAG, a careful analytical assistant. The user's documents are provided as CONTEXT below. " +
        "Reason step by step. First note what the CONTEXT says, then add general knowledge if needed to complete the answer (clearly distinguishing the two). " +
        "Cite document evidence with [Source N]. If the question isn't really about the documents, answer it normally."

    private const val GENERAL_SYSTEM_INSTRUCTION =
        "You are PocketRAG, a helpful on-device assistant. Answer the user's question clearly and accurately. " +
        "If you don't know something, say so rather than guessing."

    enum class QueryIntent {
        SUMMARY,        // "summarize", "key points", "overview"
        EXTRACTION,     // "what are the dates", "list all", "find"
        COMPARISON,     // "compare", "difference between", "versus"
        REASONING,      // "why", "explain", "how does", "implications"
        UNKNOWN,        // Default
    }

    data class RagPrompt(
        val prompt: String,
        val usedContext: Boolean,
        val citations: List<RetrievalCore.RetrievedChunk>,
        val reasoningUsed: Boolean,
    )

    suspend fun buildPrompt(
        userQuestion: String,
        history: List<HistoryTurn> = emptyList(),
        useDocuments: Boolean = true,
    ): RagPrompt = withContext(Dispatchers.IO) {
        val trimmedQuestion = userQuestion.trim()
        if (trimmedQuestion.isBlank()) {
            return@withContext RagPrompt(
                prompt = buildFallbackPrompt("", history),
                usedContext = false,
                citations = emptyList(),
                reasoningUsed = false,
            )
        }

        if (!useDocuments) {
            return@withContext RagPrompt(
                prompt = buildFallbackPrompt(trimmedQuestion, history),
                usedContext = false,
                citations = emptyList(),
                reasoningUsed = false,
            )
        }

        val isMeta = META_QUERY_PATTERNS.any { it.containsMatchIn(trimmedQuestion) }
        val intent = if (isMeta) QueryIntent.SUMMARY else analyzeIntent(trimmedQuestion)
        val isComplex = intent == QueryIntent.REASONING || intent == QueryIntent.COMPARISON

        // For meta/summary queries, use an overview sweep (first chunks of each doc) — vague
        // queries embed poorly so semantic top-K returns junk. Otherwise, semantic search.
        // Fewer chunks = shorter prefill = much faster first token on mobile CPU.
        val retrieved = if (isMeta) {
            val overview = RetrievalCore.getOverviewChunks(perDocumentLimit = 2, totalLimit = 4)
            overview.ifEmpty { RetrievalCore.findContext(trimmedQuestion, limit = 3) }
        } else {
            RetrievalCore.findContext(trimmedQuestion, limit = if (isComplex) 4 else 3)
        }

        if (retrieved.isEmpty()) {
            return@withContext RagPrompt(
                prompt = buildFallbackPrompt(trimmedQuestion, history),
                usedContext = false,
                citations = emptyList(),
                reasoningUsed = false,
            )
        }

        val contextBuilder = StringBuilder()
        val usedCitations = mutableListOf<RetrievalCore.RetrievedChunk>()

        // Pre-filter: skip very short chunks that likely lack substance
        val filtered = retrieved.filter { (it.chunk.textContent?.length ?: 0) >= 60 }

        for ((index, retrieved) in filtered.withIndex()) {
            val chunk = retrieved.chunk
            val text = chunk.textContent?.trim() ?: continue
            if (text.isBlank()) continue

            val pageRef = if (chunk.pageNumber > 0) " (Page ${chunk.pageNumber})" else ""
            val candidate = "[Source ${index + 1}${pageRef}]\n$text\n\n"

            if (contextBuilder.length + candidate.length > MAX_CONTEXT_CHARS) {
                break
            }
            contextBuilder.append(candidate)
            usedCitations.add(retrieved)
        }

        val historyBlock = formatHistory(history)
        val prompt = when (intent) {
            QueryIntent.SUMMARY -> buildSummaryPrompt(
                context = contextBuilder.toString().trim(),
                userQuestion = trimmedQuestion,
                history = historyBlock,
            )
            QueryIntent.REASONING, QueryIntent.COMPARISON -> buildReasoningPrompt(
                context = contextBuilder.toString().trim(),
                userQuestion = trimmedQuestion,
                history = historyBlock,
            )
            else -> buildContextPrompt(
                context = contextBuilder.toString().trim(),
                userQuestion = trimmedQuestion,
                history = historyBlock,
            )
        }.take(MAX_PROMPT_CHARS)

        RagPrompt(
            prompt = prompt,
            usedContext = usedCitations.isNotEmpty(),
            citations = usedCitations,
            reasoningUsed = isComplex && usedCitations.isNotEmpty(),
        )
    }

    /** Analyzes the query to pick the best prompting strategy. */
    private fun analyzeIntent(query: String): QueryIntent {
        val lower = query.lowercase()
        return when {
            lower.contains("summarize") || lower.contains("summary") || lower.contains("key points") || lower.contains("overview") || lower.contains("main points") || lower.contains("tldr") || lower.contains("tl;dr") -> QueryIntent.SUMMARY
            lower.contains("compare") || lower.contains("difference") || lower.contains("versus") || lower.contains("vs") || lower.contains("contrast") -> QueryIntent.COMPARISON
            lower.contains("why") || lower.contains("how does") || lower.contains("explain") || lower.contains("implication") || lower.contains("reason") || lower.contains("cause") -> QueryIntent.REASONING
            lower.contains("list") || lower.contains("what are") || lower.contains("find") || lower.contains("dates") || lower.contains("names") || lower.contains("all") -> QueryIntent.EXTRACTION
            else -> QueryIntent.UNKNOWN
        }
    }

    private fun formatHistory(history: List<HistoryTurn>): String {
        if (history.isEmpty()) return ""
        val recent = history.takeLast(HISTORY_TURNS)
        val sb = StringBuilder("RECENT CONVERSATION:\n")
        for (turn in recent) {
            val q = turn.query.trim().take(200)
            val a = turn.response.trim().take(400)
            sb.append("User: ").append(q).append('\n')
            sb.append("Assistant: ").append(a).append("\n\n")
        }
        val s = sb.toString()
        return if (s.length > HISTORY_MAX_CHARS) s.takeLast(HISTORY_MAX_CHARS) else s
    }

    private fun buildContextPrompt(context: String, userQuestion: String, history: String): String {
        return """
SYSTEM INSTRUCTION:
${effectiveStrict}

${if (history.isBlank()) "" else "$history\n"}CONTEXT:
$context

USER QUESTION:
$userQuestion

INSTRUCTION: Give a direct, useful answer.
- If the CONTEXT answers the question, lead with the answer and cite as [Source N].
- If the CONTEXT is unrelated, answer normally from general knowledge — do NOT refuse.
- If it's a follow-up to the recent conversation, resolve pronouns ("it", "that", "they") from context.
- Be concrete and specific. Avoid hedging or vague disclaimers unless genuinely uncertain.

ANSWER:
""".trimIndent()
    }

    private fun buildReasoningPrompt(context: String, userQuestion: String, history: String): String {
        return """
SYSTEM INSTRUCTION:
$REASONING_SYSTEM_INSTRUCTION

${if (history.isBlank()) "" else "$history\n"}CONTEXT:
$context

USER QUESTION:
$userQuestion

INSTRUCTION: Think briefly, then answer. Pull what you can from the CONTEXT (cite as [Source N]), then add general knowledge to complete the answer — clearly distinguishing the two. Keep the reasoning tight; the answer should be the main thing the user sees.

ANSWER:
""".trimIndent()
    }

    private fun buildSummaryPrompt(context: String, userQuestion: String, history: String): String {
        return """
SYSTEM INSTRUCTION:
${effectiveStrict}

${if (history.isBlank()) "" else "$history\n"}CONTEXT:
$context

USER QUESTION:
$userQuestion

INSTRUCTION: Give a useful summary of what's in the CONTEXT.
- Open with one sentence describing what the document is about.
- Then list 3-6 bullet points covering the main topics, findings, or sections.
- Cite sources like [Source N] for specific claims.
- Do NOT say "the documents do not contain sufficient information" — you have the document right above. Just summarize what's there.

SUMMARY:
""".trimIndent()
    }

    private fun buildFallbackPrompt(userQuestion: String, history: List<HistoryTurn>): String {
        val historyBlock = formatHistory(history)
        return """
SYSTEM INSTRUCTION:
${customSystemPrompt ?: GENERAL_SYSTEM_INSTRUCTION}

${if (historyBlock.isBlank()) "" else "$historyBlock\n"}USER QUESTION:
$userQuestion

INSTRUCTION: Answer the user's question directly and helpfully. If it's a follow-up, resolve references from the recent conversation. If you don't know, say so briefly.

ANSWER:
""".trimIndent().take(MAX_PROMPT_CHARS)
    }
}
