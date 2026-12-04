package com.hush.whitenoise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val Card = RoundedCornerShape(16.dp)
private val Pill = RoundedCornerShape(14.dp)
private val loopChoices = listOf(1, 2, 3, 5, 10, 20, 50, 99, 0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HushScreen(
    data: LibraryState,
    now: PlaybackState,
    service: PlaybackService? = null,
    importing: ImportProgress? = null,
    notice: String? = null,
    appBytes: Long = 0,
    tempBytes: Long = 0,
    update: ((LibraryState) -> LibraryState) -> Unit = {},
    dismissNotice: () -> Unit = {},
    chooseAudio: () -> Unit = {},
    chooseVideo: () -> Unit = {},
    cancelImport: () -> Unit = {},
    removeSound: (Sound) -> Unit = {},
    clearCache: () -> Unit = {},
) {
    var page by rememberSaveable { mutableStateOf("home") }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val queue = data.queue
    val entry = queue.entries.firstOrNull { it.id == selected }
    val playingEntry = queue.entries.firstOrNull { it.id == now.entryId }
    val playingSound = playingEntry?.let(data::sound)
    val snackbar = remember { SnackbarHostState() }
    val closeSheet: () -> Unit = { sheet = null }

    fun editEntries(transform: (List<Entry>) -> List<Entry>) = update { state ->
        state.copy(queues = state.queues.map { if (it.id == queue.id) it.copy(entries = normalized(transform(it.entries))) else it })
    }
    fun addFromLibrary(ids: List<String>) = update { state ->
        val available = state.sounds.filterNot(Sound::deleted).map(Sound::id).toSet()
        val added = ids.filter { it in available }.map { Entry(uuid(), it) }
        state.copy(queues = state.queues.map {
            if (it.id == queue.id) it.copy(entries = normalized(it.entries + added)) else it
        })
    }
    fun removeEntry(row: Entry) = editEntries { entries -> entries.filterNot { it.id == row.id } }
    fun move(id: String, destination: Int) = editEntries { entries ->
        val from = entries.indexOfFirst { it.id == id }
        if (from < 0 || entries[from].loops == 0) entries else {
            val to = destination.coerceIn(0, entries.indexOfLast { it.loops != 0 })
            entries.toMutableList().apply { add(to, removeAt(from)) }
        }
    }
    fun saveLoops(row: Entry, loops: Int) {
        editEntries { entries ->
            val changed = entries.map { if (it.id == row.id) it.copy(loops = loops) else it }
            if (loops == 0) normalized(changed, row.id) else changed
        }
        closeSheet()
    }

    LaunchedEffect(notice) {
        if (notice != null) {
            snackbar.showSnackbar(notice)
            dismissNotice()
        }
    }
    val goBack = { page = if (page == "storage") "settings" else "home" }
    BackHandler(enabled = page != "home" && sheet == null, onBack = goBack)

    Box(Modifier.fillMaxSize().background(Night).windowInsetsPadding(WindowInsets.safeDrawing)) {
        when (page) {
            "player" -> NowPlaying(now, playingSound, playingEntry, canSkip = queue.entries.size > 1,
                back = goBack, toggle = { service?.toggle() }, skip = { service?.skip(it) },
                fade = { if (now.manualFade) service?.cancelFade() else service?.startFade() })
            "settings" -> SettingsPage(data, goBack, onTimer = { sheet = "default-timer" }, onFade = { sheet = "fade" },
                onStorage = { page = "storage" }, onPauseFade = { enabled -> update { it.copy(fadeOnPause = enabled) } })
            "library", "library-select" -> SoundLibraryPage(
                data = data, selecting = page == "library-select", back = goBack, importing = importing,
                chooseAudio = chooseAudio, chooseVideo = chooseVideo, cancelImport = cancelImport,
                onAdd = { ids -> addFromLibrary(ids); page = "home" },
                onRemove = { sound -> selected = sound.id; sheet = "remove-sound" },
            )
            "storage" -> StoragePage(data, appBytes, tempBytes, goBack, clearCache) { sound ->
                selected = sound.id
                sheet = "remove-sound"
            }
            else -> HomePage(data, now, playingSound, playingEntry, service != null || LocalInspectionMode.current, importing,
                onQueues = { sheet = "queues" }, onSettings = { page = "settings" }, onAdd = { page = "library-select" },
                onPlayer = { page = "player" }, onTimer = { sheet = "timer" }, onFade = { sheet = "fade" },
                onToggle = { service?.toggle() }, onEntryTap = { service?.tapEntry(it.id) },
                onLoops = { selected = it.id; sheet = "loops" }, onItem = { selected = it.id; sheet = "item" },
                onMove = ::move, onRemove = ::removeEntry, onCancelImport = cancelImport)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 92.dp))
    }

    val activeSheet = sheet
    if (activeSheet != null) {
        ModalBottomSheet(onDismissRequest = closeSheet, containerColor = Panel, scrimColor = Color.Black.copy(alpha = 0.64f)) {
            Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (activeSheet) {
                    "loops" -> if (entry != null) LoopSheet(entry, data.sound(entry)) { saveLoops(entry, it) }
                    "timer", "default-timer" -> TimerSheet(data.timer, activeSheet == "timer" && now.timerArmed,
                        apply = { value ->
                            if (activeSheet == "default-timer") update { it.copy(timer = value) }
                            else service?.configureTimer(value)
                            closeSheet()
                        }, cancel = { service?.configureTimer(null); closeSheet() })
                    "fade" -> FadeSheet(data.fadeSeconds, apply = { seconds -> update { it.copy(fadeSeconds = seconds) }; closeSheet() })
                    "queues" -> {
                        Heading("播放列表")
                        data.queues.forEach { list ->
                            ActionRow(list.title, "${list.entries.size} 条", trailing = if (list.id == queue.id) "当前" else null) {
                                update { it.copy(queueId = list.id) }
                                closeSheet()
                            }
                        }
                        ActionRow("新建列表", glyph = "add", enabled = data.queues.size < 10) { sheet = "new" }
                        ActionRow("音频仓库", glyph = "storage") { closeSheet(); page = "library" }
                        ActionRow("重命名当前列表") { sheet = "rename" }
                        if (data.queues.size > 1) ActionRow("删除当前列表", tint = Clay) { sheet = "remove-queue" }
                    }
                    "new", "rename", "rename-sound" -> {
                        val isNew = activeSheet == "new"
                        val renameSound = activeSheet == "rename-sound"
                        val sound = entry?.let(data::sound)
                        val initial = when {
                            isNew -> "列表 ${data.queues.size + 1}"
                            renameSound -> sound?.title.orEmpty()
                            else -> queue.title
                        }
                        NameSheet(if (isNew) "新建列表" else if (renameSound) "重命名音频" else "重命名列表", initial,
                            if (renameSound) 120 else 20) { name ->
                            update { state ->
                                when {
                                    isNew -> Queue(uuid(), name, emptyList()).let { state.copy(queues = state.queues + it, queueId = it.id) }
                                    renameSound -> state.copy(sounds = state.sounds.map { if (it.id == sound?.id) it.copy(title = name) else it })
                                    else -> state.copy(queues = state.queues.map { if (it.id == queue.id) it.copy(title = name) else it })
                                }
                            }
                            closeSheet()
                            if (isNew) page = "library-select"
                        }
                    }
                    "item" -> if (entry != null) {
                        val sound = data.sound(entry)
                        val index = queue.entries.indexOf(entry)
                        Heading(sound?.title ?: "音频条目")
                        ActionRow("循环次数", trailing = loopLabel(entry.loops)) { sheet = "loops" }
                        if (sound?.file != null && !sound.deleted) ActionRow("重命名音频") { sheet = "rename-sound" }
                        if (sound?.deleted == false) ActionRow("再放一次") {
                            editEntries { entries -> entries.toMutableList().apply {
                                add(index + 1, entry.copy(id = uuid(), loops = entry.loops.coerceAtLeast(1)))
                            } }
                            closeSheet()
                        }
                        if (index > 0 && entry.loops != 0) ActionRow("上移") { move(entry.id, index - 1); closeSheet() }
                        if (index < queue.entries.lastIndex && queue.entries[index + 1].loops != 0) {
                            ActionRow("下移") { move(entry.id, index + 1); closeSheet() }
                        }
                        if (entry.loops == 0) Caption("无限循环条目固定在列表末尾。")
                        ActionRow("从列表移除", tint = Clay) { removeEntry(entry); closeSheet() }
                    }
                    "remove-queue" -> {
                        Heading("删除「${queue.title}」？")
                        Caption("音频仍可在音频库中使用。")
                        ActionRow("删除列表", tint = Clay) {
                            update { state -> state.queues.filterNot { it.id == queue.id }.let { state.copy(queues = it, queueId = it.first().id) } }
                            closeSheet()
                        }
                    }
                    "remove-sound" -> data.sounds.firstOrNull { it.id == selected }?.let { sound ->
                        val uses = data.queues.count { list -> list.entries.any { it.soundId == sound.id } }
                        Heading("删除「${sound.title}」？")
                        Caption(if (uses == 0) "删除仓库中的副本，手机里的原文件仍可使用。"
                            else "删除仓库中的副本后，$uses 个列表中的相关条目会显示为已删除。手机里的原文件仍可使用。")
                        ActionRow("删除音频副本", tint = Clay) { removeSound(sound); closeSheet() }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomePage(
    data: LibraryState, now: PlaybackState, currentSound: Sound?, currentEntry: Entry?, ready: Boolean,
    importing: ImportProgress?, onQueues: () -> Unit, onSettings: () -> Unit, onAdd: () -> Unit,
    onPlayer: () -> Unit, onTimer: () -> Unit, onFade: () -> Unit, onToggle: () -> Unit,
    onEntryTap: (Entry) -> Unit, onLoops: (Entry) -> Unit, onItem: (Entry) -> Unit,
    onMove: (String, Int) -> Unit, onRemove: (Entry) -> Unit, onCancelImport: () -> Unit,
) {
    val queue = data.queue
    val listState = rememberLazyListState()
    var drag by remember(queue.id) { mutableStateOf<PlaylistDrag?>(null) }
    val latestEntries by rememberUpdatedState(queue.entries)
    val latestMove by rememberUpdatedState(onMove)
    val density = LocalDensity.current
    val draggedId by remember(queue.id) { derivedStateOf { drag?.entryId } }
    val lastMovable = queue.entries.indexOfLast { it.loops != 0 }
    val canReorder = lastMovable > 0
    LaunchedEffect(listState, draggedId, density) {
        if (draggedId == null) return@LaunchedEffect
        val edge = with(density) { 48.dp.toPx() }
        val speed = with(density) { 16.dp.toPx() }
        while (true) {
            val position = drag?.pointerY ?: break
            val viewport = listState.layoutInfo
            val fromTop = position - viewport.viewportStartOffset
            val fromBottom = viewport.viewportEndOffset - position
            val amount = when {
                fromTop < edge -> -speed * (1 - fromTop / edge).coerceIn(0f, 1f)
                fromBottom < edge -> speed * (1 - fromBottom / edge).coerceIn(0f, 1f)
                else -> 0f
            }
            if (amount != 0f) listState.scrollBy(amount)
            delay(16)
        }
    }
    val finite = queue.entries.sumOf { if (it.loops == 0) 0L else (data.sound(it)?.takeUnless(Sound::deleted)?.duration ?: 0L) * it.loops }
    val infinite = queue.entries.any { it.loops == 0 && data.sound(it)?.deleted == false }
    val timerText = when {
        now.timerRemaining != null && now.timerPaused ->
            "${if (now.hasStarted) "暂停" else "待播"} ${clock(now.timerRemaining)}"
        now.timerRemaining != null -> "剩余 ${clock(now.timerRemaining)}"
        now.timerArmed && data.timer.atClock -> "${clockOfDay(data.timer)} 停止"
        else -> "列表定时"
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(Pill).clickable(onClick = onQueues),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(queue.title, color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Glyph("chevron", size = 17.dp)
            }
            IconButton("settings", "设置", onClick = onSettings)
            IconButton("add", "从音频仓库添加", tint = Amber, onClick = onAdd)
        }
        val summary = if (queue.entries.isEmpty()) "共 0 条" else {
            "共 ${queue.entries.size} 条 · ${durationLabel(finite)}${if (infinite) " + 无限" else ""}"
        }
        Caption("$summary${if (now.timerArmed) " · $timerText" else ""}")
        if (now.error != null) Text(now.error, Modifier.padding(top = 8.dp), color = Clay, fontSize = 13.sp)
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 21.dp)) {
            LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(13.dp)) {
                if (queue.entries.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().clip(Card).background(Panel).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Heading("列表还是空的")
                        ActionRow("从音频仓库添加", glyph = "add", tint = Amber, onClick = onAdd)
                    }
                }
                itemsIndexed(queue.entries, key = { _, item -> item.id }) { index, item ->
                    val sound = data.sound(item)
                    val active = now.entryId == item.id
                    val previous = queue.entries.take(index + 1)
                    val end = if (previous.none { it.loops == 0 }) previous.sumOf { prior ->
                        (data.sound(prior)?.takeUnless(Sound::deleted)?.duration ?: 0L) * prior.loops
                    } else null
                    val dragging = item.id == draggedId
                    val position = Modifier.zIndex(if (dragging) 1f else 0f).graphicsLayer {
                        val gesture = drag
                        translationY = if (gesture == null) 0f else {
                            val visible = listState.layoutInfo.visibleItemsInfo
                            val destination = gesture.destination(visible, lastMovable)
                            val shift = gesture.rowHeight + 13.dp.toPx()
                            when {
                                item.id == gesture.entryId -> gesture.top - (visible.firstOrNull { it.key == item.id }?.offset?.toFloat() ?: gesture.top)
                                index > gesture.fromIndex && index <= destination -> -shift
                                index < gesture.fromIndex && index >= destination -> shift
                                else -> 0f
                            }
                        }
                    }
                    SoundRow(item, sound, active, now.playing, end, dragging, canReorder,
                        modifier = position,
                        onEntryTap = { onEntryTap(item) }, onLoops = { onLoops(item) }, onItem = { onItem(item) },
                        onRemove = { onRemove(item) })
                }
                item { Spacer(Modifier.height(5.dp)) }
            }
            if (canReorder) {
                // The grip has its own touch region so the list's scroll recognizer cannot consume the drag.
                Box(Modifier.width(ReorderHandleWidth).fillMaxHeight().dragPlaylist(listState, queue.id,
                    entries = { latestEntries }, onDrag = { drag = it }, onDrop = { id, to -> latestMove(id, to) }))
            }
        }
        if (importing != null) {
            ImportStatus(importing, onCancelImport)
        }
        if (currentSound != null && now.hasStarted) {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp).clip(Pill).background(Panel)
                .clickable(onClickLabel = "打开正在播放", onClick = onPlayer)
                .padding(start = 12.dp, end = 12.dp, bottom = 7.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(currentSound.kind, Amber)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(currentSound.title, color = TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Caption(when {
                            now.fading -> "正在渐弱"
                            !now.playing -> "已暂停"
                            currentEntry?.loops == 0 -> "无限循环"
                            else -> "第 ${now.lap}/${currentEntry?.loops ?: 1} 次"
                        })
                    }
                    Glyph("chevron", size = 16.dp)
                }
                TrackProgress(now.position, now.duration)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            TimerChip("timer", timerText, onTimer, Modifier.weight(1f), now.timerArmed)
            TimerChip("fade", "淡出 ${data.fadeSeconds}s", onFade, Modifier.weight(1f))
            PlayButton(now.playing, onToggle, enabled = ready && queue.entries.any { data.sound(it)?.deleted == false })
        }
    }
}

