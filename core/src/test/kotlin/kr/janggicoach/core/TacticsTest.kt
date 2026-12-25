package kr.janggicoach.core

import org.junit.Assert.*
import org.junit.Test

class TacticsTest {
    private fun b(s: String) = TestSupport.board(s)
    private val t = Tactics(Side.CHO)
    private fun kinds(b: Board, m: String) = t.effects(b, Move.fromLabels(m)).also { l -> println("$m: " + l.joinToString(" / ") { it.text }) }.map { it.kind }

    @Test fun `조사는 받침에 맞춘다`() {
        assertEquals("57 졸을", Josa.eul("57 졸")); assertEquals("48 마가", Josa.i("48 마"))
        assertEquals("48로", Josa.ro("48")); assertEquals("53으로", Josa.ro("53")); assertEquals("51로", Josa.ro("51"))
    }

    @Test fun `교환 계산은 되잡히는 것까지 본다`() {
        val free = b("59K 52k 55P 53r")
        assertEquals(2, t.exchange(free, Sq.fromLabel("55"), Side.HAN))
        val guarded = b("59K 42k 55P 45P 53r")
        assertEquals(0, t.exchange(guarded, Sq.fromLabel("55"), Side.HAN))
    }

    @Test fun `마로 중앙 졸을 지킨다`() {
        // 한 포(53)가 다리(55 병)를 넘어 57 졸을 노린다.
        val pos = b("50K 41k 53c 55p 57P 30N 10R")
        assertEquals(listOf("57"), t.hanging(pos, Side.CHO).map { Sq.label(it.sq) })
        val f = t.effects(pos, Move.fromLabels("3049"))
        println(f.joinToString("\n") { it.text })
        val block = kinds(pos, "3048")
        assertTrue(FactKind.DEFEND !in block || t.hanging(pos.after(Move.fromLabels("3048")), Side.CHO).isEmpty())
    }

    @Test fun `양수겸장과 외통과 양걸이`() {
        // 46 마가 비키면 48 차의 길이 열리면서 마도 함께 장군을 부른다.
        val dbl = b("50K 42k 46N 48R")
        val move = dbl.legalMovesFrom(Sq.fromLabel("46")).firstOrNull { dbl.after(it).checkers(Side.HAN).size == 2 }
        assertNotNull(move)
        assertTrue(FactKind.DOUBLE_CHECK in t.effects(dbl, move!!).map { it.kind })
        val mate = b("50K 51k 12R 23R 90R")
        assertTrue(FactKind.MATE in kinds(mate, "2321"))
        val fork = b("50K 41k 55N 34r 74r")
        val before = b("50K 41k 47N 34r 74r")
        assertTrue(before.isLegal(Move.fromLabels("4755"), Side.CHO))
        assertTrue(FactKind.FORK in kinds(before, "4755"))
        assertEquals(setOf("34", "74"), t.hanging(fork, Side.HAN).map { Sq.label(it.sq) }.toSet())
    }

    @Test fun `합졸과 차길과 위험 노출`() {
        val start = Board.start(Setup.MA_SANG_MA_SANG, Setup.MA_SANG_MA_SANG)
        val f = kinds(start, "1727")
        assertTrue(FactKind.LINK in f); assertTrue(FactKind.OPEN_LINE in f)
        val expose = b("50K 41k 28N 14r")
        assertTrue(FactKind.EXPOSE in kinds(expose, "2816"))
    }

    @Test fun `해설 검사는 없는 좌표와 뒤바뀐 진영을 잡는다`() {
        val facts = """{"a":"상대 53 포가 우리 57 졸을 잡으려 함","b":"우리 30 마를 48로 옮기는 수를"}"""
        assertEquals(emptyList<String>(), FactGuard.violations(facts, "상대 53 포가 57 졸을 노리니 30번 마를 48로 올리세요. 상대가 10점 손해입니다."))
        assertEquals(listOf("66"), FactGuard.violations(facts, "66으로 가세요"))
        assertEquals(listOf("57 병"), FactGuard.violations(facts, "57 병을 지키세요"))
        assertEquals(listOf("상대 57 졸"), FactGuard.violations(facts, "상대 57 졸을 잡으세요"))
    }

    @Test fun `끊긴 탐색의 중복 후보를 정리한다`() {
        fun l(rank: Int, m: String, cp: Int) = PvLine(rank, 9, Score(cp, null), listOf(Move.fromLabels(m)))
        val r = UciEngine.tidy(listOf(l(1, "8078", 10), l(2, "2038", 12), l(3, "8078", 5)), Move.fromLabels("2038"))
        assertEquals(listOf("2038", "8078"), r.map { Sq.label(it.pv[0].from) + Sq.label(it.pv[0].to) })
        assertEquals(10, r[1].score.cp)
    }

    @Test fun `사실 문장은 존댓말로 바뀐다`() {
        assertEquals("우리 57 졸을 지킵니다.", Coach.sentence("우리 57 졸을 지킴"))
        assertEquals("당장 큰 위협은 없습니다.", Coach.sentence("당장 큰 위협은 없음"))
        assertEquals("다음에는 이 수로 이어 갑니다. 34 병을 지킵니다(57 상이 잡으면 되잡음).", Coach.sentence("다음에는 이 수로 이어 감: 34 병을 지킴(57 상이 잡으면 되잡음)"))
    }
}
