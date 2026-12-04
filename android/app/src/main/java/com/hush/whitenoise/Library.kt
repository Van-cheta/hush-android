package com.hush.whitenoise

import android.app.Application
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class HushApp : Application() {
    internal val library by lazy { Library(this) }
    val playback = MutableStateFlow<PlaybackService?>(null)
}

internal const val SAMPLE_DURATION_MS = 24_000L
internal const val MAX_IMPORT_BYTES = 2L * 1024 * 1024 * 1024
private const val DEBUG_SAMPLE_FILE = "bilibili-rain.m4a"

internal data class Sound(
    val id: String,
    val title: String,
    val duration: Long,
    val asset: String? = null,
    val file: String? = null,
    val bytes: Long = 0,
    val kind: String = "file",
    val deleted: Boolean = false,
) {
    val isTestSample: Boolean get() = asset?.startsWith("samples/") == true

    fun uri(directory: File): Uri? = when {
        deleted -> null
        asset != null -> Uri.parse("asset:///$asset")
        file != null -> File(directory, file).takeIf(File::isFile)?.let(Uri::fromFile)
        else -> null
    }
}

internal data class Entry(val id: String, val soundId: String, val loops: Int = 1)
internal data class Queue(val id: String, val title: String, val entries: List<Entry>)
internal enum class EndAction { Pause, Close }
internal data class SleepTimer(
    val minutes: Int = 45,
    val atClock: Boolean = false,
    val hour: Int = 7,
    val minute: Int = 0,
    val action: EndAction = EndAction.Close,
)

internal data class LibraryState(
    val sounds: List<Sound>,
    val queues: List<Queue>,
    val queueId: String,
    val fadeSeconds: Int = 30,
    val fadeOnPause: Boolean = false,
    val timer: SleepTimer = SleepTimer(),
    val recent: List<String> = emptyList(),
) {
    val queue: Queue get() = queues.firstOrNull { it.id == queueId } ?: queues.first()
    fun sound(entry: Entry): Sound? = sounds.firstOrNull { it.id == entry.soundId }
}

internal fun defaultLibrary(): LibraryState {
    val sounds = listOf(
        Sound("rain", "窗外雨", SAMPLE_DURATION_MS, asset = "sounds/rain.wav", kind = "rain"),
        Sound("brown", "布朗噪音", SAMPLE_DURATION_MS, asset = "sounds/brown.wav", kind = "noise"),
        Sound("wave", "远岸海浪", SAMPLE_DURATION_MS, asset = "sounds/wave.wav", kind = "wave"),
        Sound("white", "白噪音", SAMPLE_DURATION_MS, asset = "sounds/white.wav", kind = "noise"),
        Sound("pink", "粉红噪音", SAMPLE_DURATION_MS, asset = "sounds/pink.wav", kind = "noise"),
        Sound("fan", "风扇低鸣", SAMPLE_DURATION_MS, asset = "sounds/fan.wav", kind = "fan"),
    )
    val entries = sounds.map { Entry(it.id, it.id, when (it.id) { "rain" -> 2; "fan" -> 0; else -> 1 }) }
    return LibraryState(sounds, listOf(Queue("default", "我的睡前", entries)), "default")
}

internal class Library(context: Context) {
    val directory = File(context.filesDir, "sounds").apply { mkdirs() }
    val tempDirectory = File(context.cacheDir, "audio-imports").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("hush", Context.MODE_PRIVATE)
    private val initialLibrary = defaultLibrary().let { data ->
        val hasTestSample = runCatching { DEBUG_SAMPLE_FILE in context.assets.list("samples").orEmpty() }.getOrDefault(false)
        if (!hasTestSample) data
        else data.copy(sounds = data.sounds + Sound(
            id = "bilibili-rain-test", title = "白噪声测试 · 雨声", duration = 2_727_580L,
            asset = "samples/$DEBUG_SAMPLE_FILE", kind = "video",
        ))
    }
    private val mutable = MutableStateFlow(read())
    val state = mutable.asStateFlow()
    val current get() = state.value

    fun update(transform: (LibraryState) -> LibraryState) {
        val next = transform(current)
        if (next == current) return
        prefs.edit().putString("library", next.json().toString()).apply()
        mutable.value = next
    }

