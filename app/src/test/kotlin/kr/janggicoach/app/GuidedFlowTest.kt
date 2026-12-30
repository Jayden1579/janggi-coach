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
        // 급과 단은 하나씩 올리고 내리며, 고른 것은 다음에 켜도 남는다.
        assertEquals("15급", state.config.rank.label)
        repeat(2) { click("한 단계 세게") }; click("한 단계 약하게")
        rule.onNodeWithText("14급").assertExists()
        rule.onNodeWithContentDescription("상대 실력").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(20f) }; rule.waitForIdle()
        rule.onNodeWithText("3단").assertExists(); shot("1_rank")
        rule.runOnUiThread { vm().setConfig(state.config.copy(rank = kr.janggicoach.core.Rank.kyu(14))) }
        val box = (rule.activity.application as JanggiApp).secretBox
        assertEquals("14급", Store(rule.activity, box).config.rank.label)
        rule.activity.getSharedPreferences("janggi", 0).edit().remove("rank").putString("difficulty", "ADVANCED").commit()
        assertEquals("예전 난이도는 비슷한 세기로 옮긴다", "6단", Store(rule.activity, box).config.rank.label)
        click("대국 시작")
        assertEquals("14급", state.active.rank.label)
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
            if (i == 0) {
                until("예상 응수") { state.phase == Phase.AI_THINKING }
                assertNotNull("내가 두면 상대의 예상 응수를 보여 준다", state.reply)
                shot("3_reply")
            }
            until("상대 응수와 다음 추천") { state.phase == Phase.USER_TURN && state.report != null && state.game!!.ply == ply + 2 }
        }
        if (realKey != null) until("AI 해설") { !state.explaining }
        shot("4_guided_later")
        click("수순 보기")
        until("미리보기") { (state.preview?.step ?: 0) >= 2 }
        shot("5_preview")
        click("멈춤"); assertNull(state.preview)

        val ply = state.game!!.ply
        click("무르기")
        assertEquals(ply - 2, state.game!!.ply)
        until("무른 뒤 추천") { state.report != null }

        click("한 수 쉬기")
        shot("6_pass_dialog")
        rule.onAllNodesWithText("한 수 쉬기").onLast().performClick(); rule.waitForIdle()
        until("쉰 뒤") { state.game!!.ply == ply - 1 || state.phase == Phase.REVIEW || state.phase == Phase.USER_TURN && state.game!!.ply == ply }
        assertNull(state.engineError)

        // 나갔다 들어와도 판이 남아 있다.
        val moves = state.game!!.moves
        click("뒤로")
        rule.onNode(hasText("한") and hasClickAction()).performClick(); rule.waitForIdle() // 첫 화면에서 진영을 바꿔도
        click("이어서 하기")
        assertEquals("두던 판의 진영은 그대로여야 한다", kr.janggicoach.core.Side.CHO, state.active.side)
        assertTrue(state.game!!.moves.size >= moves.size)
    }
}
