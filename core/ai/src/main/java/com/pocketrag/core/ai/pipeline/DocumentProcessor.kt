package com.pocketrag.core.ai.pipeline

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.pocketrag.core.ai.db.ObjectBoxStore
import com.pocketrag.core.ai.db.TextChunk
import com.pocketrag.core.ai.db.TextChunk_
import com.pocketrag.core.ai.embed.LocalEmbedder
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Handles extracting text from documents, chunking it, embedding the chunks,
 * and saving them to the ObjectBox vector database.
 *
 * Improvements over naive fixed-size chunking:
 * 1. Semantic boundary chunking (paragraph-aware)
 * 2. PDF page-level extraction with page numbers
 * 3. Aggressive text cleaning
 * 4. Duplicate prevention via filename deduplication
 * 5. Adjacent chunk overlap for better retrieval coverage
 */
object DocumentProcessor {
    private const val TAG = "DocumentProcessor"
    private const val LOG_SAF = "SAF_PERMISSION"
    private const val LOG_EMBEDDER = "EMBEDDER_INIT"
    private const val LOG_OBJECTBOX = "OBJECTBOX_INIT"

    /** Target chunk size in characters. Balances context density and embedding quality. */
    private const val TARGET_CHUNK_SIZE = 500
    /** Minimum chunk size to avoid noise embeddings. */
    private const val MIN_CHUNK_SIZE = 100
    /** Maximum chunk size to avoid truncation issues. */
    private const val MAX_CHUNK_SIZE = 800
    /** Overlap characters between chunks to preserve context across boundaries. */
    private const val CHUNK_OVERLAP = 150

    /** Flush embedded chunks to ObjectBox every N chunks to keep peak memory bounded. */
    private const val EMBED_BATCH_SIZE = 32

    @Volatile
    private var pdfBoxInitialized = false

    /**
     * Processes a document from the given URI.
     *
     * Steps:
     * 1. Cleans existing chunks for the same filename (dedup).
     * 2. Extracts text (plain text or per-page PDF).
     * 3. Pre-filters and normalizes text.
     * 4. Chunks using semantic (paragraph) boundaries with overlap.
     * 5. Embeds each chunk.
     * 6. Saves all chunks with page numbers and sequential indices.
     *
     * @return True if at least one chunk was successfully embedded and saved.
     */
    suspend fun processDocument(context: Context, uri: Uri): Boolean = withContext(Dispatchers.Default) {
        try {
            val fileName = getFileName(context, uri) ?: "Unknown Document"
            val workspaceId = com.pocketrag.core.ai.workspace.WorkspaceRepository.activeId()
            Log.i(TAG, "Processing document: $fileName (workspace=$workspaceId)")

            ObjectBoxStore.ensureInitialized(context)
            if (!ObjectBoxStore.isInitialized) {
                Log.e(TAG, "$LOG_OBJECTBOX: BoxStore not initialized")
                return@withContext false
            }

            if (!LocalEmbedder.isInitialized) {
                Log.i(TAG, "$LOG_EMBEDDER: initializing embedder before ingestion")
                LocalEmbedder.init(context)
            }

            // Deduplication: remove any previous chunks from this file in this workspace
            removeExistingChunks(fileName, workspaceId)

            val pages = uriToPages(context, uri, fileName)
            if (pages.isEmpty()) {
                Log.w(TAG, "Extracted text is empty.")
                return@withContext false
            }

            // Stream chunks to ObjectBox in batches so we don't peak RAM on big PDFs.
            // For a 100-page PDF this keeps peak heap small instead of accumulating
            // hundreds of 512-dim Float arrays in a single list before commit.
            val batchBuffer = mutableListOf<TextChunk>()
            var globalChunkIndex = 0
            var totalSaved = 0
            val box = ObjectBoxStore.textChunkBox

            for (page in pages) {
                val cleanedPageText = cleanExtractedText(page.text)
                if (cleanedPageText.isBlank()) continue

                val pageChunks = chunkByParagraphs(cleanedPageText, targetSize = TARGET_CHUNK_SIZE, overlap = CHUNK_OVERLAP)

                for (chunkText in pageChunks) {
                    val vector = LocalEmbedder.embedText(chunkText)
                    if (vector.isNotEmpty()) {
                        batchBuffer.add(
                            TextChunk(
                                fileName = fileName,
                                textContent = chunkText,
                                vector = vector,
                                pageNumber = page.pageNumber,
                                chunkIndex = globalChunkIndex++,
                                workspaceId = workspaceId,
                            )
                        )
                    }
                    if (batchBuffer.size >= EMBED_BATCH_SIZE) {
                        box.put(batchBuffer)
                        totalSaved += batchBuffer.size
                        batchBuffer.clear()
                    }
                }
            }
            if (batchBuffer.isNotEmpty()) {
                box.put(batchBuffer)
                totalSaved += batchBuffer.size
                batchBuffer.clear()
            }

            if (totalSaved == 0) {
                Log.w(TAG, "No chunks were embedded successfully for $fileName")
                return@withContext false
            }

            Log.i(TAG, "Successfully saved $totalSaved embedded chunks to ObjectBox for $fileName.")

            true
        } catch (e: SecurityException) {
            Log.e(TAG, "$LOG_SAF: URI access denied. Ensure document URI permission is persisted.", e)
            false
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Log.e(TAG, "Error processing document", t)
            false
        }
    }

