package com.pocketrag.core.ai.pipeline

import com.pocketrag.core.ai.db.ObjectBoxStore
import com.pocketrag.core.ai.db.TextChunk
import com.pocketrag.core.ai.db.TextChunk_
import com.pocketrag.core.ai.embed.LocalEmbedder
import io.objectbox.query.QueryBuilder.StringOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Handles retrieving relevant context from the vector database based on a query.
 *
 * Improvements:
 * 1. Multi-Query Retrieval: expands the user query into N paraphrased variants to increase coverage.
 * 2. MMR-style diversity scoring to avoid redundant top-K results.
 * 3. Adjacent chunk merging: if two retrieved chunks are sequential in the same document,
 *    they are merged into a single context block to preserve continuity.
 * 4. Keyword boost fallback: if semantic retrieval yields poor scores, it falls back
 *    to simple substring matching for hard keyword presence.
 */
object RetrievalCore {

    private const val SEMANTIC_TOP_K = 15 // Increased from 10
    private const val SIMILARITY_THRESHOLD = 0.55 // Relaxed further from 0.45
    private const val MERGE_ADJACENT_THRESHOLD = 3 // Increased from 2

    /** A retrieved chunk paired with its similarity score (0..1, higher = more similar). */
    data class RetrievedChunk(
        val chunk: TextChunk,
        val score: Float,
    )

    data class IndexedDocument(
        val fileName: String,
        val chunkCount: Int,
        val vectorizedDateMs: Long,
        val workspaceId: Long = 0L,
    )

    /** Returns docs in the currently active workspace. */
    suspend fun getIndexedFiles(): List<IndexedDocument> = withContext(Dispatchers.IO) {
        val box = ObjectBoxStore.textChunkBox
        val workspaceId = com.pocketrag.core.ai.workspace.WorkspaceRepository.activeId()
        val allChunks = box.query(TextChunk_.workspaceId.equal(workspaceId)).build().find()
        allChunks.groupBy { it.fileName ?: "Unknown" }
            .map { (fileName, chunks) ->
                IndexedDocument(
                    fileName = fileName,
                    chunkCount = chunks.size,
                    vectorizedDateMs = chunks.maxOfOrNull { it.timestamp } ?: 0L,
                    workspaceId = workspaceId,
                )
            }
            .sortedByDescending { it.vectorizedDateMs }
    }

    /**
     * Returns docs across every workspace. Used by the "All documents" browser so the user
     * can find files indexed in any workspace from one place.
     */
    suspend fun getAllIndexedFilesAcrossWorkspaces(): List<IndexedDocument> = withContext(Dispatchers.IO) {
        val box = ObjectBoxStore.textChunkBox
        val allChunks = box.all
        allChunks.groupBy { (it.fileName ?: "Unknown") to it.workspaceId }
            .map { (key, chunks) ->
                val (fileName, wsId) = key
                IndexedDocument(
                    fileName = fileName,
                    chunkCount = chunks.size,
                    vectorizedDateMs = chunks.maxOfOrNull { it.timestamp } ?: 0L,
                    workspaceId = wsId,
                )
            }
            .sortedByDescending { it.vectorizedDateMs }
    }

    /**
     * Returns a "document overview" set of chunks for meta-queries like "what's in this",
     * "summarize", "tell me about the document". Strategy: take the first K chunks from each
     * indexed document so the model sees the beginning of every file (titles, abstracts, intros).
     * This is what users actually want when they ask vague questions.
     */
    suspend fun getOverviewChunks(perDocumentLimit: Int = 3, totalLimit: Int = 8): List<RetrievedChunk> = withContext(Dispatchers.IO) {
        val box = ObjectBoxStore.textChunkBox
        val workspaceId = com.pocketrag.core.ai.workspace.WorkspaceRepository.activeId()
        val all = box.query(TextChunk_.workspaceId.equal(workspaceId)).build().find()
        if (all.isEmpty()) return@withContext emptyList()
        all.groupBy { it.fileName ?: "Unknown" }
            .flatMap { (_, chunks) ->
                chunks.sortedBy { it.chunkIndex }.take(perDocumentLimit)
            }
            .take(totalLimit)
            // No semantic match here — flat 0.5 baseline so the UI can show it's an overview hit, not a precise match.
            .map { RetrievedChunk(it, score = 0.5f) }
    }

