package kr.janggicoach.app

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kr.janggicoach.core.Board
import kr.janggicoach.core.CoachModel
import kr.janggicoach.core.Difficulty
import kr.janggicoach.core.EndReason
import kr.janggicoach.core.Grade
import kr.janggicoach.core.HAN_BONUS
import kr.janggicoach.core.Move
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
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth > maxHeight) {
                val w = min(maxWidth * 0.55f, (maxHeight - 64.dp) * BOARD_RATIO)
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(w).fillMaxHeight()) { BoardArea(state, vm) }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        CoachPanel(state, vm, Modifier.weight(1f))
                        Actions(state, vm) { ask = Ask.PASS }
                    }
                }
            } else {
                // 작은 화면에서도 해설 칸이 최소한 보이도록 판의 크기를 줄인다.
                val w = min(maxWidth - 12.dp, (maxHeight - 290.dp).coerceAtLeast(220.dp) * BOARD_RATIO)
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.width(w)) { BoardArea(state, vm) }
                    CoachPanel(state, vm, Modifier.weight(1f))
                    Actions(state, vm) { ask = Ask.PASS }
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
private fun BoardArea(state: UiState, vm: GameViewModel) {
    val g = state.game ?: return
    val me = state.active.side
    val preview = state.preview
    val report = state.report
    val board = preview?.board ?: g.board
    PlayerStrip(board, me.other, "상대", state.phase == Phase.AI_THINKING, if (state.phase == Phase.AI_THINKING) "생각하는 중" else null)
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
    }, state.standing)
}

@Composable
private fun PlayerStrip(board: Board, side: Side, who: String, active: Boolean, status: String?, standing: String? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (side == Side.CHO) BoardColors.cho else BoardColors.han))
        Spacer(Modifier.width(6.dp))
        val pts = board.points(side).let { if (side == Side.HAN) "${it + HAN_BONUS}" else "$it" }
        Text("$who(${side.label}) ${pts}점", style = MaterialTheme.typography.bodyMedium, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
        standing?.let { Text("  ·  $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Spacer(Modifier.weight(1f))
        status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium) }
    }
}

@Composable
private fun CoachPanel(state: UiState, vm: GameViewModel, modifier: Modifier) {
    val scroll = rememberScrollState()
    LaunchedEffect(state.report) { scroll.scrollTo(0) }
    Surface(modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), RoundedCornerShape(14.dp), MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 14.dp, vertical = 12.dp)) {
            val e = state.explanation
            val r = state.report
            when {
                state.engineError != null -> {
                    Text("엔진 오류: ${state.engineError}", color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = vm::retry) { Text("다시 시도") }
                }

                e != null && r != null -> {
                    Text(e.headline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        color = if (r.kind == ReportKind.REVIEW) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    r.kind.sections.zip(e.sections).forEachIndexed { i, (title, body) ->
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val arrow = when {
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
                    if (state.explaining) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Text("  AI 코치가 해설을 다듬는 중", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else Text(
                        state.coachNote ?: if (e.fromAi) "AI 해설 · 엔진이 계산한 사실로 확인함" else "기본 해설",
                        Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                state.phase == Phase.OVER -> Text("대국이 끝났습니다. 무르기로 돌아가 다르게 두어 볼 수 있습니다.")
                state.phase == Phase.AI_THINKING -> {
                    GradeLine(state.lastGrade)
                    Text("상대가 다음 수를 고르고 있습니다.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                state.phase == Phase.CHECKING -> Text("방금 둔 수를 최선의 수와 비교하고 있습니다.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    GradeLine(state.lastGrade)
                    Text(
                        when {
                            state.active.mode == LearnMode.GUIDED || state.hintWanted -> "국면을 분석하고 있습니다."
                            else -> "먼저 직접 생각해서 두어 보세요. 막히면 ‘힌트’를 누르세요."
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun GradeLine(grade: Grade?) {
    if (grade == null) return
    Text("방금 둔 수: ${grade.label}", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
        color = if (grade.needsReview) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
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
                    if (v.hasKey) "API 키가 이 휴대폰에 암호화되어 저장되어 있습니다." else "API 키를 넣으면 AI가 해설을 풀어서 설명합니다. 키가 없어도 기본 해설은 나옵니다.",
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
