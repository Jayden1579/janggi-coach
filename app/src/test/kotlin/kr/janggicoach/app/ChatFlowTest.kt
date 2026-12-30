package kr.janggicoach.app

import androidx.compose.ui.test.*
import kr.janggicoach.core.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class FakeKeyApp : DesktopEngineApp() {
    override val secretBox = object : SecretBox {
        override fun seal(text: String) = "시험"
        override fun open(sealed: String): String = "시험"
    }
}

/** 정해 둔 답을 차례로 돌려주는 가짜 Gemini */
abstract class ScriptedBase : UiFlowBase() {
    protected val replies = java.util.concurrent.ConcurrentLinkedDeque<JSONArray>()
    protected fun say(t: String) { replies += JSONArray().put(JSONObject().put("text", t)) }
    protected fun call(name: String, args: JSONObject = JSONObject()) {
        replies += JSONArray().put(JSONObject().put("functionCall", JSONObject().put("name", name).put("args", args)).put("thoughtSignature", "x"))
    }
    private fun serve(s: Socket) {
        val input = s.getInputStream().buffered()
        fun line(): String { val b = StringBuilder(); while (true) { val c = input.read(); if (c < 0 || c == 10) return b.toString().trim(); b.append(c.toChar()) } }
        line()
        var length = 0
        while (true) { val h = line(); if (h.isEmpty()) break; if (h.startsWith("content-length", true)) length = h.substringAfter(':').trim().toInt() }
        val bytes = ByteArray(length); var n = 0
        while (n < length) n += input.read(bytes, n, length - n).also { if (it < 0) throw IOException("끊김") }
        // 해설 요청(도구 없음)에는 읽을 수 없는 답을 주어 기본 해설로 남게 한다.
        val parts = if (JSONObject(String(bytes)).has("tools")) replies.pollFirst() else JSONArray().put(JSONObject().put("text", "{}"))
        val out = JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("role", "model").put("parts", parts)))).toString().toByteArray()
        s.getOutputStream().run { write("HTTP/1.1 ${if (parts == null) "500 X" else "200 OK"}\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(out); flush() }
    }
    protected fun answered() = until("답") { !state.answering }
    protected fun scripted(test: () -> Unit) {
        val server = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            while (!server.isClosed) try { server.accept().use(::serve) } catch (_: IOException) { }
        }
        try {
            rule.runOnUiThread { vm().apiBaseUrl = "http://127.0.0.1:${server.localPort}"; vm().saveKey("시험") }
            test()
        } finally {
            server.close()
        }
    }
}

