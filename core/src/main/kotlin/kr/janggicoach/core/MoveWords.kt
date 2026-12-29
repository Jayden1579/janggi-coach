package kr.janggicoach.core

import kotlin.math.abs
import kotlin.math.max

/**
 * "왼쪽 마를 올려줘"처럼 두는 말을 규칙으로 알아듣는다. 좌우와 앞뒤는 [viewer]가 보는 화면 기준이다.
 * 말 하나를 잘못 고르면 엉뚱한 수가 두어지므로, 이 일은 AI에 맡기지 않는다.
 */
class MoveWords(private val viewer: Side) {

    /** 말에서 읽어 낸 것 */
    data class Reading(
        /** 가리킨 기물이 될 수 있는 자리들 */
        val pieces: List<Int>,
        /** 말한 방향이나 자리에 맞는, 실제로 둘 수 있는 수들 */
        val moves: List<Move>,
        /** 어디로 갈지 말했는가 */
        val aimed: Boolean,
        /** 말한 도착 자리(못 가는 자리일 수도 있다) */
        val square: Int?,
        /** 자리를 맡겼는가("좋은 쪽으로") */
        val best: Boolean,
    )

    enum class Order { UNDO, PASS, KEEP, BEST }

    private fun x(sq: Int) = if (viewer == Side.CHO) Sq.col(sq) else 8 - Sq.col(sq)
    private fun y(sq: Int) = if (viewer == Side.CHO) Sq.row(sq) else 9 - Sq.row(sq)

    fun isQuestion(text: String) = QUESTION.containsMatchIn(text)

    /** 판을 움직여 달라는 뜻이 있을 수 있는가. 묻기만 하는 말이면 false */
    fun mayAct(text: String) = !isQuestion(text) || COMMAND.containsMatchIn(text)

    /** 기물을 말하지 않는 짧은 부탁 */
    fun order(text: String): Order? {
        val t = text.trim().trimEnd('.', '!', '~')
        return when {
            isQuestion(t) || t.length > 16 -> null
            UNDO.matches(t) -> Order.UNDO
            PASS.matches(t) -> Order.PASS
            KEEP.matches(t) -> Order.KEEP
            ACCEPT.matches(t) -> Order.BEST
            else -> null
        }
    }

    /** "무르고 …"에서 무른 뒤에 하라는 말. 그런 말이 아니면 null */
    fun afterUndo(text: String): String? = UNDO_THEN.find(text)?.let { text.substring(it.range.last + 1) }

    /** 두는 말이 아니면 null. [loose]면 비슷하게 잘못 받아 적은 말도 기물로 본다. */
    fun read(text: String, game: Game, loose: Boolean = false): Reading? {
        val t = digits(text).trim()
        if (NOT.containsMatchIn(t) || TELLING.containsMatchIn(t)) return null
        val b = game.board
        val found = (if (loose) LOOSE else PIECE).findAll(t).toList()
        val takes = TAKE.containsMatchIn(t)
        fun type(m: MatchResult) = TYPES.getValue(m.groupValues[1])

        // "차로 포를 잡아"에서는 앞이 움직일 말, 뒤가 잡을 말이다.
        val mover = if (takes) found.firstOrNull { it.groupValues[2].endsWith("로") } ?: found.firstOrNull()?.takeIf { found.size > 1 } else found.firstOrNull()
        val prey = if (takes) found.lastOrNull { it !== mover } else null
        // "졸을 차 옆으로"처럼 다른 기물에 견주어 말하면 규칙으로 풀지 않는다.
        if (found.size > (if (takes) 2 else 1)) return null
        if (!takes && mover != null && ENEMY.containsMatchIn(t)) return null
        var after: String
        var aim = ""
        var pieces: List<Int>
        if (mover != null) {
            var before = t.substring(if (prey != null && prey.range.first < mover.range.first) prey.range.last + 1 else 0, mover.range.first)
            // "위로 왼쪽 마를 올려"처럼 방향을 먼저 말하기도 한다.
            before = TOWARD.replace(before) { aim += " " + it.value; " " }
            after = t.substring(mover.range.last + 1) + aim
            pieces = pick(b, b.squaresOf(viewer).filter { b[it]!!.type == type(mover) }, before) ?: return null
        } else if (prey != null) {
            // "포를 잡아줘"처럼 무엇으로 잡을지 말하지 않았다.
            after = t
            pieces = b.squaresOf(viewer)
        } else {
            // "28을 47로"
            val n = SQUARE.findAll(t).toList()
            if (n.size != 2) return null
            val from = Sq.fromLabel(n[0].value)
            if (b[from]?.side != viewer) return null
            after = t.substring(n[0].range.last + 1)
            pieces = listOf(from)
        }

        val legal = game.legalMoves().filter { !it.isPass }
        val square = if (prey != null) null else SQUARE.findAll(after).lastOrNull()?.let { Sq.fromLabel(it.value) }
        val preyWords = prey?.let { t.substring(if (mover != null && mover.range.first < it.range.first) mover.range.last + 1 else 0, it.range.first) }
        val best = BEST.containsMatchIn(after)
        var aimed = true
        val fit: (Move) -> Boolean = when {
            prey != null -> {
                val all = b.squaresOf(viewer.other).filter { b[it]!!.type == type(prey) }
                val meant = pick(b, all, preyWords!!) ?: return null
                val f: (Move) -> Boolean = { m -> m.to in meant }
                f
            }
            square != null -> { m -> m.to == square }
            else -> direction(after, pieces.map { b[it]!!.type }.distinct().singleOrNull()).also { aimed = it != null } ?: { true }
        }
        val moves = legal.filter { it.from in pieces && fit(it) }
        // 말한 대로 갈 수 있는 말이 하나뿐이면 그 말을 가리킨 것이다.
        if (!aimed && !best && !MOVING.containsMatchIn(after)) return null
        if (aimed && pieces.size > 1) moves.map { it.from }.distinct().let { if (it.size == 1) pieces = it }
        return Reading(pieces, moves, aimed || best, square ?: prey?.let { moves.firstOrNull()?.to }, best)
    }

