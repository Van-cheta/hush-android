package com.hush.whitenoise

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class Imports(private val context: Context, private val library: Library) {
    suspend fun importAudio(uri: Uri, onProgress: (Int?) -> Unit): Sound {
        val id = uuid()
        val pending = File(library.tempDirectory, "$id.part")
        var committed: File? = null
        try {
            val sound = withContext(Dispatchers.IO) {
                val (name, size) = fileInfo(uri)
                check(size == null || size <= MAX_IMPORT_BYTES) { "音频超过 2 GB" }
                val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                check(extension !in setOf("wma", "ape")) { "此音频格式暂不支持" }
                val input = context.contentResolver.openInputStream(uri) ?: error("无法打开音频文件")
                input.use { source ->
                    pending.outputStream().buffered().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var written = 0L
                        var previous = -1
                        while (true) {
                            ensureActive()
                            val count = source.read(buffer)
                            if (count == -1) break
                            written += count
                            check(written <= MAX_IMPORT_BYTES) { "音频超过 2 GB" }
                            output.write(buffer, 0, count)
                            val progress = size?.takeIf { it > 0 }?.let { (written * 100 / it).toInt().coerceAtMost(99) }
                            if (progress != null && progress != previous) {
                                previous = progress
                                withContext(Dispatchers.Main) { onProgress(progress) }
                            }
                        }
                    }
                }
                val length = validateAudio(pending)
                check(length <= 8 * 60 * 60_000L) { "音频超过 8 小时，请先裁剪" }
                Sound(id, baseName(name), length, file = "$id.${extension.takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "audio"}", bytes = pending.length())
            }
            commit(pending, sound).also { committed = it }
            return named(sound)
        } catch (failure: Exception) {
            committed?.delete()
            throw failure
        } finally {
            pending.delete()
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun extractAudio(uri: Uri, onProgress: (Int?) -> Unit): Sound {
        val id = uuid()
        val output = File(library.tempDirectory, "$id.m4a")
        var committed: File? = null
        try {
            val name = withContext(Dispatchers.IO) {
                val duration = MediaMetadataRetriever().useCompat {
                    setDataSource(context, uri)
                    check(extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes") { "该视频没有声音" }
                    extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                } ?: error("无法读取视频时长")
                check(duration <= 4 * 60 * 60_000L) { "视频超过 4 小时，请先裁剪" }
                fileInfo(uri).first
            }
            coroutineScope {
                val transformer = Transformer.Builder(context).setAudioMimeType(MimeTypes.AUDIO_AAC)
                val item = EditedMediaItem.Builder(MediaItem.fromUri(uri)).setRemoveVideo(true).build()
                var progress: Job? = null
                var activeExport: Transformer? = null
                var completed = false
                try {
                    suspendCancellableCoroutine<Unit> { continuation ->
                        val export = transformer.addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                if (continuation.isActive) continuation.resume(Unit)
                            }

                            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                                if (continuation.isActive) continuation.resumeWithException(
                                    IllegalStateException("无法提取该视频的音轨", exportException)
                                )
                            }
                        }).build()
                        activeExport = export
                        progress = launch {
                            val holder = ProgressHolder()
                            while (true) {
                                delay(200)
                                val value = if (export.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) holder.progress else null
                                onProgress(value)
                            }
                        }
                        try {
                            export.start(item, output.absolutePath)
                        } catch (failure: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(failure)
                        }
                    }
                    completed = true
                } finally {
                    progress?.cancel()
                    if (!completed) activeExport?.cancel()
                }
            }
            val length = withContext(Dispatchers.IO) { validateAudio(output) }
            val sound = Sound(id, baseName(name), length, file = output.name, bytes = output.length(), kind = "video")
            commit(output, sound).also { committed = it }
            return named(sound)
        } catch (failure: Exception) {
            committed?.delete()
            throw failure
        } finally {
            output.delete()
        }
    }

    private fun fileInfo(uri: Uri): Pair<String, Long?> = context.contentResolver.query(
        uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null
    )?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
        val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
        val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null
        (name ?: "音频") to size
    } ?: ("音频" to null)

    private fun baseName(name: String) = name.substringBeforeLast('.', name).take(120).ifBlank { "音频" }

    private fun named(sound: Sound): Sound {
        val titles = library.current.sounds.filterNot(Sound::deleted).map(Sound::title).toSet()
        if (sound.title !in titles) return sound
        val title = generateSequence(2) { it + 1 }.map { "${sound.title} ($it)" }.first { it !in titles }
        return sound.copy(title = title)
    }

    private fun commit(pending: File, sound: Sound): File {
        val target = File(library.directory, requireNotNull(sound.file))
        check(pending.renameTo(target)) { "无法保存音频，请检查剩余存储空间" }
        return target
    }

    private fun validateAudio(file: File): Long {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val format = (0 until extractor.trackCount).map(extractor::getTrackFormat).firstOrNull {
                it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("文件没有可用的音轨")
            return (if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1_000 else 0)
                .takeIf { it > 0 } ?: MediaMetadataRetriever().useCompat {
                setDataSource(file.absolutePath)
                extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
            } ?: error("无法读取音频时长")
        } finally {
            extractor.release()
        }
    }
}

private inline fun <T> MediaMetadataRetriever.useCompat(block: MediaMetadataRetriever.() -> T): T =
    try { block() } finally { release() }
