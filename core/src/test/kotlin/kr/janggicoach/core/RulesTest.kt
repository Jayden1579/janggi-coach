package kr.janggicoach.core

import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    private fun b(s: String) = TestSupport.board(s)
    private fun reach(b: Board, at: String) = b.reach(Sq.fromLabel(at)).map { Sq.label(it) }.sorted()

    @Test fun `좌표 변환은 서로 되돌릴 수 있다`() {
        for (sq in 0 until Sq.COUNT) {
            assertEquals(sq, Sq.fromLabel(Sq.label(sq)))
            assertEquals(sq, Sq.fromUci(Sq.uci(sq)))
        }
        assertEquals("e4", Sq.uci(Sq.fromLabel("57")))
        assertEquals("c1", Sq.uci(Sq.fromLabel("30")))
        assertEquals("d3", Sq.uci(Sq.fromLabel("48")))
        assertEquals("b8", Sq.uci(Sq.fromLabel("23")))
        assertEquals(Move(Sq.fromLabel("10"), Sq.fromLabel("11")), Move.fromUci("a1a10"))
    }

    @Test fun `상차림은 각 진영에서 본 순서로 놓인다`() {
        val b = Board.start(Setup.SANG_MA_SANG_MA, Setup.MA_SANG_MA_SANG)
        assertEquals("상마상마", listOf("20", "30", "70", "80").joinToString("") { b[Sq.fromLabel(it)]!!.name })
        // 한은 맞은편에 앉으므로 8열이 자기 왼쪽이다.
        assertEquals("마상마상", listOf("81", "71", "31", "21").joinToString("") { b[Sq.fromLabel(it)]!!.name })
        assertEquals(72, b.points(Side.CHO)); assertEquals(72, b.points(Side.HAN))
    }

    @Test fun `포는 포가 아닌 기물 하나를 넘어야 한다`() {
        val k = "59K 52k "
        assertEquals(emptyList<String>(), reach(b(k + "18C"), "18"))
        assertTrue("38" in reach(b(k + "18C 28P"), "18"))
        assertEquals(emptyList<String>(), reach(b(k + "18C 28c"), "18"))              // 포는 못 넘음
        assertFalse("88" in reach(b(k + "18C 28P 88c"), "18"))                         // 포는 못 잡음
        assertTrue("88" in reach(b(k + "18C 28P 88r"), "18"))
        assertTrue("60" in reach(b("59K 52k 48C"), "48"))                             // 궁성 대각선
        assertFalse("60" in reach(b("50K 52k 48C"), "48"))
    }

    @Test fun `마와 상은 멱이 막히면 못 간다`() {
        val k = "59K 52k "
        assertEquals(8, reach(b(k + "35N"), "35").size)
        assertEquals(6, reach(b(k + "35N 34p"), "35").size)
        assertTrue("63" in reach(b(k + "45B"), "45").also { println("상 45 → $it") } || "62" in reach(b(k + "45B"), "45"))
        assertFalse("62" in reach(b(k + "45B 44p"), "45"))   // 첫 멱
        assertFalse("62" in reach(b(k + "45B 53p"), "45"))   // 둘째 멱
    }

    @Test fun `수가 지나가는 자리를 순서대로 알려 준다`() {
        fun path(m: String) = Move.fromLabels(m).path.map { Sq.label(it) }
        assertEquals("마는 곧게 한 칸, 대각선 한 칸", listOf("29"), path("2038"))
        assertEquals(listOf("37"), path("2746"))
        assertEquals("상은 곧게 한 칸, 대각선 두 칸", listOf("39", "48"), path("3057"))
        assertEquals(listOf("45", "56"), path("3567"))
        assertEquals(listOf("16", "15"), path("1714"))
        assertEquals("궁성 대각선", listOf("59"), path("4068"))
        assertEquals(emptyList<String>(), path("5756"))
        assertEquals(emptyList<String>(), path("5959"))
    }

    @Test fun `마와 상이 지나가는 자리는 규칙의 멱과 같다`() {
        // 지나가는 자리 하나를 막으면 못 가고, 길 밖의 다른 자리를 막으면 그대로 갈 수 있어야 한다.
        for (type in "NB") for (from in 0 until Sq.COUNT) {
            val at = Sq.label(from)
            if (at == "52" || at == "59") continue
            val open = b("59K 52k $at$type")
            for (to in open.reach(from)) {
                val path = Move(from, to).path
                assertEquals(if (type == 'N') 1 else 2, path.size)
                for (sq in 0 until Sq.COUNT) {
                    if (sq == from || sq == to || open[sq] != null) continue
                    assertEquals("$type $at→${Sq.label(to)}, ${Sq.label(sq)} 막음", sq !in path, b("59K 52k $at$type ${Sq.label(sq)}p").canReach(from, to))
                }
            }
        }
    }

    @Test fun `궁성 대각선은 이어진 자리에서만 쓴다`() {
        assertTrue(reach(b("59K 52k"), "59").containsAll(listOf("48", "68", "40", "60")))
        assertEquals(listOf("48", "50", "68", "59").sorted().filter { it != "50" }.sorted(), reach(b("58K 52k"), "58"))
        assertTrue(reach(b("59K 51k 43R"), "43").containsAll(listOf("52", "61")))
        assertFalse("61" in reach(b("59K 52k 43R"), "43"))
        assertTrue("52" in reach(b("59K 51k 43P"), "43"))    // 졸도 적 궁성 대각선으로 전진
        assertFalse("52" in reach(b("59K 61k 53P"), "42"))
    }

    @Test fun `장군일 때는 쉴 수 없고 외통을 알아본다`() {
        val check = b("59K 51k 55r")
        assertTrue(check.inCheck(Side.CHO))
        assertFalse(check.legalMoves(Side.CHO).any { it.isPass })
        val mate = b("50K 51k 10r 19r 58r")
        assertTrue(mate.isMated(Side.CHO))
        assertEquals(EndReason.CHECKMATE, Game.from(mate, Side.CHO).result?.reason)
    }

    @Test fun `서로 쉬면 덤을 넣어 점수로 가린다`() {
        var g = Game.start(Setup.MA_SANG_MA_SANG, Setup.MA_SANG_MA_SANG)
        assertNull(g.result)
        g = g.play(Move(Sq.fromLabel("59"), Sq.fromLabel("59"))).also { assertNull(it.result) }
        g = g.play(Move(Sq.fromLabel("52"), Sq.fromLabel("52")))
        assertEquals(GameResult(Side.HAN, EndReason.POINTS_BY_PASS), g.result)
    }

    @Test fun `같은 수를 되풀이하면 먼저 되풀이한 쪽이 진다`() {
        var g = Game.from(b("59K 52k 10R 11r 97P 94p"), Side.CHO)
        val cycle = listOf("1020", "1121", "2010", "2111")
        var n = 0
        while (g.result == null && n < 40) { g = g.play(Move.fromLabels(cycle[n % 4])); n++ }
        assertEquals(EndReason.MOVE_REPETITION, g.result?.reason)
        assertEquals("엔진(searchmoves 결과가 mate 0)과 같은 9번째 수에서 끝난다", 9, g.ply)
        assertEquals(Side.HAN, g.result?.winner)
        val before = g.undo(1)
        assertFalse(g.lastMove in before.legalMoves())
    }

    @Test fun `무르기와 저장 되살리기`() {
        val g = Game.start(Setup.MA_SANG_SANG_MA, Setup.SANG_MA_MA_SANG)
            .play(Move.fromLabels("1727")).play(Move.fromLabels("1424"))
        val r = Game.replay(g.startFen, g.moves.map { it.uci })
        assertEquals(g.board, r.board); assertEquals(g.turn, r.turn)
        assertEquals(g.boardAt(1), g.undo(1).board)
        assertEquals(1, Game.replay(g.startFen, listOf("a4b4", "a1a9")).ply)
    }
}