    /** 되물은 뒤의 짧은 대답에서 기물을 고른다. "왼쪽", "20 마", "두 번째" */
    fun choosePiece(text: String, b: Board, among: List<Int>): List<Int>? {
        val t = digits(text)
        SQUARE.find(t)?.let { n -> return listOf(Sq.fromLabel(n.value)).filter { it in among }.ifEmpty { null } }
        return if (SIDE_WORD.containsMatchIn(t)) pick(b, among, t)?.takeIf { it.size < among.size } else null
    }

    /** 되물은 뒤의 짧은 대답에서 갈 자리를 고른다. "38로", "안쪽으로", "좋은 쪽" */
    fun chooseMove(text: String, b: Board, among: List<Move>): List<Move>? {
        val t = digits(text)
        // "그럼 오른쪽 마를 올려줘"는 대답이 아니라 새로 하는 말이다.
        if (PIECE.containsMatchIn(t)) return null
        SQUARE.findAll(t).lastOrNull()?.let { n -> return among.filter { it.to == Sq.fromLabel(n.value) }.ifEmpty { null } }
        if (BEST.containsMatchIn(t)) return among
        val fit = direction(t.replace(Regex("(왼|오른)쪽(?!으로)"), "$1쪽으로"), b[among[0].from]?.type) ?: return null
        return among.filter(fit).ifEmpty { null }
    }

    /** 기물 앞에 붙은 말로 [all] 가운데 어느 것인지 좁힌다. 말이 없으면 모두 돌려준다. */
    private fun pick(b: Board, all: List<Int>, words: String): List<Int>? {
        SQUARE.findAll(words).lastOrNull()?.let { n -> return listOf(Sq.fromLabel(n.value)).filter { it in all }.ifEmpty { null } }
        val sorted = all.sortedWith(compareBy({ x(it) }, { -y(it) }))
        val right = RIGHT.containsMatchIn(words)
        val left = LEFT.containsMatchIn(words)
        val line = if (right) sorted.reversed() else sorted
        ORDINAL.find(words)?.let { o -> return listOfNotNull(line.getOrNull(COUNT.getValue(o.groupValues[1]) - 1)).ifEmpty { null } }
        if (KING_FRONT.containsMatchIn(words)) {
            val k = b.king(viewer)
            return all.filter { x(it) == x(k) && y(it) < y(k) }.sortedByDescending { y(it) }.take(1).ifEmpty { null }
        }
        if (left || right) {
            if (all.size <= 2 || END.containsMatchIn(words)) return line.take(1)
            return line.filter { if (right) x(it) > 4 else x(it) < 4 }.ifEmpty { line.take(1) }
        }
        if (CENTER.containsMatchIn(words)) return all.minOfOrNull { abs(x(it) - 4) }?.let { d -> all.filter { abs(x(it) - 4) == d } }
        return all
    }

