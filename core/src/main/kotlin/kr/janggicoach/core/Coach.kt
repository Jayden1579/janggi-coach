package kr.janggicoach.core

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.roundToInt

/** 아무 대응도 하지 않으면(한 수 쉬면) 상대가 하려는 일 */
data class Threat(
    val move: Move,
    val text: String,
    val consequence: String,
    val targets: List<Int>,
    val mateIn: Int?,
    val netPoints: Int,
)

/** 사용자 차례의 국면을 깊게 분석한 결과 */
data class Analysis(
    val game: Game,
    /** 둘 수 있는 수로만 거른 후보수. 첫 번째가 추천 수다. */
    val lines: List<PvLine>,
    val threat: Threat?,
    /** 큰 위협은 아니어도 상대가 다음에 두고 싶어 하는 수 */
    val plan: Move? = null,
) {
    val best: PvLine get() = lines.first()
}

enum class Grade(val label: String) {
    // 지난 내 차례보다 승리 확률이 오른 수
    DECISIVE("결정적인 수"), CHANCE("기회를 살린 수"), GOOD("좋은 수"),
    // 승리 확률을 지킨 수
    BEST("최선의 수"), FINE("무난한 수"),
    // 승리 확률을 떨어뜨린 수
    INACCURACY("아쉬운 수"), MISTAKE("실수"), BLUNDER("악수");

    val rises: Boolean get() = this <= GOOD
    val needsReview: Boolean get() = this >= MISTAKE
}

/** 우리 쪽에서 본 승리 확률(0~1)의 움직임 */
data class Shift(
    /** 두기 직전, 가장 잘 두었을 때 */
    val before: Double,
    /** 둔 뒤 */
    val after: Double,
    /** 지난번 우리 수를 둔 뒤. 그 사이에 상대가 실수했으면 [before]가 이보다 높다. */
    val previous: Double? = null,
) {
    val floor: Double get() = minOf(before, previous ?: before)
}

enum class ReportKind(val sections: List<String>) {
    RECOMMEND(listOf("상대의 노림수", "이 수의 효과", "두지 않으면")),
    REVIEW(listOf("무엇이 문제였나", "더 나은 수", "기억할 점")),
}

data class Explanation(val headline: String, val sections: List<String>, val fromAi: Boolean)

/** 화면과 LLM이 함께 쓰는 코칭 자료. [facts]에 적힌 것만 해설할 수 있다. */
data class CoachReport(
    val kind: ReportKind,
    val board: Board,
    val best: Move,
    val pv: List<Move>,
    val threatMove: Move?,
    val highlights: List<Int>,
    val played: Move?,
    val grade: Grade?,
    val facts: JSONObject,
    val fallback: Explanation,
)

data class Review(val grade: Grade, val report: CoachReport?, val shift: Shift, val reply: PvLine? = null)

/** 가정한 수순을 엔진으로 확인한 결과. [line]은 지금 판에서부터의 전체 수순이다. */
data class LookAhead(val facts: JSONObject, val line: List<Move>)

class Coach(private val engine: UciEngine, val viewer: Side) {

    internal val tactics = Tactics(viewer)

    fun analyse(game: Game, timeMs: Int): Analysis {
        val legal = game.legalMoves()
        val found = engine.search(SearchRequest(game.startFen, game.moves, multiPv = 3, moveTimeMs = timeMs))
        val lines = found.lines.filter { it.pv.first() in legal }.ifEmpty {
            listOf(PvLine(1, 0, Score(0, null), listOf(legal.first())))
        }
        val full = listOf(complete(game, lines.first(), 4)) + lines.drop(1)
        if (game.inCheck) return checkThreat(game).let { Analysis(game, full, it, it.move) }
        val next = rivalLine(game, timeMs / 3)
        return Analysis(game, full, next?.let { passThreat(game, lines.first().score, it) }, next?.pv?.first())
    }

    /** 엔진은 탐색을 멈출 때 예상 수순을 한두 수로 잘라 주기도 한다. 모자란 만큼 짧게 더 찾아 잇는다. */
    private fun complete(game: Game, line: PvLine, plies: Int): PvLine {
        var g = game
        val pv = ArrayList<Move>()
        fun add(m: Move): Boolean {
            if (g.result != null || !g.board.isLegal(m, g.turn)) return false
            g = g.play(m)
            return pv.add(m)
        }
        for (m in line.pv) if (!add(m)) break
        while (pv.isNotEmpty() && pv.size < plies && g.result == null) {
            val next = engine.search(SearchRequest(g.startFen, g.moves, moveTimeMs = 120)).lines.firstOrNull() ?: break
            if (next.pv.take(plies - pv.size).takeWhile(::add).isEmpty()) break
        }
        return if (pv.isEmpty()) line else line.copy(pv = pv)
    }

