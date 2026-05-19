package com.pocketrag.core.ai.db

import io.objectbox.annotation.Entity
import io.objectbox.annotation.HnswIndex
import io.objectbox.annotation.Id

/**
 * Represents a chunk of text extracted from a document, 
 * along with its vector embedding for semantic search.
 */
@Entity
data class TextChunk(
    @Id var id: Long = 0,
    var fileName: String? = null,
    var textContent: String? = null,

    // We use 512 dimensions to match the universal_sentence_encoder.tflite model output.
    @HnswIndex(dimensions = 512)
    var vector: FloatArray? = null,

    var timestamp: Long = System.currentTimeMillis(),

    /** Page number from PDF extraction (1-based). 0 for plain text or unknown. */
    var pageNumber: Int = 0,

    /** Sequential index of this chunk within the document for merging adjacent chunks during retrieval. */
    var chunkIndex: Int = 0,

    /**
     * ID of the workspace this chunk belongs to. Allows per-collection grouping
     * with independent system prompts. 0 = Default workspace (back-compat for older chunks).
     */
    var workspaceId: Long = 0L,
)