    private fun direction(words: String, type: PieceType?): ((Move) -> Boolean)? {
        val jumps = type == PieceType.HORSE || type == PieceType.ELEPHANT
        val up = UP.containsMatchIn(words)
        val down = !up && DOWN.containsMatchIn(words)
        val left = LEFT_TO.containsMatchIn(words)
        val right = RIGHT_TO.containsMatchIn(words)
        val side = ASIDE.containsMatchIn(words)
        val inner = INNER.containsMatchIn(words)
        val outer = OUTER.containsMatchIn(words)
        val steps = STEPS.find(words)?.let { COUNT[it.groupValues[1]] ?: it.groupValues[1].toIntOrNull() }
        if (!(up || down || left || right || side || inner || outer || steps != null)) return null
        return fit@{ m ->
            val dx = x(m.to) - x(m.from)
            val dy = y(m.to) - y(m.from)
            val across = left || right || side || inner || outer
            if (up && dy >= 0 || down && dy <= 0) return@fit false
            if (left && dx >= 0 || right && dx <= 0) return@fit false
            if (side && dx == 0) return@fit false
            val nearer = abs(x(m.to) - 4) - abs(x(m.from) - 4)
            if (inner && nearer >= 0 || outer && nearer <= 0) return@fit false
            if (!jumps) {
                // 곧게 가는 말은 "위로"가 곧장 위, "옆으로"가 곧장 옆이다.
                if ((up || down) && !across && dx != 0) return@fit false
                if (across && !(up || down) && dy != 0) return@fit false
                if (steps != null && max(abs(dx), abs(dy)) != steps) return@fit false
            }
            true
        }
    }

