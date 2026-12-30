package kr.janggicoach.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kr.janggicoach.core.CoachReport
import kr.janggicoach.core.EndReason
import kr.janggicoach.core.Explanation
import kr.janggicoach.core.HAN_BONUS
import kr.janggicoach.core.ReportKind
import kr.janggicoach.core.Side

private enum class Ask(val title: String, val confirm: String) { PASS("한 수 쉴까요?", "한 수 쉬기"), RESIGN("기권할까요?", "기권") }

private val BAR = 44.dp
private val STRIP = 30.dp

@Composable
fun GameScreen(state: UiState, vm: GameViewModel) {
    val g = state.game ?: return
    var ask by remember { mutableStateOf<Ask?>(null) }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (state.settings.voice) Column {
            GameBar(state, vm) { ask = it }
            VoiceBody(state, vm, Modifier.weight(1f))
        } else Play(state, vm) { ask = it }
    }

    ask?.let { a ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text(a.title) },
            confirmButton = { TextButton(onClick = { ask = null; if (a == Ask.PASS) vm.pass() else vm.resign() }) { Text(a.confirm) } },
            dismissButton = { TextButton(onClick = { ask = null }) { Text("취소") } },
        )
    }

    val r = state.result
    // 외통이면 마지막 수와 장군 알림이 다 보인 뒤에 결과를 띄운다.
    var showResult by remember(r) { mutableStateOf(r?.reason != EndReason.CHECKMATE) }
    LaunchedEffect(r) { delay(CHECK_CALL_MS + 300L); showResult = true }
    if (r != null && showResult && !state.resultDismissed) {
        val cho = g.board.points(Side.CHO)
        val han = g.board.points(Side.HAN) + HAN_BONUS
        AlertDialog(
            onDismissRequest = vm::dismissResult,
            title = { Text(if (r.winner == state.active.side) "이겼습니다!" else "졌습니다") },
            text = { Text("${r.reason.label}\n초 $cho : 한 $han") },
            confirmButton = { TextButton(onClick = vm::newGame) { Text("한 판 더") } },
            dismissButton = { TextButton(onClick = vm::dismissResult) { Text("판 보기") } },
        )
    }
}

/** 뒤로 가기와, 가끔 쓰는 것을 모두 넣어 둔 메뉴 */
@Composable
private fun GameBar(state: UiState, vm: GameViewModel, onAsk: (Ask) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val v = state.settings
    Row(Modifier.fillMaxWidth().height(BAR).padding(horizontal = 2.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        IconTap(R.drawable.ic_back, "뒤로") { vm.back() }
        Box {
            IconTap(R.drawable.ic_more, "메뉴") { menu = true }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                @Composable fun Entry(text: String, act: () -> Unit) = DropdownMenuItem({ Text(text) }, onClick = { menu = false; act() })
                Entry("새 대국") { vm.setChat(false); vm.back() }
                if (state.phase != Phase.OVER) Entry("기권") { onAsk(Ask.RESIGN) }
                if (v.voice && vm.canPass) Entry("한 수 쉬기") { onAsk(Ask.PASS) }
                if (v.voice) Entry("손으로 두기") { vm.setVoice(false) }
                Entry(if (v.showWin) "승리 확률 끄기" else "승리 확률 켜기", vm::toggleWin)
                Entry(if (v.soundOn) "소리 끄기" else "소리 켜기", vm::toggleSound)
                Entry("설정") { vm.open(Screen.SETTINGS) }
            }
        }
    }
}

