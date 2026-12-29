package kr.janggicoach.app

import androidx.compose.ui.test.*
import kr.janggicoach.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = DesktopEngineApp::class, sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class PracticeFlowTest : UiFlowBase() {
    @Test fun `한으로 먼저 두고 배우기 모드에서 실수를 짚어 준다`() {
        rule.runOnUiThread {
            vm().setConfig(GameConfig(Side.HAN, Difficulty.ELEMENTARY, LearnMode.PRACTICE, Setup.MA_SANG_MA_SANG, Setup.MA_SANG_SANG_MA))
        }
        if (realKey != null) rule.runOnUiThread { vm().saveKey("시험") }
        click("대국 시작")
        until("상대 첫 수") { state.phase == Phase.USER_TURN && state.analysed }
        assertNull("먼저 두기 모드에서는 답을 바로 보여 주지 않는다", state.report)
        shot("7_practice_turn")

        // 앱의 기준으로도 악수인 수를 찾아 일부러 둔다. 마땅한 악수가 없는 국면이면 좋은 수로 넘긴다.
        val (g, bad) = UciEngine(listOf(System.getProperty("engine.exe")!!), mapOf("EvalFile" to System.getProperty("engine.nnue")!!.replace('\\', '/'))).use { e ->
            var found: Pair<Game, Move>? = null
            while (found == null) {
                val g = state.game!!
                assertTrue("여러 수를 두어도 악수가 나올 국면이 없었다", g.ply < 12)
                val lines = e.search(SearchRequest(g.startFen, g.moves, multiPv = 60, moveTimeMs = 1000)).lines
                val worst = lines.map { it.pv.first() }.filter { !it.isPass }.takeLast(6).reversed().firstOrNull { m ->
                    val reply = e.search(SearchRequest(g.startFen, g.moves + m, moveTimeMs = 600)).lines.first().score
                    Coach.grade(lines.first().score, reply.negated()) == Grade.BLUNDER
                }
                if (worst != null) { found = g to worst; break }
                val best = lines.first().pv.first()
                tap(Sq.label(best.from)); tap(Sq.label(best.to))
                until("다음 차례") { state.phase == Phase.USER_TURN && state.game!!.ply == g.ply + 2 && state.analysed }
            }
            found!!
        }
        println("일부러 둔 악수: ${Sq.label(bad.from)}→${Sq.label(bad.to)}")
        tap(Sq.label(bad.from)); tap(Sq.label(bad.to))
        until("복기") { state.phase == Phase.REVIEW }
        assertTrue(state.lastGrade!!.needsReview)
        if (realKey != null) until("AI 해설") { !state.explaining }
        println("복기: ${state.explanation}")
        shot("8_review")
        click("다시 두기")
        assertEquals(g.ply, state.game!!.ply)

        until("분석") { state.analysed }
        click("힌트")
        until("힌트") { state.report != null }
        shot("9_hint")
        val best = state.report!!.best
        tap(Sq.label(best.from)); tap(Sq.label(best.to))
        until("다음 차례") { state.phase == Phase.USER_TURN && state.game!!.ply == g.ply + 2 }
        val moved = state.chat.filterIsInstance<ChatItem.Moved>().last { it.mine }
        assertTrue("추천한 수는 최선이거나 오른 수다: $moved", moved.grade == Grade.BEST || moved.grade!!.rises)
        assertTrue(moved.shift!!.contains("%p"))
        assertNotNull(state.win)

        click("메뉴"); rule.onAllNodesWithText("기권").onFirst().performClick()
        rule.waitForIdle(); rule.onAllNodesWithText("기권").onLast().performClick()
        until("결과") { state.phase == Phase.OVER }
        shot("10_result")
        click("판 보기")
        click("메뉴"); rule.onAllNodesWithText("설정").onFirst().performClick(); rule.waitForIdle()
        shot("11_settings")

        val played = org.robolectric.Shadows.shadowOf((rule.activity.application as JanggiApp).sounds.pool)
        assertTrue("대국 중에 말 놓는 소리가 났다", played.getResourcePlaybacks(MoveSound.REAL.place).size >= 3)
        click("탁")
        assertEquals("고르면 바로 들려준다", 1, played.getResourcePlaybacks(MoveSound.TAK.place).size)
        assertEquals(MoveSound.TAK, state.settings.sound)
        shot("14_sound")
    }
}