    private companion object {
        val TYPES = mapOf(
            "차" to PieceType.CHARIOT, "포" to PieceType.CANNON, "마" to PieceType.HORSE, "상" to PieceType.ELEPHANT, "사" to PieceType.GUARD,
            "졸" to PieceType.SOLDIER, "병" to PieceType.SOLDIER, "궁" to PieceType.KING, "왕" to PieceType.KING,
            // 음성 인식이 잘 헷갈리는 소리
            "말" to PieceType.HORSE, "조" to PieceType.SOLDIER, "좋" to PieceType.SOLDIER, "존" to PieceType.SOLDIER, "돌" to PieceType.SOLDIER, "줄" to PieceType.SOLDIER,
            "자" to PieceType.CHARIOT, "보" to PieceType.CANNON, "쌍" to PieceType.ELEPHANT, "싸" to PieceType.GUARD,
        )
        const val HEAD = "(?<=^|\\s|쪽|째|\\d|끝|앞|우리|내|운데|있는)"
        const val TAIL = "(으로|로|을|를|은|는|이|가|도|만|좀)?(?=\\s|$|[,.!?]|\\d|왼|오른|위|앞|옆|뒤|올|한)"
        val PIECE = Regex("$HEAD(차|포|마|상|사|졸|병|(?:궁|왕)(?! ?앞))$TAIL")
        val LOOSE = Regex("$HEAD(차|포|마|상|사|졸|병|(?:궁|왕)(?! ?앞)|말|조|좋|존|돌|줄|자|보|쌍|싸)$TAIL")
        val SQUARE = Regex("(?<!\\d)[1-9]\\d(?!\\d)")
        val COUNT = mapOf("첫" to 1, "한" to 1, "두" to 2, "세" to 3, "네" to 4, "다섯" to 5, "여섯" to 6, "일곱" to 7, "여덟" to 8,
            "1" to 1, "2" to 2, "3" to 3, "4" to 4, "5" to 5)
        val ORDINAL = Regex("(첫|두|세|네|다섯|[1-5]) ?번 ?째")
        val STEPS = Regex("(한|두|세|네|다섯|여섯|일곱|여덟|[1-9]) ?칸")
        val LEFT = Regex("왼|좌측")
        val RIGHT = Regex("오른|우측")
        val END = Regex("맨|제일|가장|끝")
        val CENTER = Regex("가운데|중앙")
        val KING_FRONT = Regex("(궁|왕) ?앞")
        val SIDE_WORD = Regex("왼|오른|좌측|우측|번 ?째|가운데|중앙")
        val UP = Regex("올려|올리|올라|위로|위쪽|앞으로|앞에|전진|나가|내보내")
        val DOWN = Regex("내려|내리|뒤로|아래|후퇴")
        val LEFT_TO = Regex("왼쪽으?로?|왼편|좌측")
        val RIGHT_TO = Regex("오른쪽으?로?|오른편|우측")
        val ASIDE = Regex("옆")
        val INNER = Regex("가운데|중앙|안쪽|안으로")
        val OUTER = Regex("바깥|밖으로|변으로|구석")
        val BEST = Regex("좋은|나은|알아서|아무|추천")
        val TAKE = Regex("잡아|잡자|잡을래|잡고|먹어|먹자|따자|잡으면|먹으면")
        val QUESTION = Regex("\\?|어때|어떨|어떻|왜|뭐|뭘|무엇|무슨|어디(?!든|로든)|언제|누가|얼마|될까|할까|둘까|갈까|을까|나요|까요|가요|은가|는가|는지|알려|설명|보여|말해|(리|기|두|가|밀|으|하)면|있어$|있나|돼$|되나")
        val NOT = Regex("지 ?마(?![가-힣])|지 ?말|말고|말아|대신|아니")
        /** 이미 벌어진 일이나 느낌을 말하는 끝맺음. 시키는 말이 아니다. */
        val TELLING = Regex("(네|네요|구나|군|군요|잖아|거든|(었|았|했|겼|렸|졌)(어|어요|다|는데|습니다)?|같아|같아요|같은데|있어|있어요|없어|없어요|있다|없다)[.!~]*$")
        val ENEMY = Regex("상대|적의?\\s|저쪽")
        val MOVING = Regex("옮|움직|두|둬|둘|가|갈|밀|보내|놓")
        val TOWARD = Regex("(왼쪽|오른쪽|가운데 ?쪽|안쪽|바깥쪽|위쪽|앞쪽|아래쪽|뒤쪽|옆|위|앞|뒤|아래)으?로")
        val COMMAND = Regex("(두|하|가|무르|물리|쉬|옮기)자(?![가-힣])|(둬|두어|놔|놓아|옮겨|움직여|올려|내려|밀어|물러|보내|잡아|해) ?(줘(?!도)|주세요|줄래)|(두고|옮기고|무르고|물리고)(?![가-힣])|둘래|무를래|쉴래")
        val ACCEPT = Regex("(네가 |코치가 )?추천(한|하는|해 ?준)? ?(수|대로)?(로|대로)? ?(둬|둬 ?줘|둬 ?주세요|두자|둘래|둘게|가자|해 ?줘|하자)(요)?")
        val UNDO = Regex("(방금 (그 )?(수|거|것)?(를|는)? ?)?(한 ?수 ?)?(좀 ?)?(무르기|무를래요?|무르자|무를게요?|무르고 싶어요?|무르겠습니다|물러 ?(줘요?|주세요|봐)?|물려 ?(줘요?|주세요)?|물릴래요?|물리자|되돌려 ?(줘요?|주세요)?|취소( ?해? ?(줘요?|주세요)?)?|다시 둘래요?|다시 두기)")
        val UNDO_THEN = Regex("(무르고|물리고|물러서|물려서|되돌리고|취소하고)(?![가-힣])")
        val PASS = Regex("(이번에는? |이번 ?차례는? )?(한 ?수 ?)?(쉬자|쉴래요?|쉴게요?|쉬기|쉼|쉬어 ?(줘요?|주세요)?|쉬겠습니다)")
        val KEEP = Regex("(그냥 ?|그대로 ?|이대로 ?)+(둬요?|둘래요?|둘게요?|두자|두기|할래요?|하자|갈래요?|가자|진행( ?해| ?하자| ?할래요?)?|계속( ?해| ?하자)?)?")

        private const val ONES = "일이삼사오육칠팔구"
        private val NUMBER = Regex("(?<![가-힣])([이삼사오육칠팔구])?십([$ONES])?(?=\\s|$|[,.!?]|을|를|에|으로|로|차|포|마|상|사|졸|병|궁|말|자리)")

        /** "이십팔 마를 사십칠로" → "28 마를 47로" */
        fun digits(text: String): String = NUMBER.replace(text) { m ->
            val (a, c) = m.destructured
            "${if (a.isEmpty()) 1 else ONES.indexOf(a) + 1}${if (c.isEmpty()) 0 else ONES.indexOf(c) + 1}"
        }
    }
}
