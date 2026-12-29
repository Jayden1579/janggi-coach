package kr.janggicoach.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kr.janggicoach.core.Board
import kr.janggicoach.core.Coach
import kr.janggicoach.core.CoachModel
import kr.janggicoach.core.CoachReport
import kr.janggicoach.core.Difficulty
import kr.janggicoach.core.EndReason
import kr.janggicoach.core.Explanation
import kr.janggicoach.core.HAN_BONUS
import kr.janggicoach.core.Piece
import kr.janggicoach.core.PieceType
import kr.janggicoach.core.ReportKind
import kr.janggicoach.core.Setup
import kr.janggicoach.core.Side
import kr.janggicoach.core.UpdateClient

private val Pad = 16.dp

@Composable
private fun TopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) TextButton(onClick = onBack) { Text("← 뒤로") }
        Text(title, Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
        actions()
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
private fun Choice(selected: Boolean, title: String, description: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null, Modifier.padding(horizontal = 8.dp))
        Column(Modifier.padding(start = 4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) }) }
    }
}

// ---------------------------------------------------------------- 새 대국

@Composable
fun SetupScreen(state: UiState, vm: GameViewModel) {
    val c = state.config
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("장기 코치") { TextButton(onClick = { vm.open(Screen.SETTINGS) }) { Text("설정") } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Pad)) {
            if (state.savedGame) {
                OutlinedButton(onClick = vm::resume, Modifier.fillMaxWidth()) { Text("두던 대국 이어서 하기") }
            }
            Group("배우는 방법") {
                LearnMode.entries.forEach { m -> Choice(c.mode == m, m.label, m.description) { vm.setConfig(c.copy(mode = m)) } }
            }
            Group("상대 실력") {
                Difficulty.entries.forEach { d -> Choice(c.difficulty == d, d.label, d.description) { vm.setConfig(c.copy(difficulty = d)) } }
            }
            Group("내 진영") {
                Chips(Side.entries, c.side, { if (it == Side.CHO) "초(楚) · 먼저 둠" else "한(漢) · 나중에 둠, 덤 1.5점" }) { vm.setConfig(c.copy(side = it)) }
            }
            Group("내 상차림 (왼쪽부터)") {
                Chips(Setup.entries, c.mySetup, { it.label }) { vm.setConfig(c.copy(mySetup = it)) }
            }
            Group("상대 상차림") {
                Chips(listOf<Setup?>(null) + Setup.entries, c.aiSetup, { it?.label ?: "무작위" }) { vm.setConfig(c.copy(aiSetup = it)) }
            }
            Spacer(Modifier.height(24.dp))
        }
        Button(onClick = vm::newGame, Modifier.fillMaxWidth().padding(horizontal = Pad, vertical = 12.dp).height(50.dp)) { Text("대국 시작") }
    }
}

// ---------------------------------------------------------------- 대국

@Composable
fun GameScreen(state: UiState, vm: GameViewModel) {
    val g = state.game ?: return
    var menu by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Ask?>(null) }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("${state.active.difficulty.label} 상대 · ${state.active.mode.label}", onBack = { vm.back() }) {
            val on = state.settings.soundOn
            IconButton(onClick = vm::toggleSound) {
                Icon(painterResource(if (on) R.drawable.ic_sound_on else R.drawable.ic_sound_off), if (on) "소리 끄기" else "소리 켜기",
                    tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                TextButton(onClick = { menu = true }) { Text("메뉴") }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem({ Text("새 대국") }, onClick = { menu = false; vm.back() })
                    if (state.phase != Phase.OVER) DropdownMenuItem({ Text("기권") }, onClick = { menu = false; ask = Ask.RESIGN })
                    DropdownMenuItem({ Text("설정") }, onClick = { menu = false; vm.open(Screen.SETTINGS) })
                }
            }
        }
        // 글을 쓰는 동안에는 판과 대화만 남긴다.
        val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth > maxHeight) {
                val w = min(maxWidth * 0.55f, (maxHeight - 90.dp) * BOARD_RATIO)
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(w).fillMaxHeight()) { BoardArea(state, vm, typing) }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        CoachPanel(state, vm, Modifier.weight(1f))
                        AskBar(state, vm, typing)
                        if (!typing) Actions(state, vm) { ask = Ask.PASS }
                    }
                }
            } else {
                // 작은 화면에서도 해설 칸이 최소한 보이도록 판의 크기를 줄인다.
                val w = min(maxWidth - 12.dp, (maxHeight - if (typing) 200.dp else 385.dp).coerceAtLeast(220.dp) * BOARD_RATIO)
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.width(w)) { BoardArea(state, vm, typing) }
                    CoachPanel(state, vm, Modifier.weight(1f))
                    AskBar(state, vm, typing)
                    if (!typing) Actions(state, vm) { ask = Ask.PASS }
                }
            }
        }
    }

    ask?.let { a ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text(a.title) },
            text = { Text(a.body) },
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
            text = { Text("${r.reason.label}\n\n남은 점수  초 $cho : 한 $han(덤 1.5 포함)") },
            confirmButton = { TextButton(onClick = vm::newGame) { Text("한 판 더") } },
            dismissButton = { TextButton(onClick = vm::dismissResult) { Text("판 보기") } },
        )
    }
}

