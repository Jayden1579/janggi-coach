package kr.janggicoach.app

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kr.janggicoach.core.Game
import kr.janggicoach.core.Move
import kr.janggicoach.core.Setup
import kr.janggicoach.core.Side
import kr.janggicoach.core.Sq
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class SoundTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun move(from: String, to: String) = Move(Sq.fromLabel(from), Sq.fromLabel(to))

    @Test fun `말이 놓일 때마다 한 번씩 소리를 낸다`() {
        val heard = ArrayList<Boolean>()
        var g by mutableStateOf(Game.start(cho = Setup.MA_SANG_SANG_MA, han = Setup.MA_SANG_SANG_MA))
        rule.setContent { BoardView(g.board, Side.CHO, g.lastMove, null, emptyList(), emptyList(), emptyList(), true, {}, onLand = { heard += it }) }
        fun play(m: Move) {
            assertTrue("규칙에 맞는 수여야 한다: ${Sq.label(m.from)}→${Sq.label(m.to)}", g.board.isLegal(m, g.turn))
            rule.runOnUiThread { g = g.play(m) }
            rule.waitForIdle()
        }
        assertTrue("처음 판을 펼칠 때는 조용하다", heard.isEmpty())
        play(move("17", "27")); assertEquals(listOf(false), heard)
        play(move("14", "24")); assertEquals(listOf(false, false), heard)
        play(move("10", "11")); assertEquals("상대 차를 잡으면 잡는 소리", listOf(false, false, true), heard)
        val king = g.board.king(g.turn)
        play(Move(king, king)); assertEquals("한수쉼은 말이 움직이지 않는다", 3, heard.size)
        rule.runOnUiThread { g = g.undo(2) }; rule.waitForIdle()
        assertEquals("무르기는 조용하다", 3, heard.size)
    }

    @Test fun `고른 소리를 낸다`() {
        val player = SoundPlayer(rule.activity)
        val pool = shadowOf(player.pool)
        for (s in MoveSound.entries) for (r in listOf(s.place, s.take)) {
            assertFalse(pool.wasResourcePlayed(r))
            pool.notifyResourceLoaded(r, true)
            player.play(s, taking = r == s.take)
            assertTrue("${s.label} 소리가 나야 한다", pool.wasResourcePlayed(r))
        }
        assertEquals(6, MoveSound.entries.sumOf { pool.getResourcePlaybacks(it.place).size + pool.getResourcePlaybacks(it.take).size })
    }

    @Test fun `예전 버전에서 꺼 둔 소리는 업데이트해도 꺼져 있다`() {
        val prefs = rule.activity.getSharedPreferences("janggi", android.content.Context.MODE_PRIVATE)
        val store = Store(rule.activity, KeystoreBox())
        assertTrue("처음에는 켜져 있다", store.settings.soundOn)
        prefs.edit().putString("sound", "OFF").commit()
        assertFalse(store.settings.soundOn)
        prefs.edit().putString("sound", "TAK").commit()
        assertTrue(store.settings.soundOn)
        store.settings = store.settings.copy(soundOn = false)
        assertFalse(store.settings.soundOn)
        assertEquals("꺼도 골라 둔 소리는 기억한다", MoveSound.TAK, store.settings.sound)
    }
}
