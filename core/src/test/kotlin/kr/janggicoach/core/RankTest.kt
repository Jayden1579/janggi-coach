package kr.janggicoach.core

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.random.Random

class RankTest {
    @Test fun `급과 단은 차례로 세진다`() {
        val all = (0..Rank.MAX).map(::Rank)
        assertEquals("18급", all.first().label); assertEquals("1급", all[17].label); assertEquals("1단", all[18].label); assertEquals("9단", all.last().label)
        assertEquals(27, all.map { it.label }.distinct().size)
        for ((a, b) in all.zipWithNext()) {
            assertTrue("${a.label}보다 ${b.label}이 얕게 읽지 않는다", b.depth >= a.depth && b.timeCapMs >= a.timeCapMs && b.spread <= a.spread)
            assertTrue("${a.label}과 ${b.label}이 다르다", b.depth > a.depth || b.spread < a.spread)
            assertTrue(b.difficulty >= a.difficulty)
        }
        assertEquals(Difficulty.entries, Difficulty.entries.map { Rank.of(it).difficulty })
    }

    /** 급과 단끼리 실제로 두어 센 쪽이 더 이기는지 잰다. 오래 걸려 JANGGI_RANKS를 줄 때만 돈다. "4,8,40"은 step 4와 8이 40판 */
    @Test fun `센 쪽이 더 많이 이긴다`() {
        val spec = System.getenv("JANGGI_RANKS")
        assumeTrue("JANGGI_RANKS가 없어 건너뜀", spec != null)
        val pool = Executors.newFixedThreadPool(3)
        for (part in spec!!.split(' ')) {
            val (low, high, games) = part.split(',').map { it.toInt() }
            val t0 = System.nanoTime()
            val points = (0 until games).map { i ->
                pool.submit(Callable {
                    TestSupport.engine().use { e ->
                        val o = Opponent(e, Random(i * 31 + low), timeScale = 0.1)
                        val strong = if (i % 2 == 0) Side.CHO else Side.HAN
                        val setups = Setup.entries
                        var g = Game.start(setups[i / 2 % 4], setups[(i / 2 + i / 8) % 4])
                        // 같은 판이 되풀이되지 않도록 첫 네 수는 섞어 둔다.
                        while (g.result == null && g.ply < 160) g = g.play(o.chooseMove(g, if (g.ply < 4) Rank(6) else Rank(if (g.turn == strong) high else low)))
                        val winner = g.result?.winner ?: e.search(SearchRequest(g.startFen, g.moves, moveTimeMs = 300)).lines.first().score.value.let { if (it >= 0) g.turn else g.turn.other }
                        if (winner == strong) 1 else 0
                    }
                })
            }.sumOf { it.get() }
            println("세기: ${Rank(high).label} 대 ${Rank(low).label}: $points/$games (${(System.nanoTime() - t0) / 1_000_000_000}초)")
        }
        pool.shutdown()
    }
}
