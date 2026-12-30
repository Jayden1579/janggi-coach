package kr.janggicoach.core

import kotlin.math.abs
import kotlin.math.max

/** 앞말의 받침에 맞춰 조사를 붙인다. */
object Josa {
    private const val DIGIT_FINALS = "영일이삼사오육칠팔구"

    private fun finalConsonant(s: String): Int {
        val c = s.trimEnd(')', ' ').lastOrNull() ?: return 0
        val h = if (c.isDigit()) DIGIT_FINALS[c - '0'] else c
        return if (h in '가'..'힣') (h - '가') % 28 else 0
    }

    fun eul(s: String) = s + if (finalConsonant(s) != 0) "을" else "를"
    fun i(s: String) = s + if (finalConsonant(s) != 0) "이" else "가"
    fun eun(s: String) = s + if (finalConsonant(s) != 0) "은" else "는"
    fun wa(s: String) = s + if (finalConsonant(s) != 0) "과" else "와"
    fun ro(s: String) = s + if (finalConsonant(s).let { it != 0 && it != 8 }) "으로" else "로"
}

enum class FactKind {
    MATE, CHECK, DOUBLE_CHECK, ESCAPE_CHECK, CAPTURE, RESCUE, DEFEND, FORK, THREATEN,
    EXPOSE, PREVENT, OPEN_LINE, CANNON_SCREEN, RESTRICT, LINK, SHAPE, PROTECT, DEVELOP, ACTIVITY,
}

/** 판에서 계산으로 확인한 사실 하나. [squares]는 화면에서 강조할 자리다. */
data class Fact(val kind: FactKind, val weight: Int, val text: String, val squares: List<Int> = emptyList())

/**
 * 규칙 기반 전술 분석기. LLM에 넘길 "사실"은 모두 여기서 판을 직접 계산해 만든다.
 * [viewer]는 배우는 사람의 진영으로, "우리/상대" 표현의 기준이다.
 */
class Tactics(private val viewer: Side) {

    fun ref(sq: Int, p: Piece): String = "${if (p.side == viewer) "우리" else "상대"} ${Sq.label(sq)} ${p.name}"
    fun ref(b: Board, sq: Int): String = b[sq]?.let { ref(sq, it) } ?: "${Sq.label(sq)} 자리"

    fun describe(b: Board, m: Move): String {
        val p = b[m.from] ?: return m.uci
        if (m.isPass) return "${if (p.side == viewer) "우리" else "상대"}가 한 수 쉼"
        val target = b[m.to]
        return if (target != null) "${Josa.i(ref(m.from, p))} ${Josa.eul(ref(m.to, target))} 잡음"
        else "${Josa.i(ref(m.from, p))} ${Josa.ro(Sq.label(m.to))} 이동"
    }

    /** "우리 57 졸을 67로 옮기" / "우리 57 차로 상대 54 병을 잡" — 뒤에 어미를 붙여 쓴다. */
    private fun stem(b: Board, m: Move): Pair<String, Boolean> {
        val mover = ref(b, m.from)
        val target = b[m.to]
        return if (target != null) "${Josa.ro(mover)} ${Josa.eul(ref(m.to, target))}" to true
        else "${Josa.eul(mover)} ${Josa.ro(Sq.label(m.to))}" to false
    }

    private fun phrase(b: Board, m: Move, pass: String, capture: String, move: String): String =
        if (m.isPass) pass else stem(b, m).let { (s, takes) -> "$s ${if (takes) capture else move}" }