    /**
     * Removes all existing chunks for a given filename to prevent duplicates.
     */
    private fun removeExistingChunks(fileName: String, workspaceId: Long) {
        try {
            val box = ObjectBoxStore.textChunkBox
            val existing = box.query(
                TextChunk_.fileName.equal(fileName)
                    .and(TextChunk_.workspaceId.equal(workspaceId))
            ).build().find()
            if (existing.isNotEmpty()) {
                box.remove(existing)
                Log.i(TAG, "Removed ${existing.size} existing chunks for $fileName in workspace $workspaceId")
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to remove existing chunks for $fileName", t)
        }
    }

    /**
     * Cleans raw extracted text to improve chunk quality and reduce noise.
     * Preserves paragraph breaks (\n\n).
     */
    private fun cleanExtractedText(text: String): String {
        return text
            // Normalize line breaks
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            // Remove excessive whitespace
            .replace(Regex("[ \t]+"), " ")
            // Collapse more than 2 consecutive newlines into 2 (paragraph break)
            .replace(Regex("\n{3,}"), "\n\n")
            // Remove standalone page numbers or artifacts like "Page 1 of 10"
            .replace(Regex("(?m)^\\s*Page\\s*\\d+\\s*(of\\s*\\d+)?\\s*$"), "")
            .trim()
    }

    /**
     * Chunks text using paragraph boundaries as primary split points.
     * Ensures chunks stay within [MIN_CHUNK_SIZE, MAX_CHUNK_SIZE].
     */
    private fun chunkByParagraphs(
        text: String,
        targetSize: Int,
        overlap: Int,
    ): List<String> {
        // Split by double newlines but also consider single newlines if paragraphs are very long
        val paragraphs = text.split(Regex("\n\n+")).filter { it.isNotBlank() }
        val chunks = mutableListOf<String>()
        var currentChunk = StringBuilder()

        for (paragraph in paragraphs) {
            val trimmedPara = paragraph.trim()
            if (trimmedPara.isEmpty()) continue

            // If a single paragraph is larger than MAX_CHUNK_SIZE, split it by sentences or fixed size
            if (trimmedPara.length > MAX_CHUNK_SIZE) {
                // Flush current if not empty
                if (currentChunk.isNotEmpty()) {
                    chunks.add(currentChunk.toString().trim())
                    currentChunk = StringBuilder()
                }
                
                // Naive split for very large paragraphs (improve later with sentence detection)
                var start = 0
                while (start < trimmedPara.length) {
                    val end = minOf(start + MAX_CHUNK_SIZE, trimmedPara.length)
                    chunks.add(trimmedPara.substring(start, end).trim())
                    start += (MAX_CHUNK_SIZE - overlap).coerceAtLeast(MAX_CHUNK_SIZE / 2)
                }
                continue
            }

            if (currentChunk.length + trimmedPara.length > MAX_CHUNK_SIZE) {
                chunks.add(currentChunk.toString().trim())
                
                // Carry over overlap
                val overlapText = currentChunk.takeLast(overlap).toString()
                currentChunk = StringBuilder(overlapText)
                if (currentChunk.isNotEmpty()) currentChunk.append("\n\n")
            }
            
            if (currentChunk.isNotEmpty() && !currentChunk.endsWith("\n\n")) {
                currentChunk.append("\n\n")
            }
            currentChunk.append(trimmedPara)

            if (currentChunk.length >= targetSize) {
                chunks.add(currentChunk.toString().trim())
                
                val overlapText = currentChunk.takeLast(overlap).toString()
                currentChunk = StringBuilder(overlapText)
            }
        }

        if (currentChunk.isNotBlank() && currentChunk.length >= MIN_CHUNK_SIZE) {
            chunks.add(currentChunk.toString().trim())
        }

        return chunks.filter { it.length >= MIN_CHUNK_SIZE }
    }

    /** Converts a picked URI into a list of page texts. Plain text is treated as a single page. */
    private fun uriToPages(context: Context, uri: Uri, fileName: String): List<PageText> {
        val contentResolver = context.contentResolver
        val mimeType = contentResolver.getType(uri).orEmpty()
        val name = fileName.lowercase(Locale.ROOT)

        return when {
            isPdf(mimeType, name, uri) -> extractPdfPages(context, uri)
            isDocx(mimeType, name) -> {
                val text = extractDocxText(context, uri)
                if (text.isBlank()) emptyList()
                else listOf(PageText(pageNumber = 1, text = text))
            }
            else -> {
                // Plain text, markdown, csv, log, etc. all flow through here.
                val text = extractPlainText(context, uri)
                listOf(PageText(pageNumber = 1, text = text))
            }
        }
    }

    private fun isPdf(mimeType: String, fileName: String, uri: Uri): Boolean {
        if (mimeType.equals("application/pdf", ignoreCase = true)) return true
        val normalizedName = fileName.lowercase(Locale.ROOT)
        if (normalizedName.endsWith(".pdf")) return true
        val path = uri.toString().lowercase(Locale.ROOT)
        return path.endsWith(".pdf")
    }

    private fun isDocx(mimeType: String, normalizedName: String): Boolean {
        if (mimeType.equals(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                ignoreCase = true,
            )
        ) return true
        return normalizedName.endsWith(".docx")
    }

    /**
     * Minimal DOCX extractor. A .docx is a ZIP containing word/document.xml; we pull the
     * inline text from <w:t>...</w:t> runs and join them with spaces. Paragraph breaks come
     * from </w:p>. No external dependency — avoids pulling in Apache POI (~5 MB).
     */
    private fun extractDocxText(context: Context, uri: Uri): String {
        val resolver = context.contentResolver
        resolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name.equals("word/document.xml", ignoreCase = true)) {
                        val xml = zip.readBytes().toString(Charsets.UTF_8)
                        return parseDocxXml(xml)
                    }
                    entry = zip.nextEntry
                }
            }
        } ?: throw IllegalStateException("$LOG_SAF: Unable to open DOCX URI stream: $uri")
        Log.w(TAG, "DOCX did not contain word/document.xml")
        return ""
    }

    private fun parseDocxXml(xml: String): String {
        // Pull every <w:t ...>text</w:t> run and treat </w:p> as a paragraph break. This is
        // good enough for narrative prose; tables and lists collapse but their text survives.
        val text = StringBuilder()
        val runPattern = Regex("<w:t(?:\\s+[^>]*)?>([\\s\\S]*?)</w:t>")
        val paragraphSplit = xml.split("</w:p>")
        for (p in paragraphSplit) {
            val runs = runPattern.findAll(p)
            val paraText = runs.joinToString("") { unescapeXml(it.groupValues[1]) }
            if (paraText.isNotBlank()) {
                text.append(paraText.trim()).append("\n\n")
            }
        }
        return text.toString().trim()
    }

    private fun unescapeXml(s: String): String =
        s.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")

    private fun extractPlainText(context: Context, uri: Uri): String {
        val contentResolver = context.contentResolver
        val stringBuilder = java.lang.StringBuilder()
        contentResolver.openInputStream(uri)?.use { inputStream ->
            BufferedReader(InputStreamReader(inputStream)).use { reader ->
                var line: String? = reader.readLine()
                while (line != null) {
                    stringBuilder.append(line).append("\n")
                    line = reader.readLine()
                }
            }
        } ?: throw IllegalStateException("$LOG_SAF: Unable to open URI stream: $uri")
        return stringBuilder.toString()
    }

    /** Extracts text page-by-page from a PDF to preserve page numbers. */
    private fun extractPdfPages(context: Context, uri: Uri): List<PageText> {
        ensurePdfBoxInitialized(context)
        val contentResolver = context.contentResolver
        contentResolver.openInputStream(uri)?.use { inputStream ->
            PDDocument.load(inputStream).use { document ->
                val stripper = PDFTextStripper()
                val pages = mutableListOf<PageText>()
                val totalPages = document.numberOfPages.coerceAtLeast(1)
                for (pageNum in 1..totalPages) {
                    stripper.startPage = pageNum
                    stripper.endPage = pageNum
                    val pageText = stripper.getText(document).trim()
                    if (pageText.isNotBlank()) {
                        pages.add(PageText(pageNumber = pageNum, text = pageText))
                    }
                }
                Log.i(TAG, "Extracted ${pages.size} pages from PDF")
                return pages
            }
        } ?: throw IllegalStateException("$LOG_SAF: Unable to open PDF URI stream: $uri")
    }

    private fun ensurePdfBoxInitialized(context: Context) {
        if (pdfBoxInitialized) return
        synchronized(this) {
            if (pdfBoxInitialized) return
            PDFBoxResourceLoader.init(context.applicationContext)
            pdfBoxInitialized = true
            Log.i(TAG, "PDFBox resources initialized")
        }
    }

    private fun getFileName(context: Context, uri: Uri): String? {
        var result: String? = null
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex != -1) {
                        result = cursor.getString(nameIndex)
                    }
                }
            }
        }
        if (result == null) {
            result = uri.path
            val cut = result?.lastIndexOf('/') ?: -1
            if (cut != -1) {
                result = result?.substring(cut + 1)
            }
        }
        return result
    }

    private data class PageText(
        val pageNumber: Int,
        val text: String,
    )
}
