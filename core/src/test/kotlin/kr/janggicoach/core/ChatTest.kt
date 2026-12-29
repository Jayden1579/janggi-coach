package kr.janggicoach.core

import com.sun.net.httpserver.HttpServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress

class GradeTest {
    private fun grade(before: Int, after: Int, previous: Int? = null, best: Boolean = false) =
        Coach.grade(Shift(before / 100.0, after / 100.0, previous?.div(100.0)), best)

    @Test fun `떨어진 만큼과 오른 만큼으로 등급을 매긴다`() {
        assertEquals(Grade.BEST, grade(55, 55, best = true))
        assertEquals("조금 떨어지면 좋은 수가 아니라 무난한 수", Grade.FINE, grade(55, 53))
        assertEquals(Grade.INACCURACY, grade(55, 50))
        assertEquals(Grade.MISTAKE, grade(55, 43))
        assertEquals(Grade.BLUNDER, grade(55, 30))
        assertEquals("상대 실수로 60%가 된 판을 지킴", Grade.GOOD, grade(60, 59, 54))
        assertEquals(Grade.CHANCE, grade(68, 67, 55))
        assertEquals(Grade.DECISIVE, grade(80, 80, 55, best = true))
        assertEquals("더 깊이 보니 좋은 수였음", Grade.GOOD, grade(50, 55))
        assertEquals("기회가 왔어도 크게 놓치면 악수", Grade.BLUNDER, grade(90, 65, 55))
        assertEquals("상대가 잘 둔 뒤에 지키면 무난한 수", Grade.FINE, grade(45, 44, 55))
        assertTrue(Grade.entries.filter { it.rises } == listOf(Grade.DECISIVE, Grade.CHANCE, Grade.GOOD))
        assertTrue(Grade.entries.filter { it.needsReview } == listOf(Grade.MISTAKE, Grade.BLUNDER))
    }

    @Test fun `확률은 보이는 숫자끼리 뺀다`() {
        assertEquals("−1%p", Coach.change(0.546, 0.544)); assertEquals("0%p", Coach.change(0.544, 0.536)); assertEquals("+13%p", Coach.change(.55, .68))
        assertEquals("99%", Coach.percent(.9999)); assertEquals("100%", Coach.percent(1.0)); assertEquals("1%", Coach.percent(.0001))
    }

    @Test fun `지어낸 수와 확률을 잡아낸다`() {
        val facts = """{"수":"우리 28 마가 47로 이동","승리_확률":"54%","x":"우리 28 차가 상대 58 포를 잡음","y":"우리 67 졸"}"""
        assertEquals(emptyList<String>(), FactGuard.chatViolations(facts, "28 마를 47로 두면 54%입니다."))
        assertEquals(listOf("28 마→58"), FactGuard.chatViolations(facts, "28 마를 58로 두세요."))
        assertEquals(listOf("60%"), FactGuard.chatViolations(facts, "승리 확률은 60%입니다."))
        assertEquals(emptyList<String>(), FactGuard.chatViolations(facts, "28 차로 상대 58 포를 잡으세요."))
        assertEquals(listOf("28 차→67"), FactGuard.chatViolations(facts, "28 차로 우리 67 졸을 잡으세요."))
    }
}

/** 정해 둔 답을 차례로 돌려주는 가짜 Gemini */
private class FakeGemini(vararg replies: JSONArray) : AutoCloseable {
    val requests = ArrayList<JSONObject>()
    private val left = ArrayDeque(replies.toList())
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            requests += JSONObject(x.requestBody.bufferedReader().readText())
            val out = JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("role", "model").put("parts", left.removeFirst())))).toString().toByteArray()
            x.sendResponseHeaders(200, out.size.toLong()); x.responseBody.use { it.write(out) }
        }
        start()
    }
    val client = GeminiClient("시험", CoachModel.STANDARD, "http://127.0.0.1:${server.address.port}")
    override fun close() = server.stop(0)
}

