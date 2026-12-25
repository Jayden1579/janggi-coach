package kr.janggicoach.core

import kotlin.random.Random

/**
 * 대국 상대의 세기. 입문·초급은 후보수 중에서 "사람이 둘 법한 차선수"를 골라 약하게 만들고,
 * 중급·고급은 엔진의 Skill Level과 탐색 깊이에 맡긴다.
 */
enum class Difficulty(
    val label: String,
    val description: String,
    val skill: Int,
    val depth: Int,
    val nnue: Boolean,
    val timeCapMs: Int,
    /** 1순위부터의 선택 비율. null이면 엔진이 고른 수를 그대로 둔다. */
    internal val weights: List<Double>?,
    /** 최선수보다 이만큼(cp) 넘게 나쁜 수는 고르지 않는다. */
    internal val maxDrop: Int,
) {
    BEGINNER("입문", "규칙을 익히는 단계. 공짜 기물을 자주 놓칩니다.", 1, 2, false, 1000, listOf(0.24, 0.24, 0.20, 0.17, 0.15), 250),
    ELEMENTARY("초급", "기본은 지키지만 2~3수 앞은 약합니다.", 6, 4, true, 1500, listOf(0.45, 0.27, 0.17, 0.11), 150),
    INTERMEDIATE("중급", "포·차 연계 공격과 수비를 합니다.", 12, 8, true, 2500, null, 0),
    ADVANCED("고급", "강한 수읽기로 실전처럼 둡니다.", 20, 18, true, 4000, null, 0),
}

class Opponent(private val engine: UciEngine, private val random: Random = Random.Default) {

    fun chooseMove(game: Game, level: Difficulty): Move {
        val legal = game.legalMoves()
        val result = engine.search(
            SearchRequest(
                fen = game.startFen,
                moves = game.moves,
                multiPv = level.weights?.size ?: 2,
                depth = level.depth,
                moveTimeMs = level.timeCapMs,
                options = mapOf("Skill Level" to level.skill.toString(), "Use NNUE" to level.nnue.toString()),
            )
        )
        // 초반에 서로 한 번씩 쉬었다고 바로 점수 계산으로 끝나면 배우는 사람에게 의미가 없다.
        val allowPass = game.ply >= 80 || legal.all { it.isPass }
        fun ok(m: Move) = m in legal && (allowPass || !m.isPass)

        val lines = result.lines.filter { it.pv.first().let(::ok) }
        if (level.weights == null) {
            return result.best?.takeIf(::ok) ?: lines.firstOrNull()?.pv?.first() ?: legal.first(::ok)
        }
        return pickHumanLike(game, lines, level) ?: result.best?.takeIf(::ok) ?: legal.first(::ok)
    }

    internal fun pickHumanLike(game: Game, lines: List<PvLine>, level: Difficulty): Move? {
        val weights = level.weights ?: return lines.firstOrNull()?.pv?.first()
        val best = lines.maxByOrNull { it.score.value } ?: return null
        val mateNow = best.score.mate?.let { it > 0 } == true
        if (mateNow && (level != Difficulty.BEGINNER || random.nextDouble() < 0.5)) return best.pv.first()

        val me = game.turn
        val tactics = Tactics(me)
        val riskNow = tactics.hanging(game.board, me).firstOrNull()?.loss ?: 0
        val candidates = lines.filter { l ->
            if (l === best) return@filter true
            if (l.score.mate?.let { it < 0 } == true) return@filter false
            if (best.score.value - l.score.value <= level.maxDrop) return@filter true
            // 입문: 이득을 놓치는 것은 괜찮지만, 자기 기물을 공짜로 내주는 어색한 수는 두지 않는다.
            level == Difficulty.BEGINNER &&
                (tactics.hanging(game.board.after(l.pv.first()), me).firstOrNull()?.loss ?: 0) <= minOf(2, riskNow)
        }.sortedByDescending { it.score.value }

        val w = candidates.indices.map { weights.getOrElse(it) { 0.05 } }
        var roll = random.nextDouble() * w.sum()
        candidates.forEachIndexed { i, l ->
            roll -= w[i]
            if (roll <= 0) return l.pv.first()
        }
        return candidates.last().pv.first()
    }
}
