package com.pocketrag.core.ai.embed

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder

/**
 * Handles generating text embeddings using MediaPipe TextEmbedder.
 * Expects 'universal_sentence_encoder.tflite' to be in the app's assets folder.
 */
object LocalEmbedder {
    private const val TAG = "LocalEmbedder"
    private const val MODEL_PATH = "universal_sentence_encoder.tflite"

    private var textEmbedder: TextEmbedder? = null

    /** Last initialization error, surfaced to the UI. Cleared on successful init. */
    @Volatile
    var lastError: String? = null
        private set

    val isInitialized: Boolean
        get() = textEmbedder != null

    /**
     * Initializes the embedder. Should be called on a background thread.
     */
    fun init(context: Context) {
        if (textEmbedder != null) {
            Log.d(TAG, "Embedder already initialized. Skipping.")
            return
        }

        try {
            val baseOptionsBuilder = BaseOptions.builder()
                .setModelAssetPath(MODEL_PATH)
            applyCpuDelegateIfSupported(baseOptionsBuilder)
            val baseOptions = baseOptionsBuilder.build()

            val options = TextEmbedder.TextEmbedderOptions.builder()
                .setBaseOptions(baseOptions)
                .build()

            textEmbedder = TextEmbedder.createFromOptions(context, options)
            lastError = null
            Log.i(TAG, "TextEmbedder initialized successfully. Delegate=CPU, model=$MODEL_PATH")
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            Log.e(TAG, "Failed to initialize TextEmbedder", e)
        }
    }

    /**
     * Computes the vector embedding for the given text.
     * @return FloatArray representing the embedding, or empty array if failed.
     */
    fun embedText(text: String): FloatArray {
        val embedder = textEmbedder ?: run {
            Log.e(TAG, "Embedder not initialized")
            return FloatArray(0)
        }
        
        return try {
            val result = embedder.embed(text)
            // Extract the float array from the first embedding result
            val rawVector = result.embeddingResult().embeddings().first().floatEmbedding()
            
            // L2 Normalize the vector so Euclidean distance (ObjectBox's HNSW) acts exactly like Cosine similarity
            var sum = 0.0f
            for (v in rawVector) {
                sum += v * v
            }
            val magnitude = kotlin.math.sqrt(sum.toDouble()).toFloat()
            if (magnitude > 0.0f) {
                for (i in rawVector.indices) {
                    rawVector[i] /= magnitude
                }
            }

            // ObjectBox @HnswIndex requires EXACTLY the dimension specified in the entity (512).
            // If the model outputs a different dimension (e.g., 384), ObjectBox will silently fail
            // to index the chunks. We pad/truncate to exactly 512 dimensions here.
            val finalVector = FloatArray(512)
            rawVector.copyInto(finalVector, 0, 0, minOf(rawVector.size, 512))
            finalVector
        } catch (e: Exception) {
            Log.e(TAG, "Failed to embed text", e)
            FloatArray(0)
        }
    }
    
    fun release() {
        textEmbedder?.close()
        textEmbedder = null
    }

    private fun applyCpuDelegateIfSupported(baseOptionsBuilder: Any) {
        try {
            val setDelegateMethod = baseOptionsBuilder.javaClass.methods.firstOrNull { method ->
                method.name == "setDelegate" && method.parameterTypes.size == 1 && method.parameterTypes[0].isEnum
            }

            if (setDelegateMethod == null) {
                Log.w(TAG, "TextEmbedder delegate API not available; using default delegate.")
                return
            }

            val enumType = setDelegateMethod.parameterTypes[0]
            val cpuEnum = enumType.enumConstants.firstOrNull { (it as Enum<*>).name == "CPU" }
            if (cpuEnum != null) {
                setDelegateMethod.invoke(baseOptionsBuilder, cpuEnum)
                Log.i(TAG, "TextEmbedder delegate forced to CPU")
            } else {
                Log.w(TAG, "CPU delegate enum not found; using default delegate.")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to set TextEmbedder delegate to CPU; using default delegate.", e)
        }
    }
}
