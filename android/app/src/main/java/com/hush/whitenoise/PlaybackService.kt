package com.hush.whitenoise

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.pow

internal data class PlaybackState(
    val entryId: String? = null,
    val lap: Int = 1,
    val position: Long = 0,
    val duration: Long = 0,
    val remaining: Long? = null,
    val playing: Boolean = false,
    val hasStarted: Boolean = false,
    val timerArmed: Boolean = false,
    val timerRemaining: Long? = null,
    val timerPaused: Boolean = false,
    val fading: Boolean = false,
    val manualFade: Boolean = false,
    val error: String? = null,
)

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val app get() = application as HushApp
    private val library get() = app.library
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(PlaybackState())
    internal val state = mutable.asStateFlow()
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private var queueId = ""
    private var loadedQueue: Queue? = null
    private var loadedSounds = emptyList<Sound>()
    private var plan = emptyList<PlayItem>()
    private var tailDurations = LongArray(0)
    private var cursor = 0
    private var position = 0L
    private var syncing = false
    private var started = false
    private var activeTimer: ActiveTimer? = null
    private var manualFadeStarted: Long? = null
    private var manualFadeDuration = 0L
    private var manualFadeAction = EndAction.Close
    private var error: String? = null
    private var lastSave = 0L

    private data class PlayItem(val entry: Entry, val sound: Sound, val media: MediaItem, val lap: Int)

    private sealed interface ActiveTimer {
        data class Countdown(val remainingMs: Long, val runningSinceMs: Long? = null) : ActiveTimer {
            fun timeLeft(elapsed: Long): Long = remainingMs - (runningSinceMs?.let { elapsed - it } ?: 0L)
        }

        data class AtClock(val deadlineMs: Long? = null) : ActiveTimer
    }

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
        }
        val sessionPlayer = object : ForwardingPlayer(player) {
            override fun seekToNext() = skip(1)
            override fun seekToNextMediaItem() = skip(1)
            override fun seekToPrevious() = skip(-1)
            override fun seekToPreviousMediaItem() = skip(-1)
            override fun play() = resumePlayback()
            override fun pause() = finish(EndAction.Pause, keepTimer = true)
        }
        val intent = Intent(this, MainActivity::class.java)
        session = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            .build()
        val saved = library.bookmark()
        if (saved != null && saved.queueId == library.current.queue.id) {
            val wall = System.currentTimeMillis()
            val remaining = saved.countdownRemainingMs
            activeTimer = when {
                remaining != null -> remaining.takeIf { it > 0 }?.let { ActiveTimer.Countdown(it) }
                library.current.timer.atClock -> saved.deadline.takeIf { it > wall }?.let { ActiveTimer.AtClock(it) }
                // Older builds also stored a wall-clock deadline for countdowns.
                saved.deadline > wall -> ActiveTimer.Countdown(saved.deadline - wall)
                else -> null
            }
        }
        load(library.current, saved)
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (syncing) return
                capture()
                updateRepeat()
                if (player.playbackState == Player.STATE_ENDED) {
                    finish(EndAction.Close)
                    cursor = 0
                    position = 0
                }
                if (player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS &&
                    player.playWhenReady) finish(EndAction.Pause, keepTimer = true)
                if (events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
                    if (player.playWhenReady) resumeTimer() else pauseCountdown()
                }
                if (player.isPlaying) {
                    val id = plan.getOrNull(cursor)?.sound?.id
                    if (id != null && library.current.recent.firstOrNull() != id) {
                        library.update { it.copy(recent = (listOf(id) + it.recent.filterNot { old -> old == id }).take(5)) }
                    }
                }
                if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) ||
                    events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) || events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
                    save()
                }
                publish()
            }

            override fun onPlayerError(failure: PlaybackException) {
                error = "无法播放当前音频，请选择其他声音"
                finish(EndAction.Close)
            }
        })
        scope.launch { library.state.collect { load(it) } }
        app.playback.value = this
        handler.post(ticker)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        capture()
        pauseCountdown()
        save()
        syncing = true
        app.playback.value = null
        session.release()
        player.release()
        super.onDestroy()
    }

    internal fun toggle() {
        if (!player.playWhenReady) resumePlayback()
        else if (library.current.fadeOnPause && library.current.fadeSeconds > 0 && manualFadeStarted == null) {
            startFade(EndAction.Pause)
        } else finish(EndAction.Pause, keepTimer = true)
    }

    internal fun tapEntry(entryId: String) {
        capture()
        if (plan.getOrNull(cursor)?.entry?.id == entryId) toggle() else select(entryId)
    }

    private fun select(entryId: String) {
        val index = plan.indexOfFirst { it.entry.id == entryId }
        if (index < 0) return
        error = null
        cursor = index
        position = 0
        if (player.mediaItemCount > 0) player.seekTo(index, 0)
        updateRepeat()
        save()
        publish()
    }

    internal fun skip(direction: Int) {
        val ids = plan.map { it.entry.id }.distinct()
        val index = ids.indexOf(plan.getOrNull(cursor)?.entry?.id)
        ids.getOrNull(index + direction)?.let(::select)
    }

    internal fun configureTimer(timer: SleepTimer?) {
        activeTimer = when {
            timer == null -> null
            timer.atClock -> ActiveTimer.AtClock()
            else -> ActiveTimer.Countdown(timer.minutes * 60_000L)
        }
        timer?.let { library.update { state -> state.copy(timer = it) } }
        if (player.playWhenReady) resumeTimer()
        player.volume = 1f
        save()
        publish()
    }

    internal fun startFade(action: EndAction = EndAction.Close) {
        if (!player.playWhenReady) return
        val duration = library.current.fadeSeconds * 1_000L
        if (duration == 0L) finish(action, keepTimer = action == EndAction.Pause)
        else {
            manualFadeStarted = SystemClock.elapsedRealtime()
            manualFadeDuration = duration
            manualFadeAction = action
            publish()
        }
    }

    internal fun cancelFade() {
        manualFadeStarted = null
        player.volume = 1f
        publish()
    }

    private fun resumePlayback() {
        if (plan.isEmpty()) return
        error = null
        started = true
        resumeTimer()
        if (player.mediaItemCount == 0) prepare(playing = true) else player.play()
        save()
        publish()
    }

    private fun load(data: LibraryState, saved: Bookmark? = null) {
        val queue = data.queue
        if (queue == loadedQueue && data.sounds == loadedSounds) return
        loadedQueue = queue
        loadedSounds = data.sounds
        val next = queue.entries.flatMap { entry ->
            val sound = data.sound(entry) ?: return@flatMap emptyList()
            val uri = sound.uri(library.directory) ?: return@flatMap emptyList()
            (1..entry.loops.coerceAtLeast(1)).map { lap ->
                val media = MediaItem.Builder().setUri(uri).setMediaId("${entry.id}/$lap")
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(sound.title).setArtist(queue.title).build()).build()
                PlayItem(entry, sound, media, lap)
            }
        }
        if (queue.id == queueId && next == plan) return
        capture()
        val old = plan.getOrNull(cursor)
        val sameQueue = queue.id == queueId
        val bookmark = saved?.takeIf { it.queueId == queue.id }
        val wantedId = bookmark?.entryId ?: old?.entry?.id?.takeIf { sameQueue }
        val wantedLap = bookmark?.lap ?: old?.lap ?: 1
        val match = next.indexOfFirst { it.entry.id == wantedId && it.lap == wantedLap }
        val firstMatch = next.indexOfFirst { it.entry.id == wantedId }
        val keepPlaying = sameQueue && player.playWhenReady && next.isNotEmpty()
        val wasLoaded = sameQueue && player.mediaItemCount > 0 && next.isNotEmpty()
        val adjacentIndex = if (sameQueue && firstMatch < 0 && old != null && next.isNotEmpty()) {
            val remaining = next.map { it.entry.id }.toSet()
            val following = plan.subList(cursor + 1, plan.size).firstOrNull { it.entry.id in remaining }
            val adjacent = following ?: plan.subList(0, cursor).lastOrNull { it.entry.id in remaining }
            next.indexOfFirst { it.entry.id == adjacent?.entry?.id }.coerceAtLeast(0)
        } else 0
        queueId = queue.id
        plan = next
        tailDurations = LongArray(next.size + 1)
        for (index in next.indices.reversed()) tailDurations[index] = next[index].sound.duration + tailDurations[index + 1]
        cursor = when {
            match >= 0 -> match
            firstMatch >= 0 -> firstMatch
            else -> adjacentIndex
        }
        position = if (match >= 0) (bookmark?.position ?: position)
            .coerceIn(0L, (next[match].sound.duration - 1).coerceAtLeast(0)) else 0L
        if (wasLoaded) prepare(keepPlaying) else {
            clearPlayer()
            if (bookmark == null && (!sameQueue || next.isEmpty())) {
                started = false
                activeTimer = null
            }
        }
        save()
        publish()
    }

    private fun prepare(playing: Boolean) {
        syncing = true
        player.setMediaItems(plan.map { it.media }, cursor, position)
        updateRepeat()
        player.prepare()
        player.playWhenReady = playing
        syncing = false
    }

    private fun clearPlayer() {
        syncing = true
        player.pause()
        player.stop()
        player.clearMediaItems()
        player.volume = 1f
        syncing = false
    }

    private fun updateRepeat() {
        val mode = if (plan.getOrNull(cursor)?.entry?.loops == 0) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        if (player.repeatMode != mode) player.repeatMode = mode
    }

    private fun capture() {
        if (player.mediaItemCount == 0) return
        cursor = player.currentMediaItemIndex.coerceIn(0, plan.lastIndex.coerceAtLeast(0))
        position = player.currentPosition.coerceAtLeast(0)
    }

    private fun finish(action: EndAction, keepTimer: Boolean = false) {
        capture()
        if (!keepTimer) activeTimer = null else pauseCountdown()
        manualFadeStarted = null
        if (action == EndAction.Close) {
            clearPlayer()
            stopSelf()
        } else {
            player.pause()
            player.volume = 1f
        }
        save()
        publish()
    }

    private fun restOfQueue(): Long? = when {
        plan.isEmpty() -> 0
        plan.last().entry.loops == 0 -> null
        else -> (tailDurations[cursor] - position).coerceAtLeast(0)
    }

    private val ticker = object : Runnable {
        override fun run() {
            capture()
            val elapsed = SystemClock.elapsedRealtime()
            val manual = manualFadeStarted?.let { manualFadeDuration - (elapsed - it) }
            val timerLeft = timerRemaining(elapsed)
            if (timerLeft != null && timerLeft <= 0) finish(library.current.timer.action)
            else if (manual != null && manual <= 0) finish(manualFadeAction, keepTimer = manualFadeAction == EndAction.Pause)
            else if (player.playWhenReady) {
                val fade = library.current.fadeSeconds * 1_000L
                val linear = listOfNotNull(
                    manual?.let { it.toDouble() / manualFadeDuration.coerceAtLeast(1) },
                    timerLeft?.takeIf { fade > 0 }?.let { it.toDouble() / fade },
                    restOfQueue()?.takeIf { fade > 0 }?.let { it.toDouble() / fade },
                ).minOrNull()?.coerceIn(0.0, 1.0) ?: 1.0
                player.volume = 10.0.pow(-3 * (1 - linear)).toFloat()
            } else player.volume = 1f
            if (player.playWhenReady && elapsed - lastSave >= 5_000) {
                save()
                lastSave = elapsed
            }
            publish()
            handler.postDelayed(this, 200L)
        }
    }

    private fun publish() {
        val item = plan.getOrNull(cursor)
        val countdown = activeTimer as? ActiveTimer.Countdown
        mutable.value = PlaybackState(
            entryId = item?.entry?.id, lap = item?.lap ?: 1, position = position, duration = item?.sound?.duration ?: 0,
            remaining = restOfQueue(), playing = player.playWhenReady, hasStarted = started || position > 0,
            timerArmed = activeTimer != null, timerRemaining = timerRemaining()?.coerceAtLeast(0),
            timerPaused = countdown != null && countdown.runningSinceMs == null,
            fading = player.volume < 0.99f, manualFade = manualFadeStarted != null, error = error,
        )
    }

    private fun save() {
        val item = plan.getOrNull(cursor) ?: return
        val timer = activeTimer
        library.saveBookmark(Bookmark(
            queueId, item.entry.id, item.lap, position,
            deadline = (timer as? ActiveTimer.AtClock)?.deadlineMs ?: 0L,
            countdownRemainingMs = (timer as? ActiveTimer.Countdown)?.timeLeft(SystemClock.elapsedRealtime())?.coerceAtLeast(0),
        ))
    }

    private fun timerRemaining(elapsed: Long = SystemClock.elapsedRealtime()): Long? = when (val timer = activeTimer) {
        is ActiveTimer.Countdown -> timer.timeLeft(elapsed)
        is ActiveTimer.AtClock -> timer.deadlineMs?.let { it - System.currentTimeMillis() }
        null -> null
    }

    private fun pauseCountdown() {
        val timer = activeTimer as? ActiveTimer.Countdown ?: return
        if (timer.runningSinceMs != null) {
            activeTimer = ActiveTimer.Countdown(timer.timeLeft(SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }
    }

    private fun resumeTimer() {
        val elapsed = SystemClock.elapsedRealtime()
        val remaining = timerRemaining(elapsed)
        activeTimer = when (val timer = activeTimer) {
            is ActiveTimer.Countdown -> when {
                remaining != null && remaining <= 0 -> null
                timer.runningSinceMs == null -> timer.copy(runningSinceMs = elapsed)
                else -> timer
            }
            is ActiveTimer.AtClock -> when {
                remaining != null && remaining <= 0 -> null
                timer.deadlineMs == null -> ActiveTimer.AtClock(clockDeadline(library.current.timer))
                else -> timer
            }
            null -> null
        }
    }

    private fun clockDeadline(timer: SleepTimer): Long {
        val now = System.currentTimeMillis()
        return Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, timer.hour)
            set(Calendar.MINUTE, timer.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now) add(Calendar.DATE, 1)
        }.timeInMillis
    }
}