private enum class Ask(val title: String, val body: String, val confirm: String) {
    PASS("한 수 쉴까요?", "기물을 움직이지 않고 차례를 넘깁니다. 상대도 이어서 쉬면 남은 기물의 점수로 승부가 갈립니다.", "한 수 쉬기"),
    RESIGN("기권할까요?", "이 대국은 패배로 끝납니다.", "기권"),
}

@Composable
private fun BoardArea(state: UiState, vm: GameViewModel, typing: Boolean) {
    val g = state.game ?: return
    val me = state.active.side
    val preview = state.preview
    val report = state.report
    val board = preview?.board ?: g.board
    if (!typing) PlayerStrip(board, me.other, "상대", state.phase == Phase.AI_THINKING, if (state.phase == Phase.AI_THINKING) "생각하는 중" else null)
    BoardView(
        board = board,
        viewer = me,
        lastMove = if (preview != null) preview.move else g.lastMove,
        selected = state.selected,
        targets = state.targets,
        highlights = if (preview == null && state.selected == null) report?.highlights?.filter { board[it] != null }.orEmpty() else emptyList(),
        arrows = if (preview != null || report == null || state.selected != null) emptyList() else buildList {
            report.threatMove?.let { add(Arrow(it, BoardColors.threat)) }
            add(Arrow(report.best, BoardColors.advice))
        },
        hanja = state.settings.hanja,
        onTap = vm::tap,
        modifier = Modifier.fillMaxWidth(),
        onLand = vm::landed,
    )
    val turn = state.phase == Phase.USER_TURN
    PlayerStrip(board, me, "나", turn, when {
        preview != null -> "예상 수순 ${preview.step}/${preview.total}"
        turn && g.inCheck -> "장군! 막아야 합니다"
        turn && g.lastMove?.isPass == true -> "상대가 한 수 쉬었습니다"
        turn -> "내 차례"
        state.phase == Phase.CHECKING -> "둔 수를 살펴보는 중"
        else -> null
    })
    if (!typing) WinRow(state)
}

@Composable
private fun PlayerStrip(board: Board, side: Side, who: String, active: Boolean, status: String?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (side == Side.CHO) BoardColors.cho else BoardColors.han))
        Spacer(Modifier.width(6.dp))
        val pts = board.points(side).let { if (side == Side.HAN) "${it + HAN_BONUS}" else "$it" }
        Text("$who(${side.label}) ${pts}점", style = MaterialTheme.typography.bodyMedium, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
        Spacer(Modifier.weight(1f))
        status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium) }
    }
}

/** 승리 확률과, 마지막으로 둔 두 수가 그것을 움직인 정도 */
@Composable
private fun WinRow(state: UiState) {
    val me = state.active.side
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("승리 확률 ", style = MaterialTheme.typography.bodyMedium, color = muted)
            Text(state.win?.let(Coach::percent) ?: "계산 중", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            val shifts = listOfNotNull(state.myShift?.let { "내 수 $it" }, state.rivalShift?.let { "상대 수 $it" })
            Text(shifts.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1)
        }
        val part by animateFloatAsState(state.win?.toFloat() ?: 0.5f, label = "승리 확률")
        fun color(side: Side) = if (side == Side.CHO) BoardColors.cho else BoardColors.han
        val known = if (state.win == null) 0.25f else 1f
        Canvas(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(4.dp).clip(CircleShape)) {
            drawRect(color(me.other).copy(alpha = 0.35f * known))
            drawRect(color(me).copy(alpha = known), size = size.copy(width = size.width * part))
        }
    }
}