/** 판만 크게 보이고, 단추와 말은 필요할 때만 나타나는 화면 */
@Composable
private fun Play(state: UiState, vm: GameViewModel, onAsk: (Ask) -> Unit) {
    // 글을 쓰는 동안에는 판과 대화만 남긴다.
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var tray by remember { mutableStateOf(false) }
    val chat = state.chatOpen
    val tap = { sq: Int -> tray = false; vm.tap(sq) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = min(maxWidth * 0.62f, maxHeight * BOARD_RATIO)
        if (maxWidth > maxHeight) Row(Modifier.fillMaxSize()) {
            TheBoard(state, vm, Modifier.width(wide).align(Alignment.CenterVertically), tap)
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = 8.dp)) {
                if (!typing) {
                    GameBar(state, vm, onAsk)
                    Strip(state, mine = false)
                    Strip(state, mine = true)
                    if (state.settings.showWin) WinBar(state, Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
                }
                if (chat) ChatPanel(state, vm, Modifier.weight(1f), typing)
                else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.BottomCenter) { Floating(state, vm, tray, { tray = it }, maxHeight - 72.dp, onAsk) }
            }
        } else {
            val win = if (state.settings.showWin && !typing) 28.dp else 0.dp
            val fixed = if (typing) 0.dp else BAR + STRIP * 2 + win
            val below = if (!chat) 66.dp else if (typing) 150.dp else 230.dp
            val w = min(maxWidth, (maxHeight - fixed - below).coerceAtLeast(200.dp) * BOARD_RATIO)
            val spare = (maxHeight - fixed - w / BOARD_RATIO).coerceAtLeast(0.dp)
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!typing) GameBar(state, vm, onAsk)
                // 남는 자리는 말과 단추가 뜨는 아래쪽에 더 둔다.
                if (!chat) Spacer(Modifier.height((spare - 66.dp).coerceAtLeast(0.dp) * 0.25f))
                Column(Modifier.width(w)) {
                    if (!typing) Strip(state, mine = false)
                    TheBoard(state, vm, Modifier.fillMaxWidth(), tap)
                    if (!typing) Strip(state, mine = true)
                }
                if (win > 0.dp) WinBar(state, Modifier.padding(horizontal = 10.dp, vertical = 3.dp))
                if (chat) ChatPanel(state, vm, Modifier.weight(1f), typing)
            }
            if (!chat) Floating(state, vm, tray, { tray = it }, max(150.dp, (spare - 66.dp) * 0.75f), onAsk)
        }
    }
}

@Composable
internal fun TheBoard(state: UiState, vm: GameViewModel, modifier: Modifier, onTap: (Int) -> Unit = vm::tap) {
    val g = state.game ?: return
    val preview = state.preview
    val report = state.report
    val board = preview?.board ?: g.board
    val look = state.look.takeIf { preview == null && state.selected == null }
    BoardView(
        board = board,
        viewer = state.active.side,
        lastMove = if (preview != null) preview.move else g.lastMove,
        selected = state.selected,
        targets = state.targets,
        highlights = when (look) {
            Look.THREAT -> state.threat?.targets.orEmpty()
            Look.REVIEW -> report?.highlights.orEmpty()
            else -> emptyList()
        }.filter { board[it] != null },
        arrows = buildList {
            when (look) {
                Look.THREAT -> (state.threat?.move ?: state.plan)?.let { add(Arrow(it, BoardColors.threat)) }
                Look.MOVE -> report?.let { add(Arrow(it.best, BoardColors.advice)) }
                Look.REVIEW -> report?.let { r -> r.threatMove?.let { add(Arrow(it, BoardColors.threat)) }; add(Arrow(r.best, BoardColors.advice)) }
                null -> {}
            }
        },
        onTap = onTap,
        modifier = modifier,
        onLand = vm::landed,
    )
}