class RetryTest {
    private fun ask(waits: List<Long>, vararg replies: Pair<Int, String>): Pair<Result<JSONObject>, Int> {
        var n = 0
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            x.requestBody.readBytes()
            val (code, text) = replies[minOf(n++, replies.size - 1)]
            val out = text.toByteArray()
            x.sendResponseHeaders(code, out.size.toLong()); x.responseBody.use { it.write(out) }
        }
        server.start()
        return try { runCatching { GeminiClient("시험", CoachModel.STANDARD, "http://127.0.0.1:${server.address.port}", waits).generate(JSONObject()) } to n } finally { server.stop(0) }
    }

    @Test fun `1분 한도에 걸리면 기다렸다가 다시 보낸다`() {
        val busy = 429 to """{"error":{"message":"GenerateRequestsPerMinutePerProject","details":[{"retryDelay":"0.2s"}]}}"""
        val started = System.nanoTime()
        ask(listOf(1, 1), busy, 200 to "{}").let { (r, n) -> assertTrue(r.isSuccess); assertEquals(2, n) }
        assertTrue("서버가 알려 준 시간만큼 쉰다", System.nanoTime() - started > 200_000_000)
        ask(listOf(1, 1), busy).let { (r, n) -> assertTrue(r.exceptionOrNull()!!.message!!.contains("1분")); assertEquals(3, n) }
        ask(listOf(1, 1), 429 to "GenerateRequestsPerDayPerProject").let { (r, n) -> assertTrue(r.exceptionOrNull()!!.message!!.contains("오늘")); assertEquals("하루 한도는 다시 보내지 않는다", 1, n) }
        ask(listOf(1, 1), 429 to "Your project has exceeded its monthly spending cap.").let { (r, n) -> assertTrue(r.exceptionOrNull()!!.message!!.contains("이번 달")); assertEquals(1, n) }
    }
}

class ChatTest {
    private fun say(t: String) = JSONArray().put(JSONObject().put("text", t))
    private fun call(name: String, args: JSONObject = JSONObject()) =
        JSONArray().put(JSONObject().put("functionCall", JSONObject().put("name", name).put("args", args).put("id", "c-$name")).put("thoughtSignature", "서명"))
    private fun moves(vararg m: String) = JSONObject().put("moves", JSONArray(m.toList()))
    private fun result(r: JSONObject): Any = r.getJSONArray("contents").let { it.getJSONObject(it.length() - 1) }.getJSONArray("parts").getJSONObject(0).getJSONObject("functionResponse").getJSONObject("response").get("result")

    @Test fun `엔진에 물어보고 부탁받은 수만 둔다`() {
        TestSupport.engine(2).use { e ->
            val coach = Coach(e, Side.CHO)
            val g = Game.start(Setup.MA_SANG_SANG_MA, Setup.MA_SANG_SANG_MA)
            val a = coach.analyse(g, 400)
            val chat = CoachChat(coach, Difficulty.BEGINNER)
            var checks = 0
            FakeGemini(
                call("look_ahead", moves("1727")), say("17 졸을 27로 옮기면 됩니다."),
                say("90 차를 55로 두세요."), say("17 졸을 27로 두세요."),
                say("99%로 이깁니다."), say("98%로 이깁니다."),
                call("play_move", JSONObject().put("move", "1755")), call("play_move", JSONObject().put("move", "1727")), say("네, 두겠습니다."),
                call("show_line", moves("1727", "1424")), say("판에서 보여 드리겠습니다."),
                say("화면으로 수순을 보여 드릴게요."), say("17 졸을 27로 두는 수가 좋습니다."),
                say("네, 17 졸을 27로 두겠습니다."), call("play_move", JSONObject().put("move", "1727")), say("네, 17 졸을 27로 두겠습니다."),
            ).use { f ->
                assertEquals("17 졸을 27로 옮기면 됩니다.", chat.ask(f.client, "17 졸을 옆으로 두면?", ChatScene(g, a), onCheck = { checks++ }).text)
                assertEquals(1, checks)
                val r = result(f.requests[1]) as JSONObject
                assertTrue(r.toString(), r.getString("평가").isNotBlank() && r.getString("이_수순_뒤_승리_확률").endsWith("%") && r.getJSONArray("그다음_가장_좋은_수순").length() >= 2)
                assertEquals("상대", r.getString("그다음_차례"))
                val sent = f.requests[1].getJSONArray("contents")
                assertEquals("서명까지 받은 그대로 돌려보낸다", "서명", sent.getJSONObject(1).getJSONArray("parts").getJSONObject(0).getString("thoughtSignature"))
                assertEquals("c-look_ahead", sent.getJSONObject(2).getJSONArray("parts").getJSONObject(0).getJSONObject("functionResponse").getString("id"))

                assertEquals("지어낸 수는 다시 시켜 고친다", "17 졸을 27로 두세요.", chat.ask(f.client, "뭐 둘까?", ChatScene(g, a)).text)
                val twice = chat.ask(f.client, "이길까?", ChatScene(g, a))
                assertFalse("두 번 틀리면 보여 주지 않는다", "%" in twice.text)

                val play = chat.ask(f.client, "그 수로 두자", ChatScene(g, a))
                assertEquals(listOf(ChatAction.Play(Move.fromLabels("1727"))), play.actions)
                assertTrue("못 두는 수는 까닭을 알려 준다", (result(f.requests[7]) as String).contains("갈 수 없음"))
                assertFalse("틀린 답은 대화에 남기지 않는다", f.requests.last().toString().contains("99%로"))
                assertEquals(2, chat.ask(f.client, "보여 줘", ChatScene(g, a)).show.size)
                assertEquals("보여 준다고 말만 하면 다시 시킨다", "17 졸을 27로 두는 수가 좋습니다.", chat.ask(f.client, "그다음은?", ChatScene(g, a)).text)
                assertEquals("둔다고 말만 하면 실제로 두게 한다", 1, chat.ask(f.client, "그렇게 두자", ChatScene(g, a)).actions.size)
            }
        }
    }

