package kr.janggicoach.core

import kotlin.math.abs
import kotlin.math.sign

/** 초(楚)가 먼저 두며 판 아래쪽, 한(漢)이 위쪽이다. 엔진에서는 초=white, 한=black. */
enum class Side {
    CHO, HAN;

    val other: Side get() = if (this == CHO) HAN else CHO
    val label: String get() = if (this == CHO) "초" else "한"

    /** 앞으로 나아갈 때 행 번호가 바뀌는 방향 */
    val forward: Int get() = if (this == CHO) -1 else 1
}

enum class PieceType(val fen: Char, val points: Int) {
    KING('k', 0),
    CHARIOT('r', 13),
    CANNON('c', 7),
    HORSE('n', 5),
    ELEPHANT('b', 3),
    GUARD('a', 3),
    SOLDIER('p', 2);

    companion object {
        fun fromFen(c: Char): PieceType? = entries.firstOrNull { it.fen == c.lowercaseChar() }
    }
}

data class Piece(val side: Side, val type: PieceType) {
    /** 해설에 쓰는 한글 이름 */
    val name: String
        get() = when (type) {
            PieceType.KING -> "궁"
            PieceType.CHARIOT -> "차"
            PieceType.CANNON -> "포"
            PieceType.HORSE -> "마"
            PieceType.ELEPHANT -> "상"
            PieceType.GUARD -> "사"
            PieceType.SOLDIER -> if (side == Side.CHO) "졸" else "병"
        }

    /** 기물 겉면의 한글 글자 */
    val hangul: String get() = if (type == PieceType.KING) side.label else name

    val hanja: String
        get() = when (type) {
            PieceType.KING -> if (side == Side.CHO) "楚" else "漢"
            PieceType.CHARIOT -> "車"
            PieceType.CANNON -> "包"
            PieceType.HORSE -> "馬"
            PieceType.ELEPHANT -> "象"
            PieceType.GUARD -> "士"
            PieceType.SOLDIER -> if (side == Side.CHO) "卒" else "兵"
        }

    val fen: Char get() = if (side == Side.CHO) type.fen.uppercaseChar() else type.fen
}

/**
 * 교차점 좌표. 내부 번호는 `행*9+열`이고 행 0이 판의 맨 위(한 진영)다.
 *
 * - 화면 좌표: 열(1~9) + 행(1~9, 0). 예) 초의 중앙 졸 = 57
 * - 엔진 좌표: a~i + 10~1. 예) 초의 중앙 졸 = e4
 */
object Sq {
    const val COUNT = 90

    fun of(col: Int, row: Int): Int = row * 9 + col
    fun col(sq: Int): Int = sq % 9
    fun row(sq: Int): Int = sq / 9
    fun valid(col: Int, row: Int): Boolean = col in 0..8 && row in 0..9

    fun label(sq: Int): String = "${col(sq) + 1}${(row(sq) + 1) % 10}"

    fun fromLabel(s: String): Int {
        val c = s[0] - '1'
        val r = if (s[1] == '0') 9 else s[1] - '1'
        require(s.length == 2 && valid(c, r)) { "잘못된 좌표: $s" }
        return of(c, r)
    }

    fun uci(sq: Int): String = "${'a' + col(sq)}${10 - row(sq)}"

    fun fromUci(s: String): Int {
        val c = s[0] - 'a'
        val r = 10 - s.substring(1).toInt()
        require(valid(c, r)) { "잘못된 엔진 좌표: $s" }
        return of(c, r)
    }

    fun inPalace(sq: Int): Boolean = col(sq) in 3..5 && (row(sq) in 0..2 || row(sq) in 7..9)
    fun inPalaceOf(sq: Int, side: Side): Boolean =
        col(sq) in 3..5 && row(sq) in (if (side == Side.CHO) 7..9 else 0..2)

    private val centers = intArrayOf(of(4, 1), of(4, 8))

    /** 궁성 대각선으로 한 칸 이어진 자리들. 네 귀와 중심만 이어진다. */
    val diagonals: Array<IntArray> = Array(COUNT) { sq ->
        val out = ArrayList<Int>()
        for (c in centers) {
            val corners = listOf(-1 to -1, 1 to -1, -1 to 1, 1 to 1).map { (dc, dr) -> of(col(c) + dc, row(c) + dr) }
            if (sq == c) out.addAll(corners)
            if (sq in corners) out.add(c)
        }
        out.toIntArray()
    }
}

/** 기물 이동. 한수쉼은 엔진 표기에 맞춰 궁이 제자리로 가는 수(from == to)로 나타낸다. */
data class Move(val from: Int, val to: Int) {
    val isPass: Boolean get() = from == to
    val uci: String get() = Sq.uci(from) + Sq.uci(to)
    val reversed: Move get() = Move(to, from)