    // ------------------------------------------------------------ 상대의 노림수

    private fun checkThreat(game: Game): Threat {
        val b = game.board
        val checkers = b.checkers(viewer)
        val names = checkers.joinToString(", ") { tactics.ref(b, it) }
        return Threat(
            move = Move(checkers.first(), b.king(viewer)),
            text = "지금 ${Josa.i(names)} 우리 궁에 장군을 부르고 있음",
            consequence = "장군을 받으면 반드시 피하거나 막아야 함(멍군)",
            targets = listOf(b.king(viewer)),
            mateIn = null,
            netPoints = 0,
        )
    }

    /** 상대가 무엇을 노리는지 한두 문장으로 */
    fun rival(a: Analysis): String = a.threat?.let { sentence(it.text) }
        ?: ("당장 큰 위협은 없습니다." + a.plan?.let { " 상대는 ${tactics.wish(a.game.board, it)}." }.orEmpty())

    /** 우리가 한 수 쉰다고 가정했을 때 상대의 최선 진행. 상대도 쉬겠다면 null */
    private fun rivalLine(game: Game, timeMs: Int): PvLine? {
        val b = game.board
        val opp = viewer.other
        val line = engine.search(SearchRequest(b.fen(opp), multiPv = 1, moveTimeMs = timeMs.coerceAtLeast(200))).lines.firstOrNull()
            ?.let { complete(Game.from(b, opp), it, 3) } ?: return null
        return line.takeIf { l -> l.pv.first().let { !it.isPass && b.isLegal(it, opp) } }
    }

    private fun passThreat(game: Game, normal: Score, line: PvLine): Threat? {
        val b = game.board
        val opp = viewer.other
        val m = line.pv.first()
        val after = b.after(m)
        val gain = tactics.gainOf(b, m)
        val captured = b[m.to]
        val checks = after.inCheck(viewer)
        val net = tactics.materialSwing(b, line.pv, opp, 5)
        val mateIn = line.score.mate?.takeIf { it > 0 }
        // 쉬었을 때 얼마나 나빠지는가
        val swing = winRate(normal) - winRate(line.score.negated())
        val then = tactics.andThen(b, m)

        // 두 번째 수에서 실제로 잡는 기물(첫 수가 준비 동작인 경우)
        val follow = followUpCapture(b, line.pv, opp)

        return when {
            mateIn != null && mateIn <= 6 -> Threat(
                m, "$then ${mateIn}수 안에 외통을 만들려 함",
                "그대로 두면 ${mateIn}수 안에 외통으로 대국이 끝남", listOf(viewer).map { b.king(it) }, mateIn, net,
            )

            captured != null && gain > 0 -> Threat(
                m, "${Josa.i(tactics.ref(b, m.from))} ${Josa.eul(tactics.ref(b, m.to))} 잡으려 함" + if (checks) ". 잡으면서 장군까지 부름" else "",
                "${Josa.i(tactics.ref(b, m.to))} 잡혀 ${gain}점을 잃음", listOf(m.to), null, net,
            )

            follow != null && net >= 2 && swing >= 0.05 -> Threat(
                m, "$then ${Josa.eul(tactics.ref(follow.second, follow.first.to))} 잡으려 함" + if (checks) "(첫 수가 장군)" else "",
                "이어지는 진행에서 점수로 ${net}점 정도 손해를 봄", listOf(follow.first.to), null, net,
            )

            checks && swing >= 0.08 -> Threat(
                m, "$then 장군을 불러 주도권을 잡으려 함",
                "장군을 막느라 우리 계획이 늦어짐", listOf(b.king(viewer)), null, net,
            )

            else -> null
        }
    }

    private fun followUpCapture(b: Board, pv: List<Move>, side: Side): Pair<Move, Board>? {
        var cur = b
        pv.take(5).forEachIndexed { i, m ->
            val mover = cur[m.from]?.side ?: return null
            if (!cur.isLegal(m, mover)) return null
            if (i > 0 && mover == side && !m.isPass && cur[m.to] != null && tactics.gainOf(cur, m) > 0) return m to cur
            cur = cur.after(m)
        }
        return null
    }

    // ------------------------------------------------------------ 추천 수 해설

