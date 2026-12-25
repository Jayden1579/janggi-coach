package kr.janggicoach.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import kr.janggicoach.core.Board
import kr.janggicoach.core.Game
import kr.janggicoach.core.Move
import kr.janggicoach.core.Setup
import kr.janggicoach.core.Side
import kr.janggicoach.core.Sq
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

/** 엔진 없이 장기판만 그려서 모양을 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35], qualifiers = "w411dp-h1000dp-xxhdpi")
class BoardLookTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun move(from: String, to: String) = Move(Sq.fromLabel(from), Sq.fromLabel(to))

    @Test fun `한자와 한글 말을 그린다`() {
        val g = listOf(move("17", "27"), move("14", "24"), move("20", "38"), move("90", "91").let { move("80", "68") })
            .fold(Game.start(cho = Setup.MA_SANG_SANG_MA, han = Setup.MA_SANG_MA_SANG)) { a, m -> if (a.board.isLegal(m, a.turn)) a.play(m) else a }
        rule.setContent {
            AppTheme {
                Column(Modifier.background(MaterialTheme.colorScheme.background).padding(6.dp)) {
                    BoardView(g.board, Side.CHO, g.lastMove, null, emptyList(), listOf(Sq.fromLabel("57")),
                        listOf(Arrow(move("34", "35"), BoardColors.threat), Arrow(move("91", "97"), BoardColors.threat), Arrow(move("77", "87"), BoardColors.advice), Arrow(move("28", "58"), BoardColors.advice)), true, {}, Modifier.fillMaxWidth())
                    BoardView(g.board, Side.HAN, null, Sq.fromLabel("83"), g.board.let { listOf(Sq.fromLabel("85"), Sq.fromLabel("87")) }, emptyList(),
                        emptyList(), false, {}, Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            }
        }
        shot("0_board")
    }

    private fun shot(name: String): Bitmap {
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(bmp)) }
        File(System.getProperty("shots")!!, "$name.png").apply { parentFile!!.mkdirs() }
            .outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bmp
    }

    @Test fun `장군일 때만 알림을 그린다`() {
        val start = Game.from(Board.fromFen("rnba1abnr/4k4/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/4K4/RNBA1ABNR"), Side.CHO)
        val quiet = start.play(move("57", "47"))
        val game = mutableStateOf(start)
        rule.setContent { BoardView(game.value.board, Side.HAN, game.value.lastMove, null, emptyList(), emptyList(), emptyList(), true, {}, Modifier.fillMaxWidth()) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        fun called() = rule.onNodeWithContentDescription("장기판", substring = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        fun show(g: Game) { rule.runOnUiThread { game.value = g }; rule.waitForIdle(); rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
        show(quiet); repeat(8) { rule.mainClock.advanceTimeBy(100); assertNull("장군이 아니면 뜨지 않는다", called()) }

        // 한의 차가 초의 궁에 장군을 부른다.
        val before = Game.from(Board.fromFen("rnba1ab1r/4k4/1c5c1/p1p3p1p/4n4/r8/P1P3P1P/1C5C1/4K4/RNBA1ABNR"), Side.HAN)
        show(before); rule.mainClock.advanceTimeBy(500)
        assertTrue(before.board.isLegal(move("16", "56"), Side.HAN))
        val check = before.play(move("16", "56"))
        show(check)
        var waited = 0
        while (called() == null) { rule.mainClock.advanceTimeByFrame(); waited += 16; assertTrue("말이 놓이면 곧 떠야 한다", waited < 500) }
        assertTrue("말이 놓이기 전에 떴다: ${waited}ms", waited > 240)
        assertEquals("초 진영이 장군을 받음", called())
        for ((i, t) in listOf(50L, 60L, 140L, 450L, 450L).withIndex()) { rule.mainClock.advanceTimeBy(t); assertNotNull("$i", called()); shot("0_check_$i") }
        // 알림이 끝나기 전에 무르면 바로 사라진다.
        show(before); rule.mainClock.advanceTimeBy(50)
        assertNull(called())
    }

    @Test fun `마와 상의 화살표는 가는 길을 따라 꺾인다`() {
        val board = Board.fromFen("4k4/1B7/9/9/2N6/4r1n2/8r/9/9/1N2K1B2")
        val arrows = listOf("3556", "2038", "2254", "7097", "7664").map { Arrow(Move.fromLabels(it), if (it == "7664") BoardColors.threat else BoardColors.advice) }
        for (a in arrows) assertTrue("${a.move} 규칙에 맞는 수", board.canReach(a.move.from, a.move.to))
        val viewer = mutableStateOf(Side.CHO)
        rule.setContent { BoardView(board, viewer.value, null, null, emptyList(), emptyList(), arrows, true, {}, Modifier.fillMaxWidth()) }
        for (side in Side.entries) {
            rule.runOnUiThread { viewer.value = side }
            val bmp = shot("0_arrows_${side.name.lowercase()}")
            val cell = bmp.width / WIDTH
            fun colored(col: Float, row: Float, want: Color): Boolean {
                val c = if (side == Side.HAN) 8 - col else col
                val r = if (side == Side.HAN) 9 - row else row
                val got = Color(bmp.getPixel(((LEFT + c) * cell).toInt(), ((TOP + r) * cell).toInt()))
                return abs(got.red - want.red) + abs(got.green - want.green) + abs(got.blue - want.blue) < 0.6f
            }
            for (a in arrows) {
                fun c(sq: Int) = Sq.col(sq).toFloat()
                fun r(sq: Int) = Sq.row(sq).toFloat()
                val corner = a.move.path.first()
                assertTrue("${side.label}: ${a.move.uci} 화살표가 꺾이는 자리를 지난다", colored(c(corner), r(corner), a.color))
                val (from, to) = a.move
                assertFalse("${side.label}: ${a.move.uci} 곧장 가로지르지 않는다", colored(c(from) + (c(to) - c(from)) * .4f, r(from) + (r(to) - r(from)) * .4f, a.color))
            }
        }
    }
}
