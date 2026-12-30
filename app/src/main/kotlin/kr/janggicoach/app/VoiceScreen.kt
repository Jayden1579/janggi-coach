package kr.janggicoach.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min

/** 화면에 띄울 한마디. [small]은 그 위에 작게 붙는 말 */
internal data class Caption(val text: String, val small: String? = null)

internal fun captionOf(state: UiState): Caption {
    state.engineError?.let { return Caption("엔진 오류: $it") }
    state.hearing?.let { return Caption(it, "듣는 중") }
    state.earNote?.let { return Caption(it) }
    val chat = state.chat
    val asked = (chat.lastOrNull { it is ChatItem.Asked } as? ChatItem.Asked)?.text?.let { "“$it”" }
    // 둔 수는 판에 보이므로 말로 되풀이하지 않는다.
    return when (val last = chat.lastOrNull { it !is ChatItem.Asked }) {
        is ChatItem.Told -> Caption(last.text.orEmpty(), asked)
        is ChatItem.Coached -> Caption(last.explanation.headline, if (state.phase == Phase.REVIEW) state.lastGrade?.label else null)
        is ChatItem.Moved -> Caption("", state.lastGrade?.label)
        is ChatItem.Notice -> Caption(last.text)
        else -> Caption("")
    }
}

/** 판과 한마디, 큰 마이크만 있는 음성 전용 화면 */
@Composable
internal fun VoiceBody(state: UiState, vm: GameViewModel, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth > maxHeight) {
            val w = min(maxWidth * 0.55f, (maxHeight - 40.dp) * BOARD_RATIO)
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), Arrangement.spacedBy(16.dp)) {
                Column(Modifier.width(w)) {
                    if (state.settings.showWin) WinBar(state, Modifier.padding(vertical = 6.dp))
                    TheBoard(state, vm, Modifier.fillMaxWidth())
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Words(state, Modifier.weight(1f))
                    Talk(state, vm)
                }
            }
        } else {
            val w = min(maxWidth, (maxHeight - 290.dp).coerceAtLeast(220.dp) * BOARD_RATIO)
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (state.settings.showWin) WinBar(state, Modifier.padding(horizontal = 10.dp).padding(bottom = 8.dp))
                Column(Modifier.width(w)) { TheBoard(state, vm, Modifier.fillMaxWidth()) }
                Words(state, Modifier.weight(1f))
                Talk(state, vm)
            }
        }
    }
}

@Composable
private fun Words(state: UiState, modifier: Modifier) {
    val c = captionOf(state)
    val scroll = rememberScrollState()
    LaunchedEffect(c.text) { scroll.scrollTo(0) }
    Box(modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp), Alignment.Center) {
        Column(Modifier.verticalScroll(scroll).semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally) {
            val grade = state.lastGrade?.takeIf { it.label == c.small }
            if (grade != null) GradeBadge(grade)
            else c.small?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
            Text(c.text, Modifier.padding(top = 4.dp), style = if (c.text.length < 45) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                color = if (state.hearing != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun Talk(state: UiState, vm: GameViewModel) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 26.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        val review = state.phase == Phase.REVIEW
        Side(R.drawable.ic_undo, if (review) "다시 두기" else "무르기", vm.canUndo, vm::undo)
        MicButton(state, vm, 84.dp)
        if (review) Side(R.drawable.ic_check, "그대로", true, vm::keepMove)
        else Side(R.drawable.ic_hint, "어디에 둘까?", state.phase == Phase.USER_TURN) { vm.advise(Look.MOVE) }
    }
}

@Composable
private fun Side(icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(onClick, Modifier.size(50.dp), enabled, CircleShape, IconButtonDefaults.filledIconButtonColors(containerColor = c.secondaryContainer, contentColor = c.onSecondaryContainer)) { Glyph(icon, label) }
        Text(label, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.4f))
    }
}
