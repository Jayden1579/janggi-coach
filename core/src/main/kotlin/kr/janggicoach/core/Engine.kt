package kr.janggicoach.core

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** 둘 차례인 쪽에서 본 평가. [mate]는 외통까지 남은 수(음수면 당하는 쪽). */
data class Score(val cp: Int?, val mate: Int?) {
    /** 외통을 아주 큰 값으로 바꿔 서로 비교할 수 있게 한 값 */
    val value: Int
        get() = when {
            mate == null -> cp ?: 0
            mate > 0 -> MATE - mate * 10
            else -> -MATE - mate * 10
        }

    fun negated(): Score = Score(cp?.unaryMinus(), mate?.unaryMinus())

    companion object {
        const val MATE = 30000
    }
}

data class PvLine(val rank: Int, val depth: Int, val score: Score, val pv: List<Move>)

data class SearchResult(val best: Move?, val lines: List<PvLine>)

data class SearchRequest(
    val fen: String,
    val moves: List<Move> = emptyList(),
    val multiPv: Int = 1,
    val depth: Int? = null,
    val moveTimeMs: Int? = null,
    /** 탐색 직전에 바꿀 옵션(난이도 등) */
    val options: Map<String, String> = emptyMap(),
)

open class EngineException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** 엔진 프로세스가 사라졌다. 안드로이드가 백그라운드에서 정리했을 때도 생긴다. */
class EngineDiedException(cause: Throwable? = null) : EngineException("엔진이 종료되었습니다", cause)

/**
 * Fairy-Stockfish 프로세스와 UCI로 대화한다. 한 번에 한 탐색만 하며 [search]는 끝날 때까지 기다린다.
 * 프로세스가 죽으면 다음 탐색 때 다시 띄운다.
 */