    fun recommend(a: Analysis, level: Difficulty): CoachReport {
        val b = a.game.board
        val best = a.best
        val m = best.pv.first()
        val effects = (tactics.effects(b, m) + listOfNotNull(prevention(b, m, a.threat))).sortedByDescending { it.weight }
        val good = effects.filter { it.kind != FactKind.EXPOSE }.take(if (level == Difficulty.BEGINNER) 3 else 4)
        val plan = plan(b, best.pv)
        val cost = effects.firstOrNull { it.kind == FactKind.EXPOSE }
        val alternatives = a.lines.drop(1).map { l ->
            "${tactics.noun(b, l.pv.first())}(${gapText(best.score, l.score)})"
        }
        val previous = a.game.lastMove?.let { last ->
            val before = a.game.boardAt(a.game.ply - 1)
            tactics.describe(before, last) to tactics.effects(before, last)
                .filter { it.kind != FactKind.EXPOSE && it.kind != FactKind.ESCAPE_CHECK }.take(2).map { it.text }
        }
        val net = tactics.materialSwing(b, best.pv, viewer, 5)
        val name = tactics.noun(b, m)
        val none = "당장 잡거나 지키는 효과보다 다음 전개를 준비하는 자리 잡기"

        val facts = JSONObject()
            .put("종류", "추천 수 해설")
            .put("우리_진영", viewer.label)
            .put("상대_직전_수", previous?.let { (text, eff) -> JSONObject().put("수", text).put("그_수의_효과", JSONArray(eff)) } ?: "없음(첫 수)")
            .put("상대의_노림수", a.threat?.text ?: "당장 큰 위협은 없음")
            .put("추천_수", name)
            .put("추천_수의_효과", JSONArray(good.map { it.text }.ifEmpty { listOf(none) }))
            .put("예상_진행", JSONArray(pvText(b, best.pv, 4)))
            .put("현재_형세", standing(best.score))
        if (plan != null) facts.put("다음_계획", plan)
        if (cost != null) facts.put("감수하는_점", cost.text + if (net >= 0) ". 그래도 이어지는 진행에서 점수 손해는 없음" else "")
        if (net > 0 && good.none { it.kind == FactKind.CAPTURE }) facts.put("예상_진행의_점수_이득", "${net}점")
        val threat = a.threat
        facts.put(
            "두지_않으면",
            when {
                threat == null -> withoutThreat(a)
                stillWorks(b, m, threat) -> "이 수가 상대의 노림수를 직접 막지는 않음. 그 손해를 감수하더라도 전체 형세로는 이 수가 가장 좋음"
                else -> threat.consequence
            },
        )
        if (alternatives.isNotEmpty()) facts.put("다른_후보와_비교", JSONArray(alternatives))
        facts.put("사용자_수준", level.label)

        val fallback = Explanation(
            headline = tactics.command(b, m) + ".",
            sections = listOf(
                sentence(a.threat?.text ?: "당장 큰 위협은 없음") + (previous?.takeIf { a.threat == null }?.second?.firstOrNull()?.let { " 방금 상대가 둔 수의 뜻: $it." } ?: ""),
                (good.map { it.text }.ifEmpty { listOf(none) } + listOfNotNull(cost?.let { "다만 " + it.text }, plan)).joinToString(" ") { sentence(it) },
                sentence(facts.getString("두지_않으면")) + (alternatives.firstOrNull()?.takeIf { a.threat != null }?.let { " 차선책: $it" } ?: ""),
            ),
            fromAi = false,
        )
        val highlights = (good.firstOrNull()?.squares.orEmpty() + a.threat?.targets.orEmpty()).distinct()
        return CoachReport(ReportKind.RECOMMEND, b, m, best.pv, a.threat?.move, highlights, null, null, facts, fallback)
    }

    /** 위협이 없을 때, 다른 수를 둬도 괜찮은지를 2순위 수와의 차이로 말해 준다. */
    private fun withoutThreat(a: Analysis): String {
        val second = a.lines.getOrNull(1) ?: return "이 수 말고는 마땅한 수가 없음"
        val other = tactics.noun(a.game.board, second.pv.first())
        return when (winRate(a.best.score) - winRate(second.score)) {
            in Double.NEGATIVE_INFINITY..0.03 -> "꼭 이 수가 아니어도 괜찮음. ${other}도 비슷하게 좋음"
            in 0.03..0.10 -> "당장 손해는 없지만 형세가 조금 나빠짐. 그다음으로 좋은 수는 $other"
            else -> "가장 좋은 기회를 놓쳐 형세가 뚜렷하게 나빠짐. 그다음으로 좋은 수는 $other"
        }
    }

    /** [m]을 둔 뒤에도 상대의 노림수가 그대로 통하는가 */
    private fun stillWorks(b: Board, m: Move, threat: Threat): Boolean {
        if (threat.mateIn != null || b.inCheck(viewer)) return false
        val target = threat.targets.firstOrNull() ?: return false
        val opp = viewer.other
        val after = b.after(m)
        if (m.from == target || !after.isLegal(threat.move, opp)) return false
        if (b[target]?.type == PieceType.KING) return after.after(threat.move).inCheck(viewer)
        if (threat.move.to == target) return tactics.gainOf(after, threat.move) > 0
        return tactics.exchange(after.after(threat.move), target, opp) > 0
    }

