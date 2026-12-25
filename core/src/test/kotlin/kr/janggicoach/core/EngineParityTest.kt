package kr.janggicoach.core

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/** 앱의 규칙 코드와 Fairy-Stockfish의 합법수가 모든 국면에서 같은지 무작위 대국으로 대조한다. */
abstract class EngineParityBase(private val seed: Int) {
    @Test fun `합법수가 엔진과 같다`() {
        val rnd = Random(seed)
        var positions = 0
        val ends = HashMap<EndReason, Int>()
        val stop = System.nanoTime() + 25_000_000_000
        TestSupport.engine().use { e ->
            var n = 0
            while (System.nanoTime() < stop && n < 200) {
                var g = Game.start(Setup.entries[n % 4], Setup.entries[n / 4 % 4])
                while (g.result == null && g.ply < 220) {
                    val mine = g.board.legalMoves(g.turn).map { it.uci }.toSet()
                    val theirs = e.legalMoves(g.startFen, g.moves)
                    assertEquals("국면 ${g.board.fen(g.turn)} 수순 ${g.moves.joinToString(" ") { it.uci }}", theirs, mine)
                    positions++
                    val legal = g.legalMoves()
                    // 잡는 수와 장군을 자주 골라 복잡한 국면을 만든다.
                    val sharp = legal.filter { !it.isPass && (g.board[it.to] != null || g.board.after(it).inCheck(g.turn.other)) }
                    g = g.play(if (sharp.isNotEmpty() && rnd.nextInt(3) == 0) sharp.random(rnd) else legal.filter { !it.isPass || rnd.nextInt(20) == 0 }.ifEmpty { legal }.random(rnd))
                }
                g.result?.let { ends.merge(it.reason, 1, Int::plus) }
                n++
            }
            println("시드 $seed: ${n}판 ${positions}국면 일치, 종료 사유 $ends")
        }
    }
}
class EngineParityATest : EngineParityBase(1)
class EngineParityBTest : EngineParityBase(2)