    fun noun(b: Board, m: Move) = phrase(b, m, "한 수 쉬기", "잡는 수", "옮기는 수")
    fun pastNoun(b: Board, m: Move) = phrase(b, m, "한 수 쉰 것", "잡은 수", "옮긴 수")
    /** 두었다고 알리는 말. "상대가 14 병을 24로 옮겼습니다" */
    fun tell(b: Board, m: Move) = phrase(b, m, "${if (b[m.from]?.side == viewer) "우리가" else "상대가"} 한 수 쉬었습니다", "잡았습니다", "옮겼습니다").replaceFirst(Regex("^상대 "), "상대가 ")
    fun wish(b: Board, m: Move) = phrase(b, m, "한 수 쉬고 싶어 합니다", "잡고 싶어 합니다", "옮기고 싶어 합니다").removePrefix("상대 ")
    fun command(b: Board, m: Move) = phrase(b, m, "이번에는 한 수 쉬세요", "잡으세요", "옮기세요").removePrefix("우리 ")

    /** 상대의 수는 "상대가 53 포를 …"처럼 주어를 드러내 뒤 문장과 자연스럽게 이어지게 한다. */
    fun andThen(b: Board, m: Move) = phrase(b, m, "한 수 쉰 뒤", "잡은 뒤", "옮긴 뒤").replaceFirst(Regex("^상대 "), "상대가 ")

    // ---------------------------------------------------------------- 교환 계산

    /** [side]가 [sq]의 적 기물을 잡기 시작할 때 최종적으로 얻는 점수. 손해면 안 잡으므로 0 이상이다. */
    fun exchange(b: Board, sq: Int, side: Side): Int {
        val victim = b[sq] ?: return 0
        if (victim.side == side || victim.type == PieceType.KING) return 0
        val m = cheapestCapture(b, sq, side) ?: return 0
        return max(0, victim.type.points - exchange(b.after(m), sq, side.other))
    }

    private fun cheapestCapture(b: Board, sq: Int, side: Side): Move? =
        b.attackers(sq, side)
            .sortedBy { b[it]!!.type.let { t -> if (t == PieceType.KING) 100 else t.points } }
            .map { Move(it, sq) }
            .firstOrNull { b.isLegal(it, side) }

    /** 수 하나로 얻는 순수 점수(되잡히는 것까지 계산) */
    fun gainOf(b: Board, m: Move): Int {
        if (m.isPass) return 0
        val side = b[m.from]!!.side
        return (b[m.to]?.type?.points ?: 0) - exchange(b.after(m), m.to, side.other)
    }

    data class Hanging(val sq: Int, val loss: Int, val attackers: List<Int>)

    /** 지금 상대가 잡으면 이득을 보는 [side]의 기물들. 큰 손해부터. */
    fun hanging(b: Board, side: Side): List<Hanging> =
        b.squaresOf(side).mapNotNull { sq ->
            val loss = exchange(b, sq, side.other)
            if (loss > 0) Hanging(sq, loss, b.attackers(sq, side.other).filter { b.isLegal(Move(it, sq), side.other) }) else null
        }.sortedByDescending { it.loss }

    /** 예상 수순을 따라갔을 때 [side]가 얻는 점수. 끝이 교환 도중이면 마저 계산한다. */
    fun materialSwing(b: Board, pv: List<Move>, side: Side, plies: Int): Int {
        var cur = b
        var net = 0
        var last: Move? = null
        for (m in pv.take(plies)) {
            val mover = cur[m.from]?.side ?: break
            if (!cur.isLegal(m, mover)) break
            if (!m.isPass) cur[m.to]?.let { net += if (mover == side) it.type.points else -it.type.points }
            cur = cur.after(m)
            last = m
        }
        val l = last ?: return net
        if (l.isPass) return net
        val lastSide = cur[l.to]!!.side
        val back = exchange(cur, l.to, lastSide.other)
        return net + if (lastSide == side) -back else back
    }

    // ---------------------------------------------------------------- 수의 효과