class UciEngine(
    private val command: List<String>,
    private val baseOptions: Map<String, String>,
    private val workDir: File? = null,
) : Closeable {

    private var process: Process? = null
    private var lines = LinkedBlockingQueue<String>()
    private val applied = HashMap<String, String>()
    private val searchLock = Any()

    @Volatile private var searching = false
    @Volatile private var closed = false

    private fun send(line: String) {
        val p = process ?: throw EngineException("엔진이 실행 중이 아닙니다")
        try {
            synchronized(p) {
                p.outputStream.write((line + "\n").toByteArray())
                p.outputStream.flush()
            }
        } catch (e: IOException) {
            kill()
            throw EngineDiedException(e)
        }
    }

    private fun waitFor(timeoutMs: Long, onLine: (String) -> Unit = {}, done: (String) -> Boolean): String {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (true) {
            val left = (deadline - System.nanoTime()) / 1_000_000
            val line = (if (left > 0) lines.poll(left, TimeUnit.MILLISECONDS) else null)
                ?: throw EngineException("엔진이 응답하지 않습니다").also { kill() }
            if (line === EOF) { kill(); throw EngineDiedException() }
            onLine(line)
            if (done(line)) return line
        }
    }

    /** 지난 탐색의 남은 출력을 버린다. 그 사이 엔진이 끝났다면 놓치지 않고 알린다. */
    private fun discardOldOutput() {
        while (true) {
            val line = lines.poll() ?: return
            if (line === EOF) { kill(); throw EngineDiedException() }
        }
    }

    private fun setOption(name: String, value: String) {
        if (applied[name] == value) return
        send("setoption name $name value $value")
        applied[name] = value
    }

    private fun ensureStarted() {
        if (closed) throw EngineException("엔진이 닫혔습니다")
        if (process?.isAlive == true) return
        kill()
        val queue = LinkedBlockingQueue<String>()
        lines = queue
        applied.clear()
        val p = try {
            ProcessBuilder(command).directory(workDir).redirectErrorStream(true).start()
        } catch (e: IOException) {
            throw EngineException("엔진을 실행하지 못했습니다: ${e.message}", e)
        }
        process = p
        Thread({
            try {
                p.inputStream.bufferedReader().forEachLine { queue.put(it) }
            } catch (_: IOException) {
            } finally {
                queue.put(EOF)
            }
        }, "uci-reader").apply { isDaemon = true }.start()

        send("uci")
        waitFor(15_000) { it == "uciok" }
        setOption("UCI_Variant", VARIANT)
        baseOptions.forEach { (k, v) -> setOption(k, v) }
        send("isready")
        waitFor(20_000) { it == "readyok" }
    }

    fun search(req: SearchRequest): SearchResult = synchronized(searchLock) {
        try {
            searchOnce(req)
        } catch (e: EngineDiedException) {
            if (closed) throw e
            searchOnce(req)
        }
    }

    private fun searchOnce(req: SearchRequest): SearchResult {
        ensureStarted()
        discardOldOutput()
        setOption("MultiPV", req.multiPv.toString())
        req.options.forEach { (k, v) -> setOption(k, v) }
        send("position fen ${req.fen}" + if (req.moves.isEmpty()) "" else req.moves.joinToString(" ", " moves ") { it.uci })
        val go = buildString {
            append("go")
            req.depth?.let { append(" depth $it") }
            req.moveTimeMs?.let { append(" movetime $it") }
        }
        val byRank = sortedMapOf<Int, PvLine>()
        searching = true
        try {
            send(go)
            val budget = (req.moveTimeMs?.toLong() ?: 30_000L) + 15_000L
            val end = waitFor(budget, { parseInfo(it)?.let { l -> byRank[l.rank] = l } }) { it.startsWith("bestmove") }
            val best = Move.fromUci(end.split(' ').getOrElse(1) { "" })
            return SearchResult(best, tidy(byRank.values.toList(), best))
        } finally {
            searching = false
        }
    }

    /** 엔진이 보는 합법수 목록. 규칙 대조 테스트에 쓴다. */
    fun legalMoves(fen: String, moves: List<Move> = emptyList()): Set<String> = synchronized(searchLock) {
        ensureStarted()
        discardOldOutput()
        send("position fen $fen" + if (moves.isEmpty()) "" else moves.joinToString(" ", " moves ") { it.uci })
        send("go perft 1")
        val out = HashSet<String>()
        waitFor(10_000, { l -> PERFT.matchEntire(l)?.let { out.add(it.groupValues[1]) } }) { it.startsWith("Nodes searched") }
        out
    }

    /** 진행 중인 탐색을 일찍 끝낸다. 다른 스레드에서 불러도 된다. */
    fun stop() {
        if (searching) try { send("stop") } catch (_: EngineException) { }
    }

    private fun kill() {
        process?.destroy()
        process = null
    }

    /** 테스트용: 운영체제가 엔진을 강제로 끝낸 상황을 흉내 낸다. */
    internal fun simulateCrash() { process?.destroyForcibly() }

    override fun close() {
        closed = true
        try { send("quit") } catch (_: EngineException) { }
        kill()
    }

    companion object {
        /** 규칙을 하나로 고정한다: 빅장 없음 + 점수제(현대 규칙) */
        const val VARIANT = "janggimodern"
        private val EOF = String(charArrayOf('E', 'O', 'F'))
        private val PERFT = Regex("([a-i]\\d+[a-i]\\d+): \\d+")

        /**
         * 탐색을 중간에 끊으면 순위마다 다른 깊이의 결과가 섞여 같은 수가 두 번 나올 수 있다.
         * 엔진이 최종으로 고른 수를 맨 앞에 두고 중복을 없앤다.
         */
        internal fun tidy(lines: List<PvLine>, best: Move?): List<PvLine> =
            lines.sortedBy { if (it.pv.first() == best) 0 else it.rank }
                .distinctBy { it.pv.first() }
                .mapIndexed { i, l -> l.copy(rank = i + 1) }

        internal fun parseInfo(line: String): PvLine? {
            if (!line.startsWith("info ")) return null
            val t = line.split(' ')
            if ("lowerbound" in t || "upperbound" in t) return null
            fun after(key: String): String? = t.indexOf(key).let { if (it < 0) null else t.getOrNull(it + 1) }
            val s = t.indexOf("score")
            val pvAt = t.indexOf("pv")
            if (s < 0 || pvAt < 0) return null
            val n = t.getOrNull(s + 2)?.toIntOrNull() ?: return null
            val score = if (t[s + 1] == "mate") Score(null, n) else Score(n, null)
            val pv = t.drop(pvAt + 1).mapNotNull { Move.fromUci(it) }
            if (pv.isEmpty()) return null
            return PvLine(after("multipv")?.toIntOrNull() ?: 1, after("depth")?.toIntOrNull() ?: 0, score, pv)
        }
    }
}
