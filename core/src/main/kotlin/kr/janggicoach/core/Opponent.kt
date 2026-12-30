package kr.janggicoach.core

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/** 배우는 사람의 수준. 해설의 말투와 깊이를 정한다. */
enum class Difficulty(val label: String) { BEGINNER("입문"), ELEMENTARY("초급"), INTERMEDIATE("중급"), ADVANCED("고급") }

/**
 * 상대의 실력. 18급이 가장 약하고 9단이 가장 세다. 이 앱 안에서 매긴 순서이며 공인 급수와는 다르다.
 *
 * 급은 얕게 읽고 후보수 가운데 차선수를 섞어 두며, 올라갈수록 깊이 읽고 덜 섞는다.
 * 단은 읽은 가장 좋은 수를 그대로 두고, 올라갈수록 더 깊이 오래 읽는다.
 */
data class Rank(val step: Int) : Comparable<Rank> {
    init { require(step in 0..MAX) }

    val label: String get() = if (step < KYU) "${KYU - step}급" else "${step - KYU + 1}단"

    val difficulty: Difficulty get() = when {
        step < 6 -> Difficulty.BEGINNER
        step < 12 -> Difficulty.ELEMENTARY
        step < KYU -> Difficulty.INTERMEDIATE
        else -> Difficulty.ADVANCED
    }

    internal val depth: Int get() = if (step < KYU) (2 + step * 6.0 / (KYU - 1)).roundToInt() else DAN_DEPTH[step - KYU]
    internal val timeCapMs: Int get() = if (step < KYU) 1000 + step * 80 else DAN_MS[step - KYU]

    /** 차선수를 섞는 정도. 최선보다 이만큼(cp) 나쁜 수를 고를 가능성이 최선의 e분의 1이다. 0이면 섞지 않는다. */
    internal val spread: Double get() = if (step < KYU) 320 * (20.0 / 320).pow(step / (KYU - 1.0)) else 0.0

    override fun compareTo(other: Rank) = step.compareTo(other.step)

    companion object {
        private const val KYU = 18
        const val MAX = KYU + 9 - 1
        private val DAN_DEPTH = listOf(8, 9, 10, 11, 12, 14, 16, 19, 24)
        private val DAN_MS = listOf(2500, 2500, 3000, 3000, 3500, 4000, 5000, 6000, 8000)

        fun kyu(n: Int) = Rank(KYU - n)
        fun dan(n: Int) = Rank(KYU + n - 1)

        /** 급과 단이 없던 때 고른 난이도를 비슷한 세기로 옮긴다. */
        fun of(d: Difficulty) = when (d) {
            Difficulty.BEGINNER -> kyu(15)
            Difficulty.ELEMENTARY -> kyu(9)
            Difficulty.INTERMEDIATE -> kyu(3)
            Difficulty.ADVANCED -> dan(6)
        }
    }
}

class Opponent(
    private val engine: UciEngine,
    private val random: Random = Random.Default,
    /** 시험에서 생각하는 시간을 줄일 때 쓴다. */
    private val timeScale: Double = 1.0,
) {
    fun chooseMove(game: Game, rank: Rank): Move {
        val legal = game.legalMoves()
        val mixes = rank.spread > 0
        val result = engine.search(
            SearchRequest(
                fen = game.startFen,
                moves = game.moves,
                multiPv = if (mixes) CANDIDATES else 2,
                depth = rank.depth,
                moveTimeMs = (rank.timeCapMs * timeScale).roundToInt(),
            )
        )
        // 초반에 서로 한 번씩 쉬었다고 바로 점수 계산으로 끝나면 배우는 사람에게 의미가 없다.
        val allowPass = game.ply >= 80 || legal.all { it.isPass }
        fun ok(m: Move) = m in legal && (allowPass || !m.isPass)

        val lines = result.lines.filter { it.pv.first().let(::ok) }
        val picked = if (mixes) pickHumanLike(game, lines, rank) else result.best?.takeIf(::ok) ?: lines.firstOrNull()?.pv?.first()
        return picked ?: result.best?.takeIf(::ok) ?: legal.first(::ok)
    }

    internal fun pickHumanLike(game: Game, lines: List<PvLine>, rank: Rank): Move? {
        val best = lines.maxByOrNull { it.score.value } ?: return null
        val mateNow = best.score.mate?.let { it > 0 } == true
        if (mateNow && (rank.difficulty != Difficulty.BEGINNER || random.nextDouble() < 0.5)) return best.pv.first()

        val me = game.turn
        val tactics = Tactics(me)
        val riskNow = tactics.hanging(game.board, me).firstOrNull()?.loss ?: 0
        val candidates = lines.filter { l ->
            if (l === best) return@filter true
            if (l.score.mate?.let { it < 0 } == true) return@filter false
            // 이득을 놓치는 것은 괜찮지만, 자기 기물을 공짜로 내주는 어색한 수는 두지 않는다.
            best.score.value - l.score.value <= 150 ||
                (tactics.hanging(game.board.after(l.pv.first()), me).firstOrNull()?.loss ?: 0) <= minOf(2, riskNow)
        }
        val w = candidates.map { exp((it.score.value - best.score.value) / rank.spread) }
        var roll = random.nextDouble() * w.sum()
        candidates.forEachIndexed { i, l ->
            roll -= w[i]
            if (roll <= 0) return l.pv.first()
        }
        return best.pv.first()
    }

    private companion object { const val CANDIDATES = 8 }
}