@Composable
private fun SoundRow(
    entry: Entry, sound: Sound?, active: Boolean, playing: Boolean, endAfter: Long?,
    dragging: Boolean, canReorder: Boolean, modifier: Modifier = Modifier,
    onEntryTap: () -> Unit, onLoops: () -> Unit, onItem: () -> Unit, onRemove: () -> Unit,
) {
    val missing = sound == null || sound.deleted
    val layers = (entry.loops - 1).coerceIn(0, 2)
    val tapLabel = when {
        missing -> "条目选项"
        !active -> "选择音频"
        playing -> "暂停当前音频"
        else -> "播放当前音频"
    }
    Box(modifier.fillMaxWidth().height((68 + layers * 4).dp)) {
        for (layer in layers downTo 1) {
            Box(Modifier.fillMaxWidth().height(68.dp).padding(horizontal = (layer * 5).dp)
                .align(Alignment.BottomCenter).clip(Card).background(Raised).border(1.dp, Border, Card))
        }
        Row(Modifier.fillMaxWidth().height(68.dp).clip(Card).background(if (dragging) Raised else Panel)
            .border(1.dp, if (dragging) Amber else if (active) Amber.copy(alpha = 0.32f) else Border, Card),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = ReorderHandleWidth, height = 60.dp).semantics {
                if (canReorder && entry.loops != 0) contentDescription = "拖动${sound?.title ?: "条目"}排序"
            }, contentAlignment = Alignment.Center) {
                if (canReorder && entry.loops != 0) Glyph("grip", if (dragging) Amber else TextDim, 18.dp)
            }
            Row(Modifier.weight(1f).heightIn(min = 48.dp)
                .combinedClickable(onClickLabel = tapLabel, onLongClick = onItem, onLongClickLabel = "条目选项",
                    onClick = if (missing) onItem else onEntryTap),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(35.dp).clip(RoundedCornerShape(11.dp)).background(Raised), contentAlignment = Alignment.Center) {
                    val icon = if (active && !missing) { if (playing) "pause" else "play" } else sound?.kind ?: "file"
                    Glyph(icon, if (active) Amber else TextSecondary, 19.dp)
                }
                Column(Modifier.weight(1f).padding(start = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(sound?.title ?: "音频已失效", color = if (missing) TextDim else TextPrimary, fontSize = 16.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val estimate = endAfter?.let { " · 预计 ${SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(System.currentTimeMillis() + it))}" }.orEmpty()
                    Text(if (missing) "文件已删除" else "${clock(sound?.duration ?: 0)}$estimate",
                        color = if (missing) Clay else TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.size(48.dp, 54.dp).clip(Pill).clickable(role = Role.Button, onClick = onLoops)
                .semantics { contentDescription = "循环次数 ${loopLabel(entry.loops)}" }, contentAlignment = Alignment.Center) {
                Text(loopLabel(entry.loops), Modifier.clip(RoundedCornerShape(9.dp)).background(Raised).padding(horizontal = 8.dp, vertical = 4.dp),
                    color = if (entry.loops == 0) TextSecondary else Amber, fontSize = 14.sp)
            }
            IconButton("trash", "从列表移除${sound?.title.orEmpty()}", onClick = onRemove)
        }
    }
}

@Composable
private fun TrackProgress(position: Long, duration: Long) {
    if (duration <= 0) return
    val elapsed = position.coerceIn(0L, duration)
    LinearProgressIndicator(progress = { elapsed.toFloat() / duration },
        modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape)
            .semantics { contentDescription = "当前音频进度" },
        color = AmberDeep, trackColor = Raised, gapSize = 0.dp, drawStopIndicator = {})
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Caption(clock(elapsed))
        Caption(clock(duration))
    }
}