    fun addSound(sound: Sound) = update { it.copy(sounds = it.sounds + sound) }

    fun deleteSound(sound: Sound) {
        val filename = sound.file ?: return
        val file = File(directory, filename)
        check(!file.exists() || file.delete()) { "无法删除音频副本" }
        update { data -> data.copy(sounds = data.sounds.map {
            if (it.id == sound.id) it.copy(deleted = true, bytes = 0) else it
        }, recent = data.recent - sound.id) }
    }

    fun saveBookmark(bookmark: Bookmark) {
        prefs.edit().putString("bookmark", JSONObject()
            .put("queue", bookmark.queueId).put("entry", bookmark.entryId)
            .put("lap", bookmark.lap).put("position", bookmark.position)
            .put("deadline", bookmark.deadline)
            .put("countdownRemainingMs", bookmark.countdownRemainingMs).toString()).apply()
    }

    fun bookmark(): Bookmark? = runCatching {
        val json = JSONObject(prefs.getString("bookmark", "")!!)
        Bookmark(json.getString("queue"), json.getString("entry"), json.optInt("lap", 1),
            json.optLong("position"), json.optLong("deadline"),
            json.optLong("countdownRemainingMs", -1).takeIf { it >= 0 })
    }.getOrNull()

    private fun read(): LibraryState = runCatching {
        val json = JSONObject(prefs.getString("library", "")!!)
        val sounds = initialLibrary.sounds + json.getJSONArray("sounds").objects().map {
            Sound(it.getString("id"), it.getString("title"), it.getLong("duration"),
                file = it.getString("file"), bytes = it.optLong("bytes"),
                kind = it.optString("kind", "file"), deleted = it.optBoolean("deleted"))
        }
        val queues = json.getJSONArray("queues").objects().map { queue ->
            Queue(queue.getString("id"), queue.getString("title"), normalized(queue.getJSONArray("entries").objects().map {
                Entry(it.getString("id"), it.getString("sound"), it.getInt("loops").coerceIn(0, 99))
            }))
        }
        require(queues.isNotEmpty())
        val timer = json.getJSONObject("timer")
        val recent = json.optJSONArray("recent") ?: JSONArray()
        LibraryState(sounds, queues, json.getString("selected"), json.optInt("fade", 30), json.optBoolean("fadeOnPause"),
            SleepTimer(timer.getInt("minutes"), timer.getBoolean("clock"), timer.getInt("hour"), timer.getInt("minute"),
                EndAction.valueOf(timer.getString("action"))), List(recent.length()) { recent.getString(it) })
    }.getOrElse { initialLibrary }
}

internal data class Bookmark(
    val queueId: String,
    val entryId: String,
    val lap: Int,
    val position: Long,
    val deadline: Long,
    val countdownRemainingMs: Long? = null,
)

internal fun uuid(): String = UUID.randomUUID().toString()

internal fun normalized(entries: List<Entry>, infiniteId: String? = entries.lastOrNull { it.loops == 0 }?.id): List<Entry> =
    entries.filterNot { it.id == infiniteId }.map { if (it.loops == 0) it.copy(loops = 1) else it } +
        entries.filter { it.id == infiniteId }

private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

private fun LibraryState.json() = JSONObject()
    .put("selected", queueId).put("fade", fadeSeconds).put("fadeOnPause", fadeOnPause).put("recent", JSONArray(recent))
    .put("timer", JSONObject().put("minutes", timer.minutes).put("clock", timer.atClock)
        .put("hour", timer.hour).put("minute", timer.minute).put("action", timer.action.name))
    .put("sounds", JSONArray(sounds.filter { it.file != null }.map {
        JSONObject().put("id", it.id).put("title", it.title).put("duration", it.duration)
            .put("file", it.file).put("bytes", it.bytes).put("kind", it.kind).put("deleted", it.deleted)
    }))
    .put("queues", JSONArray(queues.map { queue ->
        JSONObject().put("id", queue.id).put("title", queue.title).put("entries", JSONArray(queue.entries.map {
            JSONObject().put("id", it.id).put("sound", it.soundId).put("loops", it.loops)
        }))
    }))