    /** 추천 수를 두면 상대의 노림수가 더는 통하지 않는지 판에서 직접 확인한다. */
    private fun prevention(b: Board, m: Move, threat: Threat?): Fact? {
        val target = threat?.targets?.firstOrNull() ?: return null
        val piece = b[target] ?: return null
        if (piece.type == PieceType.KING || m.from == target || threat.move.to == target) return null
        val opp = viewer.other
        if (tactics.exchange(b.after(threat.move), target, opp) == 0) return null
        val after = b.after(m)
        if (!after.isLegal(threat.move, opp)) return Fact(FactKind.PREVENT, 130, "상대가 ${Josa.eul(tactics.ref(b, target))} 노리고 두려던 수 자체를 못 두게 막음", listOf(target))
        if (tactics.exchange(after.after(threat.move), target, opp) > 0) return null
        return Fact(FactKind.PREVENT, 130, "${tactics.andThen(b, threat.move)} ${Josa.eul(tactics.ref(b, target))} 잡으려던 상대의 노림수가 통하지 않게 미리 대비함", listOf(target))
    }

    /** 예상 진행에서 우리의 다음 수와 그 목적 */
    private fun plan(b: Board, pv: List<Move>): String? {
        if (pv.size < 3) return null
        val mid = b.after(pv[0])
        if (!b.isLegal(pv[0], viewer) || !mid.isLegal(pv[1], viewer.other)) return null
        val next = mid.after(pv[1])
        if (!next.isLegal(pv[2], viewer) || pv[2].isPass) return null
        val why = tactics.effects(next, pv[2]).firstOrNull { it.kind != FactKind.EXPOSE && it.kind != FactKind.ESCAPE_CHECK } ?: return null
        return "예상대로 진행되면 다음에는 ${tactics.noun(next, pv[2])}로 이어 감: ${why.text}"
    }

    // ------------------------------------------------------------ 둔 수 복기

    /** 사용자가 [played]를 둔 뒤 최선수와 비교한다. 실수·악수일 때만 해설 자료를 만든다. */
    fun review(a: Analysis, played: Move, timeMs: Int, level: Difficulty, previous: Double? = null): Review {
        val before = winRate(a.best.score)
        fun plain(after: Double, best: Boolean, reply: PvLine? = null) =
            Shift(before, after, previous).let { Review(grade(it, best), null, it, reply) }
        val next = a.game.play(played)
        next.result?.let { r -> return plain(if (r.winner == viewer) 1.0 else 0.0, r.winner == viewer) }
        if (played == a.best.pv.first()) return plain(before, true)
        val reply = search(next, timeMs)?.let { complete(next, it, 3) } ?: return plain(before, false)
        val mine = reply.score.negated()
        val shift = Shift(before, winRate(mine), previous)
        val grade = grade(shift, false)
        if (!grade.needsReview) return Review(grade, null, shift, reply)

        val b = a.game.board
        val after = next.board
        val opp = viewer.other
        val best = a.best.pv.first()
        val r = reply.pv.first()
        val name = tactics.pastNoun(b, played)
        val problems = ArrayList<String>()
        val marks = ArrayList<Int>()

        reply.score.mate?.takeIf { it > 0 }?.let { problems += "이 수를 두면 상대가 ${it}수 안에 외통을 만들 수 있음" }
        val replyGain = tactics.gainOf(after, r)
        if (after[r.to] != null && replyGain > 0) {
            problems += "${Josa.i(tactics.ref(after, r.to))} 다음 차례에 ${tactics.ref(after, r.from)}에게 잡혀 ${replyGain}점을 잃음"
            marks += r.to
        } else followUpCapture(after, reply.pv, opp)?.let { (cap, at) ->
            problems += "${tactics.andThen(after, r)} ${Josa.eul(tactics.ref(at, cap.to))} 잡으러 옴"
            marks += cap.to
        }
        tactics.effects(b, played).filter { it.kind == FactKind.EXPOSE }.take(1).forEach {
            if (it.squares.first() !in marks) { problems += it.text; marks += it.squares }
        }
        val missed = tactics.gainOf(b, best)
        if (b[best.to] != null && missed > 0) problems += "${Josa.eul(tactics.ref(b, best.to))} 잡아 ${missed}점을 얻을 기회를 놓침"
        a.best.score.mate?.takeIf { it > 0 }?.let { problems += "${it}수 안에 외통으로 이길 기회를 놓침" }
        val net = tactics.materialSwing(after, reply.pv, opp, 5)
        if (problems.isEmpty()) problems += if (net > 0) "이어지는 진행에서 점수로 ${net}점 손해를 봄" else {
            val gain = tactics.effects(after, r).firstOrNull { it.kind != FactKind.EXPOSE }?.let { ": ${it.text}" } ?: ""
            "당장 잡히는 기물은 없지만, 상대에게 ${tactics.noun(after, r)}를 허용해 주도권을 내줌$gain"
        }

        val good = tactics.effects(b, best).filter { it.kind != FactKind.EXPOSE }.take(3)
        val lesson = when {
            a.threat != null && a.game.inCheck -> "장군을 받았을 때는 피하기, 막기, 잡기 세 가지를 모두 견주어 보기"
            a.threat != null -> "두기 전에 상대가 방금 둔 수의 노림수부터 확인하기(이번에는 ${a.threat.text})"
            marks.isNotEmpty() -> "수를 둔 뒤 그 자리와 남겨 둔 기물이 잡히지 않는지 확인하기"
            b[best.to] != null && missed > 0 || a.best.score.mate != null -> "잡을 수 있는 상대 기물과 장군부터 먼저 살펴보기"
            else -> "당장 잡을 것이 없을 때는 덜 움직인 차, 포, 마의 길을 여는 수부터 찾아보기"
        }
        val facts = JSONObject()
            .put("종류", "사용자가 둔 수 복기")
            .put("우리_진영", viewer.label)
            .put("사용자가_둔_수", name)
            .put("평가", grade.label)
            .put("문제점", JSONArray(problems))
            .put("상대의_응수_예상", JSONArray(pvText(after, reply.pv, 3)))
            .put("두기_전_상대의_노림수", a.threat?.text ?: "당장 큰 위협은 없었음")
            .put("더_나은_수", tactics.noun(b, best))
            .put("더_나은_수의_효과", JSONArray(good.map { it.text }.ifEmpty { listOf("전체 형세를 더 좋게 유지함") }))
            .put("기억할_점", lesson)
            .put("형세_변화", "${standing(a.best.score)} → ${standing(mine)}")
            .put("사용자_수준", level.label)

        val fallback = Explanation(
            headline = "${grade.label}: ${name.removePrefix("우리 ")}",
            sections = listOf(
                problems.joinToString(" ") { sentence(it) },
                "${tactics.noun(b, best)}가 더 좋았습니다. " + good.joinToString(" ") { sentence(it.text) },
                sentence(lesson),
            ),
            fromAi = false,
        )
        return Review(grade, CoachReport(ReportKind.REVIEW, b, best, a.best.pv, r, marks.distinct(), played, grade, facts, fallback), shift, reply)
    }