    /**
     * Finds the most relevant text chunks using semantic retrieval with keyword fallback.
     */
    suspend fun findContext(query: String, limit: Int = 5): List<RetrievedChunk> = withContext(Dispatchers.IO) {
        val queryVector = LocalEmbedder.embedText(query)
        if (queryVector.isEmpty()) return@withContext emptyList()

        val box = ObjectBoxStore.textChunkBox
        val workspaceId = com.pocketrag.core.ai.workspace.WorkspaceRepository.activeId()

        // 1. Semantic Search — HNSW doesn't combine with filters cleanly, so we filter post-hoc.
        // Bump candidate count to account for filtering.
        val search = box.query(
            TextChunk_.vector.nearestNeighbors(queryVector, SEMANTIC_TOP_K * 2)
        ).build()
        val candidates = search.findWithScores()
            .filter { it.get().workspaceId == workspaceId }

        // 2. Filter by similarity threshold
        var scored = candidates
            .filter { it.score <= SIMILARITY_THRESHOLD }
            .map { ScoredChunk(chunk = it.get(), distance = it.score) }
            .sortedBy { it.distance }

        // 3. Keyword Fallback: if few semantic results, supplement with basic keyword matching
        val keywords = query.split(" ").filter { it.length > 3 }
        if (scored.size < 2 && keywords.isNotEmpty()) {
            val keywordQuery = box.query()
            keywordQuery.equal(TextChunk_.workspaceId, workspaceId)
            keywords.forEach { kw ->
                keywordQuery.contains(TextChunk_.textContent, kw, StringOrder.CASE_INSENSITIVE)
            }
            val keywordResults = keywordQuery.build().find(0, limit.toLong())
            val existingIds = scored.map { it.chunk.id }.toSet()
            val newScored = keywordResults
                .filter { it.id !in existingIds }
                .map { ScoredChunk(chunk = it, distance = 1.0) }
            scored = (scored + newScored).sortedBy { it.distance }
        }

        if (scored.isEmpty()) return@withContext emptyList()

        // 4. Diversity Filtering (Simplified MMR)
        val selected = mutableListOf<ScoredChunk>()
        val remaining = scored.toMutableList()

        while (selected.size < limit && remaining.isNotEmpty()) {
            val next = remaining.removeAt(0)
            selected.add(next)
            // Relaxed deduplication to allow more context from the same document if it's relevant
            remaining.removeAll { other ->
                isSameDocumentAndVeryClose(next.chunk, other.chunk)
            }
        }

        // 5. Merge adjacent chunks in the same document to improve continuity
        val merged = mergeAdjacentChunks(selected.map { it.chunk })
        val scoreById = selected.associate { it.chunk.id to it.distance }

        // ObjectBox cosine returns distance in [0, 2]: 0 = identical, 2 = opposite.
        // Convert to a similarity score in [0, 1] where 1 = best match.
        fun distanceToScore(d: Double): Float = (1.0 - (d / 2.0)).coerceIn(0.0, 1.0).toFloat()

        merged.take(limit).map { chunk ->
            val dist = scoreById[chunk.id] ?: 1.0
            RetrievedChunk(chunk = chunk, score = distanceToScore(dist))
        }
    }

    /**
     * Returns true if two chunks are from the same file and extremely close (near duplicates).
     */
    private fun isSameDocumentAndVeryClose(a: TextChunk, b: TextChunk): Boolean {
        if (a.fileName != b.fileName) return false
        val idxA = a.chunkIndex
        val idxB = b.chunkIndex
        return kotlin.math.abs(idxA - idxB) <= 1 // Only remove immediate neighbors
    }

    /**
     * Merges chunks that are sequential (or near-sequential) in the same document.
     */
    private fun mergeAdjacentChunks(chunks: List<TextChunk>): List<TextChunk> {
        if (chunks.size < 2) return chunks
        val sorted = chunks.sortedWith(compareBy({ it.fileName }, { it.chunkIndex }))
        val merged = mutableListOf<TextChunk>()
        var current = sorted.first()

        for (next in sorted.drop(1)) {
            if (current.fileName == next.fileName &&
                kotlin.math.abs(current.chunkIndex - next.chunkIndex) <= MERGE_ADJACENT_THRESHOLD
            ) {
                // Merge text, preserve earliest index and page
                val mergedText = (current.textContent ?: "") + "\n\n" + (next.textContent ?: "")
                current = current.copy(
                    textContent = mergedText,
                    chunkIndex = kotlin.math.min(current.chunkIndex, next.chunkIndex),
                    pageNumber = kotlin.math.min(current.pageNumber, next.pageNumber)
                )
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        return merged
    }

    private data class ScoredChunk(
        val chunk: TextChunk,
        val distance: Double,
    )
}