    /** 수 [m]이 판에 일으킨 변화들을 중요한 순서로 돌려준다. */
    fun effects(before: Board, m: Move): List<Fact> {
        val mover = before[m.from] ?: return emptyList()
        val me = mover.side
        val opp = me.other
        val after = before.after(m)
        val out = ArrayList<Fact>()
        val moved = ref(m.to, mover)
        if (m.isPass) {
            out += Fact(FactKind.SHAPE, 10, "지금 배치를 흐트러뜨리지 않고 차례를 넘김")
            return out
        }

        // 장군과 외통
        val checkers = after.checkers(opp)
        if (checkers.isNotEmpty()) {
            val list = checkers.joinToString(", ") { ref(after, it) }
            when {
                after.isMated(opp) ->
                    out += Fact(FactKind.MATE, 1000, "${list}의 장군을 막을 수가 없어 외통(대국 끝)", checkers)
                checkers.size >= 2 ->
                    out += Fact(FactKind.DOUBLE_CHECK, 300, "$list 두 기물이 동시에 장군을 부르는 양수겸장", checkers)
                m.to in checkers -> out += Fact(FactKind.CHECK, 160, "${Josa.i(moved)} 장군을 부름", checkers)
                else -> out += Fact(FactKind.CHECK, 180, "${Josa.i(moved)} 길을 비켜 ${Josa.i(list)} 장군을 부름", checkers)
            }
        }

        // 멍군
        if (before.inCheck(me)) {
            val was = before.checkers(me)
            val how = when {
                mover.type == PieceType.KING && m.to !in was -> "궁이 ${Josa.ro(Sq.label(m.to))} 피해 장군에서 벗어남"
                m.to in was -> "장군을 부르던 ${Josa.eul(ref(before, m.to))} 잡아 장군에서 벗어남"
                else -> "${Josa.i(moved)} ${ref(before, was.first())}의 길을 막아 장군에서 벗어남"
            }
            out += Fact(FactKind.ESCAPE_CHECK, 250, how, listOf(m.to) + was)
        }

        // 잡기
        before[m.to]?.let { victim ->
            val back = exchange(after, m.to, opp)
            val name = ref(m.to, victim)
            val pts = victim.type.points
            out += when {
                back == 0 && after.attackers(m.to, opp).none { after.isLegal(Move(it, m.to), opp) } ->
                    Fact(FactKind.CAPTURE, 100 + pts * 10, "${Josa.eul(name)} 되잡힐 걱정 없이 잡음(${pts}점 이득)", listOf(m.to))
                back == 0 ->
                    Fact(FactKind.CAPTURE, 100 + pts * 10, "${Josa.eul(name)} 잡음(${pts}점). 상대가 되잡으면 상대가 더 손해", listOf(m.to))
                pts - back > 0 ->
                    Fact(FactKind.CAPTURE, 90 + (pts - back) * 10, "${Josa.eul(name)} 잡음. 되잡혀도 점수로 ${pts - back}점 이득인 교환", listOf(m.to))
                pts == back ->
                    Fact(FactKind.CAPTURE, 80, "${Josa.eul(name)} 잡고 비슷한 값(${pts}점)의 기물을 내주는 맞교환", listOf(m.to))
                else ->
                    Fact(FactKind.CAPTURE, 80, "${Josa.eul(name)} 잡지만 되잡혀 점수로는 ${back - pts}점 손해", listOf(m.to))
            }
        }

        // 공격받던 기물이 피함
        val myRisk = hanging(before, me).associateBy { it.sq }
        val myRiskAfter = hanging(after, me).associateBy { it.sq }
        myRisk[m.from]?.let { h ->
            if (m.to !in myRiskAfter) {
                val by = h.attackers.firstOrNull()?.let { ref(before, it) }
                out += Fact(FactKind.RESCUE, 90 + h.loss * 10,
                    "${by?.let { "${it}에게 " } ?: ""}잡힐 뻔한 ${Josa.eul(ref(m.from, mover))} 안전한 ${Josa.ro(Sq.label(m.to))} 옮김", listOf(m.to))
            }
        }

        // 공격받던 다른 기물을 지킴
        for (h in myRisk.values) {
            if (h.sq == m.from || h.sq in myRiskAfter) continue
            out += Fact(FactKind.DEFEND, 85 + h.loss * 10, defenceReason(before, after, m, h), listOf(h.sq, m.to))
        }

        // 새로 노리는 상대 기물
        val oppRisk = hanging(before, opp).map { it.sq }.toSet()
        val targets = hanging(after, opp).filter { it.sq !in oppRisk }
        if (targets.isNotEmpty() && !after.isMated(opp)) {
            val names = targets.map { ref(after, it.sq) }
            val attacksTwo = targets.size >= 2 || checkers.isNotEmpty()
            if (attacksTwo && targets.any { it.loss >= 3 }) {
                val what = if (checkers.isNotEmpty()) "장군을 부르면서 ${Josa.eul(names.first())} 함께 노림"
                else "${Josa.eul(names.take(3).joinToString(", "))} 동시에 노리는 양걸이"
                out += Fact(FactKind.FORK, 110 + targets.maxOf { it.loss } * 10, what, targets.map { it.sq })
            } else targets.take(2).forEach { t ->
                val by = t.attackers.firstOrNull()
                out += Fact(FactKind.THREATEN, 50 + t.loss * 6,
                    "다음 차례에 ${by?.let { Josa.i(ref(after, it)) + " " } ?: ""}${Josa.eul(ref(after, t.sq))} 잡겠다고 노림",
                    listOfNotNull(t.sq, by))
            }
        }

        // 이 수 때문에 새로 위험해진 우리 기물
        for (h in myRiskAfter.values) {
            val was = if (h.sq == m.to) myRisk[m.from] else myRisk[h.sq]
            if (was != null && was.loss >= h.loss) continue
            if (h.sq == m.to && before[m.to] != null) continue // 잡기 교환에서 이미 다룸
            val by = h.attackers.firstOrNull()?.let { ref(after, it) } ?: "상대"
            out += Fact(FactKind.EXPOSE, 70 + h.loss * 12, "${Josa.i(ref(after, h.sq))} ${by}에게 잡힐 수 있는 상태가 됨(${h.loss}점 손해)", listOf(h.sq))
        }

        out += lineFacts(before, after, m, mover)
        out += shapeFacts(before, after, m, mover)
        return out.sortedByDescending { it.weight }
    }

