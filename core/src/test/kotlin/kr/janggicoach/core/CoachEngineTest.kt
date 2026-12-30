package kr.janggicoach.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.random.Random

class CoachEngineTest {
    @Test fun `점수 눈금과 상대 세기를 살펴본다`() {
        TestSupport.engine(2).use { e ->
            val base = Board.start(Setup.MA_SANG_SANG_MA, Setup.MA_SANG_SANG_MA)
            for ((name, sq) in listOf("그대로" to null, "한 병 없음" to "54", "한 상 없음" to "31", "한 마 없음" to "21", "한 포 없음" to "23", "한 차 없음" to "11")) {
                val fen = if (sq == null) base.fen(Side.CHO) else remove(base, sq).fen(Side.CHO)
                println("$name: " + e.search(SearchRequest(fen, moveTimeMs = 700)).lines.first().score)
            }
        }
    }

    @Test fun `엔진이 강제로 끝나도 스스로 다시 시작한다`() {
        TestSupport.engine().use { e ->
            val req = SearchRequest(Board.start(Setup.MA_SANG_MA_SANG, Setup.MA_SANG_MA_SANG).fen(Side.CHO), moveTimeMs = 1500)
            assertNotNull(e.search(req.copy(moveTimeMs = 100)).best)
            Thread { Thread.sleep(500); e.simulateCrash() }.start() // 탐색 도중에 죽는 경우
            assertNotNull(e.search(req).best)
            e.simulateCrash()                                        // 쉬는 동안 죽는 경우
            assertNotNull(e.search(req.copy(moveTimeMs = 100)).best)
        }
    }

    private fun remove(b: Board, label: String): Board {
        val rows = b.placement().split("/").map { r -> r.flatMap { c -> if (c.isDigit()) List(c - '0') { '1' } else listOf(c) }.toMutableList() }
        val sq = Sq.fromLabel(label); rows[Sq.row(sq)][Sq.col(sq)] = '1'
        return Board.fromFen(rows.joinToString("/") { it.joinToString("") })
    }

    @Test fun `모든 난이도가 규칙에 맞는 수를 둔다`() {
        TestSupport.engine().use { e ->
            val opp = Opponent(e, Random(7))
            for (d in listOf(Rank.kyu(18), Rank.kyu(9), Rank.kyu(1), Rank.dan(1), Rank.dan(9))) {
                var g = Game.start(Setup.MA_SANG_MA_SANG, Setup.SANG_MA_MA_SANG)
                val t0 = System.nanoTime()
                val plies = if (d >= Rank.dan(1)) 2 else 12
                repeat(plies) { if (g.result == null) { val m = opp.chooseMove(g, d); assertTrue(m in g.legalMoves()); g = g.play(m) } }
                println("${d.label}: ${(System.nanoTime() - t0) / 1_000_000 / plies}ms/수  " + g.moves.joinToString(" ") { Sq.label(it.from) + Sq.label(it.to) })
            }
        }
    }

    @Test fun `상대의 노림수를 말하고 화살표로 그릴 수를 준다`() {
        TestSupport.engine(2).use { e ->
            val coach = Coach(e, Side.CHO)
            // 위협이 없는 첫 판에서도 상대가 두고 싶어 하는 수는 알려 준다.
            val calm = Game.start(Setup.MA_SANG_SANG_MA, Setup.MA_SANG_MA_SANG)
            val a = coach.analyse(calm, 600)
            assertNull(a.threat)
            assertTrue(calm.board.isLegal(a.plan!!, Side.HAN) && !a.plan!!.isPass)
            println(coach.rival(a))
            assertTrue(coach.rival(a), Regex("당장 큰 위협은 없습니다\\. 상대는 \\d\\d .+ 싶어 합니다\\.").matches(coach.rival(a)))
            // 한의 차가 지켜지지 않은 우리 차를 노린다.
            val danger = Game.from(Board.fromFen("3k5/9/9/r7R/9/9/9/9/3K5/9"), Side.CHO)
            val t = coach.analyse(danger, 600)
            println(coach.rival(t))
            assertEquals(Sq.fromLabel("94"), t.threat!!.move.to)
            assertEquals(t.threat!!.move, t.plan)
            assertTrue(coach.rival(t), "94 차" in coach.rival(t))
        }
    }

    @Test fun `추천과 복기 해설을 만든다`() {
        val live = System.getenv("JANGGI_KEY_FILE")?.let { f ->
            val l = File(f).readLines(); GeminiCoach(l[l.indexOfFirst { "유료" in it } + 1].trim())
        }
        TestSupport.engine(2).use { e ->
            val opp = Opponent(e, Random(3))
            val coach = Coach(e, Side.CHO)
            var g = Game.start(Setup.MA_SANG_SANG_MA, Setup.MA_SANG_MA_SANG)
            val rnd = Random(5)
            var reviews = 0
            for (turn in 1..8) {
                if (g.result != null) break
                val a = coach.analyse(g, 700)
                assertEquals("후보수는 서로 달라야 함", a.lines.size, a.lines.map { it.pv.first() }.distinct().size)
                val report = coach.recommend(a, Difficulty.ELEMENTARY)
                show("추천 $turn", report, if (turn % 3 == 0) live else null)
                val played = if (turn % 2 == 0) g.legalMoves().filter { !it.isPass }.random(rnd) else a.best.pv.first()
                val r = coach.review(a, played, 500, Difficulty.ELEMENTARY)
                println("   둔 수 ${played.uci} → ${r.grade.label}")
                r.report?.let { reviews++; show("복기 $turn", it, if (reviews == 1) live else null) }
                g = g.play(played)
                if (g.result == null) g = g.play(opp.chooseMove(g, Rank.kyu(15)))
            }
        }
    }

    private fun show(title: String, r: CoachReport, live: GeminiCoach?) {
        val f = r.fallback
        println("── $title\n   ${f.headline}\n" + r.kind.sections.zip(f.sections).joinToString("\n") { "   [${it.first}] ${it.second}" })
        assertTrue(f.sections.all { it.isNotBlank() })
        assertEquals("기본 해설은 사실과 어긋나면 안 됨", emptyList<String>(), FactGuard.violations(r.facts.toString(), (listOf(f.headline) + f.sections).joinToString("\n")))
        if (live != null) {
            val t0 = System.nanoTime()
            val x = live.explain(r, Difficulty.ELEMENTARY)
            println("   AI(${(System.nanoTime() - t0) / 1_000_000}ms): " + (x?.let { it.headline + "\n" + it.sections.joinToString("\n") { s -> "      - $s" } } ?: "검사 탈락"))
        }
    }
}
