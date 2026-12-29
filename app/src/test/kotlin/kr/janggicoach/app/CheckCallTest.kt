package kr.janggicoach.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import kr.janggicoach.core.Board
import kr.janggicoach.core.EndReason
import kr.janggicoach.core.Game
import kr.janggicoach.core.Move
import kr.janggicoach.core.Side
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 정해진 판에서 시작하는 화면 테스트. 앱 객체가 섞이지 않도록 클래스마다 테스트를 하나만 둔다. */
abstract class FixedBoardBase : UiFlowBase() {
    protected fun start(fen: String) = rule.runOnUiThread {
        Store(rule.activity, (rule.activity.application as JanggiApp).secretBox).run {
            saveGame(Game.from(Board.fromFen(fen), Side.CHO))
            activeConfig = GameConfig(side = Side.CHO, mode = LearnMode.PRACTICE)
        }
        vm().resume()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = DesktopEngineApp::class, sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class CheckCallTest : FixedBoardBase() {
    private fun called(): String? = rule.onNodeWithContentDescription("장기판", substring = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
    private fun advance(ms: Long) { rule.mainClock.advanceTimeBy(ms); org.robolectric.shadows.ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS) }

    @Test fun `장군을 부르면 알림이 떴다가 사라지고 외통이면 그 뒤에 결과가 뜬다`() {
        start("4k4/R8/9/9/9/9/8R/9/3K5/9")
        rule.waitForIdle()
        assertNull("판을 열기만 해서는 뜨지 않는다", called())
        rule.mainClock.autoAdvance = false
        tap("97"); tap("91")
        assertEquals(EndReason.CHECKMATE, state.result?.reason)
        assertEquals("상대가 막을 수 없는 수", 1.0, state.win!!, 0.0)
        advance(150)
        assertNull("말이 놓이기 전에는 뜨지 않는다", called())
        advance(400)
        assertEquals("한 진영이 장군을 받음", called())
        rule.onNodeWithText("이겼습니다!").assertDoesNotExist()
        shot("15_check")
        advance(1500)
        assertNull(called())
        rule.onNodeWithText("이겼습니다!").assertExists()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = DesktopEngineApp::class, sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class SoundButtonTest : FixedBoardBase() {
    private fun plays() = org.robolectric.Shadows.shadowOf((rule.activity.application as JanggiApp).sounds.pool).let { p -> MoveSound.entries.sumOf { p.getResourcePlaybacks(it.place).size + p.getResourcePlaybacks(it.take).size } }

    @Test fun `소리 버튼으로 끄면 조용하고 켜면 쓰던 소리가 난다`() {
        start("3k5/9/9/9/9/9/8R/9/3K5/9")
        rule.waitForIdle()
        rule.runOnUiThread { vm().setSound(MoveSound.TTAK) }
        val before = plays()
        rule.onNodeWithContentDescription("소리 끄기").performClick(); rule.waitForIdle()
        assertFalse(state.settings.soundOn)
        assertEquals("끌 때는 소리가 나지 않는다", before, plays())
        shot("16_sound_off")
        val ply = state.game!!.ply
        tap("97"); tap("96")
        until("상대가 둔 뒤") { state.game!!.ply >= ply + 2 && state.phase == Phase.USER_TURN || state.phase == Phase.OVER || state.phase == Phase.REVIEW }
        assertEquals("꺼 두면 말이 움직여도 조용하다", before, plays())
        click("메뉴"); rule.onAllNodesWithText("설정").onFirst().performClick(); rule.waitForIdle()
        rule.onNodeWithText("딱").assertDoesNotExist()
        shot("17_sound_off_settings")
        click("소리 내기")
        assertTrue(state.settings.soundOn)
        assertEquals("켜면 한 번 들려준다", before + 1, plays())
        assertEquals(MoveSound.TTAK, state.settings.sound)
        rule.onNodeWithText("딱").assertExists()
    }
}
