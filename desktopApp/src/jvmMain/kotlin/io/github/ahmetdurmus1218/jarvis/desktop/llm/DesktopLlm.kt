package io.github.ahmetdurmus1218.jarvis.desktop.llm

import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import java.io.File

/**
 * Chooses the desktop model: the one picked in Settings, else Qwen 3.5 9B, else any installed GGUF.
 * A real engine needs both a verified GGUF and the verified llama.cpp (Vulkan) zip; otherwise the
 * app keeps using the mock engine and says so.
 */
class DesktopLlm(private val storage: ModelStorage, private val binDir: File) : AutoCloseable {
    private var cached: LlamaServerEngine? = null

    @Synchronized
    fun pick(registry: ModelRegistry, chosenId: String?, wideContext: Boolean = false): LlmEngine? {
        val items = registry.forPlatform(Platform.DESKTOP)
        val server = items.firstOrNull { it.kind == "binary" && it.group == "bin-llama" && storage.isInstalled(it) } ?: return null
        // A model split into files (Qwen4: weights + its n-gram table, D72) is usable only with every part.
        val models = items.filter { m ->
            m.kind == "llm" && m.fileName.endsWith(".gguf") && storage.isInstalled(m) &&
                items.filter { it.kind == PART_KIND && it.group == m.group }.all(storage::isInstalled)
        }
        if (models.isEmpty()) return null
        val choice = models.firstOrNull { it.id == chosenId }
            ?: models.firstOrNull { it.id == PREFERRED }
            ?: models.first()
        // The vision projector that belongs to this model, if the user installed it.
        val mmproj = VISION[choice.id]?.let { id -> items.firstOrNull { it.id == id && storage.isInstalled(it) } }?.let(storage::pathOf)
        val current = cached
        if (current?.model?.id != choice.id || current.serverZipName != server.fileName || current.mmprojPath != mmproj || current.wideContext != wideContext) {
            current?.close()
            cached = LlamaServerEngine(choice, storage.pathOf(choice), File(storage.pathOf(server)), binDir, mmproj, wideContext)
        }
        return cached
    }

    @Synchronized
    override fun close() {
        cached?.close()
        cached = null
    }

    companion object {
        const val PREFERRED = "llm-qwen35-9b-q4km"

        /** A further file of a split GGUF; llama-server finds it next to the first part by its name. */
        const val PART_KIND = "llm-part"

        /** GGUF model → its vision projector in the lock file. */
        val VISION = mapOf(
            "llm-qwen35-9b-q4km" to "vision-qwen35-mmproj",
            "llm-gemma4-e4b-gguf" to "vision-gemma4-e4b-mmproj",
            "llm-gemma4-12b-qat" to "vision-gemma4-12b-mmproj",
            "llm-qwen4-35b-a3b" to "vision-qwen4-mmproj",
            "llm-qwen35-4b-q4km" to "vision-qwen35-4b-mmproj",
            "llm-gemma4-26b-a4b-qat" to "vision-gemma4-26b-mmproj",
        )
    }
}
