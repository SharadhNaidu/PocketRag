package com.pocketrag.core.ai

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Simple latency and throughput metrics from the last inference run.
 */
data class InferenceMetrics(
    val tokensPerSecond: Float = 0f,
    val firstTokenLatencyMs: Long = 0L,
)

/**
 * Singleton engine managing on-device LLM inference via MediaPipe.
 *
 * Configured for the Dimensity 7050 (Mali-G68 GPU) with Gemma 3n
 * loaded from a MediaPipe .task bundle with a conservative mobile context window.
 */
object LocalInferenceEngine {

    private const val TAG = "LocalInferenceEngine"
    private const val INIT_REV = "2026-05-19-cpu-pinned-oem-gpu-cap"

    /** Which backend the engine actually loaded on. Surfaced in Settings. */
    @Volatile
    var activeBackend: String = "—"
        private set

    /**
     * Default model path for adb push deployment. Used when no custom model is selected.
     */
    const val DEFAULT_MODEL_PATH: String = "/data/local/tmp/gemma3.task"

    /**
     * The path the engine will load on next initialize(). Settings UI updates this
     * before calling release() + initialize() to swap models.
     */
    @Volatile
    var modelPath: String = DEFAULT_MODEL_PATH
        private set

    fun setModelPath(path: String) { modelPath = path }

    /**
     * Maximum sequence length (input + output tokens). Mobile sweet spot is 1024–2048;
     * bigger windows quadratically slow prefill on CPU. 1280 lets prompts breathe past
     * 1024 while still keeping latency tight.
     */
    private const val MAX_TOKENS = 1024

    /** Sampling parameters for balanced creativity and focus on mobile. */
    private const val TOP_K = 40
    private const val TEMPERATURE = 0.7f

    // ---------------------------------------------------------------------------
    // State
    // ---------------------------------------------------------------------------

    /** Represents the lifecycle state of the inference engine. */
    sealed interface EngineState {
        /** Engine has not been initialized. */
        data object Uninitialized : EngineState

        /** Initialization is in progress. */
        data object Initializing : EngineState

        /** Engine is loaded and ready for inference. */
        data object Ready : EngineState

        /** The model file was not found at the expected path. */
        data object ModelNotFound : EngineState

        /** An unrecoverable error occurred during initialization or inference. */
        data class Error(val message: String) : EngineState
    }

    private val _engineState = MutableStateFlow<EngineState>(EngineState.Uninitialized)

    /** Observable engine state for UI consumption. */
    val engineState: StateFlow<EngineState> = _engineState.asStateFlow()

    /** Backing LlmInference instance; null until successfully initialized. */
    private var llmInference: LlmInference? = null

    /** Metrics from the last streaming generation. */
    private val _metrics = MutableStateFlow(InferenceMetrics())
    val metrics: StateFlow<InferenceMetrics> = _metrics.asStateFlow()

    // ---------------------------------------------------------------------------
    // Initialization
    // ---------------------------------------------------------------------------

    /**
     * Initializes the inference engine.
     *
     * 1. Checks for the presence of the model file at [modelPath].
     * 2. Configures the MediaPipe [LlmInference] task with GPU backend.
     * 3. Transitions [engineState] to [EngineState.Ready] on success,
     *    or an error state on failure.
     *
     * @param context Application context (not Activity) to avoid leaks.
     * @return The resulting [EngineState] after the initialization attempt.
     */
    suspend fun initialize(context: Context): EngineState = withContext(Dispatchers.IO) {
        // Guard: already initialized
        if (_engineState.value == EngineState.Ready) {
            Log.d(TAG, "Engine already initialized. Skipping.")
            return@withContext EngineState.Ready
        }

        _engineState.value = EngineState.Initializing
        Log.i(TAG, "Starting engine initialization... rev=$INIT_REV")

        // Step 1: Verify model file exists
        val modelFile = File(modelPath)
        if (!modelFile.exists()) {
            Log.w(TAG, "Model file not found at $modelPath")
            _engineState.value = EngineState.ModelNotFound
            return@withContext EngineState.ModelNotFound
        }

        // CPU backend only. GPU loads fine but the Oplus/Realme OEM "Athena" watchdog
        // SIGKILLs the app for exceeding a 3.5 GB GPU memory limit (Gemma needs ~4 GB
        // of GPU memory). This is an OS-level cap, not a MediaPipe issue.
        val cpuResult = tryInit(context, LlmInference.Backend.CPU)
        if (cpuResult != null) {
            llmInference = cpuResult
            activeBackend = "CPU"
            _engineState.value = EngineState.Ready
            Log.i(TAG, "Engine ready on CPU backend (maxTokens=$MAX_TOKENS)")
            return@withContext EngineState.Ready
        }
        val msg = "Initialization failed on CPU backend."
        activeBackend = "—"
        _engineState.value = EngineState.Error(msg)
        return@withContext EngineState.Error(msg)
    }

