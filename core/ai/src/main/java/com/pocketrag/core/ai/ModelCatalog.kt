package com.pocketrag.core.ai

/**
 * Curated list of MediaPipe-compatible `.task` models that PocketRAG can download
 * and run on-device.
 *
 * All download URLs point to a single mirror controlled by the app maintainer at
 * [HF_REPO] on Hugging Face. To add a new model, upload the `.task` file to that
 * repo with the matching [CatalogModel.fileName] and add an entry here. No
 * upstream/license-gated URL fallback — this keeps download UX predictable
 * (we don't bounce users to Hugging Face's license-accept page).
 *
 * Sizes are approximate. minRamMb is the *device total RAM* we recommend before
 * even attempting to load the model — it is not a hard cap, just guidance.
 */
data class CatalogModel(
    val id: String,
    val displayName: String,
    val family: String,
    val url: String,
    val fileName: String,
    val approxSizeMb: Int,
    val minDeviceRamMb: Int,
    val description: String,
    val notes: String,
)

object ModelCatalog {

    /**
     * Maintainer-hosted mirror. Every model in [ALL] has its `.task` uploaded to the
     * root of this Model repo. Pattern: https://huggingface.co/<user>/<repo>/resolve/main/<file>
     */
    private const val HF_REPO = "SharadhNaiduTrains/PocketRag"
    private const val HF_BASE = "https://huggingface.co/$HF_REPO/resolve/main"

    val ALL: List<CatalogModel> = listOf(
        CatalogModel(
            id = "gemma3-1b-int4",
            displayName = "Gemma 3 · 1B (int4)",
            family = "Gemma",
            url = "$HF_BASE/gemma3-1b-int4.task",
            fileName = "gemma3-1b-int4.task",
            approxSizeMb = 555,
            minDeviceRamMb = 2048,
            description = "Tiny, fast. Great for short Q&A on 3–4 GB RAM phones.",
            notes = "Best speed/size trade-off. Recommended starter model.",
        ),
        CatalogModel(
            id = "qwen25-1_5b-q8",
            displayName = "Qwen 2.5 · 1.5B (q8)",
            family = "Qwen",
            url = "$HF_BASE/qwen25-1_5b-q8.task",
            fileName = "qwen25-1_5b-q8.task",
            approxSizeMb = 1600,
            minDeviceRamMb = 4096,
            description = "Strong multilingual + reasoning at small size. Permissive license.",
            notes = "Good non-Gemma alternative; runs well on 6 GB phones.",
        ),
        CatalogModel(
            id = "gemma2-2b-q8",
            displayName = "Gemma 2 · 2B (q8)",
            family = "Gemma",
            url = "$HF_BASE/gemma2-2b-q8.task",
            fileName = "gemma2-2b-q8.task",
            approxSizeMb = 2500,
            minDeviceRamMb = 6144,
            description = "Bigger context, better quality. Solid on 6 GB+ phones.",
            notes = "Quality jump over 1B for complex documents.",
        ),
        CatalogModel(
            id = "gemma3n-e2b",
            displayName = "Gemma 3n · E2B (int4)",
            family = "Gemma 3n",
            url = "$HF_BASE/gemma3n-e2b-int4.task",
            fileName = "gemma3n-e2b-int4.task",
            approxSizeMb = 3100,
            minDeviceRamMb = 8192,
            description = "Multimodal-capable, strongest small model. Slow on CPU.",
            notes = "Top quality. Heaviest model; CPU-only on this device.",
        ),
        CatalogModel(
            id = "phi4-mini-q8",
            displayName = "Phi-4 · Mini (q8)",
            family = "Phi",
            url = "$HF_BASE/phi4-mini-q8.task",
            fileName = "phi4-mini-q8.task",
            approxSizeMb = 3800,
            minDeviceRamMb = 8192,
            description = "Strong at reasoning, code, and step-by-step explanations.",
            notes = "Pairs well with the Tutor and Code-Reviewer presets.",
        ),
    )

    /**
     * Filter the catalog based on the device's available RAM. We allow a model when
     * the device has at least the recommended RAM, then bucket the rest as "Heavier"
     * so users still see them but with a warning.
     */
    data class Recommendation(
        val model: CatalogModel,
        val fitsDevice: Boolean,
    )

    fun recommend(deviceRamMb: Long): List<Recommendation> {
        val ram = if (deviceRamMb <= 0) Long.MAX_VALUE else deviceRamMb
        return ALL.map { m -> Recommendation(model = m, fitsDevice = m.minDeviceRamMb <= ram) }
            .sortedWith(compareByDescending<Recommendation> { it.fitsDevice }.thenBy { it.model.approxSizeMb })
    }
}
