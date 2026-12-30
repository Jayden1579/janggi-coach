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
            vm().setConfig(GameConfig(Side.HAN, Rank.kyu(9), LearnMode.PRACTICE, Setup.MA_SANG_MA_SANG, Setup.MA_SANG_SANG_MA))
        }
        if (realKey != null) rule.runOnUiThread { vm().saveKey("시험") }
        click("대국 시작")
        until("상대 첫 수") { state.phase == Phase.USER_TURN && state.analysed }
        assertNull("먼저 두기 모드에서는 답을 바로 보여 주지 않는다", state.report)
        assertNull("차례가 와도 말이 뜨지 않는다", state.toast)
        shot("7_practice_turn")

        // 단추는 처음부터 보인다. 노림수의 말은 시간이 지나면 사라진다.
        click("상대 노림수는?")
        assertEquals(Look.THREAT, state.look)
        assertNotNull(state.toast)
        assertNotNull("위협이 없어도 상대의 다음 수를 화살표로 보인다", state.threat?.move ?: state.plan)
        println("노림수: ${(state.chat.last() as ChatItem.Told).text}")
        shot("7_threat")
        until("말이 사라짐") { state.toast == null }
        assertEquals(Look.THREAT, state.look)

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
        // 실수를 짚는 말은 고를 때까지 남는다.
        repeat(30) { org.robolectric.shadows.ShadowLooper.idleMainLooper(1000, java.util.concurrent.TimeUnit.MILLISECONDS); rule.mainClock.advanceTimeBy(1000) }
        rule.waitForIdle()
        assertNull(state.toast); assertEquals(Phase.REVIEW, state.phase)
        rule.onNodeWithText("무엇이 문제였나").assertExists()
        rule.onNodeWithContentDescription("숨기기").assertDoesNotExist()
        click("접기"); rule.onNodeWithText("무엇이 문제였나").assertDoesNotExist(); rule.onNodeWithText(state.explanation!!.headline).assertExists()
        click("왜?"); shot("8_review_later")
        click("다시 두기")
        assertEquals(g.ply, state.game!!.ply)

        until("분석") { state.analysed }
        click("어디에 둘까?")
        until("권하는 수") { state.report != null }
        assertEquals(Look.MOVE, state.look)
        shot("9_hint")
        val best = state.report!!.best
        tap(Sq.label(best.from)); tap(Sq.label(best.to))
        until("다음 차례") { state.phase == Phase.USER_TURN && state.game!!.ply == g.ply + 2 }
        val moved = state.chat.filterIsInstance<ChatItem.Moved>().last { it.mine }
        assertTrue("추천한 수는 최선이거나 오른 수다: $moved", moved.grade == Grade.BEST || moved.grade!!.rises)
        assertTrue(moved.shift!!.contains("%p"))
        assertNotNull(state.win)

        assertTrue("상대 예상 수는 처음부터 켜져 있다", state.settings.showRival)
        menu("상대 예상 수 끄기"); assertFalse(state.settings.showRival)
        menu("승리 확률 끄기"); assertFalse(state.settings.showWin)
        rule.onNodeWithContentDescription("승리 확률", substring = true).assertDoesNotExist()
        shot("9_no_win")
        menu("기권"); rule.onAllNodesWithText("기권").onLast().performClick()
        until("결과") { state.phase == Phase.OVER }
        shot("10_result")
        click("판 보기")
        menu("설정")
        shot("11_settings")

        val played = org.robolectric.Shadows.shadowOf((rule.activity.application as JanggiApp).sounds.pool)
        assertTrue("대국 중에 말 놓는 소리가 났다", played.getResourcePlaybacks(MoveSound.REAL.place).size >= 3)
        click("탁")
        assertEquals("고르면 바로 들려준다", 1, played.getResourcePlaybacks(MoveSound.TAK.place).size)
        assertEquals(MoveSound.TAK, state.settings.sound)
        shot("14_sound")
    }
}
