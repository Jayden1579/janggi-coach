package kr.janggicoach.core

enum class EndReason(val label: String) {
    CHECKMATE("외통"),
    POINTS_BY_PASS("양쪽 모두 한수쉼 → 점수 계산"),
    POINTS_BY_REPETITION("같은 국면 4회 반복 → 점수 계산"),
    POINTS_BY_MOVE_LIMIT("100수 동안 기물을 잡지 못함 → 점수 계산"),
    PERPETUAL_CHECK("연속 장군 반복은 반칙패"),
    MOVE_REPETITION("같은 수 반복은 반칙패"),
    RESIGN("기권"),
}

data class GameResult(val winner: Side, val reason: EndReason)

/** 점수제에서 한(후수)이 받는 덤 */
const val HAN_BONUS = 1.5

/**
 * 한 판의 진행 기록. 규칙은 Fairy-Stockfish의 `janggimodern`에 맞춘다.
 * 빅장 없음, 한수쉼 허용(장군일 때는 불가), 무승부 대신 점수 계산.
 */
class Game private constructor(private val nodes: List<Node>) {

    private class Node(
        val board: Board,
        val turn: Side,
        val move: Move?,
        val captured: Piece?,
        /** 둘 차례인 쪽이 장군을 받고 있는가 */
        val checked: Boolean,
        /** 기물을 잡은 뒤 지난 수 */
        val quiet: Int,
    )

    val board: Board get() = nodes.last().board
    val turn: Side get() = nodes.last().turn
    val inCheck: Boolean get() = nodes.last().checked
    val moves: List<Move> get() = nodes.drop(1).map { it.move!! }
    val lastMove: Move? get() = nodes.last().move
    val ply: Int get() = nodes.size - 1
    val startFen: String get() = nodes[0].board.fen(nodes[0].turn)

    fun boardAt(ply: Int): Board = nodes[ply].board

    fun play(m: Move): Game {
        require(board.isLegal(m, turn)) { "둘 수 없는 수: ${m.uci}" }
        val captured = if (m.isPass) null else board[m.to]
        val next = board.after(m)
        return Game(
            nodes + Node(next, turn.other, m, captured, next.inCheck(turn.other), if (captured != null) 0 else nodes.last().quiet + 1)
        )
    }

    fun undo(count: Int): Game = Game(nodes.dropLast(count.coerceAtMost(nodes.size - 1)))

    /** 규칙상 둘 수 있는 수. 두는 즉시 반칙패가 되는 반복수는 뺀다. */
    fun legalMoves(): List<Move> {
        val all = board.legalMoves(turn)
        val fair = all.filterNot { m ->
            val r = play(m).result
            r != null && r.winner != turn && (r.reason == EndReason.MOVE_REPETITION || r.reason == EndReason.PERPETUAL_CHECK)
        }
        return fair.ifEmpty { all }
    }

    val result: GameResult? by lazy { computeResult() }

    private fun byPoints(reason: EndReason): GameResult {
        val diff = board.points(Side.CHO) - board.points(Side.HAN) - HAN_BONUS
        return GameResult(if (diff > 0) Side.CHO else Side.HAN, reason)
    }

    private fun computeResult(): GameResult? {
        val n = nodes.lastIndex
        if (board.isMated(turn)) return GameResult(turn.other, EndReason.CHECKMATE)
        if (n >= 2 && nodes[n].move!!.isPass && nodes[n - 1].move!!.isPass) return byPoints(EndReason.POINTS_BY_PASS)
        if (nodes[n].quiet >= 200) return byPoints(EndReason.POINTS_BY_MOVE_LIMIT)
        return repetitionResult(n)
    }

    /** 엔진 Position::is_optional_game_end()의 반복 규칙을 그대로 옮긴 것 */
    private fun repetitionResult(n: Int): GameResult? {
        val end = minOf(nodes[n].quiet, n)
        if (end < 4) return null
        val st = nodes[n]
        var p = n - 2
        var count = 0
        var perpetualThem = st.checked && nodes[p].checked
        var perpetualUs = nodes[n - 1].checked && nodes[p - 1].checked
        val last = st.move!!
        val movedType = st.board[last.to]?.type
        // 궁·사는 자기 궁성 밖으로 못 나가므로 반복 금지 대상이 아니다.
        val roams = movedType != PieceType.KING && movedType != PieceType.GUARD
        var rep = if (!last.isPass && !nodes[n - 1].checked && !nodes[p - 1].checked && roams) {
            val prev = nodes[p].move!!
            if (prev == last.reversed && !prev.isPass) 2 else if (prev.isPass) 1 else 0
        } else 0

        var i = 4
        while (i <= end) {
            val older = nodes[p - 2].move
            if (rep > 0) {
                if (i + 1 <= end && nodes[p - 3].checked) rep = 0
                else if (rep < 4) {
                    val ref = if (rep == 1) last else nodes[p].move!!
                    rep = if (older != null && older == ref.reversed) rep + 1 else 0
                } else {
                    if (older != null && nodes[p - 2].captured == null && nodes[p].move!!.from == older.to) {
                        return GameResult(st.turn, EndReason.MOVE_REPETITION)
                    }
                    rep = 0
                }
            }
            p -= 2
            perpetualThem = perpetualThem && nodes[p].checked
            if (nodes[p].turn == st.turn && nodes[p].board == st.board && ++count + 1 == 4) {
                return when {
                    perpetualThem -> GameResult(st.turn, EndReason.PERPETUAL_CHECK)
                    perpetualUs -> GameResult(st.turn.other, EndReason.PERPETUAL_CHECK)
                    else -> byPoints(EndReason.POINTS_BY_REPETITION)
                }
            }
            if (i + 1 <= end) perpetualUs = perpetualUs && nodes[p - 1].checked
            i += 2
        }
        return null
    }

    companion object {
        fun start(cho: Setup, han: Setup): Game = from(Board.start(cho, han), Side.CHO)

        fun from(board: Board, turn: Side): Game =
            Game(listOf(Node(board, turn, null, null, board.inCheck(turn), 0)))

        /** 저장해 둔 판을 되살린다. 둘 수 없는 수를 만나면 거기서 멈춘다. */
        fun replay(startFen: String, uciMoves: List<String>): Game {
            var g = from(Board.fromFen(startFen), if (startFen.split(' ').getOrNull(1) == "b") Side.HAN else Side.CHO)
            for (u in uciMoves) {
                val m = Move.fromUci(u) ?: break
                if (!g.board.isLegal(m, g.turn)) break
                g = g.play(m)
            }
            return g
        }
    }
}