    // ------------------------------------------------------------ 대화에 쓰는 자료

    /** 다른 화면 동작이 탐색을 중간에 끊었으면 한 번 더 찾는다. */
    private fun search(game: Game, timeMs: Int): PvLine? {
        repeat(2) { i ->
            val started = System.nanoTime()
            val line = engine.search(SearchRequest(game.startFen, game.moves, moveTimeMs = timeMs)).lines.firstOrNull()
            val spent = (System.nanoTime() - started) / 1_000_000
            if (line != null && (i == 1 || line.score.mate != null || spent > timeMs / 2)) return line
        }
        return null
    }

    private fun ours(game: Game, s: Score): Double = winRate(s).let { if (game.turn == viewer) it else 1 - it }

    private fun who(side: Side) = if (side == viewer) "우리" else "상대"

    private fun step(b: Board, m: Move): JSONObject {
        val after = b.after(m)
        val side = b[m.from]!!.side
        return JSONObject().put("둔_쪽", who(side)).put("수", tactics.describe(b, m)).apply {
            if (!m.isPass) put("옮긴_뒤", tactics.ref(after, m.to))
            if (after.inCheck(side.other)) put("장군", true)
        }
    }

    private fun steps(b: Board, pv: List<Move>): JSONArray {
        var cur = b
        val out = JSONArray()
        for (m in pv) {
            val side = cur[m.from]?.side ?: break
            if (!cur.isLegal(m, side)) break
            out.put(step(cur, m))
            cur = cur.after(m)
        }
        return out
    }

    private fun effectTexts(b: Board, m: Move) = JSONArray(tactics.effects(b, m).take(3).map { it.text })

    /** 사용자가 보는 화면에서 왼쪽부터 센 자리. 한으로 두면 판이 뒤집혀 보인다. */
    private fun screenX(sq: Int) = if (viewer == Side.CHO) Sq.col(sq) else 8 - Sq.col(sq)
    private fun screenY(sq: Int) = if (viewer == Side.CHO) Sq.row(sq) else 9 - Sq.row(sq)

