package com.hush.whitenoise

import android.content.ComponentName
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ImportProgress(val label: String, val fraction: Int? = null)

class MainActivity : ComponentActivity() {
    private val app get() = application as HushApp
    private val library get() = app.library
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val progress = MutableStateFlow<ImportProgress?>(null)
    private val message = MutableStateFlow<String?>(null)
    private var importJob: Job? = null
    private lateinit var controller: ListenableFuture<MediaController>

    private val audioPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        import(uris, video = false)
    }
    private val videoPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) import(listOf(uri), video = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val systemBars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = systemBars, navigationBarStyle = systemBars)
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controller = MediaController.Builder(this, token).buildAsync()
        controller.addListener({
            runCatching { controller.get() }.onFailure { message.value = "无法连接播放器，请重新打开应用" }
        }, ContextCompat.getMainExecutor(this))
        setContent {
            val service by app.playback.collectAsState()
            val data by library.state.collectAsState()
            val active = service
            val now = if (active != null) active.state.collectAsState().value else PlaybackState()
            val importing by progress.collectAsState()
            val notice by message.collectAsState()
            val sourceBytes = applicationInfo.sourceDir.let { java.io.File(it).length() }
            HushTheme {
                HushScreen(
                    data = data, now = now, service = active, importing = importing, notice = notice,
                    appBytes = sourceBytes, tempBytes = library.tempDirectory.listFiles().orEmpty().sumOf { it.length() },
                    update = library::update, dismissNotice = { message.value = null },
                    chooseAudio = {
                        audioPicker.launch(arrayOf("audio/*", "application/ogg"))
                    },
                    chooseVideo = {
                        videoPicker.launch(arrayOf("video/*"))
                    },
                    cancelImport = { importJob?.cancel() },
                    removeSound = { sound ->
                        runCatching { library.deleteSound(sound) }
                            .onSuccess { message.value = "已删除本地副本" }
                            .onFailure { message.value = "无法删除音频副本" }
                    },
                    clearCache = {
                        scope.launch {
                            val count = withContext(Dispatchers.IO) {
                                val cutoff = System.currentTimeMillis() - 24 * 60 * 60_000L
                                library.tempDirectory.listFiles().orEmpty().count { it.isFile && it.lastModified() < cutoff && it.delete() }
                            }
                            message.value = if (count == 0) "没有可清理的临时文件" else "已清理 $count 个临时文件"
                        }
                    },
                )
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        MediaController.releaseFuture(controller)
        super.onDestroy()
    }

    private fun import(uris: List<Uri>, video: Boolean) {
        if (uris.isEmpty() || importJob?.isActive == true) return
        val imports = Imports(applicationContext, library)
        importJob = scope.launch {
            var completed = 0
            val errors = mutableListOf<String>()
            try {
                uris.forEachIndexed { index, uri ->
                    val label = if (video) "正在提取音轨" else "正在导入音频 ${index + 1}/${uris.size}"
                    progress.value = ImportProgress(label)
                    val report: (Int?) -> Unit = { progress.value = ImportProgress(label, it) }
                    try {
                        val sound = if (video) imports.extractAudio(uri, report) else imports.importAudio(uri, report)
                        library.addSound(sound)
                        completed++
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        errors.add((failure as? IllegalStateException)?.message ?: "无法读取该文件")
                    }
                }
                message.value = when {
                    errors.isEmpty() -> "已导入 $completed 个音频到仓库"
                    completed == 0 -> errors.first()
                    else -> "已导入 $completed 个音频，${errors.size} 个失败"
                }
            } catch (cancelled: CancellationException) {
                message.value = if (completed == 0) "已取消" else "已导入 $completed 个音频，其余已取消"
                throw cancelled
            } finally {
                progress.value = null
            }
        }
    }
}
