package kr.janggicoach.app

import androidx.compose.ui.test.*
import kr.janggicoach.core.Sq
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = DesktopEngineApp::class, sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class GuidedFlowTest : UiFlowBase() {
    @Test fun `바로 알려주기 모드로 몇 수 둔다`() {
        if (realKey != null) rule.runOnUiThread { vm().saveKey("시험") }
        shot("1_setup")
        click("대국 시작")
        until("추천") { state.report != null }
        if (realKey != null) {
            until("AI 해설") { !state.explaining }
            println("AI 해설: ${state.explanation}  안내: ${state.coachNote}")
        }
        shot("2_guided_first")
        // 권하는 수는 화살표와 짧은 말로 뜨고, 까닭은 누르면 펼쳐진다.
        assertEquals(Look.MOVE, state.look)
        click("왜?")
        rule.onNodeWithText("이 수의 효과").assertExists()
        shot("2_guided_why")
        click("숨기기"); assertNull(state.toast)
        rule.onNodeWithText("이 수의 효과").assertDoesNotExist()
        repeat(3) { i ->
            val best = state.report!!.best
            val ply = state.game!!.ply
            assertFalse(best.isPass)
            tap(Sq.label(best.from))
            assertTrue(best.to in state.targets)
            if (i == 0) shot("3_selected")
            tap(Sq.label(best.to))
            assertNull("둔 수는 말로 알리지 않는다", state.toast)
            until("상대 응수와 다음 추천") { state.phase == Phase.USER_TURN && state.report != null && state.game!!.ply == ply + 2 }
        }
        if (realKey != null) until("AI 해설") { !state.explaining }
        shot("4_guided_later")
        tray("수순 보기")
        until("미리보기") { (state.preview?.step ?: 0) >= 2 }
        shot("5_preview")
        click("멈춤"); assertNull(state.preview)

        val ply = state.game!!.ply
        tray("무르기")
        assertEquals(ply - 2, state.game!!.ply)
        until("무른 뒤 추천") { state.report != null }

        tray("한 수 쉬기")
        shot("6_pass_dialog")
        rule.onAllNodesWithText("한 수 쉬기").onLast().performClick(); rule.waitForIdle()
        until("쉰 뒤") { state.game!!.ply == ply - 1 || state.phase == Phase.REVIEW || state.phase == Phase.USER_TURN && state.game!!.ply == ply }
        assertNull(state.engineError)

        // 나갔다 들어와도 판이 남아 있다.
        val moves = state.game!!.moves
        click("뒤로")
        click("한") // 첫 화면에서 진영을 바꿔도
        click("이어서 하기")
        assertEquals("두던 판의 진영은 그대로여야 한다", kr.janggicoach.core.Side.CHO, state.active.side)
        assertTrue(state.game!!.moves.size >= moves.size)
    }
}
