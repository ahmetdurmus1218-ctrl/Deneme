package io.github.ahmetdurmus1218.jarvis.ui.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64

/** What the Studio page (assets/studio/studio.html) tells the app. */
sealed interface StudioEvent {
    data class Playhead(val permille: Int, val playing: Boolean) : StudioEvent
    data class Ready(val three: String) : StudioEvent
    data class Loaded(val objects: Int, val mode: String) : StudioEvent
    data class Stats(val fps: Int, val objects: Int) : StudioEvent
    class Clip(val id: Int, val bytes: ByteArray) : StudioEvent
    class Proof(val bytes: ByteArray) : StudioEvent
    class Png(val bytes: ByteArray) : StudioEvent
    class Glb(val bytes: ByteArray) : StudioEvent
    data class Error(val message: String) : StudioEvent

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** One message from the page: [type] and its [data] (a JSON text, or a bare string for png/glb/error). */
        fun parse(type: String, data: String): StudioEvent? = runCatching {
            fun obj(): JsonObject = json.parseToJsonElement(data) as JsonObject
            fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: 0
            // strings (png, glb, error) arrive as they are; everything else as JSON
            fun bare(): String = data.trim()
            when (type) {
                "playhead" -> obj().let { Playhead(it.int("permille").coerceIn(0, 1000), it["playing"]?.jsonPrimitive?.content == "true") }
                "ready" -> Ready(obj()["three"]?.jsonPrimitive?.content ?: "")
                "loaded" -> obj().let { Loaded(it.int("objects"), it["mode"]?.jsonPrimitive?.content ?: "3d") }
                "stats" -> obj().let { Stats(it.int("fps"), it.int("objects")) }
                "clip" -> Clip(data.substringBefore(':').toInt(), Base64.decode(data.substringAfter(':')))
                "proof" -> Proof(Base64.decode(bare()))
                "png" -> Png(Base64.decode(bare()))
                "glb" -> Glb(Base64.decode(bare()))
                "error" -> Error(bare())
                else -> null
            }
        }.getOrNull()

        /** The desktop bridge sends one JSON text {type, data}. */
        fun parseEnvelope(text: String): StudioEvent? = runCatching {
            // webview passes callback arguments as a JSON array of the JS arguments
            var el = json.parseToJsonElement(text)
            if (el is kotlinx.serialization.json.JsonArray) el = json.parseToJsonElement(el[0].jsonPrimitive.content)
            val o = el as JsonObject
            val data = o["data"]
            parse(o["type"]!!.jsonPrimitive.content, if (data is JsonPrimitive) data.content else data.toString())
        }.getOrNull()
    }
}

/** A live Studio drawing surface (Three.js in a WebView). Platforms provide it; see [PlatformStudio]. */
interface StudioSurface {
    /** The drawing itself, filling [modifier]. */
    @Composable
    fun Content(modifier: Modifier)

    val events: SharedFlow<StudioEvent>
    fun load(sceneJson: String)
    fun theme(themeJson: String)
    fun art(kind: String, jpeg: ByteArray) {}
    suspend fun clipFrame(position: Double): ByteArray? = null
    fun poster(colors: List<String>) {}
    fun seek(permille: Int, playing: Boolean) {}
    fun resetView()
    fun exportPng()
    fun exportGlb()
    fun dispose()
}

/**
 * The shared half of a WebView surface: queues calls until the page says "ready",
 * then runs them through [evalJs]. Platforms forward page messages to [receive].
 */
abstract class WebStudioSurface : StudioSurface {
    private val flow = MutableSharedFlow<StudioEvent>(extraBufferCapacity = 16)
    override val events: SharedFlow<StudioEvent> = flow
    private var ready = false
    private var scene: String? = null
    private var look: String? = null

    /** Runs a script in the page (on the right thread for the platform). */
    protected abstract fun evalJs(script: String)

    /** A page message arrived; on "ready" the latest theme and scene are (re)applied. */
    fun receive(event: StudioEvent?) {
        event ?: return
        if (event is StudioEvent.Ready) {
            ready = true
            look?.let { evalJs(call("theme", it)) }
            scene?.let { evalJs(call("load", it)) }
        }
        flow.tryEmit(event)
    }

    /** The page is (re)loading, e.g. the view was recreated: hold calls until it is "ready" again. */
    fun pageStarting() { ready = false }

    /** The page has said "ready" (and has not been reloaded since). */
    protected val pageReady: Boolean get() = ready

    override fun load(sceneJson: String) { scene = sceneJson; if (ready) evalJs(call("load", sceneJson)) }
    override fun theme(themeJson: String) { look = themeJson; if (ready) evalJs(call("theme", themeJson)) }
    private var frameId = 0
    override suspend fun clipFrame(position: Double): ByteArray? = kotlinx.coroutines.withTimeoutOrNull(6000L) {
        if (!ready || position !in 0.0..1.0) return@withTimeoutOrNull null
        val id = ++frameId
        val result = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            events.first { it is StudioEvent.Clip && it.id == id } as StudioEvent.Clip
        }
        evalJs("window.Studio.clip($id,$position)")
        result.await().bytes
    }
    override fun art(kind: String, jpeg: ByteArray) {
        if (ready && kind in setOf("logo", "photo", "bg", "clear")) {
            evalJs("window.Studio.art(" + jsString(kind) + "," + jsString(Base64.encode(jpeg)) + ")")
        }
    }
    override fun poster(colors: List<String>) {
        if (ready && colors.size in listOf(1, 4) && colors.all { Regex("#[0-9a-fA-F]{6}").matches(it) }) {
            evalJs(call("poster", colors.joinToString(",", "[", "]") { jsString(it) }))
        }
    }
    override fun seek(permille: Int, playing: Boolean) {
        if (ready) evalJs("window.Studio.seek(${permille.coerceIn(0, 1000)},$playing)")
    }
    override fun resetView() { if (ready) evalJs("window.Studio.resetView()") }
    override fun exportPng() { if (ready) evalJs("window.Studio.exportPng()") }
    override fun exportGlb() { if (ready) evalJs("window.Studio.exportGlb()") }

    companion object {
        const val PAGE = "studio/studio.html"

        /** window.Studio.<fn>("<json as a JS string>") — the JSON is passed as a string literal, never as code. */
        fun call(fn: String, json: String): String = "window.Studio.$fn(${jsString(json)})"

        fun jsString(s: String): String = buildString {
            append('"')
            for (c in s) when (c) {
                '\\' -> append("\\\\"); '"' -> append("\\\"")
                '\n' -> append("\\n"); '\r' -> append("\\r")
                '<' -> append("\\u003c"); '>' -> append("\\u003e")
                ' ' -> append("\\u2028"); ' ' -> append("\\u2029")
                else -> if (c < ' ') append("\\u" + c.code.toString(16).padStart(4, '0')) else append(c)
            }
            append('"')
        }
    }
}
