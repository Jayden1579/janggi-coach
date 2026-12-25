package kr.janggicoach.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import kr.janggicoach.core.Game
import kr.janggicoach.core.Move
import kr.janggicoach.core.Setup
import kr.janggicoach.core.Side
import kr.janggicoach.core.Sq
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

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
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(bmp)) }
        File(System.getProperty("shots")!!, "0_board.png").apply { parentFile!!.mkdirs() }
            .outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
