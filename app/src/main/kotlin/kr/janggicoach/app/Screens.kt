package kr.janggicoach.app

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
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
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
import kr.janggicoach.core.CoachModel
import kr.janggicoach.core.CoachReport
import kr.janggicoach.core.EndReason
import kr.janggicoach.core.Explanation
import kr.janggicoach.core.HAN_BONUS
import kr.janggicoach.core.Piece
import kr.janggicoach.core.PieceType
import kr.janggicoach.core.ReportKind
import kr.janggicoach.core.Side
import kr.janggicoach.core.UpdateClient

private val Pad = 16.dp

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(top = 12.dp), RoundedCornerShape(18.dp), MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun Toggle(on: Boolean, title: String, onChange: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).toggleable(on, role = Role.Switch) { onChange() }, verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(on, onCheckedChange = null, Modifier.padding(vertical = 6.dp))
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

// ---------------------------------------------------------------- 대국

@Composable
fun GameScreen(state: UiState, vm: GameViewModel) {
    val g = state.game ?: return
    var menu by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Ask?>(null) }

    val voice = state.settings.voice
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(if (voice) "" else "${state.active.difficulty.label} 상대", onBack = { vm.back() }) {
            if (voice) {
                val on = state.settings.speak
                IconTap(if (on) R.drawable.ic_sound_on else R.drawable.ic_sound_off, if (on) "읽어 주기 끄기" else "읽어 주기 켜기", onClick = vm::toggleSpeak)
                IconTap(R.drawable.ic_chat, "글로 대화하기") { vm.setVoice(false) }
            } else {
                val on = state.settings.soundOn
                IconTap(if (on) R.drawable.ic_sound_on else R.drawable.ic_sound_off, if (on) "소리 끄기" else "소리 켜기", onClick = vm::toggleSound)
                IconTap(R.drawable.ic_mic, "음성 전용 화면") { vm.setVoice(true) }
            }
            Box {
                IconTap(R.drawable.ic_more, "메뉴") { menu = true }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem({ Text("새 대국") }, onClick = { menu = false; vm.back() })
                    if (voice) DropdownMenuItem({ Text("한 수 쉬기") }, enabled = vm.canPass, onClick = { menu = false; ask = Ask.PASS })
                    if (state.phase != Phase.OVER) DropdownMenuItem({ Text("기권") }, onClick = { menu = false; ask = Ask.RESIGN })
                    DropdownMenuItem({ Text("설정") }, onClick = { menu = false; vm.open(Screen.SETTINGS) })
                }
            }
        }
        if (voice) VoiceBody(state, vm, Modifier.weight(1f)) else ChatBody(state, vm, Modifier.weight(1f)) { ask = Ask.PASS }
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

/** 판과 대화 칸이 함께 있는 화면 */
@Composable
private fun ChatBody(state: UiState, vm: GameViewModel, modifier: Modifier, onPass: () -> Unit) {
    // 글을 쓰는 동안에는 판과 대화만 남긴다.
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth > maxHeight) {
            val w = min(maxWidth * 0.55f, (maxHeight - 98.dp) * BOARD_RATIO)
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(w).fillMaxHeight()) {
                    BoardArea(state, vm, typing)
                    if (!typing) WinBar(state, Modifier.padding(4.dp))
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    CoachPanel(state, vm, Modifier.weight(1f))
                    AskBar(state, vm, typing)
                    if (!typing) Actions(state, vm, onPass)
                }
            }
        } else {
            // 작은 화면에서도 대화 칸이 최소한 보이도록 판의 크기를 줄인다.
            val w = min(maxWidth - 12.dp, (maxHeight - if (typing) 200.dp else 388.dp).coerceAtLeast(220.dp) * BOARD_RATIO)
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.width(w)) { BoardArea(state, vm, typing) }
                if (!typing) WinBar(state, Modifier.padding(horizontal = 10.dp, vertical = 3.dp))
                CoachPanel(state, vm, Modifier.weight(1f))
                AskBar(state, vm, typing)
                if (!typing) Actions(state, vm, onPass)
            }
        }
    }
}

private enum class Ask(val title: String, val body: String, val confirm: String) {
    PASS("한 수 쉴까요?", "기물을 움직이지 않고 차례를 넘깁니다. 상대도 이어서 쉬면 남은 기물의 점수로 승부가 갈립니다.", "한 수 쉬기"),
    RESIGN("기권할까요?", "이 대국은 패배로 끝납니다.", "기권"),
}

