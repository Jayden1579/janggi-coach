package kr.janggicoach.core

import org.junit.Assume.assumeTrue
import java.io.File

object TestSupport {
    fun engine(threads: Int = 1): UciEngine {
        val exe = File(System.getProperty("engine.exe"))
        val nnue = File(System.getProperty("engine.nnue"))
        assumeTrue("엔진 파일이 없어 건너뜀", exe.exists() && nnue.exists())
        return UciEngine(listOf(exe.path), mapOf("Threads" to "$threads", "Hash" to "32", "EvalFile" to nnue.path.replace('\\', '/')))
    }

    /** "57P 53c" 꼴로 기물을 놓는다. 대문자가 초. */
    fun board(spec: String): Board {
        val rows = Array(10) { CharArray(9) { '1' } }
        for (t in spec.trim().split(Regex("\\s+"))) {
            val sq = Sq.fromLabel(t.take(2))
            rows[Sq.row(sq)][Sq.col(sq)] = t[2]
        }
        return Board.fromFen(rows.joinToString("/") { it.concatToString() })
    }
}