    private fun defenceReason(before: Board, after: Board, m: Move, h: Hanging): String {
        val target = ref(before, h.sq)
        val still = h.attackers.filter { it != m.to && after.canReach(it, h.sq) }
        val attacker = h.attackers.first()
        if (m.to in h.attackers) return "${Josa.eul(target)} 노리던 ${Josa.eul(ref(before, m.to))} 잡아 위협을 없앰"
        if (still.isEmpty()) {
            val a = before[attacker]!!
            val how = when (a.type) {
                PieceType.HORSE, PieceType.ELEPHANT -> "멱을 막아"
                PieceType.CANNON -> if (after.reach(attacker).isEmpty()) "다리를 없애" else "길을 막아"
                else -> "길을 막아"
            }
            return "${ref(attacker, a)}의 $how ${Josa.eul(target)} 지킴"
        }
        val taker = still.first()
        val taken = after.after(Move(taker, h.sq))
        val back = taken.attackers(h.sq, before[h.sq]!!.side)
            .filter { taken.isLegal(Move(it, h.sq), before[h.sq]!!.side) }
            .minByOrNull { taken[it]!!.type.points }
        return if (back != null)
            "${Josa.eul(target)} 지킴(${Josa.i(ref(before, taker))} 잡으면 ${Josa.i(ref(taken, back))} 바로 되잡음)"
        else "${Josa.eul(target)} 노리던 위협을 풂"
    }

