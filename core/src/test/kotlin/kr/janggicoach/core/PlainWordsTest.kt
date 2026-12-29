package kr.janggicoach.core

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** 좌표 대신 "왼쪽 마"처럼 말해도 알아듣는지 실제 Gemini로 본다. 한으로 둘 때는 판이 뒤집혀 보인다. */
class PlainWordsTest {
    /** 음성 인식이 비슷한 소리로 잘못 적은 말 */
    private val HEARD = setOf("오른쪽 말을 가운데 쪽으로 올려 줘", "맨 오른쪽 조를 옆으로 밀어 줘", "이십 마를 삼십팔로")

    private fun check(side: Side, vararg cases: Pair<String, Set<String>>) {
        val key = System.getenv("JANGGI_KEY_FILE")?.let { f -> File(f).readLines().let { l -> l[l.indexOfFirst { "유료" in it } + 1].trim() } }
        assumeTrue("키 파일이 없어 건너뜀", key != null)
        val wrong = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        TestSupport.engine(2).use { e ->
            val coach = Coach(e, side)
            var g = Game.start(Setup.MA_SANG_SANG_MA, Setup.MA_SANG_SANG_MA)
            if (side == Side.HAN) g = g.play(Move.fromLabels("5747"))
            val a = coach.analyse(g, 800)
            println("[$side] 추천 ${coach.describe(g, a.best.pv.first()).getString("수")}")
            // 엔진은 하나씩 쓰고, 답을 기다리는 시간만 겹친다.
            cases.map { (q, ok) -> pool.submit {
                val r = CoachChat(coach, Difficulty.BEGINNER).ask(GeminiClient(key!!, CoachModel.LITE), q, ChatScene(g, a), if (q in HEARD) listOf(q) else emptyList())
                val m = (r.actions.singleOrNull() as? ChatAction.Play)?.move?.let { Sq.label(it.from) + Sq.label(it.to) }
                // "?"가 들어 있으면 자리마다 차이가 작을 때 되묻는 것도 맞다.
                val good = if (ok.isEmpty()) r.actions.isEmpty() else m in ok || "?" in ok && r.actions.isEmpty() && "%" in r.text
                println("${if (good) "○" else "✗"} [$side] $q → $m | ${r.text}")
                if (!good) wrong += "$q → $m"
            } }.forEach { it.get() }
            pool.shutdown()
        }
        assertEquals(emptyList<String>(), wrong.toList())
    }

    @Test fun `화면에서 본 좌우를 알려 준다`() {
        val g = Game.start(Setup.MA_SANG_SANG_MA, Setup.MA_SANG_SANG_MA)
        TestSupport.engine(1).use { e ->
            fun ma(side: Side) = Coach(e, side).position(g, null, Difficulty.BEGINNER).getJSONObject("우리_기물_화면_왼쪽부터").getJSONArray("마").toList()
            assertEquals(listOf("우리 20 마", "우리 80 마"), ma(Side.CHO))
            assertEquals("한으로 두면 뒤집혀 보인다", listOf("우리 81 마", "우리 21 마"), ma(Side.HAN))
            assertTrue(Coach(e, Side.CHO).destinations(g, Sq.fromLabel("20")).contains("38로(화면에서 위로 2칸 오른쪽으로 1칸)"))
            assertTrue(Coach(e, Side.HAN).destinations(g, Sq.fromLabel("81")).contains("73으로(화면에서 위로 2칸 오른쪽으로 1칸)"))
        }
    }

    // 초: 화면 왼쪽이 1번 줄, 앞은 줄 번호가 작아지는 쪽
    @Test fun `초로 둘 때`() = check(Side.CHO,
        "왼쪽 마를 올려줘" to setOf("2018", "2038", "?"), "오른쪽 마를 가운데 쪽으로 올려줘" to setOf("8078"),
        "맨 오른쪽 졸을 옆으로 밀어줘" to setOf("9787"), "왼쪽에서 두 번째 졸 한 칸 앞으로" to setOf("3736"),
        "왼쪽 마를 올리면 어때?" to emptySet(), "마를 올려줘" to emptySet(), "왼쪽 차 한 칸 위로" to setOf("1019"),
        "왼쪽 마를 좋은 쪽으로 올려줘" to setOf("2018", "2038"), "오른쪽 말을 가운데 쪽으로 올려 줘" to setOf("8078"), "맨 오른쪽 조를 옆으로 밀어 줘" to setOf("9787"), "이십 마를 삼십팔로" to setOf("2038"))

    // 한: 판이 뒤집혀 화면 왼쪽이 9번 줄, 앞은 줄 번호가 커지는 쪽
    @Test fun `한으로 둘 때`() = check(Side.HAN,
        "왼쪽 마를 올려줘" to setOf("8193", "8173", "?"), "오른쪽 마를 가운데 쪽으로 올려줘" to setOf("2133"),
        "맨 오른쪽 병을 옆으로 밀어줘" to setOf("1424"), "왼쪽에서 두 번째 병 한 칸 앞으로" to setOf("7475"),
        "왼쪽 마를 올리면 어때?" to emptySet(), "마를 올려줘" to emptySet(), "왼쪽 차 한 칸 위로" to setOf("9192"))
}
