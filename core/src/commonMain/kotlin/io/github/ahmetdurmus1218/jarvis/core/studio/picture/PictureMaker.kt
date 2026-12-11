package io.github.ahmetdurmus1218.jarvis.core.studio.picture

/** The platform's picture model (D69): an English prompt → a JPEG, or null when it failed. */
fun interface PictureMaker {
    suspend fun make(prompt: String, seed: Long, onStage: (PicturePipeline.Stage) -> Unit): ByteArray?
}