    private fun tryInit(context: Context, backend: LlmInference.Backend): LlmInference? {
        return try {
            val optionsBuilder = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(modelPath)
                .setMaxTokens(MAX_TOKENS)
                .setPreferredBackend(backend)
            applyTopKIfSupported(optionsBuilder, TOP_K)
            applyTemperatureIfSupported(optionsBuilder, TEMPERATURE)
            LlmInference.createFromOptions(context, optionsBuilder.build())
        } catch (e: Throwable) {
            Log.w(TAG, "Init with backend=$backend failed: ${e.message}")
            null
        }
    }

    private fun applyTopKIfSupported(builder: Any, topK: Int) {
        try {
            val topKMethod = builder.javaClass.methods.firstOrNull { method ->
                method.name == "setTopK" && method.parameterTypes.size == 1
            }
            if (topKMethod != null) {
                topKMethod.invoke(builder, topK)
                Log.d(TAG, "Applied TopK=$topK")
            } else {
                Log.w(TAG, "setTopK is not available in this MediaPipe version; continuing without it.")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to apply TopK=$topK; continuing without it.", e)
        }
    }

    private fun applyTemperatureIfSupported(builder: Any, temperature: Float) {
        try {
            val temperatureMethod = builder.javaClass.methods.firstOrNull { method ->
                method.name == "setTemperature" && method.parameterTypes.size == 1
            }
            if (temperatureMethod != null) {
                temperatureMethod.invoke(builder, temperature)
                Log.d(TAG, "Applied Temperature=$temperature")
            } else {
                Log.w(TAG, "setTemperature is not available in this MediaPipe version; continuing without it.")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to apply Temperature=$temperature; continuing without it.", e)
        }
    }

    // ---------------------------------------------------------------------------
    // Inference
    // ---------------------------------------------------------------------------

    /**
     * Generates a response as a stream of partial token strings.
     * Also updates [metrics] with first-token latency and average tokens/second.
     */
    fun generateResponseStream(prompt: String): Flow<String> = callbackFlow {
        val engine = llmInference
            ?: throw IllegalStateException("Engine is not initialized. Call initialize() first.")

        Log.d(TAG, "Starting response generation for prompt (length=${prompt.length})")

        val startTime = System.currentTimeMillis()
        var firstTokenTime: Long? = null
        var tokenCount = 0

        engine.generateResponseAsync(prompt) { partialResult, done ->
            if (partialResult != null) {
                if (firstTokenTime == null) {
                    firstTokenTime = System.currentTimeMillis()
                }
                tokenCount += partialResult.length.coerceAtLeast(1)
                trySend(partialResult)
            }
            if (done) {
                val endTime = System.currentTimeMillis()
                val latency = firstTokenTime?.minus(startTime) ?: 0L
                val durationSec = (endTime - (firstTokenTime ?: startTime)) / 1000.0
                val tps = if (durationSec > 0) (tokenCount / durationSec).toFloat() else 0f
                _metrics.value = InferenceMetrics(
                    tokensPerSecond = tps,
                    firstTokenLatencyMs = latency,
                )
                Log.d(TAG, "Response generation complete. tps=$tps, latency=$latency ms")
                close()
            }
        }

        awaitClose {
            Log.d(TAG, "Response stream closed.")
        }
    }

    // ---------------------------------------------------------------------------
    // Cleanup
    // ---------------------------------------------------------------------------

    /**
     * Releases all native resources held by the inference engine.
     */
    fun release() {
        Log.i(TAG, "Releasing inference engine resources.")
        llmInference?.close()
        llmInference = null
        _engineState.value = EngineState.Uninitialized
    }
}