    /** 차길·포 다리·멱처럼 길이 열리고 막히는 변화 */
    private fun lineFacts(before: Board, after: Board, m: Move, mover: Piece): List<Fact> {
        val out = ArrayList<Fact>()
        for (sq in after.squaresOf(mover.side)) {
            if (sq == m.to) continue
            val p = after[sq]!!
            val was = before.reach(sq).count { before[it]?.side != p.side }
            val now = after.reach(sq).count { after[it]?.side != p.side }
            when {
                p.type == PieceType.CHARIOT && now - was >= 3 ->
                    out += Fact(FactKind.OPEN_LINE, 40 + (now - was) * 3, "${ref(sq, p)}의 길이 열려 갈 수 있는 자리가 ${was}곳에서 ${now}곳으로 늘어남", listOf(sq))
                p.type == PieceType.CANNON && was == 0 && now > 0 ->
                    out += Fact(FactKind.CANNON_SCREEN, 48, "${Josa.i(ref(sq, p))} 넘을 다리가 생겨 움직일 수 있게 됨", listOf(sq, m.to))
                (p.type == PieceType.HORSE || p.type == PieceType.ELEPHANT) && now - was >= 2 ->
                    out += Fact(FactKind.OPEN_LINE, 34, "${ref(sq, p)}의 멱이 트여 갈 수 있는 자리가 ${was}곳에서 ${now}곳으로 늘어남", listOf(sq))
            }
        }
        for (sq in after.squaresOf(mover.side.other)) {
            val p = after[sq]!!
            if (before[sq] != p) continue
            val was = before.reach(sq)
            val now = after.reach(sq)
            when {
                p.type == PieceType.CANNON && was.isNotEmpty() && now.isEmpty() ->
                    out += Fact(FactKind.RESTRICT, 44, "${ref(sq, p)}의 다리가 사라져 그 포가 움직이지 못하게 됨", listOf(sq))
                (p.type == PieceType.HORSE || p.type == PieceType.ELEPHANT) &&
                    was.size - now.size >= 2 && abs(Sq.col(sq) - Sq.col(m.to)) + abs(Sq.row(sq) - Sq.row(m.to)) == 1 ->
                    out += Fact(FactKind.RESTRICT, 42, "${ref(sq, p)}의 멱을 막아 움직임을 묶음", listOf(sq, m.to))
                p.type == PieceType.CHARIOT && was.size - now.size >= 4 ->
                    out += Fact(FactKind.RESTRICT, 40, "${ref(sq, p)}의 길을 막아 갈 수 있는 자리가 ${was.size}곳에서 ${now.size}곳으로 줄어듦", listOf(sq, m.to))
            }
        }
        return out
    }

