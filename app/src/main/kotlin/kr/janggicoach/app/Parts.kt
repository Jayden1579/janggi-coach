package kr.janggicoach.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.janggicoach.core.Board
import kr.janggicoach.core.Coach
import kr.janggicoach.core.Grade
import kr.janggicoach.core.HAN_BONUS
import kr.janggicoach.core.Piece
import kr.janggicoach.core.PieceType
import kr.janggicoach.core.Side

internal fun colorOf(side: Side) = if (side == Side.CHO) BoardColors.cho else BoardColors.han

@Composable
internal fun Glyph(icon: Int, label: String?, modifier: Modifier = Modifier.size(24.dp), tint: Color = LocalContentColor.current) =
    Icon(painterResource(icon), label, modifier, tint)

@Composable
internal fun IconTap(icon: Int, label: String, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: () -> Unit) =
    IconButton(onClick) { Glyph(icon, label, tint = tint) }

@Composable
internal fun TopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconTap(R.drawable.ic_back, "뒤로", MaterialTheme.colorScheme.onSurface, onBack)
        Text(title, Modifier.weight(1f).padding(start = if (onBack == null) 14.dp else 4.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
        actions()
    }
}

/** 고를 수 있는 그림 카드. 고르면 강조색 테두리를 두른다. */
@Composable
internal fun Pick(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, accent: Color = MaterialTheme.colorScheme.primary, content: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(
        onClick, modifier.semantics { this.selected = selected; role = Role.RadioButton }, shape = RoundedCornerShape(16.dp),
        color = if (selected) accent.copy(alpha = 0.10f) else c.surfaceContainer,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) accent else c.outlineVariant),
    ) { Column(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 6.dp), Arrangement.Center, Alignment.CenterHorizontally, content) }
}

@Composable
internal fun gradeColor(g: Grade): Color = when {
    g.rises -> Color(0xFF178A55)
    g == Grade.BEST -> BoardColors.advice
    g == Grade.FINE -> MaterialTheme.colorScheme.onSurfaceVariant
    g == Grade.INACCURACY -> Color(0xFFB7791F)
    else -> MaterialTheme.colorScheme.error
}

@Composable
internal fun GradeBadge(g: Grade) {
    val c = gradeColor(g)
    Text(g.label, Modifier.clip(CircleShape).background(c.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 3.dp),
        color = c, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
}

private val FULL = mapOf(PieceType.CHARIOT to 2, PieceType.CANNON to 2, PieceType.HORSE to 2, PieceType.ELEPHANT to 2, PieceType.GUARD to 2, PieceType.SOLDIER to 5)

/** 한쪽의 점수와 잡은 말. 둘 차례인 쪽이 또렷하다. */
@Composable
internal fun PlayerStrip(board: Board, side: Side, active: Boolean, status: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).alpha(if (active) 1f else 0.5f), verticalAlignment = Alignment.CenterVertically) {
            PieceIcon(Piece(side, PieceType.KING), Modifier.size(24.dp))
            val pts = board.points(side).let { if (side == Side.HAN) "${it + HAN_BONUS}" else "$it" }
            Text(pts, Modifier.padding(horizontal = 8.dp).semantics { contentDescription = "${side.label} ${pts}점" + if (active) ", 둘 차례" else "" },
                style = MaterialTheme.typography.labelLarge, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
            val left = board.squaresOf(side.other).groupingBy { board[it]!!.type }.eachCount()
            val taken = FULL.flatMap { (t, n) -> List((n - (left[t] ?: 0)).coerceAtLeast(0)) { t } }
            Row(horizontalArrangement = Arrangement.spacedBy((-7).dp)) { taken.forEach { PieceIcon(Piece(side.other, it), Modifier.requiredSize(22.dp)) } }
        }
        status()
    }
}

/** 승리 확률 막대와, 마지막으로 둔 두 수가 그것을 움직인 정도 */
@Composable
internal fun WinBar(state: UiState, modifier: Modifier = Modifier, height: Dp = 22.dp) {
    val me = state.active.side
    val part by animateFloatAsState(state.win?.toFloat() ?: 0.5f, label = "승리 확률")
    val mine = colorOf(me)
    val rival = colorOf(me.other)
    val text = "승리 확률 ${state.win?.let(Coach::percent) ?: "계산 중"}"
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val base = MaterialTheme.colorScheme.surfaceContainer
        val known = state.win != null
        Box(
            Modifier.weight(1f).height(height).clip(CircleShape).background(base).drawBehind {
                drawRect(rival.copy(alpha = if (known) 0.28f else 0.12f))
                drawRect(mine.copy(alpha = if (known) 1f else 0.25f), size = size.copy(width = size.width * part))
            }.clearAndSetSemantics { contentDescription = text },
            // 막대가 짧으면 글자가 두 색에 걸치므로 반대쪽 끝에 적는다.
            if (known && part < 0.42f) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Text(text, Modifier.padding(horizontal = 10.dp), color = if (known && part >= 0.42f) Color.White else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        listOf("내 수" to state.myShift, "상대 수" to state.rivalShift).forEach { (who, shift) ->
            if (shift != null) {
                Text("  $who ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(shift, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1,
                    color = if (shift.startsWith("+")) Color(0xFF178A55) else if (shift.startsWith("−")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** 마이크 단추를 눌렀을 때 할 일. 처음에는 권한부터 묻는다. */
@Composable
internal fun rememberMic(vm: GameViewModel): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) vm.listen() else vm.micDenied() }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.listen()
        else ask.launch(Manifest.permission.RECORD_AUDIO)
    }
}

/** 누르면 듣는 둥근 마이크. 듣는 동안 목소리 크기만큼 물결이 커진다. */
@Composable
internal fun MicButton(state: UiState, vm: GameViewModel, size: Dp, enabled: Boolean = true) {
    val hearing = state.hearing != null
    val c = MaterialTheme.colorScheme
    val raw = if (hearing) vm.level.collectAsStateWithLifecycle().value else 0f
    val level by animateFloatAsState(raw, label = "목소리")
    val tap = rememberMic(vm)
    Box(contentAlignment = Alignment.Center) {
        FilledIconButton(
            tap, Modifier.drawBehind {
                if (hearing) for (i in 2 downTo 1) drawCircle(c.primary.copy(alpha = 0.16f), this.size.minDimension / 2 * (1f + i * (0.10f + 0.22f * level)))
            }.size(size),
            enabled = enabled && !state.answering, shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.primary, contentColor = c.onPrimary),
        ) { Glyph(if (hearing) R.drawable.ic_stop else R.drawable.ic_mic, if (hearing) "다 말했어요" else "말하기", Modifier.size(size * 0.46f)) }
        if (state.answering) CircularProgressIndicator(Modifier.size(size), color = c.primary, strokeWidth = if (size > 60.dp) 4.dp else 2.dp)
    }
}
