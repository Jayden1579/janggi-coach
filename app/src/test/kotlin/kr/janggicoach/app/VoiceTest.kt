package kr.janggicoach.app

import android.Manifest
import android.os.Bundle
import android.speech.SpeechRecognizer
import androidx.compose.ui.test.*
import kr.janggicoach.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSpeechRecognizer

/** 말로만 한 판을 둔다. */
@RunWith(RobolectricTestRunner::class)
@Config(application = FakeKeyApp::class, sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class VoiceFlowTest : ScriptedBase() {
    private val app get() = rule.activity.application as DesktopEngineApp
    private fun hear(vararg texts: String, shot: String? = null) {
        click("말하기")
        assertEquals("", state.hearing)
        rule.runOnUiThread { app.ear.to!!.onText(texts[0].take(4)); app.ear.to!!.onLevel(0.8f) }
        rule.waitForIdle()
        assertEquals("말하는 동안 글자가 써진다", texts[0].take(4), state.hearing)
        shot?.let(::shot)
        rule.runOnUiThread { app.ear.to!!.onDone(texts.toList()) }
        rule.waitForIdle()
        assertNull(state.hearing)
    }

    @Test fun `음성 전용 화면에서 말로 두고 답을 듣는다`() = scripted {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        click("먼저 두고"); click("말로 두기")
        assertTrue(state.settings.voice)
        until("분석") { state.analysed }
        shot("30_voice_start")

        // 두는 말은 앱이 알아듣는다.
        hear("왼쪽 말을 안쪽으로 올려 줘", "왼쪽 마를 안쪽으로 올려 줘", shot = "31_voice_listening")
        assertEquals("들은 말을 바로 보낸다", "왼쪽 말을 안쪽으로 올려 줘", state.chat.filterIsInstance<ChatItem.Asked>().last().text)
        until("상대가 둠") { !state.answering && state.game!!.ply == 2 && state.phase == Phase.USER_TURN && state.analysed }
        assertEquals(Move.fromLabels("2038"), state.game!!.moves[0])
        assertTrue("답과 상대의 수를 읽어 준다: ${app.mouth.said}", app.mouth.said.any { "20 마" in it } && app.mouth.said.any { it.startsWith("상대가 ") && "니다." in it })
        println("읽은 말: ${app.mouth.said}")
        shot("32_voice_rival")

        say("38 마가 지켜 주고 있어 괜찮습니다.")
        hear("지금 위험한 말 있어"); answered()
        shot("33_voice_answer")
        val n = app.mouth.said.size
        click("다시 듣기"); assertEquals(n + 1, app.mouth.said.size)

        // 못 들었을 때와 읽어 주기를 껐을 때
        click("말하기"); rule.runOnUiThread { app.ear.to!!.onFail("잘 못 들었습니다. 다시 말씀해 주세요.") }; rule.waitForIdle()
        rule.onNodeWithText("잘 못 들었습니다. 다시 말씀해 주세요.").assertExists()
        click("읽어 주기 끄기")
        val quiet = app.mouth.said.size
        say("네."); hear("알았어"); answered()
        assertEquals(quiet, app.mouth.said.size)

        // 대화 화면의 마이크도 같은 방식으로 보낸다
        click("글로 대화하기")
        assertFalse(state.settings.voice)
        click("말하기"); rule.runOnUiThread { app.ear.to!!.onText("상대는 뭘 노리"); app.ear.to!!.onLevel(0.5f) }
        shot("34_chat_listening")
        say("큰 위협은 없습니다."); rule.runOnUiThread { app.ear.to!!.onDone(listOf("상대는 뭘 노리고 있어")) }; answered()
        assertEquals("큰 위협은 없습니다.", state.chat.filterIsInstance<ChatItem.Told>().last().text)
        assertEquals("대화 화면에서는 소리 내어 읽지 않는다", quiet, app.mouth.said.size)
        shot("35_chat_after")

        // 듣는 중에 나가면 멈춘다
        click("말하기"); click("뒤로")
        assertNull(state.hearing); assertNull(app.ear.to)
        shot("36_home_saved")
    }
}

/** 휴대폰의 음성 인식기가 주는 결과를 옮기는 부분 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PhoneEarTest {
    private val got = ArrayList<String>()
    private val listener = object : Ear.Listener {
        override fun onText(text: String) { got += "글 $text" }
        override fun onDone(texts: List<String>) { got += "끝 $texts" }
        override fun onFail(message: String) { got += "실패 $message" }
        override fun onLevel(level: Float) {}
    }
    private fun bundle(vararg t: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(*t)) }
    private fun recognizer() = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    private fun idle() = org.robolectric.shadows.ShadowLooper.idleMainLooper()

    @Test fun `들은 말과 오류를 알려 준다`() {
        val ear = PhoneEar(RuntimeEnvironment.getApplication())
        ear.start(listener); idle()
        recognizer().triggerOnPartialResults(bundle("왼쪽")); recognizer().triggerOnResults(bundle("왼쪽 마", "왼쪽 말"))
        assertEquals(listOf("글 왼쪽", "끝 [왼쪽 마, 왼쪽 말]"), got); got.clear()
        ear.start(listener); idle(); recognizer().triggerOnError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        ear.start(listener); idle(); recognizer().triggerOnPartialResults(bundle("무를래")); recognizer().triggerOnError(SpeechRecognizer.ERROR_NO_MATCH)
        assertTrue(got[0], got[0].contains("잘 못 들었")); assertEquals("들은 데까지는 쓴다", "끝 [무를래]", got.last()); got.clear()
        ear.start(listener); idle(); val r = recognizer(); ear.cancel(); r.triggerOnResults(bundle("늦은 말"))
        assertEquals("취소한 뒤의 결과는 버린다", emptyList<String>(), got)
        assertEquals("52퍼센트, 마이너스 2퍼센트포인트", forEar("52%· −2%p"))
    }
}

abstract class LookBase : UiFlowBase() {
    /** 첫 화면, 대국, 음성 화면을 차례로 찍는다. */
    protected fun look(name: String, side: Side) {
        rule.runOnUiThread { vm().saveKey("시험"); vm().setConfig(GameConfig(side, Difficulty.INTERMEDIATE, LearnMode.GUIDED, Setup.SANG_MA_MA_SANG, Setup.MA_SANG_MA_SANG)) }
        shot("${name}_home")
        click("대국 시작"); until("추천") { state.report != null }; shot("${name}_game")
        click("음성 전용 화면"); shot("${name}_voice")
        click("뒤로"); shot("${name}_home2")
        click("설정"); shot("${name}_settings")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = FakeKeyApp::class, sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class SmallLookTest : LookBase() { @Test fun `작은 화면`() = look("40_small", Side.CHO) }

@RunWith(RobolectricTestRunner::class)
@Config(application = FakeKeyApp::class, sdk = [35], qualifiers = "w800dp-h360dp-land-xhdpi")
class WideLookTest : LookBase() { @Test fun `가로 화면`() = look("41_wide", Side.CHO) }

@RunWith(RobolectricTestRunner::class)
@Config(application = FakeKeyApp::class, sdk = [35], qualifiers = "w411dp-h914dp-night-xhdpi")
class DarkLookTest : LookBase() { @Test fun `어두운 화면에서 한으로`() = look("42_dark", Side.HAN) }
