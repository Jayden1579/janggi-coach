package kr.janggicoach.app

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kr.janggicoach.core.Difficulty
import kr.janggicoach.core.Game
import kr.janggicoach.core.Piece
import kr.janggicoach.core.PieceType
import kr.janggicoach.core.Rank
import kr.janggicoach.core.Setup
import kr.janggicoach.core.Side
import kotlin.math.roundToInt

/** 고른 진영과 상차림이 판에 그대로 보이는 첫 화면 */
@Composable
fun SetupScreen(state: UiState, vm: GameViewModel) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("장기 코치") { IconTap(R.drawable.ic_settings, "설정") { vm.open(Screen.SETTINGS) } }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth > maxHeight) {
                val w = min(maxWidth * 0.45f, maxHeight * BOARD_RATIO)
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                    Hero(state, vm, Modifier.width(w))
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Options(state, vm) }
                }
            } else {
                // 나머지 고를 것들이 한 화면에 들어오도록 판의 크기를 맞춘다.
                val w = min(maxWidth - 32.dp, (maxHeight - 320.dp).coerceAtLeast(240.dp) * BOARD_RATIO)
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Hero(state, vm, Modifier.width(w))
                    Options(state, vm)
                }
            }
        }
        if (state.savedGame) Resume(state, vm)
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) {
            Button({ vm.setVoice(false); vm.newGame() }, Modifier.weight(1f).height(56.dp), shape = RoundedCornerShape(18.dp)) {
                Text("대국 시작", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (state.settings.voiceOn) FilledTonalButton({ vm.setVoice(true); vm.newGame() }, Modifier.height(56.dp), shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.primary)) {
                Glyph(R.drawable.ic_mic, null)
                Text(" 말로 두기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun <T> List<T>.after(v: T) = this[(indexOf(v) + 1) % size]
private fun GameConfig.nextMine() = copy(mySetup = Setup.entries.after(mySetup))
private fun GameConfig.nextRival() = copy(aiSetup = (listOf<Setup?>(null) + Setup.entries).after(aiSetup))

/** 다음 대국의 판. 마와 상을 누르면 상차림이, 궁을 누르면 진영이 바뀐다. */
@Composable
private fun Hero(state: UiState, vm: GameViewModel, modifier: Modifier) {
    val c = state.config
    Column(modifier) {
        Crossfade(c.side, label = "진영") { side ->
            val other = c.aiSetup ?: Setup.MA_SANG_SANG_MA
            val board = remember(side, c.mySetup, other) { (if (side == Side.CHO) Game.start(cho = c.mySetup, han = other) else Game.start(cho = other, han = c.mySetup)).board }
            fun movable(sq: Int) = board[sq]?.type == PieceType.HORSE || board[sq]?.type == PieceType.ELEPHANT
            BoardView(
                board, side, lastMove = null, selected = null, targets = emptyList(), highlights = emptyList(), arrows = emptyList(),
                onTap = { sq ->
                    val p = board[sq]
                    if (p?.type == PieceType.KING) vm.setConfig(c.copy(side = side.other))
                    else if (movable(sq)) vm.setConfig(if (p!!.side == side) c.nextMine() else c.nextRival())
                },
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)),
                blank = if (c.aiSetup == null) board.squaresOf(side.other).filter(::movable).toSet() else emptySet(),
            )
        }
    }
}

/** 누를 때마다 다음 상차림으로 바뀌는 단추 */
@Composable
private fun RowScope.Cycle(name: String, value: String, onClick: () -> Unit) {
    Surface(onClick, Modifier.weight(1f).height(38.dp), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.padding(horizontal = 12.dp), Arrangement.Center, Alignment.CenterVertically) {
            Text("$name ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Glyph(R.drawable.ic_cycle, null, Modifier.padding(start = 6.dp).size(15.dp))
        }
    }
}

private val RIVAL = mapOf(
    Difficulty.BEGINNER to PieceType.SOLDIER, Difficulty.ELEMENTARY to PieceType.HORSE,
    Difficulty.INTERMEDIATE to PieceType.CANNON, Difficulty.ADVANCED to PieceType.CHARIOT,
)

/** 상대의 급과 단을 고르는 줄 */
@Composable
private fun RankPick(c: GameConfig, vm: GameViewModel) {
    fun set(step: Int) { if (step in 0..Rank.MAX && step != c.rank.step) vm.setConfig(c.copy(rank = Rank(step))) }
    Surface(Modifier.fillMaxWidth().padding(top = 10.dp), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.height(64.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PieceIcon(Piece(c.side.other, RIVAL.getValue(c.rank.difficulty)), Modifier.size(42.dp))
            Column(Modifier.width(62.dp).padding(start = 10.dp)) {
                Text(c.rank.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(c.rank.difficulty.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Step("−", "한 단계 약하게", c.rank.step > 0) { set(c.rank.step - 1) }
            Slider(
                c.rank.step.toFloat(), { set(it.roundToInt()) }, Modifier.weight(1f).semantics { contentDescription = "상대 실력"; stateDescription = c.rank.label },
                valueRange = 0f..Rank.MAX.toFloat(), steps = Rank.MAX - 1,
                colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent, inactiveTrackColor = MaterialTheme.colorScheme.secondaryContainer),
            )
            Step("+", "한 단계 세게", c.rank.step < Rank.MAX) { set(c.rank.step + 1) }
        }
    }
}

@Composable
private fun Step(sign: String, label: String, enabled: Boolean, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(44.dp).semantics { contentDescription = label }, enabled) { Text(sign, style = MaterialTheme.typography.headlineSmall) }

@Composable
private fun Options(state: UiState, vm: GameViewModel) {
    val c = state.config
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) {
            Cycle("상대 상차림", c.aiSetup?.label ?: "무작위") { vm.setConfig(c.nextRival()) }
            Cycle("내 상차림", c.mySetup.label) { vm.setConfig(c.nextMine()) }
        }
        Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
            Side.entries.forEach { s ->
                Pick(c.side == s, { vm.setConfig(c.copy(side = s)) }, Modifier.weight(1f), colorOf(s)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PieceIcon(Piece(s, PieceType.KING), Modifier.size(40.dp))
                        Text(if (s == Side.CHO) "초" else "한", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        RankPick(c, vm)
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LearnMode.entries.forEach { m ->
                Pick(c.mode == m, { vm.setConfig(c.copy(mode = m)) }, Modifier.weight(1f)) {
                    ModePicture(m, c.side)
                    Text(m.label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** 배우는 방법을 보여 주는 작은 판. 화살표가 먼저 나오거나, 둔 뒤에 표시가 붙는다. */
@Composable
private fun ModePicture(m: LearnMode, side: Side) {
    val art = rememberArt()
    val warn = MaterialTheme.colorScheme.error
    Canvas(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(10.dp))) {
        val cell = size.height * 0.72f
        val y = size.height * 0.52f
        val left = center.x - cell * 1.1f
        fun at(i: Int) = Offset(left + cell * 1.1f * i, y)
        drawImage(art.board, srcSize = IntSize(art.board.width, (art.board.width * size.height / size.width).toInt()), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
        drawLine(BoardColors.line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        for (i in 0..2) drawLine(BoardColors.line, Offset(at(i).x, 0f), Offset(at(i).x, size.height), 1.dp.toPx())
        val p = Piece(side, PieceType.HORSE)
        if (m == LearnMode.GUIDED) {
            drawArrow(listOf(at(0), at(2)), BoardColors.advice, cell, 0f)
            drawPiece(p, at(0), cell, art, null)
        } else {
            drawCircle(BoardColors.moved.copy(alpha = 0.6f), cell * 0.1f, at(0))
            drawPiece(p, at(2), cell, art, BoardColors.moved)
            val b = at(2) + Offset(cell * 0.42f, -cell * 0.34f)
            val r = cell * 0.24f
            drawCircle(Color.White, r * 1.2f, b)
            drawCircle(warn, r, b)
            drawLine(Color.White, b - Offset(0f, r * 0.55f), b + Offset(0f, r * 0.1f), r * 0.28f)
            drawCircle(Color.White, r * 0.16f, b + Offset(0f, r * 0.5f))
        }
    }
}

@Composable
private fun Resume(state: UiState, vm: GameViewModel) {
    val (g, c) = remember(state.savedGame, state.game) { vm.saved() } ?: return
    Surface(vm::resume, Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BoardView(g.board, c.side, null, null, emptyList(), emptyList(), emptyList(), onTap = { vm.resume() }, modifier = Modifier.height(52.dp).clip(RoundedCornerShape(4.dp)))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("이어서 하기", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("${c.rank.label} · ${g.ply}수", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Glyph(R.drawable.ic_play, null, Modifier.padding(end = 8.dp).size(24.dp), MaterialTheme.colorScheme.primary)
        }
    }
}