    /** 출발점과 도착점 사이에 지나가는 자리를 순서대로. 마와 상은 곧게 한 칸 간 뒤 대각선으로 간다. */
    val path: List<Int>
        get() {
            var c = Sq.col(from)
            var r = Sq.row(from)
            val dc = Sq.col(to) - c
            val dr = Sq.row(to) - r
            val out = ArrayList<Int>()
            if (dc != 0 && dr != 0 && abs(dc) != abs(dr)) {
                if (abs(dc) > abs(dr)) c += dc.sign else r += dr.sign
                out += Sq.of(c, r)
            }
            while (true) {
                c += (Sq.col(to) - c).sign
                r += (Sq.row(to) - r).sign
                if (Sq.of(c, r) == to) return out
                out += Sq.of(c, r)
            }
        }

    companion object {
        private val pattern = Regex("([a-i](?:10|[1-9]))([a-i](?:10|[1-9]))")
        fun fromUci(s: String): Move? =
            pattern.matchEntire(s)?.let { Move(Sq.fromUci(it.groupValues[1]), Sq.fromUci(it.groupValues[2])) }

        fun fromLabels(s: String): Move = Move(Sq.fromLabel(s.substring(0, 2)), Sq.fromLabel(s.substring(2, 4)))
    }
}

private val ORTHO = arrayOf(intArrayOf(0, -1), intArrayOf(0, 1), intArrayOf(-1, 0), intArrayOf(1, 0))

/** 판 위 기물 배치. 바뀌지 않는 값이며 수를 두면 새 판을 돌려준다. */
class Board private constructor(private val cells: Array<Piece?>) {

    operator fun get(sq: Int): Piece? = cells[sq]

    fun after(m: Move): Board {
        if (m.isPass) return this
        val next = cells.copyOf()
        next[m.to] = next[m.from]
        next[m.from] = null
        return Board(next)
    }

    fun squaresOf(side: Side): List<Int> = (0 until Sq.COUNT).filter { cells[it]?.side == side }

    fun find(side: Side, type: PieceType): List<Int> =
        (0 until Sq.COUNT).filter { cells[it]?.side == side && cells[it]?.type == type }

    fun king(side: Side): Int = find(side, PieceType.KING).firstOrNull() ?: -1

    /**
     * [from]의 기물이 갈 수 있는 모든 자리. 아군이 있는 자리도 넣는데, 그 자리는 "지키고 있는" 자리다.
     * 멱, 포 다리, 궁성 대각선은 모두 반영하지만 자기 궁이 장군에 노출되는지는 따지지 않는다.
     */
    fun reach(from: Int): List<Int> {
        val p = cells[from] ?: return emptyList()
        val out = ArrayList<Int>(18)
        val c0 = Sq.col(from)
        val r0 = Sq.row(from)
        when (p.type) {
            PieceType.KING, PieceType.GUARD -> {
                for ((dc, dr) in ORTHO) {
                    if (Sq.valid(c0 + dc, r0 + dr)) {
                        val t = Sq.of(c0 + dc, r0 + dr)
                        if (Sq.inPalaceOf(t, p.side)) out.add(t)
                    }
                }
                for (t in Sq.diagonals[from]) out.add(t)
            }

            PieceType.SOLDIER -> {
                val f = p.side.forward
                for ((dc, dr) in arrayOf(intArrayOf(0, f), intArrayOf(-1, 0), intArrayOf(1, 0))) {
                    if (Sq.valid(c0 + dc, r0 + dr)) out.add(Sq.of(c0 + dc, r0 + dr))
                }
                for (t in Sq.diagonals[from]) if (Sq.row(t) - r0 == f) out.add(t)
            }

            PieceType.CHARIOT -> {
                for ((dc, dr) in ORTHO) {
                    var c = c0 + dc
                    var r = r0 + dr
                    while (Sq.valid(c, r)) {
                        val t = Sq.of(c, r)
                        out.add(t)
                        if (cells[t] != null) break
                        c += dc; r += dr
                    }
                }
                for (t in Sq.diagonals[from]) {
                    out.add(t)
                    val c = 2 * Sq.col(t) - c0
                    val r = 2 * Sq.row(t) - r0
                    if (cells[t] == null && isPalaceCorner(from)) out.add(Sq.of(c, r))
                }
            }

            PieceType.CANNON -> {
                for ((dc, dr) in ORTHO) {
                    var c = c0 + dc
                    var r = r0 + dr
                    while (Sq.valid(c, r) && cells[Sq.of(c, r)] == null) { c += dc; r += dr }
                    if (!Sq.valid(c, r) || cells[Sq.of(c, r)]!!.type == PieceType.CANNON) continue
                    c += dc; r += dr
                    while (Sq.valid(c, r)) {
                        val t = Sq.of(c, r)
                        val q = cells[t]
                        if (q == null) out.add(t) else {
                            if (q.type != PieceType.CANNON) out.add(t)
                            break
                        }
                        c += dc; r += dr
                    }
                }
                if (isPalaceCorner(from)) {
                    val mid = Sq.diagonals[from][0]
                    val screen = cells[mid]
                    val t = Sq.of(2 * Sq.col(mid) - c0, 2 * Sq.row(mid) - r0)
                    if (screen != null && screen.type != PieceType.CANNON && cells[t]?.type != PieceType.CANNON) out.add(t)
                }
            }

            PieceType.HORSE, PieceType.ELEPHANT -> {
                val steps = if (p.type == PieceType.HORSE) 1 else 2
                for ((dc, dr) in ORTHO) {
                    if (!Sq.valid(c0 + dc, r0 + dr) || cells[Sq.of(c0 + dc, r0 + dr)] != null) continue
                    for (side in intArrayOf(-1, 1)) {
                        val ddc = if (dc == 0) side else dc
                        val ddr = if (dr == 0) side else dr
                        var c = c0 + dc
                        var r = r0 + dr
                        var ok = true
                        for (i in 1..steps) {
                            c += ddc; r += ddr
                            if (!Sq.valid(c, r)) { ok = false; break }
                            if (i < steps && cells[Sq.of(c, r)] != null) { ok = false; break }
                        }
                        if (ok) out.add(Sq.of(c, r))
                    }
                }
            }
        }
        return out
    }