@Composable
private fun NowPlaying(
    now: PlaybackState, sound: Sound?, entry: Entry?, canSkip: Boolean, back: () -> Unit,
    toggle: () -> Unit, skip: (Int) -> Unit, fade: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        PageTitle("正在播放", back)
        Spacer(Modifier.height(34.dp))
        Box(Modifier.size(69.dp).clip(Card).background(Panel).border(1.dp, Border, Card), contentAlignment = Alignment.Center) {
            Glyph(sound?.kind ?: "moon", Amber, 32.dp)
        }
        Spacer(Modifier.height(16.dp))
        Text(sound?.title ?: "请选择声音", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Medium)
        Caption(if (entry?.loops == 0) "无限循环" else if (entry != null) "第 ${now.lap}/${entry.loops} 次" else "")
        Spacer(Modifier.height(30.dp))
        val remaining = now.timerRemaining ?: now.remaining
        Caption(when {
            now.fading -> "正在渐弱"
            now.timerPaused -> "倒计时已暂停"
            now.timerRemaining != null -> "距离列表定时结束"
            else -> "列表剩余播放时间"
        })
        Text(remaining?.let(::clock) ?: "∞", color = TextPrimary, fontSize = 60.sp, lineHeight = 75.sp,
            style = TextStyle(fontWeight = FontWeight.Light, letterSpacing = (-2).sp, fontFeatureSettings = "tnum"))
        Spacer(Modifier.height(14.dp))
        TrackProgress(now.position, now.duration)
        Spacer(Modifier.height(19.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(21.dp)) {
            IconButton("previous", "上一条", enabled = canSkip, onClick = { skip(-1) })
            PlayButton(now.playing, toggle, enabled = sound != null)
            IconButton("next", "下一条", enabled = canSkip, onClick = { skip(1) })
        }
        if (now.playing) {
            Spacer(Modifier.height(25.dp))
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(Pill).background(Panel).border(1.dp, Border, Pill)
                .combinedClickable(onClick = { if (now.manualFade) fade() }, onLongClick = { if (!now.manualFade) fade() },
                    onLongClickLabel = "渐弱停止", onClickLabel = if (now.manualFade) "取消渐弱" else null)
                .padding(horizontal = 16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Glyph("fade", Amber)
                Spacer(Modifier.width(8.dp))
                Text(if (now.manualFade) "取消渐弱" else "长按渐弱停止", color = Amber, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun SoundLibraryPage(
    data: LibraryState, selecting: Boolean, back: () -> Unit, importing: ImportProgress?,
    chooseAudio: () -> Unit, chooseVideo: () -> Unit, cancelImport: () -> Unit,
    onAdd: (List<String>) -> Unit, onRemove: (Sound) -> Unit,
) {
    val sounds = data.sounds.filterNot(Sound::deleted)
    val soundsById = sounds.associateBy(Sound::id)
    val recent = if (selecting) data.recent.mapNotNull(soundsById::get).filterNot(Sound::isTestSample) else emptyList()
    val recentIds = recent.map(Sound::id).toSet()
    val imported = sounds.filter { it.file != null && it.id !in recentIds }
    val testSamples = sounds.filter(Sound::isTestSample)
    val builtIn = sounds.filter { it.asset != null && !it.isTestSample && it.id !in recentIds }
    var selected by rememberSaveable(data.queue.id, selecting) { mutableStateOf<List<String>>(emptyList()) }
    val choices = selected.filter { it in soundsById }
    fun changeSelection(sound: Sound, checked: Boolean) {
        selected = if (checked) selected + sound.id else selected - sound.id
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle("音频仓库", back)
        if (selecting) Caption("选择要加入「${data.queue.title}」的音频。")

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                ActionRow("导入音频", glyph = "file", enabled = importing == null, onClick = chooseAudio)
            }
            Box(Modifier.weight(1f)) {
                ActionRow("提取视频音轨", glyph = "video", enabled = importing == null, onClick = chooseVideo)
            }
        }
        if (importing != null) ImportStatus(importing, cancelImport)

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (recent.isNotEmpty()) {
                item { Caption("最近播放") }
                items(recent, key = { it.id }) { sound ->
                    LibrarySoundRow(sound, selecting, sound.id in choices, onRemove) { changeSelection(sound, it) }
                }
            }
            if (imported.isNotEmpty()) {
                item { Caption("已导入 · ${imported.size} 条") }
                items(imported, key = { it.id }) { sound ->
                    LibrarySoundRow(sound, selecting, sound.id in choices, onRemove) { changeSelection(sound, it) }
                }
            }
            if (testSamples.isNotEmpty()) {
                item { Caption("测试样本") }
                items(testSamples, key = { it.id }) { sound ->
                    LibrarySoundRow(sound, selecting, sound.id in choices, onRemove) { changeSelection(sound, it) }
                }
            }
            if (builtIn.isNotEmpty()) {
                item { Caption("内置声音 · ${builtIn.size} 条") }
                items(builtIn, key = { it.id }) { sound ->
                    LibrarySoundRow(sound, selecting, sound.id in choices, onRemove) { changeSelection(sound, it) }
                }
            }
        }

        if (selecting) {
            val enabled = choices.isNotEmpty()
            Box(Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(Pill)
                .background(if (enabled) Amber else Raised).clickable(enabled = enabled, role = Role.Button) { onAdd(choices) },
                contentAlignment = Alignment.Center) {
                Text(if (enabled) "加入列表（${choices.size}）" else "加入列表", color = if (enabled) Night else TextDim,
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun LibrarySoundRow(sound: Sound, selecting: Boolean, checked: Boolean, remove: (Sound) -> Unit, onCheck: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(Pill).background(Panel).border(1.dp, if (checked) Amber.copy(alpha = 0.5f) else Border, Pill),
        verticalAlignment = Alignment.CenterVertically) {
        val touch = if (selecting) Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onCheck) else Modifier
        Row(Modifier.weight(1f).heightIn(min = 56.dp).then(touch).padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            Glyph(sound.kind, if (checked) Amber else TextSecondary)
            Column(Modifier.weight(1f)) {
                Text(sound.title, color = TextPrimary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Caption(clock(sound.duration))
            }
            if (selecting) Checkbox(checked, onCheckedChange = null)
        }
        if (sound.file != null) IconButton("trash", "从仓库删除${sound.title}", tint = Clay, onClick = { remove(sound) })
    }
}

@Composable
private fun ImportStatus(importing: ImportProgress, cancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(Card).background(Panel).padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(importing.label, Modifier.weight(1f), color = TextPrimary, fontSize = 14.sp)
            TextButton("取消", onClick = cancel)
        }
        if (importing.fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { importing.fraction / 100f }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SettingsPage(data: LibraryState, back: () -> Unit, onTimer: () -> Unit, onFade: () -> Unit,
                         onStorage: () -> Unit, onPauseFade: (Boolean) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle("设置", back)
        Caption("默认值")
        ActionRow("默认定时", glyph = "timer", trailing = if (data.timer.atClock) clockOfDay(data.timer) else "${data.timer.minutes} 分钟", onClick = onTimer)
        ActionRow("默认淡出", glyph = "fade", trailing = "${data.fadeSeconds} 秒", onClick = onFade)
        Caption("播放")
        Row(Modifier.fillMaxWidth().clip(Card).background(Panel).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("手动暂停也淡出", color = TextPrimary, fontSize = 15.sp)
                Caption("来电或耳机断开时立即暂停")
            }
            Switch(data.fadeOnPause, onPauseFade, Modifier.semantics { contentDescription = "手动暂停也淡出" })
        }
        Caption("存储与关于")
        ActionRow("存储管理", glyph = "storage", onClick = onStorage)
        ActionRow("Hush", "白噪音播放器", glyph = "moon", trailing = "0.1")
    }
}

@Composable
private fun StoragePage(data: LibraryState, appBytes: Long, tempBytes: Long, back: () -> Unit,
                        clearCache: () -> Unit, onRemove: (Sound) -> Unit) {
    val local = data.sounds.filter { !it.deleted && it.file != null }.sortedByDescending(Sound::bytes)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle("存储管理", back)
        ActionRow("音频源", trailing = storageSize(local.sumOf(Sound::bytes)))
        ActionRow("转码临时文件", trailing = storageSize(tempBytes))
        ActionRow("应用本体", trailing = storageSize(appBytes))
        ActionRow("清理临时文件", "清理超过 24 小时的转码临时文件", onClick = clearCache)
        Caption("本地音频副本")
        if (local.isEmpty()) Caption("还没有导入的音频")
        local.forEach { sound -> ActionRow(sound.title, storageSize(sound.bytes), sound.kind, trailing = "管理") { onRemove(sound) } }
    }
}

@Composable
private fun LoopSheet(entry: Entry, sound: Sound?, choose: (Int) -> Unit) {
    var custom by rememberSaveable(entry.id) { mutableStateOf("") }
    Heading("循环次数")
    Caption(sound?.title ?: "当前条目")
    loopChoices.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { count ->
                Choice(loopLabel(count), if (count == 0) "到最后" else clock((sound?.duration ?: 0) * count),
                    entry.loops == count, Modifier.weight(1f)) { choose(count) }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val value = custom.toIntOrNull()
        OutlinedTextField(custom, { custom = it.filter(Char::isDigit).take(2) }, modifier = Modifier.weight(1f),
            label = { Text("自定义次数（1–99）") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        TextButton("应用", enabled = value != null && value in 1..99) { value?.let(choose) }
    }
}

@Composable
private fun TimerSheet(initial: SleepTimer, canCancel: Boolean, apply: (SleepTimer) -> Unit, cancel: () -> Unit) {
    var atClock by rememberSaveable { mutableStateOf(initial.atClock) }
    var minutes by rememberSaveable { mutableStateOf(initial.minutes.toString()) }
    var hour by rememberSaveable { mutableStateOf(initial.hour.toString().padStart(2, '0')) }
    var minute by rememberSaveable { mutableStateOf(initial.minute.toString().padStart(2, '0')) }
    var pause by rememberSaveable { mutableStateOf(initial.action == EndAction.Pause) }
    Heading("列表定时")
    Caption(if (atClock) "按设定的钟表时刻执行。" else "整条列表共用倒计时，暂停播放时暂停计时。")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice("倒计时", selected = !atClock, modifier = Modifier.weight(1f)) { atClock = false }
        Choice("到点", selected = atClock, modifier = Modifier.weight(1f)) { atClock = true }
    }
    val hourValue = hour.toIntOrNull()
    val minuteValue = minute.toIntOrNull()
    val minutesValue = minutes.toIntOrNull()
    if (atClock) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(hour, { hour = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f), label = { Text("小时") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(minute, { minute = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f), label = { Text("分钟") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        Caption("使用 24 小时制。今天已过的时刻自动顺延到次日。")
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(15, 30, 45, 60, 90).forEach { value ->
                Choice("$value", selected = value == minutesValue, modifier = Modifier.weight(1f)) { minutes = value.toString() }
            }
        }
        OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("时长（5–720 分钟）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    }
    Caption("到点后")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice("暂停列表", "保留播放位置", pause, Modifier.weight(1f)) { pause = true }
        Choice("关闭播放", "结束列表播放", !pause, Modifier.weight(1f)) { pause = false }
    }
    val valid = if (atClock) hourValue != null && hourValue in 0..23 && minuteValue != null && minuteValue in 0..59
    else minutesValue != null && minutesValue in 5..720
    ActionRow("应用定时", tint = Amber, enabled = valid) {
        apply(SleepTimer(minutesValue ?: initial.minutes, atClock, hourValue ?: initial.hour, minuteValue ?: initial.minute,
            if (pause) EndAction.Pause else EndAction.Close))
    }
    if (canCancel) TextButton("取消当前定时", onClick = cancel)
}

@Composable
private fun FadeSheet(initial: Int, apply: (Int) -> Unit) {
    var seconds by rememberSaveable { mutableStateOf(initial) }
    Heading("列表淡出")
    Caption("在定时到点或列表播完前渐弱，切换音频时沿用当前音量。")
    Text(if (seconds == 0) "立即停止" else "$seconds 秒", color = Amber, fontSize = 34.sp, fontWeight = FontWeight.Light)
    Slider(value = seconds.toFloat(), onValueChange = { seconds = (it / 5).roundToInt() * 5 }, valueRange = 0f..180f, steps = 35,
        modifier = Modifier.semantics { contentDescription = "淡出秒数" })
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0, 15, 30, 60, 120).forEach { value ->
            Choice("$value", selected = value == seconds, modifier = Modifier.weight(1f)) { seconds = value }
        }
    }
    ActionRow("应用淡出", tint = Amber) { apply(seconds) }
}

@Composable
private fun NameSheet(title: String, initial: String, limit: Int, save: (String) -> Unit) {
    var name by rememberSaveable(title, initial) { mutableStateOf(initial) }
    Heading(title)
    OutlinedTextField(name, { name = it.take(limit) }, Modifier.fillMaxWidth(), label = { Text("名称") }, singleLine = true)
    ActionRow("保存", tint = Amber, enabled = name.isNotBlank()) { save(name.trim()) }
}

@Composable
private fun Heading(text: String) = Text(text, color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun Caption(text: String, color: Color = TextDim) = Text(text, style = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontFeatureSettings = "tnum"), color = color)

@Composable
private fun PageTitle(title: String, back: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton("back", "返回", onClick = back)
        Heading(title)
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String? = null, glyph: String? = null, trailing: String? = null,
                      tint: Color = TextPrimary, enabled: Boolean = true, onClick: (() -> Unit)? = null) {
    val touch = if (onClick == null) Modifier else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(Pill).background(Raised).then(touch).padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (glyph != null) Glyph(glyph, if (enabled) Amber else TextDim)
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) tint else TextDim, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Caption(subtitle)
        }
        if (trailing != null) Caption(trailing, TextSecondary) else if (onClick != null) Glyph("right", size = 16.dp)
    }
}

@Composable
private fun TextButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clip(Pill).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (enabled) Amber else TextDim, fontSize = 14.sp)
    }
}