@Composable
internal fun BoardArea(state: UiState, vm: GameViewModel, bare: Boolean) {
    val g = state.game ?: return
    val me = state.active.side
    val preview = state.preview
    val report = state.report
    val board = preview?.board ?: g.board
    if (!bare) PlayerStrip(board, me.other, "상대", state.phase == Phase.AI_THINKING, if (state.phase == Phase.AI_THINKING) "생각하는 중" else null, state.settings.hanja)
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
    if (!bare) PlayerStrip(board, me, "나", turn, when {
        preview != null -> "예상 수순 ${preview.step}/${preview.total}"
        turn && g.inCheck -> "장군! 막아야 합니다"
        turn && g.lastMove?.isPass == true -> "상대가 한 수 쉬었습니다"
        turn -> "내 차례"
        state.phase == Phase.CHECKING -> "둔 수를 살펴보는 중"
        else -> null
    }, state.settings.hanja)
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
    Surface(modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), RoundedCornerShape(18.dp), MaterialTheme.colorScheme.surfaceContainer) {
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = muted)
                item.grade?.let { GradeBadge(it) }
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
            Surface(Modifier.padding(start = 40.dp), RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp), MaterialTheme.colorScheme.primaryContainer) {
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
    if (!state.settings.hasKey) TextButton(onClick = { vm.open(Screen.SETTINGS) }, Modifier.fillMaxWidth().padding(horizontal = 10.dp)) { Text("Gemini 키를 넣으면 질문도 할 수 있습니다") }
    else if (!typing) QuickQuestions(state, vm)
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
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).background(colors.surfaceContainer, RoundedCornerShape(24.dp)).border(if (state.hearing != null) 2.dp else 1.dp, if (state.hearing != null) colors.primary else colors.outlineVariant, RoundedCornerShape(24.dp)).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            val hearing = state.hearing
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                if (hearing != null) { Text(hearing.ifEmpty { "듣고 있습니다. 말씀하세요." }, color = colors.primary, style = MaterialTheme.typography.bodyLarge); return@Box }
                if (text.isEmpty()) Text(state.earNote ?: "“왼쪽 마를 올려줘”", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
            Box(Modifier.padding(3.dp)) {
                if (text.isBlank() || hearing != null) MicButton(state, vm, 42.dp)
                else FilledIconButton(onClick = ::send, Modifier.size(42.dp), enabled = ready) { Glyph(R.drawable.ic_send, "보내기", Modifier.size(20.dp)) }
            }
        }
    }
}

@Composable
private fun RowScope.Act(icon: Int, label: String, enabled: Boolean = true, strong: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Button(
        onClick, Modifier.weight(1f).height(44.dp), enabled, RoundedCornerShape(14.dp),
        ButtonDefaults.buttonColors(containerColor = if (strong) c.primary else c.secondaryContainer, contentColor = if (strong) c.onPrimary else c.onSecondaryContainer,
            disabledContainerColor = c.secondaryContainer.copy(alpha = 0.5f)),
        contentPadding = PaddingValues(horizontal = 6.dp),
    ) {
        Glyph(icon, null, Modifier.size(18.dp))
        Text(" $label", maxLines = 1, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Actions(state: UiState, vm: GameViewModel, onPass: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val showing = state.preview != null
        if (state.phase == Phase.REVIEW) {
            Act(if (showing) R.drawable.ic_stop else R.drawable.ic_play, if (showing) "멈춤" else "나은 수순", onClick = vm::togglePreview)
            Act(R.drawable.ic_check, "그대로", onClick = vm::keepMove)
            Act(R.drawable.ic_undo, "다시 두기", strong = true, onClick = vm::undo)
        } else {
            if (state.report == null) Act(R.drawable.ic_hint, "힌트", state.phase == Phase.USER_TURN && !state.hintWanted && state.active.mode == LearnMode.PRACTICE, onClick = vm::hint)
            else Act(if (showing) R.drawable.ic_stop else R.drawable.ic_play, if (showing) "멈춤" else "예상 수순", onClick = vm::togglePreview)
            Act(R.drawable.ic_undo, "무르기", vm.canUndo, onClick = vm::undo)
            Act(R.drawable.ic_pause, "한수쉼", vm.canPass, onClick = onPass)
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
                    if (v.hasKey) "API 키가 이 휴대폰에 암호화되어 저장되어 있습니다." else "API 키를 넣으면 코치에게 질문할 수 있고, 해설도 더 자연스러워집니다. 말로 두기와 기본 해설은 키가 없어도 됩니다.",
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
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(true, false).forEach { h ->
                        Pick(v.hanja == h, { vm.setSettings(v.copy(hanja = h)) }, Modifier.weight(1f)) {
                            Row { listOf(PieceType.KING, PieceType.CHARIOT, PieceType.HORSE).forEach { PieceIcon(Piece(state.config.side, it), h, Modifier.size(38.dp)) } }
                            Text(if (h) "한자" else "한글", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Group("음성") {
                Toggle(v.speak, "코치의 말 읽어 주기", vm::toggleSpeak)
                Text("‘말로 두기’ 화면에서 상대의 수와 코치의 답을 소리로 들려줍니다. 마이크는 단추를 눌렀을 때만 켜지고, 받아 적기는 휴대폰의 음성 인식(보통 Google)이 맡습니다.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Group("말 놓는 소리") {
                Toggle(v.soundOn, "소리 내기", vm::toggleSound)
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
                    "앱 소스: ${UpdateClient.REPOSITORY} (GPL-3.0)\n장기 엔진: Fairy-Stockfish 14.0.1 XQ (GPL-3.0)\n말 글꼴: Noto Serif KR, Noto Sans KR (OFL-1.1)\n단추 그림: Material Icons (Apache-2.0)\n말 놓는 소리: taure의 녹음(CC0)을 MerciHanrim/janggi에서 가져옴, 탁은 pum005/hansu-janggi (GPL-3.0), 딱은 nakyung123/janggi-frontend (GPL-3.0)",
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