/** 가짜 Gemini로 대화가 판을 움직이는지 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(application = FakeKeyApp::class, sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class ChatFlowTest : ScriptedBase() {
    private fun type(q: String) {
        rule.onNode(hasSetTextAction()).performTextInput(q); rule.waitForIdle()
        rule.onNodeWithContentDescription("보내기").performClick(); rule.waitForIdle()
    }
    private fun lastTold() = state.chat.filterIsInstance<ChatItem.Told>().last()

    @Test fun `말로 두고 무르고 판에서 보여 준다`() = scripted {
            click("대국 시작")
            until("분석") { state.analysed || state.report != null }
            click("대화"); assertTrue(state.chatOpen)
            rule.onNodeWithContentDescription("말하기").assertDoesNotExist()

            // 부탁하면 둔다
            type("17 졸을 옆으로 두자")
            until("말로 둔 뒤 다시 내 차례") { !state.answering && state.game!!.ply == 2 && state.phase == Phase.USER_TURN && state.analysed }
            assertEquals(Move.fromLabels("1727"), state.game!!.moves[0])
            val mine = state.chat.filterIsInstance<ChatItem.Moved>().first { it.mine }
            assertNotNull("둔 수에 등급이 붙는다", mine.grade)
            assertTrue(mine.shift!!.contains("%p"))
            assertTrue("상대 수에도 변화가 붙는다", state.chat.filterIsInstance<ChatItem.Moved>().last().let { !it.mine && it.shift!!.contains("%p") })
            rule.onNodeWithContentDescription("승리 확률", substring = true).assertExists()
            rule.onNodeWithText(mine.text).assertDoesNotExist()
            shot("18_chat_play")

            // 판에서 보여 주기만 하면 판은 그대로다
            call("show_line", JSONObject().put("moves", JSONArray(listOf("9787")))); say("판에서 보여 드리겠습니다.")
            type("보여 줘"); answered()
            assertNotNull(state.preview); assertEquals(2, state.game!!.ply)
            rule.runOnUiThread { vm().stopPreview() }

            // 무르기
            type("무를래"); answered()
            assertEquals(0, state.game!!.ply)

            // 답을 기다리는 사이 기권하면 그 답으로 두지 않는다
            until("분석") { state.analysed }
            call("play_move", JSONObject().put("move", "1727")); say("두겠습니다.")
            rule.runOnUiThread { vm().ask("두자"); vm().resign() }
            answered()
            assertEquals(Phase.OVER, state.phase); assertEquals(0, state.game!!.ply)

            // 기권한 뒤에 두자고 해도 두지 않는다
            replies.clear(); call("play_move", JSONObject().put("move", "1727")); say("이미 끝난 대국입니다.")
            rule.runOnUiThread { vm().ask("그래도 두자") }; answered()
            assertEquals(0, state.game!!.ply); assertEquals(Phase.OVER, state.phase)

            // 서버 오류는 대화 칸에 적고 계속할 수 있다
            replies.clear()
            rule.runOnUiThread { vm().ask("왜 졌어?") }; answered()
            assertTrue(lastTold().failed)
            println("오류 안내: ${lastTold().text}")
    }
}

/** 실제 Gemini와 화면에서 대화하며 둔다. */
@RunWith(RobolectricTestRunner::class)
@Config(application = DesktopEngineApp::class, sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class LiveChatTest : UiFlowBase() {
    private fun ask(q: String) {
        rule.runOnUiThread { vm().ask(q) }
        until("답: $q", 90_000) { !state.answering }
        val a = state.chat.filterIsInstance<ChatItem.Told>().last()
        println("▶ $q\n◀ ${a.text}")
        assertFalse(a.text, a.failed)
    }

    @Test fun `대화로 몇 수 둔다`() {
        assumeTrue("키 파일이 없어 건너뜀", realKey != null)
        rule.runOnUiThread { vm().saveKey("시험") }
        click("대국 시작")
        until("추천") { state.report != null && !state.explaining }
        click("대화")
        shot("19_live_start")
        val best = state.report!!.best
        ask("왜 그렇게 둬야 해?")
        shot("20_live_why")
        assertEquals(0, state.game!!.ply)
        ask("그다음 수는 뭐야?")
        assertEquals("질문만으로는 두지 않는다", 0, state.game!!.ply)
        ask("좋아, 처음 추천한 수로 두자")
        assertEquals("부탁한 수를 둔다", best, state.game!!.moves.first())
        until("다음 추천") { state.phase == Phase.USER_TURN && state.report != null && !state.explaining && state.game!!.ply == 2 }
        shot("21_live_after")
        ask("상대가 방금 왜 그렇게 둔 거야?")
        shot("22_live_rival")
        ask("방금 둔 내 수는 무르고 싶어")
        assertEquals(0, state.game!!.ply)
    }
}

/** 작은 화면에서 실수를 복기하며 실제 Gemini와 나누는 대화 */
@RunWith(RobolectricTestRunner::class)
@Config(application = DesktopEngineApp::class, sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class LiveReviewTest : FixedBoardBase() {
    @Test fun `실수를 두고 까닭을 물은 뒤 말로 물리고 다시 둔다`() {
        assumeTrue("키 파일이 없어 건너뜀", realKey != null)
        rule.runOnUiThread { vm().saveKey("시험") }
        start("3k5/r8/9/4p4/8R/9/4P4/9/3K5/9")
        until("분석") { state.analysed }
        shot("23_small_turn")
        tap("95"); tap("55") // 병이 잡을 수 있는 자리로 차를 옮긴다
        until("복기") { state.phase == Phase.REVIEW && !state.explaining }
        println("평가 ${state.lastGrade} ${state.myShift}")
        shot("24_small_review")
        val bad = Move.fromLabels("9555")
        click("대화")
        rule.onNodeWithText("왜 나빠?").performClick()
        until("까닭", 90_000) { !state.answering }
        println("◀ ${state.chat.filterIsInstance<ChatItem.Told>().last().text}")
        shot("25_small_why")
        assertEquals("질문만으로는 물리지 않는다", Phase.REVIEW, state.phase)
        rule.onNodeWithText("물리고 다시").performClick()
        until("다시 둠", 90_000) { !state.answering }
        println("◀ ${state.chat.filterIsInstance<ChatItem.Told>().last().text}")
        assertTrue("다른 수를 두었다: ${state.game!!.moves}", state.game!!.moves.isNotEmpty() && state.game!!.moves[0] != bad)
        until("평가") { state.lastGrade != null }
        assertFalse("${state.lastGrade}", state.lastGrade!!.needsReview)
        shot("26_small_redo")
    }
}