@Composable
private fun Choice(title: String, subtitle: String? = null, selected: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.heightIn(min = 48.dp).clip(Pill).background(if (selected) Amber.copy(alpha = 0.09f) else Raised)
        .border(1.dp, if (selected) Amber.copy(alpha = 0.55f) else Border, Pill).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 4.dp, vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Text(title, color = if (selected) Amber else TextPrimary, fontSize = 15.sp, maxLines = 1)
        if (subtitle != null) Caption(subtitle)
    }
}

@Composable
private fun TimerChip(icon: String, title: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false) {
    Row(modifier.heightIn(min = 48.dp).clip(Pill).background(Panel).border(1.dp, if (selected) Amber.copy(alpha = 0.4f) else Border, Pill)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
        Glyph(icon, if (selected) Amber else TextSecondary, 17.dp)
        Text(title, color = if (selected) Amber else TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFeatureSettings = "tnum"))
    }
}

@Composable
private fun IconButton(icon: String, label: String, tint: Color = TextSecondary, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(Pill).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Glyph(icon, if (enabled) tint else TextDim)
    }
}

@Composable
private fun PlayButton(playing: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    Box(Modifier.size(62.dp).clip(RoundedCornerShape(21.dp))
        .background(Brush.linearGradient(if (enabled) listOf(Amber, AmberDeep) else listOf(Raised, Panel)))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = if (playing) "暂停" else "播放" }, contentAlignment = Alignment.Center) {
        Glyph(if (playing) "pause" else "play", if (enabled) Night else TextDim, 27.dp)
    }
}