@Composable
private fun Strip(state: UiState, mine: Boolean) {
    val g = state.game ?: return
    val me = state.active.side
    val board = state.preview?.board ?: g.board
    val turn = if (mine) state.phase == Phase.USER_TURN || state.phase == Phase.REVIEW else state.phase == Phase.AI_THINKING
    PlayerStrip(board, if (mine) me else me.other, turn) {
        val p = state.preview
        when {
            mine && p != null -> Note("수순 ${p.step}/${p.total}")
            mine && state.phase == Phase.CHECKING || !mine && turn -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            mine && state.phase == Phase.USER_TURN && g.inCheck -> Note("장군")
            mine -> state.lastGrade?.let { GradeBadge(it) }
            g.lastMove?.isPass == true && g.turn == me -> Note("한 수 쉼")
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)

// ---------------------------------------------------------------- 잠깐 떠 있는 말과 단추

/** 화면 아래에 뜨는 것들. 평소에는 둥근 단추 하나만 있다. */
@Composable
private fun BoxScope.Floating(state: UiState, vm: GameViewModel, tray: Boolean, setTray: (Boolean) -> Unit, room: Dp, onAsk: (Ask) -> Unit) {
    LaunchedEffect(tray, state.phase) { if (tray) { delay(TRAY_MS); setTray(false) } }
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val item = state.toast?.let { id -> state.chat.firstOrNull { it.id == id } }
        // 사라지는 동안에도 내용이 남아 있어야 한다.
        var last by remember { mutableStateOf(item) }
        if (item != null) SideEffect { last = item }
        if (state.engineError != null) Failure(state.engineError, vm)
        else AnimatedVisibility(item != null && !tray, enter = fadeIn() + slideInVertically { it / 3 }, exit = fadeOut() + slideOutVertically { it / 3 }) {
            (item ?: last)?.let { Toast(it, state, vm, room) }
        }
        val kind = when {
            state.phase == Phase.REVIEW -> 2
            tray && state.preview == null -> 1
            else -> 0
        }
        AnimatedContent(kind, label = "단추", contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), Alignment.Center) {
                when (it) {
                    2 -> ReviewRow(state, vm)
                    1 -> Tray(state, vm, onAsk) { setTray(false) }
                    else -> CoachButton(state, vm) { setTray(true) }
                }
            }
        }
    }
}

/** 단추를 꺼내 두는 시간 */
private const val TRAY_MS = 8_000L

@Composable
private fun CoachButton(state: UiState, vm: GameViewModel, onOpen: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val showing = state.preview != null
    Box(contentAlignment = Alignment.Center) {
        FilledIconButton(if (showing) vm::stopPreview else onOpen, Modifier.size(52.dp), shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.surfaceContainer, contentColor = c.primary)) {
            Glyph(if (showing) R.drawable.ic_stop else R.drawable.ic_hint, if (showing) "멈춤" else "코치")
        }
        if (state.wanted != null) CircularProgressIndicator(Modifier.size(52.dp), strokeWidth = 3.dp)
    }
}

/** 지금 쓸 수 있는 단추만 모아 보여 준다. */
@Composable
private fun Tray(state: UiState, vm: GameViewModel, onAsk: (Ask) -> Unit, close: () -> Unit) {
    Surface(Modifier.widthIn(max = 480.dp).fillMaxWidth(), RoundedCornerShape(24.dp), MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 6.dp) {
        Column(Modifier.padding(10.dp), Arrangement.spacedBy(6.dp)) {
            if (state.phase == Phase.USER_TURN) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Question("어디에 둘까?", BoardColors.advice) { close(); vm.advise(Look.MOVE) }
                Question("상대 노림수는?", BoardColors.threat) { close(); vm.advise(Look.THREAT) }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                if (vm.canUndo) Small(R.drawable.ic_undo, "무르기") { close(); vm.undo() }
                if (vm.canPass) Small(R.drawable.ic_pause, "한 수 쉬기") { close(); onAsk(Ask.PASS) }
                if (state.report != null) Small(R.drawable.ic_play, "수순 보기") { close(); vm.togglePreview() }
                Small(R.drawable.ic_chat, "대화") { close(); vm.setChat(true) }
                if (state.settings.voiceOn) Small(R.drawable.ic_mic, "말로 두기") { close(); vm.setVoice(true) }
            }
        }
    }
}