    /** 사용자의 화면에서 본 움직임. "앞으로 두 칸, 오른쪽으로 한 칸" */
    private fun direction(m: Move): String {
        val dx = screenX(m.to) - screenX(m.from)
        val dy = screenY(m.to) - screenY(m.from)
        return listOfNotNull(
            if (dy < 0) "위로 ${-dy}칸" else if (dy > 0) "아래로 ${dy}칸" else null,
            if (dx < 0) "왼쪽으로 ${-dx}칸" else if (dx > 0) "오른쪽으로 ${dx}칸" else null,
        ).joinToString(" ")
    }

    /** 같은 기물끼리 화면 왼쪽부터 늘어놓은 것. "왼쪽 마"가 어느 말인지 여기서 찾는다. */
    private fun fromLeft(b: Board, side: Side) = JSONObject().apply {
        b.squaresOf(side).groupBy { b[it]!!.name }.forEach { (name, all) ->
            put(name, JSONArray(all.sortedWith(compareBy({ screenX(it) }, { screenY(it) })).map { tactics.ref(b, it) }))
        }
    }

    /** 지금 판을 글로 옮긴 자료 */
    fun position(game: Game, a: Analysis?, level: Difficulty): JSONObject {
        val b = game.board
        val recent = maxOf(0, game.ply - 6)
        return JSONObject()
            .put("우리_진영", viewer.label)
            .put("차례", if (game.result != null) "대국이 끝남" else who(game.turn))
            .put("우리_기물_화면_왼쪽부터", fromLeft(b, viewer))
            .put("상대_기물_화면_왼쪽부터", fromLeft(b, viewer.other))
            .put("화면_방향", if (viewer == Side.CHO) "왼쪽이 세로줄 1, 오른쪽이 세로줄 9. 우리 기물은 위로 올라가며 가로줄 번호가 작아짐"
                else "판이 뒤집혀 보여 왼쪽이 세로줄 9, 오른쪽이 세로줄 1. 우리 기물은 위로 올라가며 가로줄 번호가 커짐")
            .put("최근_수순", JSONArray(game.moves.drop(recent).mapIndexed { i, m -> tactics.describe(game.boardAt(recent + i), m) }))
            .apply {
                if (game.inCheck) put("장군", "${who(game.turn)} 궁이 장군을 받고 있음")
                game.result?.let { put("결과", "${who(it.winner)} 승리: ${it.reason.label}") }
                if (a != null) {
                    put("승리_확률", percent(winRate(a.best.score)))
                    put("후보_수", JSONArray(a.lines.map { l ->
                        JSONObject().put("수", tactics.noun(b, l.pv.first())).put("두면_승리_확률", percent(winRate(l.score))).put("예상_수순", steps(b, l.pv.take(4)))
                    }))
                    put("추천_수_자료", recommend(a, level).facts)
                }
            }
    }

    fun describe(game: Game, m: Move): JSONObject = step(game.board, m).put("효과", effectTexts(game.board, m))

    /** [moves]를 하나씩 두어 보고 우리 승리 확률이 높은 것부터 돌려준다. */
    fun compare(game: Game, moves: List<Move>, timeMs: Int): List<Pair<Move, Double>> = moves.map { m ->
        val g = game.play(m)
        m to (g.result?.let { if (it.winner == viewer) 1.0 else 0.0 } ?: search(g, timeMs)?.let { ours(g, it.score) } ?: 0.0)
    }.sortedByDescending { it.second }

    /** 둘 수 없는 수라면 그 까닭 */
    fun whyNot(game: Game, m: Move): String? {
        val b = game.board
        val p = b[m.from] ?: return "${Sq.label(m.from)}에는 기물이 없음"
        val name = tactics.ref(b, m.from)
        if (p.side != game.turn) return "지금은 ${who(game.turn)} 차례라 ${Josa.eul(name)} 움직일 수 없음"
        if (m in game.legalMoves()) return null
        val why = when {
            m.isPass -> if (game.inCheck) "장군을 받고 있어 쉴 수 없음" else "제자리에 두는 것은 수가 아님"
            b[m.to]?.side == p.side -> "${Sq.label(m.to)}에는 같은 편 기물이 있음"
            !b.canReach(m.from, m.to) -> "${Josa.eun(name)} 규칙상 ${Josa.ro(Sq.label(m.to))} 갈 수 없음"
            b.after(m).inCheck(p.side) -> "그렇게 두면 ${who(p.side)} 궁이 장군에 걸림"
            else -> "같은 수를 되풀이하면 반칙패가 됨"
        }
        return "$why. ${destinations(game, m.from)}"
    }