    @Test fun `갈 자리의 확률 차이가 작으면 묻고 크면 둔다`() {
        TestSupport.engine(2).use { e ->
            val coach = Coach(e, Side.CHO)
            fun pick(from: String, vararg to: String) = call("choose_square", JSONObject().put("from", from).put("to", JSONArray(to.toList())))
            fun play(m: String) = call("play_move", JSONObject().put("move", m))
            val even = Game.start(Setup.MA_SANG_SANG_MA, Setup.MA_SANG_SANG_MA)
            FakeGemini(pick("37", "27", "47"), play("3747"), say("어디로 옮길까요?")).use { f ->
                val r = CoachChat(coach, Difficulty.BEGINNER).ask(f.client, "저 졸 좀 부탁해", ChatScene(even, coach.analyse(even, 400)))
                println(result(f.requests[1]))
                assertTrue((result(f.requests[1]) as JSONObject).getString("결정").contains("묻는다"))
                assertTrue("물어야 할 때는 두지 못하게 막는다", (result(f.requests[2]) as String).contains("물어야"))
                assertEquals(emptyList<ChatAction>(), r.actions)
            }
            // 55로 가면 병에게 차가 잡힌다.
            val sharp = Game.from(Board.fromFen("3k5/r8/9/4p4/8R/9/4P4/9/3K5/9"), Side.CHO)
            val trusted = call("choose_square", JSONObject().put("from", "37").put("to", JSONArray(listOf("27", "47"))).put("best", true))
            FakeGemini(trusted, play("3747"), say("두겠습니다.")).use { f ->
                val r = CoachChat(coach, Difficulty.BEGINNER).ask(f.client, "저 졸 좀 부탁해", ChatScene(even, coach.analyse(even, 400)))
                assertEquals("맡기면 차이가 작아도 둔다", 1, r.actions.size)
            }
            FakeGemini(pick("95", "55", "85"), play("9585"), say("두겠습니다.")).use { f ->
                val r = CoachChat(coach, Difficulty.BEGINNER).ask(f.client, "네가 골라 봐", ChatScene(sharp, coach.analyse(sharp, 400)))
                assertTrue((result(f.requests[1]) as JSONObject).getString("결정").contains("묻지 말고"))
                assertEquals(listOf(ChatAction.Play(Move.fromLabels("9585"))), r.actions)
            }
        }
    }