    /** 이름 붙은 모양과 활동성 */
    private fun shapeFacts(before: Board, after: Board, m: Move, mover: Piece): List<Fact> {
        val out = ArrayList<Fact>()
        val c = Sq.col(m.to)
        val r = Sq.row(m.to)
        val home = if (mover.side == Side.CHO) 9 else 0
        val front = home + 2 * mover.side.forward
        val moved = ref(m.to, mover)
        when (mover.type) {
            PieceType.SOLDIER -> {
                fun linked(b: Board, sq: Int) = listOf(-1, 1)
                    .filter { Sq.valid(Sq.col(sq) + it, Sq.row(sq)) }
                    .map { sq + it }.filter { b[it] == mover }
                val now = linked(after, m.to)
                if (now.isNotEmpty() && linked(before, m.from).isEmpty())
                    out += Fact(FactKind.LINK, 38, "${Josa.i(moved)} ${Josa.wa(ref(after, now.first()))} 나란히 붙어 서로 지켜주는 합졸이 됨", now + m.to)
            }

            PieceType.HORSE -> if (r == front && (c == 3 || c == 5))
                out += Fact(FactKind.SHAPE, 36, "마가 궁성 앞 귀퉁이에 자리 잡는 귀마 모양이 되어 궁을 지킴", listOf(m.to))

            PieceType.CANNON -> if (r == front && c == 4 && Sq.col(m.from) != 4)
                out += Fact(FactKind.SHAPE, 46, "포가 궁 앞 중앙에 서는 면포가 되어 중앙을 지키고 압박함", listOf(m.to))

            PieceType.KING -> if (abs(r - home) < abs(Sq.row(m.from) - home) && !before.inCheck(mover.side))
                out += Fact(FactKind.SHAPE, 36, "궁을 맨 뒷줄로 내려 장군을 덜 받는 안전한 자리로 옮김", listOf(m.to))

            PieceType.GUARD -> if (!before.inCheck(mover.side)) {
                val k = after.king(mover.side)
                if (k in after.reach(m.to) && k !in before.reach(m.from))
                    out += Fact(FactKind.SHAPE, 32, "사가 궁 곁에 붙어 궁성 수비가 두터워짐", listOf(m.to, k))
                else if (Sq.diagonals[m.to].size == 4)
                    out += Fact(FactKind.SHAPE, 30, "사가 궁성 한가운데로 들어가 네 귀를 모두 지킬 수 있게 됨", listOf(m.to))
            }

            else -> {}
        }
        if (mover.type != PieceType.KING && mover.type != PieceType.GUARD) {
            val was = before.reach(m.from).count { before[it]?.side != mover.side }
            val now = after.reach(m.to).count { after[it]?.side != mover.side }
            if (now - was >= 3)
                out += Fact(FactKind.ACTIVITY, 20 + (now - was), "${Josa.i(ref(m.from, mover))} ${Josa.ro(Sq.label(m.to))} 가면서 갈 수 있는 자리가 ${was}곳에서 ${now}곳으로 늘어 활발해짐", listOf(m.to))
        }
        // 뒷줄의 큰 기물을 싸움터로 내보냄
        if (mover.type in setOf(PieceType.HORSE, PieceType.ELEPHANT, PieceType.CHARIOT) && Sq.row(m.from) == home && r != home)
            out += Fact(FactKind.DEVELOP, 30, "뒷줄에 있던 ${mover.name}를 앞으로 내보내 공격과 수비에 쓸 수 있게 됨".let { if (mover.type == PieceType.ELEPHANT) it.replace("상를", "상을") else it }, listOf(m.to))
        // 지키는 기물이 없던 우리 기물을 받쳐 줌(당장 공격받지는 않는 경우)
        val backed = after.reach(m.to).filter { q ->
            val p = after[q]
            // 나란히 선 졸끼리는 합졸로 이미 설명한다.
            val linkedSoldier = mover.type == PieceType.SOLDIER && p?.type == PieceType.SOLDIER
            p != null && !linkedSoldier && p.side == mover.side && p.type != PieceType.KING && p.type != PieceType.GUARD &&
                before.attackers(q, mover.side).isEmpty() && exchange(before, q, mover.side.other) == 0
        }.sortedByDescending { after[it]!!.type.points }
        if (backed.isNotEmpty())
            out += Fact(FactKind.PROTECT, 33, "지켜 주는 기물이 없던 ${Josa.eul(backed.take(2).joinToString(", ") { ref(after, it) })} ${Josa.i(moved)} 받쳐 줌", backed.take(2) + m.to)
        // 다음에 넘을 포 다리 역할
        val myCannons = after.find(mover.side, PieceType.CANNON).filter { it != m.to }
        for (cn in myCannons) {
            val gained = after.reach(cn).filter { it !in before.reach(cn) && after[it]?.side == mover.side.other }
            if (gained.isNotEmpty() && before.reach(cn).isNotEmpty())
                out += Fact(FactKind.CANNON_SCREEN, 45, "${Josa.i(moved)} 다리가 되어 ${Josa.i(ref(after, cn))} ${Josa.eul(ref(after, gained.first()))} 겨눔", listOf(cn, m.to, gained.first()))
        }
        return out
    }
}