    fun destinations(game: Game, sq: Int): String {
        val b = game.board
        val p = b[sq] ?: return "${Sq.label(sq)}에는 기물이 없음"
        val to = (if (p.side == game.turn) game.legalMoves().filter { it.from == sq } else b.legalMovesFrom(sq)).filter { !it.isPass }
        val name = tactics.ref(b, sq)
        return if (to.isEmpty()) "${Josa.eun(name)} 지금 갈 수 있는 곳이 없음"
        else "${Josa.i(name)} 갈 수 있는 곳: " + to.joinToString(", ") { m -> "${Josa.eul("${Sq.label(sq)} ${p.name}")} ${Josa.ro(Sq.label(m.to))}(화면에서 ${direction(m)})" + (b[m.to]?.let { "(${tactics.ref(b, m.to)} 잡기)" } ?: "") }
    }

    /** [moves]를 차례로 두었다고 가정하고 그 뒤를 본다. 빠진 상대 차례는 엔진의 예상 수로 채운다. */
    fun lookAhead(game: Game, moves: List<Move>, a: Analysis?, level: Difficulty, timeMs: Int): LookAhead {
        var g = game
        val line = ArrayList<Move>()
        val told = JSONArray()
        val facts = JSONObject()
        fun put(m: Move, guessed: Boolean) {
            told.put(step(g.board, m).put("효과", effectTexts(g.board, m)).apply { if (guessed) put("비고", "빠진 차례를 엔진의 예상 수로 채움") })
            g = g.play(m)
            line += m
        }
        for (m in moves) {
            if (g.result == null && g.board[m.from]?.side == g.turn.other) search(g, 300)?.pv?.first()?.takeIf { it in g.legalMoves() }?.let { put(it, true) }
            val no = if (g.result != null) "그 전에 대국이 끝남" else whyNot(g, m)
            if (no != null) return LookAhead(facts.put("가정한_수순", told).put("오류", "${line.size + 1}번째 수는 둘 수 없음: $no"), line)
            put(m, false)
        }
        facts.put("가정한_수순", told)
        val before = a?.let { winRate(it.best.score) }
        val r = if (a != null && line.size == 1 && a.game === game) review(a, line[0], timeMs, level) else null
        val end = g.result
        val next = if (end != null) null else when {
            line.isEmpty() && a != null -> a.best
            r != null -> r.reply ?: a!!.best.copy(score = a.best.score.negated(), pv = a.best.pv.drop(1)).takeIf { it.pv.isNotEmpty() }
            else -> null
        } ?: search(g, timeMs)
        val win = when {
            end != null -> if (end.winner == viewer) 1.0 else 0.0
            r != null -> r.shift.after
            next != null -> ours(g, next.score)
            else -> null
        }
        if (win != null) {
            facts.put("이_수순_뒤_승리_확률", percent(win))
            if (before != null && line.isNotEmpty()) facts.put("지금_승리_확률", percent(before)).put("승리_확률_변화", change(before, win))
        }
        r?.let { facts.put("평가", it.grade.label) }
        r?.report?.facts?.let { f -> for (k in listOf("문제점", "더_나은_수", "더_나은_수의_효과")) facts.put(k, f.get(k)) }
        if (end != null) return LookAhead(facts.put("결과", "${who(end.winner)} 승리: ${end.reason.label}"), line)
        if (next != null) {
            val pv = complete(g, next, 4).pv.take(4)
            facts.put("그다음_차례", who(g.turn)).put("그다음_가장_좋은_수순", steps(g.board, pv)).put("그다음_첫_수의_효과", effectTexts(g.board, pv.first()))
            line += pv
        }
        return LookAhead(facts, line)
    }

    // ------------------------------------------------------------ 문장 조각

    private fun pvText(b: Board, pv: List<Move>, plies: Int): List<String> {
        var cur = b
        val out = ArrayList<String>()
        for (m in pv.take(plies)) {
            val side = cur[m.from]?.side ?: break
            if (!cur.isLegal(m, side)) break
            out += "${out.size + 1}. ${tactics.describe(cur, m)}" + if (cur.after(m).inCheck(side.other)) "(장군)" else ""
            cur = cur.after(m)
        }
        return out
    }

    private fun gapText(best: Score, other: Score): String {
        val d = winRate(best) - winRate(other)
        return when {
            other.mate?.let { it < 0 } == true && best.mate?.let { it < 0 } != true -> "외통을 당하는 수"
            d < 0.03 -> "추천 수와 거의 비슷하게 좋음"
            d < 0.10 -> "추천 수보다 조금 못함"
            d < 0.20 -> "추천 수보다 뚜렷하게 나쁨"
            else -> "추천 수보다 크게 나쁨"
        }
    }