/** 둔 수, 해설, 묻고 답한 말이 차례로 쌓이는 칸 */
@Composable
private fun CoachPanel(state: UiState, vm: GameViewModel, modifier: Modifier) {
    val list = rememberLazyListState()
    val chat = state.chat
    // 내가 마지막으로 한 일(둔 수나 질문)이 맨 위에 오게 한다. 그 아래로 평가, 상대 수, 해설이 이어진다.
    LaunchedEffect(chat.lastOrNull()) {
        val at = chat.indexOfLast { it is ChatItem.Asked || it is ChatItem.Moved && it.mine }
        if (chat.isNotEmpty()) list.animateScrollToItem(if (at < 0) chat.lastIndex else at)
    }
    Surface(modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), RoundedCornerShape(14.dp), MaterialTheme.colorScheme.surfaceContainer) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chat, key = { it.id }) { ChatRow(it, state) }
            item(key = "status") { PanelStatus(state, vm) }
        }
    }
}

@Composable
private fun ChatRow(item: ChatItem, state: UiState) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (item) {
        is ChatItem.Moved -> Column {
            Row {
                Text(item.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = muted)
                item.grade?.let {
                    Text(it.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                        color = if (it.needsReview) MaterialTheme.colorScheme.error else if (it.rises) BoardColors.advice else MaterialTheme.colorScheme.onSurface)
                }
            }
            item.shift?.let { Text("승리 확률 $it", style = MaterialTheme.typography.bodySmall, color = muted) }
        }

        is ChatItem.Coached -> {
            val now = state.report === item.report
            var open by remember(now) { mutableStateOf(now) }
            if (open) ExplanationCard(item.report, if (now) state.explanation ?: item.explanation else item.explanation, state, now)
            else Text("코치: ${item.explanation.headline}", Modifier.fillMaxWidth().clickable(onClickLabel = "해설 펼치기") { open = true },
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }

        is ChatItem.Asked -> Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
            Surface(Modifier.padding(start = 40.dp), RoundedCornerShape(14.dp), MaterialTheme.colorScheme.primaryContainer) {
                Text(item.text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }

        is ChatItem.Told -> if (item.text != null) {
            Text(item.text, style = MaterialTheme.typography.bodyLarge, lineHeight = 24.sp,
                color = if (item.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        } else Working(if (item.checking) "엔진으로 수를 확인하는 중" else "생각하는 중")

        is ChatItem.Notice -> Text(item.text, style = MaterialTheme.typography.bodySmall, color = muted)
    }
}

@Composable
private fun Working(text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
    Text("  $text", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ExplanationCard(r: CoachReport, e: Explanation, state: UiState, now: Boolean) = Column {
    Text(e.headline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
        color = if (r.kind == ReportKind.REVIEW) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    r.kind.sections.zip(e.sections).forEachIndexed { i, (title, body) ->
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val arrow = when {
                !now -> null
                i == 0 && r.threatMove != null -> BoardColors.threat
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
    if (!now) return@Column
    Spacer(Modifier.height(10.dp))
    if (state.explaining) Working("AI 코치가 해설을 다듬는 중")
    else Text(state.coachNote ?: if (e.fromAi) "AI 해설 · 엔진이 계산한 사실로 확인함" else "기본 해설",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PanelStatus(state: UiState, vm: GameViewModel) {
    if (state.engineError != null) {
        Column {
            Text("엔진 오류: ${state.engineError}", color = MaterialTheme.colorScheme.error)
            TextButton(onClick = vm::retry) { Text("다시 시도") }
        }
        return
    }
    val text = when {
        state.report != null -> null
        state.phase == Phase.OVER -> "대국이 끝났습니다. 무르기로 돌아가 다르게 두어 볼 수 있습니다."
        state.phase == Phase.AI_THINKING -> "상대가 다음 수를 고르고 있습니다."
        state.phase == Phase.CHECKING -> "방금 둔 수를 최선의 수와 비교하고 있습니다."
        state.active.mode == LearnMode.GUIDED || state.hintWanted -> "국면을 분석하고 있습니다."
        else -> "먼저 직접 생각해서 두어 보세요. 막히면 ‘힌트’를 누르세요."
    }
    text?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** 자주 하는 질문. 해설이 길어도 가려지지 않게 입력칸 바로 위에 둔다. */
@Composable
private fun QuickQuestions(state: UiState, vm: GameViewModel) {
    val questions = when {
        state.phase == Phase.REVIEW -> listOf("왜 나빠?" to "방금 둔 수가 왜 나빠?", "어떻게 둬야 해?" to "그럼 어떻게 둬야 해?", "물리고 다시" to "물리고 더 나은 수로 두자")
        state.phase == Phase.OVER -> listOf("어디서 갈렸어?" to "어디서 승부가 갈렸어?", "뭘 연습할까?" to "무엇을 더 연습하면 좋을까?")
        state.report != null -> listOf("왜 그렇게 둬?" to "왜 그렇게 둬야 해?", "다음 수는?" to "그다음 수는 뭐야?", "다른 수는?" to "다르게 두면 어때?", "그 수로 두자" to "그 수로 두자")
        else -> listOf("어디에 둘까?" to "어디에 두면 좋을까?", "상대 노림수는?" to "상대는 뭘 노리고 있어?")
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
private fun AskBar(state: UiState, vm: GameViewModel, typing: Boolean) {
    if (!state.settings.hasKey) {
        TextButton(onClick = { vm.open(Screen.SETTINGS) }, Modifier.fillMaxWidth().padding(horizontal = 10.dp)) { Text("Gemini 키를 넣으면 코치와 대화할 수 있습니다") }
        return
    }
    if (!typing) QuickQuestions(state, vm)
    var text by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val ready = text.isNotBlank() && !state.answering
    fun send() { if (ready) { vm.ask(text); text = ""; focus.clearFocus() } }
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = text, onValueChange = { text = it.take(500) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary), maxLines = 3,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
    ) { field ->
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).border(1.dp, colors.outline, RoundedCornerShape(14.dp)).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                if (text.isEmpty()) Text("코치에게 묻기 · “28 마를 47로 두자”", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
            TextButton(onClick = ::send, enabled = ready) { Text("보내기") }
        }
    }
}

@Composable
private fun Actions(state: UiState, vm: GameViewModel, onPass: () -> Unit) {
    val tight = PaddingValues(horizontal = 6.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val cell = Modifier.weight(1f).height(46.dp)
        if (state.phase == Phase.REVIEW) {
            FilledTonalButton(onClick = vm::togglePreview, cell, contentPadding = tight) { Text(if (state.preview != null) "멈춤" else "나은 수순", maxLines = 1) }
            OutlinedButton(onClick = vm::keepMove, cell, contentPadding = tight) { Text("그대로 두기", maxLines = 1) }
            Button(onClick = vm::undo, cell, contentPadding = tight) { Text("다시 두기", maxLines = 1) }
        } else {
            if (state.report == null) {
                FilledTonalButton(onClick = vm::hint, cell, enabled = state.phase == Phase.USER_TURN && !state.hintWanted && state.active.mode == LearnMode.PRACTICE, contentPadding = tight) { Text("힌트", maxLines = 1) }
            } else {
                FilledTonalButton(onClick = vm::togglePreview, cell, contentPadding = tight) { Text(if (state.preview != null) "멈춤" else "예상 수순", maxLines = 1) }
            }
            OutlinedButton(onClick = vm::undo, cell, enabled = vm.canUndo, contentPadding = tight) { Text("무르기", maxLines = 1) }
            OutlinedButton(onClick = onPass, cell, enabled = vm.canPass, contentPadding = tight) { Text("한수쉼", maxLines = 1) }
        }
    }
}

// ---------------------------------------------------------------- 설정

@Composable
fun SettingsScreen(state: UiState, vm: GameViewModel) {
    val v = state.settings
    var key by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("설정", onBack = { vm.back() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Pad)) {
            UpdateGroup(state.update, vm)
            Group("AI 코치 (Google Gemini)") {
                Text(
                    if (v.hasKey) "API 키가 이 휴대폰에 암호화되어 저장되어 있습니다." else "API 키를 넣으면 코치와 대화하며 둘 수 있고, 해설도 더 자연스러워집니다. 키가 없어도 기본 해설은 나옵니다.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = key, onValueChange = { key = it }, Modifier.fillMaxWidth().padding(top = 8.dp),
                    label = { Text(if (v.hasKey) "새 키로 바꾸기" else "Gemini API 키") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                )
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { vm.saveKey(key); key = "" }, enabled = key.isNotBlank() && !state.keyChecking) { Text("저장") }
                    if (v.hasKey) {
                        OutlinedButton(onClick = vm::checkKey, enabled = !state.keyChecking) { Text("연결 확인") }
                        TextButton(onClick = vm::deleteKey) { Text("키 지우기") }
                    }
                }
                if (state.keyChecking) Text("연결을 확인하는 중입니다.", Modifier.padding(top = 6.dp))
                Text("대화한 내용과 판의 상황은 답을 받기 위해 Google로 보내집니다.", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.keyCheck?.let { Text(it, Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.primary) }
            }
            Group("해설 모델") {
                CoachModel.entries.forEach { m -> Choice(v.model == m, "${m.label} · ${m.id}", m.description) { vm.setSettings(v.copy(model = m)) } }
            }
            Group("기물 글자") {
                Chips(listOf(true, false), v.hanja, { if (it) "한자  車 馬 包" else "한글  차 마 포" }) { vm.setSettings(v.copy(hanja = it)) }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PieceType.entries.forEach { t -> PieceIcon(Piece(Side.CHO, t), v.hanja, Modifier.size(40.dp)) }
                }
            }
            Group("말 놓는 소리") {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).toggleable(v.soundOn, role = Role.Switch) { vm.toggleSound() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("소리 내기", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(v.soundOn, onCheckedChange = null, Modifier.padding(vertical = 8.dp))
                }
                if (v.soundOn) Chips(MoveSound.entries, v.sound, { it.label }, vm::setSound)
                Text(if (v.soundOn) "누르면 바로 들려줍니다. 크기는 휴대폰의 미디어 음량을 따릅니다." else "대국 화면 위쪽의 스피커 버튼으로도 켜고 끌 수 있습니다.", Modifier.padding(top = 2.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Group("규칙과 좌표") {
                Text(
                    "빅장이 없는 현대 규칙을 씁니다. 장군이 아닐 때는 한 수 쉴 수 있고, 서로 쉬면 남은 점수(차 13, 포 7, 마 5, 상 3, 사 3, 졸·병 2, 한은 덤 1.5)로 승부를 가립니다. 같은 수를 계속 되풀이하면 반칙패입니다.\n\n" +
                        "승리 확률은 양쪽이 끝까지 잘 둔다고 보고 엔진이 매긴 점수를 바꾼 추정값입니다.\n\n" +
                        "좌표는 세로줄 번호(1~9) 다음에 가로줄 번호(1~9, 0)를 붙여 읽습니다. 초의 중앙 졸은 57입니다.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Group("정보") {
                Text(
                    "앱 소스: ${UpdateClient.REPOSITORY} (GPL-3.0)\n장기 엔진: Fairy-Stockfish 14.0.1 XQ (GPL-3.0)\n말 글꼴: Noto Serif KR, Noto Sans KR (OFL-1.1)\n말 놓는 소리: taure의 녹음(CC0)을 MerciHanrim/janggi에서 가져옴, 탁은 pum005/hansu-janggi (GPL-3.0), 딱은 nakyung123/janggi-frontend (GPL-3.0)",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { vm.open(Screen.LICENSE) }, contentPadding = PaddingValues(0.dp)) { Text("오픈소스 라이선스 보기") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun UpdateGroup(u: UpdateState, vm: GameViewModel) {
    Group("앱 업데이트") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (u) {
                    UpdateState.Latest -> "${BuildConfig.VERSION_NAME} · 최신 버전입니다"
                    is UpdateState.Available -> "${BuildConfig.VERSION_NAME} → ${u.release.version}"
                    is UpdateState.Downloading -> "${u.release.version} 받는 중 ${(u.progress * 100).toInt()}%"
                    is UpdateState.Ready -> "${u.release.version} 받기 완료"
                    else -> "현재 버전 ${BuildConfig.VERSION_NAME}"
                },
                Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            )
            when (u) {
                is UpdateState.Available -> Button(onClick = { vm.downloadUpdate(u.release) }) { Text("받아서 설치") }
                is UpdateState.Ready -> Button(onClick = { vm.install(u.apk) }) { Text("설치") }
                is UpdateState.Downloading -> {}
                else -> OutlinedButton(onClick = vm::checkUpdate, enabled = u != UpdateState.Checking) {
                    Text(if (u == UpdateState.Checking) "확인하는 중" else "업데이트 확인")
                }
            }
        }
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        when (u) {
            is UpdateState.Available -> Text(
                listOf(u.release.notes, "크기 %.1fMB".format(u.release.size / 1e6)).filter { it.isNotBlank() }.joinToString("\n\n"),
                Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = muted,
            )
            is UpdateState.Downloading -> LinearProgressIndicator(progress = { u.progress }, Modifier.fillMaxWidth().padding(top = 8.dp))
            is UpdateState.Ready -> Text(
                "안드로이드가 물으면 ‘이 출처 허용’을 켜고 설치를 누르세요. 저장한 키와 대국은 그대로 남습니다.",
                Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = muted,
            )
            is UpdateState.Failed -> Text(u.message, Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.error)
            else -> {}
        }
    }
}

@Composable
fun LicenseScreen(vm: GameViewModel) {
    val context = LocalContext.current
    val lines by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            listOf("GPL-3.0.txt", "OFL-1.1.txt").flatMap { f -> context.assets.open(f).bufferedReader().use { it.readLines() } + listOf("", "") }
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("오픈소스 라이선스", onBack = { vm.back() })
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = Pad, vertical = 8.dp)) {
            items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Color.Unspecified) }
        }
    }
}
