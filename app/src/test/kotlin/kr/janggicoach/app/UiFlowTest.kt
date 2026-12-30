package kr.janggicoach.app

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kr.janggicoach.core.Sq
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 테스트용 앱: 엔진만 윈도우용으로 바꾸고 나머지는 실제 앱과 같다. */
open class DesktopEngineApp : JanggiApp() {
    /** 파일로 받은 실제 키를 그대로 돌려준다. 키가 없으면 기본 해설 경로를 시험한다. */
    override val secretBox = object : SecretBox {
        override fun seal(text: String) = "시험"
        override fun open(sealed: String): String? = realKey
    }

    override val ear = FakeEar()

    override fun createEngines() = Engines(File(System.getProperty("engine.exe")!!), File(System.getProperty("engine.nnue")!!))
}

/** 시험이 시키는 대로 들은 척한다. */
class FakeEar : Ear {
    var to: Ear.Listener? = null
    override var available = true
    override fun start(to: Ear.Listener) { this.to = to }
    override fun finish() {}
    override fun cancel() { to = null }
}

val realKey: String? = System.getenv("JANGGI_KEY_FILE")?.let { f ->
    val l = File(f).readLines(); l[l.indexOfFirst { "유료" in it } + 1].trim()
}

abstract class UiFlowBase {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    protected fun vm(): GameViewModel = androidx.lifecycle.ViewModelProvider(rule.activity)[GameViewModel::class.java]
    protected val state get() = vm().state.value

    protected fun shot(name: String) {
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(bmp)) }
        val f = File(System.getProperty("shots")!!, "$name.png").apply { parentFile!!.mkdirs() }
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    protected fun until(what: String, ms: Long = 40_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) {
            assertTrue("시간 초과: $what (상태 ${state.phase}, ${state.game?.ply}수, 평가 ${state.lastGrade}, 선택 ${state.selected}, 업데이트 ${state.update}, 오류 ${state.engineError})", System.currentTimeMillis() < end)
            org.robolectric.shadows.ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)
            rule.mainClock.advanceTimeBy(50)
            Thread.sleep(20)
        }
        rule.waitForIdle()
    }

    /** 화면의 장기판에서 실제 좌표를 눌러 둔다. */
    protected fun tap(label: String) {
        val node = rule.onNodeWithContentDescription("장기판", substring = true)
        val w = node.fetchSemanticsNode().size.width
        val cell = w / WIDTH
        var c = Sq.col(Sq.fromLabel(label)); var r = Sq.row(Sq.fromLabel(label))
        if (state.active.side == kr.janggicoach.core.Side.HAN) { c = 8 - c; r = 9 - r }
        node.performTouchInput { click(Offset((LEFT + c) * cell, (TOP + r) * cell)) }
        rule.waitForIdle()
    }

    /** 숨어 있는 단추를 꺼내서 누른다. */
    protected fun tray(text: String) { click("코치"); click(text) }
    protected fun menu(text: String) { click("메뉴"); rule.onAllNodesWithText(text).onLast().performClick(); rule.waitForIdle() }

    protected fun click(text: String) { rule.onNode((hasText(text, substring = true) or hasContentDescription(text, substring = true)) and hasClickAction()).performScrollToIfPossible().performClick(); rule.waitForIdle() }
    private fun SemanticsNodeInteraction.performScrollToIfPossible() = try { performScrollTo() } catch (e: AssertionError) { this }
}