    companion object {
        /** 엔진 점수를 0~1의 기대 승률로 바꾸는 완만함. 점수 차가 클 때의 작은 변화는 무시하게 된다. */
        private const val SCALE = 300.0

        fun winRate(s: Score): Double = when {
            s.mate != null -> if (s.mate > 0) 1.0 else 0.0
            else -> 1.0 / (1.0 + exp(-(s.cp ?: 0) / SCALE))
        }

        fun grade(best: Score, mine: Score): Grade = grade(Shift(winRate(best), winRate(mine)), false)

        /**
         * 가장 좋은 수보다 많이 나쁘면 떨어진 만큼, 아니면 지난 우리 차례보다 오른 만큼으로 등급을 매긴다.
         * 엔진의 [Shift.before]는 이미 가장 잘 두었을 때의 값이라, 오르는 일은 대개 상대의 실수를 살렸을 때 생긴다.
         */
        fun grade(s: Shift, best: Boolean): Grade {
            val loss = s.before - s.after
            val rise = s.after - s.floor
            return when {
                loss >= 0.20 -> Grade.BLUNDER
                loss >= 0.10 -> Grade.MISTAKE
                loss >= 0.04 -> Grade.INACCURACY
                rise >= 0.20 -> Grade.DECISIVE
                rise >= 0.10 -> Grade.CHANCE
                rise >= 0.04 -> Grade.GOOD
                best -> Grade.BEST
                else -> Grade.FINE
            }
        }

        /** 외통이 확정된 때만 0%와 100%를 쓴다. */
        fun points(win: Double): Int = when (win) { 0.0 -> 0; 1.0 -> 100; else -> (win * 100).roundToInt().coerceIn(1, 99) }
        fun percent(win: Double): String = "${points(win)}%"

        /** 화면에 보이는 두 숫자의 차이와 어긋나지 않도록 반올림한 값끼리 뺀다. */
        fun change(from: Double, to: Double): String = (points(to) - points(from)).let { if (it > 0) "+$it%p" else if (it < 0) "−${-it}%p" else "0%p" }

        fun standing(s: Score): String {
            s.mate?.let { return if (it > 0) "우리가 외통으로 이길 수 있는 형세" else "우리가 외통을 당할 위험이 큰 형세" }
            val w = winRate(s)
            return when {
                w > 0.80 -> "우리가 크게 유리"
                w > 0.60 -> "우리가 조금 유리"
                w >= 0.40 -> "팽팽함"
                w >= 0.20 -> "우리가 조금 불리"
                else -> "우리가 크게 불리"
            }
        }

        /** "~함/~음" 꼴의 사실을 존댓말 문장으로 바꾼다. 못 바꾸면 그대로 마침표만 붙인다. */
        internal fun sentence(fact: String): String =
            fact.trim().trimEnd('.').split(". ").joinToString(" ") { part ->
                val paren = Regex("^(.*[^ ])\\(([^()]*)\\)$").matchEntire(part)
                val body = (paren?.groupValues?.get(1) ?: part).split(": ").joinToString(". ") { polite(it) }
                body + (paren?.let { "(${it.groupValues[2]})" } ?: "") + "."
            }

        private fun polite(f: String): String {
            for ((from, to) in ENDINGS) if (f.endsWith(from)) return f.dropLast(from.length) + to
            return f
        }

        private val ENDINGS = listOf(
            "확인하기" to "확인하세요", "살펴보기" to "살펴보세요", "견주어 보기" to "견주어 보세요", "찾아보기" to "찾아보세요",
            "손해" to "손해입니다", "이득" to "이득입니다", "자리 잡기" to "자리 잡기입니다", "내줌" to "내줍니다", "괜찮음" to "괜찮습니다", "나빠짐" to "나빠집니다",
            "쉬기" to "쉬기입니다", "받쳐 줌" to "받쳐 줍니다",
            "이어 감" to "이어 갑니다", "벗어남" to "벗어납니다",
            "없음" to "없습니다", "있음" to "있습니다", "없었음" to "없었습니다", "잃음" to "잃습니다", "얻음" to "얻습니다",
            "막음" to "막습니다", "묶음" to "묶습니다", "잡음" to "잡습니다", "좋음" to "좋습니다", "늘어남" to "늘어납니다",
            "줄어듦" to "줄어듭니다", "끝남" to "끝납니다", "벗어남" to "벗어납니다", "넘김" to "넘깁니다", "옮김" to "옮깁니다",
            "지킴" to "지킵니다", "노림" to "노립니다", "겨눔" to "겨눕니다", "부름" to "부릅니다", "놓침" to "놓칩니다",
            "나쁨" to "나쁩니다", "못함" to "못합니다", "늦어짐" to "늦어집니다", "활발해짐" to "활발해집니다", "두터워짐" to "두터워집니다",
            "풂" to "풉니다", "없앰" to "없앱니다", "봄" to "봅니다", "옴" to "옵니다", "쉼" to "쉽니다", "압박함" to "압박합니다",
            "됨" to "됩니다", "함" to "합니다", "교환" to "교환입니다", "맞교환" to "맞교환입니다", "수" to "수입니다",
        ).sortedByDescending { it.first.length }
    }
}