private fun loopLabel(count: Int) = if (count == 0) "∞" else "×$count"

private fun clock(millis: Long): String {
    val total = millis.coerceAtLeast(0) / 1_000
    val hours = total / 3_600
    val minutes = total / 60 % 60
    val seconds = total % 60
    return if (hours > 0) String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds)
    else String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
}

private fun clockOfDay(timer: SleepTimer) = String.format(Locale.ROOT, "%02d:%02d", timer.hour, timer.minute)

private fun durationLabel(millis: Long): String {
    val minutes = millis / 60_000
    return when {
        minutes >= 60 -> "约 ${minutes / 60} 小时 ${minutes % 60} 分"
        minutes > 0 -> "约 $minutes 分钟"
        else -> "${millis / 1_000} 秒"
    }
}

private fun storageSize(bytes: Long): String = if (bytes < 1024 * 1024) "${bytes / 1024} KB"
else String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))

@Preview(name = "播放列表", widthDp = 360, heightDp = 800, locale = "zh-rCN", showBackground = true, backgroundColor = 0xFF07080A)
@Composable
private fun PlaylistPreview() {
    HushTheme { HushScreen(defaultLibrary(), PlaybackState(entryId = "rain", duration = SAMPLE_DURATION_MS)) }
}

@Preview(name = "正在播放", widthDp = 360, heightDp = 800, locale = "zh-rCN", showBackground = true, backgroundColor = 0xFF07080A)
@Composable
private fun PlayerPreview() {
    val data = defaultLibrary()
    HushTheme {
        Box(Modifier.fillMaxSize().background(Night).padding(top = 19.dp)) {
            NowPlaying(PlaybackState(entryId = "rain", playing = true, position = 8_000, duration = SAMPLE_DURATION_MS,
                timerRemaining = 27 * 60_000 + 14_000L), data.sounds.first(), data.queue.entries.first(), true,
                back = {}, toggle = {}, skip = {}, fade = {})
        }
    }
}