/** 판에 그려질 화살표와 같은 색의 표시가 붙은 물음 */
@Composable
private fun RowScope.Question(text: String, color: Color, onClick: () -> Unit) {
    Surface(onClick, Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(16.dp), color = color.copy(alpha = 0.12f)) {
        Row(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterVertically) {
            Box(Modifier.width(14.dp).height(5.dp).clip(CircleShape).background(color))
            Text("  $text", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun Small(icon: Int, label: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Glyph(icon, null, Modifier.size(22.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** 실수를 되짚을 때는 고를 것이 있으므로 단추를 숨기지 않는다. */
@Composable
private fun ReviewRow(state: UiState, vm: GameViewModel) {
    val showing = state.preview != null
    val c = MaterialTheme.colorScheme
    Row(Modifier.widthIn(max = 480.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        IconTap(R.drawable.ic_chat, "대화") { vm.setChat(true) }
        IconTap(if (showing) R.drawable.ic_stop else R.drawable.ic_play, if (showing) "멈춤" else "수순 보기", onClick = vm::togglePreview)
        FilledTonalButton(vm::keepMove, Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.filledTonalButtonColors(containerColor = c.surfaceContainer)) { Text("그대로") }
        Button(vm::undo, Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(16.dp)) { Text("다시 두기", maxLines = 1) }
    }
}

@Composable
private fun Toast(item: ChatItem, state: UiState, vm: GameViewModel, room: Dp) {
    var open by remember(item.id) { mutableStateOf(false) }
    Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, RoundedCornerShape(18.dp), MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 6.dp) {
        Row(Modifier.heightIn(max = room)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, top = 12.dp, bottom = 12.dp)) {
                if (item is ChatItem.Coached && !open) Row(verticalAlignment = Alignment.CenterVertically) {
                    Headline(item.report, item.explanation, Modifier.weight(1f))
                    Text("왜?", Modifier.clip(CircleShape).clickable { open = true; vm.holdToast() }.padding(horizontal = 12.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                } else ChatRow(item, state)
            }
            IconTap(R.drawable.ic_close, "숨기기", onClick = vm::hideToast)
        }
    }
}

@Composable
private fun Failure(message: String, vm: GameViewModel) =
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp), MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 6.dp) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("엔진 오류: $message", Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = vm::retry) { Text("다시 시도") }
        }
    }

// ---------------------------------------------------------------- 대화 칸

/** 묻고 답한 말과 해설이 쌓이는 칸. 둔 수는 적지 않는다. */
@Composable
private fun ChatPanel(state: UiState, vm: GameViewModel, modifier: Modifier, typing: Boolean) = Column(modifier) {
    val list = rememberLazyListState()
    val chat = state.chat.filter { it !is ChatItem.Moved }
    // 내가 마지막으로 한 말이 맨 위에 오게 한다. 그 아래로 답이 이어진다.
    LaunchedEffect(chat.lastOrNull()) {
        val at = chat.indexOfLast { it is ChatItem.Asked }
        if (chat.isNotEmpty()) list.animateScrollToItem(if (at < 0) chat.lastIndex else at)
    }
    Surface(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), RoundedCornerShape(18.dp), MaterialTheme.colorScheme.surfaceContainer) {
        Box {
            LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(start = 14.dp, end = 44.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(chat, key = { it.id }) { ChatRow(it, state) }
                state.engineError?.let { item { Failure(it, vm) } }
            }
            Box(Modifier.align(Alignment.TopEnd)) { IconTap(R.drawable.ic_close, "대화 닫기") { vm.setChat(false) } }
        }
    }
    if (!state.settings.hasKey) TextButton(onClick = { vm.open(Screen.SETTINGS) }, Modifier.align(Alignment.CenterHorizontally)) { Text("Gemini 키 넣기") }
    else if (!typing) QuickQuestions(state, vm)
    AskBar(state, vm)
}

@Composable
private fun Headline(r: CoachReport, e: Explanation, modifier: Modifier = Modifier) = Text(
    e.headline, modifier, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
    color = if (r.kind == ReportKind.REVIEW) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
)

@Composable
private fun ChatRow(item: ChatItem, state: UiState) {
    when (item) {
        is ChatItem.Moved -> {}

        is ChatItem.Coached -> {
            val now = state.report === item.report
            var open by remember(now) { mutableStateOf(now) }
            if (open) ExplanationCard(item.report, item.explanation, state, now)
            else Headline(item.report, item.explanation, Modifier.fillMaxWidth().clickable(onClickLabel = "해설 펼치기") { open = true })
        }

        is ChatItem.Asked -> Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
            Surface(Modifier.padding(start = 40.dp), RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp), MaterialTheme.colorScheme.primaryContainer) {
                Text(item.text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }

        is ChatItem.Told -> if (item.text != null) {
            Text(item.text, style = MaterialTheme.typography.bodyLarge, lineHeight = 24.sp,
                color = if (item.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        } else CircularProgressIndicator(Modifier.padding(vertical = 3.dp).size(18.dp), strokeWidth = 2.dp)

        is ChatItem.Notice -> Text(item.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ExplanationCard(r: CoachReport, e: Explanation, state: UiState, now: Boolean) = Column {
    Headline(r, e)
    r.kind.sections.zip(e.sections).forEachIndexed { i, (title, body) ->
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val arrow = when {
                !now -> null
                i == 0 && state.look == Look.REVIEW && r.threatMove != null -> BoardColors.threat
                i == 1 && !r.best.isPass -> BoardColors.advice
                else -> null
            }
            arrow?.let {
                Box(Modifier.width(16.dp).height(5.dp).clip(CircleShape).background(it))
                Spacer(Modifier.width(6.dp))
            }
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(body, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyLarge, lineHeight = 24.sp)
    }
    if (now && state.explaining) CircularProgressIndicator(Modifier.padding(top = 10.dp).size(14.dp), strokeWidth = 2.dp)
    if (now) state.coachNote?.let { Text(it, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** 자주 하는 질문 */
@Composable
private fun QuickQuestions(state: UiState, vm: GameViewModel) {
    val questions = when {
        state.phase == Phase.REVIEW -> listOf("왜 나빠?" to "방금 둔 수가 왜 나빠?", "어떻게 둬야 해?" to "그럼 어떻게 둬야 해?", "물리고 다시" to "물리고 더 나은 수로 두자")
        state.phase == Phase.OVER -> listOf("어디서 갈렸어?" to "어디서 승부가 갈렸어?", "뭘 연습할까?" to "무엇을 더 연습하면 좋을까?")
        state.report != null -> listOf("왜 그렇게 둬?" to "왜 그렇게 둬야 해?", "다음 수는?" to "그다음 수는 뭐야?", "다른 수는?" to "다르게 두면 어때?", "그 수로 두자" to "그 수로 두자")
        else -> return
    }
    val ready = !state.answering && (state.phase == Phase.USER_TURN || state.phase == Phase.REVIEW || state.phase == Phase.OVER)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 2.dp), Arrangement.spacedBy(6.dp)) {
        questions.forEach { (label, q) ->
            Surface(onClick = { vm.ask(q) }, enabled = ready, shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(label, Modifier.alpha(if (ready) 1f else 0.4f).padding(horizontal = 12.dp, vertical = 7.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun AskBar(state: UiState, vm: GameViewModel) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val ready = text.isNotBlank() && !state.answering
    fun send() { if (ready) { vm.ask(text); text = ""; focus.clearFocus() } }
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = text, onValueChange = { text = it.take(500) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary), maxLines = 3,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
    ) { field ->
        val hearing = state.hearing
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).background(colors.surfaceContainer, RoundedCornerShape(24.dp)).border(if (hearing != null) 2.dp else 1.dp, if (hearing != null) colors.primary else colors.outlineVariant, RoundedCornerShape(24.dp)).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                if (hearing != null) { Text(hearing.ifEmpty { "듣는 중" }, color = colors.primary, style = MaterialTheme.typography.bodyLarge); return@Box }
                if (text.isEmpty()) Text(state.earNote ?: "메시지", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
            Box(Modifier.padding(3.dp)) {
                if (state.settings.voiceOn && (text.isBlank() || hearing != null)) MicButton(state, vm, 42.dp)
                else FilledIconButton(onClick = ::send, Modifier.size(42.dp), enabled = ready) { Glyph(R.drawable.ic_send, "보내기", Modifier.size(20.dp)) }
            }
        }
    }
}