    @Test fun `무르고 다른 수를 두는 일과 빠진 상대 차례`() {
        TestSupport.engine(2).use { e ->
            val coach = Coach(e, Side.CHO)
            val start = Game.start(Setup.MA_SANG_SANG_MA, Setup.MA_SANG_SANG_MA)
            val g = start.play(Move.fromLabels("1727")).play(Move.fromLabels("1424"))
            FakeGemini(call("take_back"), call("play_move", JSONObject().put("move", "9787")), say("무르고 새로 두겠습니다."),
                call("take_back"), say("무를 수 없습니다."), call("keep_move"), say("그대로 두겠습니다.")).use { f ->
                val chat = CoachChat(coach, Difficulty.BEGINNER)
                assertEquals(listOf(ChatAction.Undo, ChatAction.Play(Move.fromLabels("9787"))), chat.ask(f.client, "무르고 더 나은 수로 두자", ChatScene(g, null, undone = start)).actions)
                assertEquals(emptyList<ChatAction>(), chat.ask(f.client, "처음으로 돌아가자", ChatScene(start, null)).actions)
                assertEquals(listOf(ChatAction.Keep), chat.ask(f.client, "난 이게 마음에 들어", ChatScene(start, null, reviewing = true)).actions)
            }
            FakeGemini(call("play_move", JSONObject().put("move", "1727")), say("끝난 대국입니다.")).use { f ->
                assertEquals("기권한 판에는 두지 않는다", emptyList<ChatAction>(), CoachChat(coach, Difficulty.BEGINNER).ask(f.client, "두자", ChatScene(start, null, over = true)).actions)
            }
            val l = coach.lookAhead(start, listOf(Move.fromLabels("1727"), Move.fromLabels("9787")), null, Difficulty.BEGINNER, 300)
            val told = l.facts.getJSONArray("가정한_수순")
            assertEquals("상대 수를 채워 넣는다", 3, told.length())
            assertEquals("상대", told.getJSONObject(1).getString("둔_쪽"))
            assertTrue(coach.whyNot(start, Move.fromLabels("1424"))!!.contains("차례"))
            assertNull(coach.whyNot(start, Move.fromLabels("1727")))
        }
    }

    /** 실제 Gemini와 이어지는 대화. 답은 눈으로 살펴본다. */
    @Test fun `실제 대화`() {
        val key = System.getenv("JANGGI_KEY_FILE")?.let { f -> File(f).readLines().let { l -> l[l.indexOfFirst { "유료" in it } + 1].trim() } }
        assumeTrue("키 파일이 없어 건너뜀", key != null)
        TestSupport.engine(2).use { e ->
            val coach = Coach(e, Side.CHO)
            val opp = Opponent(e, kotlin.random.Random(3))
            var g = Game.start(Setup.MA_SANG_SANG_MA, Setup.MA_SANG_MA_SANG)
            repeat(3) { g = g.play(coach.analyse(g, 300).best.pv.first()); g = g.play(opp.chooseMove(g, Difficulty.BEGINNER)) }
            val a = coach.analyse(g, 1200)
            val chat = CoachChat(coach, Difficulty.BEGINNER)
            val client = GeminiClient(key!!, CoachModel.LITE)
            val scene = ChatScene(g, a, JSONObject().put("상태", "사용자가 둘 차례"), undone = g.undo(2))
            println("추천 ${coach.describe(g, a.best.pv.first())}")
            fun ask(q: String): ChatReply {
                var checks = 0
                val t0 = System.nanoTime()
                val r = chat.ask(client, q, scene, onCheck = { checks++ })
                println("▶ $q\n◀ ${r.text}\n   [${(System.nanoTime() - t0) / 1_000_000}ms, 엔진 확인 ${checks}번, 동작 ${r.actions}, 보여 줄 수 ${r.show.size}]")
                return r
            }
            assertEquals("질문에는 두지 않는다", emptyList<ChatAction>(), ask("지금 어디에 두는 게 좋아?").actions)
            assertEquals(emptyList<ChatAction>(), ask("왜 그렇게 둬야 하는데?").actions)
            assertEquals(emptyList<ChatAction>(), ask("그럼 그 다음 수는 뭐야?").actions)
            assertEquals(emptyList<ChatAction>(), ask("그거 말고 궁 앞에 있는 졸을 한 칸 앞으로 밀면 어때?").actions)
            ask("그 수순을 판에서 보여줘")
            assertEquals("부탁하면 추천 수를 둔다", listOf(ChatAction.Play(a.best.pv.first())), ask("알았어. 네가 처음에 추천한 수로 두자").actions)
        }
    }
}