    private fun isPalaceCorner(sq: Int) = Sq.diagonals[sq].size == 1

    fun canReach(from: Int, to: Int): Boolean = to in reach(from)

    /** [side]의 기물 중 [sq]로 갈 수 있는 것들(잡거나 지킬 수 있는 것들) */
    fun attackers(sq: Int, side: Side): List<Int> = squaresOf(side).filter { it != sq && canReach(it, sq) }

    fun checkers(side: Side): List<Int> = king(side).let { if (it < 0) emptyList() else attackers(it, side.other) }

    fun inCheck(side: Side): Boolean = checkers(side).isNotEmpty()

    fun isLegal(m: Move, side: Side): Boolean {
        if (cells[m.from]?.side != side) return false
        if (m.isPass) return m.from == king(side) && !inCheck(side)
        val target = cells[m.to]
        if (target?.side == side || target?.type == PieceType.KING) return false
        return canReach(m.from, m.to) && !after(m).inCheck(side)
    }

    fun legalMovesFrom(from: Int): List<Move> {
        val side = cells[from]?.side ?: return emptyList()
        return reach(from).map { Move(from, it) }.filter { isLegal(it, side) }
    }

    fun legalMoves(side: Side): List<Move> {
        val out = ArrayList<Move>()
        for (s in squaresOf(side)) out.addAll(legalMovesFrom(s))
        if (!inCheck(side)) king(side).let { if (it >= 0) out.add(Move(it, it)) }
        return out
    }

    fun isMated(side: Side): Boolean = inCheck(side) && legalMoves(side).isEmpty()

    fun points(side: Side): Int = squaresOf(side).sumOf { cells[it]!!.type.points }

    /** 지금 어느 쪽 차례인지까지 담은 FEN */
    fun fen(turn: Side): String = placement() + if (turn == Side.CHO) " w - - 0 1" else " b - - 0 1"

    fun placement(): String = (0..9).joinToString("/") { r ->
        val sb = StringBuilder()
        var empty = 0
        for (c in 0..8) {
            val p = cells[Sq.of(c, r)]
            if (p == null) empty++ else {
                if (empty > 0) { sb.append(empty); empty = 0 }
                sb.append(p.fen)
            }
        }
        if (empty > 0) sb.append(empty)
        sb.toString()
    }

    override fun equals(other: Any?): Boolean = other is Board && cells.contentEquals(other.cells)
    override fun hashCode(): Int = cells.contentHashCode()
    override fun toString(): String = placement()

    companion object {
        fun fromFen(fen: String): Board {
            val cells = arrayOfNulls<Piece>(Sq.COUNT)
            val rows = fen.substringBefore(' ').split('/')
            require(rows.size == 10) { "FEN 행 수 오류: $fen" }
            rows.forEachIndexed { r, line ->
                var c = 0
                for (ch in line) {
                    if (ch.isDigit()) c += ch - '0' else {
                        val type = requireNotNull(PieceType.fromFen(ch)) { "알 수 없는 기물: $ch" }
                        cells[Sq.of(c, r)] = Piece(if (ch.isUpperCase()) Side.CHO else Side.HAN, type)
                        c++
                    }
                }
                require(c == 9) { "FEN 열 수 오류: $line" }
            }
            return Board(cells)
        }

        fun start(cho: Setup, han: Setup): Board = fromFen(
            "r${han.fenFor(Side.HAN)}r/4k4/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/4K4/R${cho.fenFor(Side.CHO)}R"
        )
    }
}

/** 상차림 4종. 이름은 그 진영에서 바라본 왼쪽→오른쪽 순서다. */
enum class Setup(val label: String, val nickname: String) {
    MA_SANG_MA_SANG("마상마상", "오른상차림"),
    SANG_MA_SANG_MA("상마상마", "왼상차림"),
    MA_SANG_SANG_MA("마상상마", "안상차림"),
    SANG_MA_MA_SANG("상마마상", "바깥상차림");

    /** 양 끝 차를 뺀 가운데 7칸의 FEN */
    fun fenFor(side: Side): String {
        val l = label.map { if (it == '마') 'n' else 'b' }
        val ordered = if (side == Side.CHO) l else l.reversed()
        val s = "${ordered[0]}${ordered[1]}a1a${ordered[2]}${ordered[3]}"
        return if (side == Side.CHO) s.uppercase() else s
    }
}
