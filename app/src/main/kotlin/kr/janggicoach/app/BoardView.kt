package kr.janggicoach.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kr.janggicoach.core.Board
import kr.janggicoach.core.Move
import kr.janggicoach.core.Piece
import kr.janggicoach.core.PieceType
import kr.janggicoach.core.Side
import kr.janggicoach.core.Sq
import kotlin.math.hypot
import kotlin.math.roundToInt

data class Arrow(val move: Move, val color: Color)

object BoardColors {
    val board = Color(0xFFEFDBB2)
    val line = Color(0xFFA98A5B)
    val label = Color(0xFF8C7044)
    val face = Color(0xFFFFFFFF)
    val rim = Color(0xFFD5CEC2)
    val shadow = Color(0x24503A14)
    val cho = Color(0xFF1B4B9B)
    val han = Color(0xFFCB2B2B)
    val threat = Color(0xFFE5484D)
    val advice = Color(0xFF2B7DE9)
    val focus = Color(0xFFF2A516)
    val last = Color(0xFF7D6134)
}

// 좌표 숫자가 놓이는 왼쪽·아래쪽 여백을 반대쪽보다 넓게 둔다.
internal const val LEFT = 0.82f
private const val RIGHT = 0.55f
internal const val TOP = 0.55f
private const val BOTTOM = 0.82f
internal const val WIDTH = 8 + LEFT + RIGHT
private const val HEIGHT = 9 + TOP + BOTTOM
const val BOARD_RATIO = WIDTH / HEIGHT

/**
 * 장기판. [viewer] 진영이 항상 아래쪽에 온다.
 * 한으로 둘 때는 판을 180도 돌리므로 좌표 숫자도 함께 돌아간다.
 */
@Composable
fun BoardView(
    board: Board,
    viewer: Side,
    lastMove: Move?,
    selected: Int?,
    targets: List<Int>,
    highlights: List<Int>,
    arrows: List<Arrow>,
    hanja: Boolean,
    onTap: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** 아직 정해지지 않아 글자 없이 그릴 자리 */
    blank: Set<Int> = emptySet(),
    /** 움직이던 말이 놓일 때 부른다. 상대 말을 잡았으면 true */
    onLand: (Boolean) -> Unit = {},
) {
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val fonts = remember { PieceFonts() }
    val tap by rememberUpdatedState(onTap)
    val land by rememberUpdatedState(onLand)
    val flipped = viewer == Side.HAN

    // 마지막으로 둔 기물이 미끄러지듯 움직이게 한다.
    val slide = remember { Animatable(1f) }
    // 장군을 받은 진영과 알림이 진행된 정도
    var checked by remember { mutableStateOf<Side?>(null) }
    val call = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(board) }
    val moving = lastMove?.takeIf { !it.isPass && shown != board && board[it.to] != null && shown[it.from] == board[it.to] }
    LaunchedEffect(board) {
        checked = null
        if (moving != null) {
            val taking = shown[moving.to] != null
            slide.snapTo(0f)
            // 움직임의 끝부분은 아주 느려서, 눈에 멈춘 것처럼 보이는 때에 맞춰 소리를 낸다.
            launch { delay(200); land(taking) }
            slide.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
        }
        shown = board
        val rival = moving?.let { board[it.to]!!.side.other }
        if (rival != null && board.inCheck(rival)) {
            call.snapTo(0f)
            checked = rival
            call.animateTo(1f, tween(CHECK_CALL_MS, easing = LinearEasing))
            checked = null
        }
    }
    val progress = if (moving != null) slide.value.let { if (it == 1f && shown != board && !slide.isRunning) 0f else it } else 1f

    Canvas(
        modifier
            .aspectRatio(BOARD_RATIO)
            .semantics {
                contentDescription = "장기판. ${viewer.label} 진영이 아래쪽"
                checked?.let { stateDescription = "${it.label} 진영이 장군을 받음" }
            }
            .pointerInput(flipped) {
                detectTapGestures { p ->
                    val cell = size.width / WIDTH
                    val c = ((p.x / cell) - LEFT).roundToInt()
                    val r = ((p.y / cell) - TOP).roundToInt()
                    if (Sq.valid(c, r)) tap(if (flipped) Sq.of(8 - c, 9 - r) else Sq.of(c, r))
                }
            }
    ) {
        val cell = size.width / WIDTH
        fun at(sq: Int): Offset {
            val c = if (flipped) 8 - Sq.col(sq) else Sq.col(sq)
            val r = if (flipped) 9 - Sq.row(sq) else Sq.row(sq)
            return Offset((LEFT + c) * cell, (TOP + r) * cell)
        }

        drawBoardLines(cell, ::at)
        drawLabels(cell, measurer, ::at, flipped)

        val last = lastMove?.takeIf { !it.isPass }
        last?.let { drawCircle(BoardColors.last.copy(alpha = 0.45f), cell * 0.10f, at(it.from)) }

        fun piece(sq: Int) {
            val p = board[sq] ?: return
            val rim = when (sq) {
                selected -> BoardColors.advice
                last?.to -> BoardColors.last
                else -> null
            }
            drawPiece(p, at(sq), cell, measurer, fonts, hanja, rim, blank = sq in blank)
        }
        // 화살표가 뛰어넘는 말은 글자가 가려지지 않게 화살표 위에 그린다.
        val ends = arrows.flatMap { listOf(it.move.from, it.move.to) }
        val jumped = arrows.flatMap { it.move.path }.filter { it !in ends }
        for (sq in 0 until Sq.COUNT) if (sq !in jumped && sq != moving?.to) piece(sq)
        if (moving != null) {
            val a = at(moving.from)
            val b = at(moving.to)
            drawPiece(board[moving.to]!!, a + (b - a) * progress, cell, measurer, fonts, hanja, BoardColors.last)
        }

        for (sq in highlights) board[sq]?.let { drawRing(it, at(sq), cell, BoardColors.focus) }
        for (sq in targets) {
            val p = board[sq]
            if (p == null) drawCircle(BoardColors.advice.copy(alpha = 0.55f), cell * 0.10f, at(sq))
            else drawRing(p, at(sq), cell, BoardColors.advice)
        }
        for (a in arrows) if (!a.move.isPass) {
            val route = (listOf(a.move.from) + a.move.path + a.move.to).map(::at)
            drawArrow(route, a.color, cell, board[a.move.to]?.let { radiusOf(it.type, cell) + cell * 0.03f } ?: 0f)
        }
        for (sq in jumped) if (sq != moving?.to) piece(sq)
        checked?.let { drawCheckCall(call.value * CHECK_CALL_MS, it, at(board.king(it)), cell, measurer, fonts) }
    }
}

/** 장군 알림이 보이는 시간 */
const val CHECK_CALL_MS = 1300

/** 장군을 받은 궁 둘레로 물결이 퍼지고, 판 가운데에 부른 쪽 색으로 "장군!"이 찍혔다가 사라진다. */
private fun DrawScope.drawCheckCall(ms: Float, checked: Side, king: Offset, cell: Float, measurer: TextMeasurer, fonts: PieceFonts) {
    val color = if (checked == Side.CHO) BoardColors.han else BoardColors.cho
    val radius = radiusOf(PieceType.KING, cell)
    for (i in 0..1) {
        val t = (ms - i * 380f) / 700f
        if (t in 0f..1f) drawPath(octagon(king, radius * (1f + 0.9f * t)), color.copy(alpha = 0.85f * (1f - t)), style = Stroke(cell * 0.09f * (1f - 0.5f * t)))
    }
    val shown = (ms / 130f).coerceAtMost(1f) * ((CHECK_CALL_MS - ms) / 260f).coerceIn(0f, 1f)
    val press = 1f - (ms / 190f).coerceAtMost(1f)
    val em = cell * 2.2f
    val t = measurer.measure("장군!", TextStyle(fontSize = em.toSp(), fontFamily = fonts.call))
    val at = center - Offset(t.size.width / 2f, t.size.height / 2f)
    // 큰 글자가 내려와 찍히는 느낌. 말 위에서도 읽히도록 흰 테두리를 두른다.
    scale(1f + 0.7f * press * press, center) {
        drawText(t, BoardColors.face, at, alpha = shown, drawStyle = Stroke(cell * 0.3f, join = StrokeJoin.Round))
        drawText(t, color, at, alpha = shown, drawStyle = Fill)
    }
}

private fun DrawScope.drawBoardLines(cell: Float, at: (Int) -> Offset) {
    drawRoundRect(BoardColors.board, size = size, cornerRadius = CornerRadius(cell * 0.12f))
    val w = cell * 0.02f
    for (r in 0..9) drawLine(BoardColors.line, at(Sq.of(0, r)), at(Sq.of(8, r)), w)
    for (c in 0..8) drawLine(BoardColors.line, at(Sq.of(c, 0)), at(Sq.of(c, 9)), w)
    for (top in intArrayOf(0, 7)) {
        drawLine(BoardColors.line, at(Sq.of(3, top)), at(Sq.of(5, top + 2)), w)
        drawLine(BoardColors.line, at(Sq.of(5, top)), at(Sq.of(3, top + 2)), w)
    }
}

private fun DrawScope.drawLabels(cell: Float, measurer: TextMeasurer, at: (Int) -> Offset, flipped: Boolean) {
    val style = TextStyle(color = BoardColors.label, fontSize = (cell * 0.25f).toSp())
    fun put(text: String, center: Offset) {
        val t = measurer.measure(text, style)
        drawText(t, topLeft = center - Offset(t.size.width / 2f, t.size.height / 2f))
    }
    for (c in 0..8) put("${c + 1}", Offset(at(Sq.of(c, 0)).x, size.height - cell * 0.17f))
    for (r in 0..9) put("${(r + 1) % 10}", Offset(cell * 0.17f, at(Sq.of(if (flipped) 8 else 0, r)).y))
}

/** 모서리를 살짝 둥글린 정팔각형 */
private fun octagon(center: Offset, radius: Float): Path {
    val k = radius * 0.4142f
    val corners = listOf(-k to -radius, k to -radius, radius to -k, radius to k, k to radius, -k to radius, -radius to k, -radius to -k)
        .map { (x, y) -> center + Offset(x, y) }
    return Path().apply {
        for (i in corners.indices) {
            val c = corners[i]
            val from = c + (corners[(i + 7) % 8] - c) * 0.16f
            val to = c + (corners[(i + 1) % 8] - c) * 0.16f
            if (i == 0) moveTo(from.x, from.y) else lineTo(from.x, from.y)
            quadraticTo(c.x, c.y, to.x, to.y)
        }
        close()
    }
}

private fun radiusOf(type: PieceType, cell: Float) = cell * when (type) {
    PieceType.KING -> 0.47f
    PieceType.GUARD, PieceType.SOLDIER -> 0.33f
    else -> 0.41f
}

/** 휴대폰에 든 글꼴과 상관없이 말이 똑같이 보이도록 앱에 넣은 글꼴을 쓴다. */
internal class PieceFonts {
    val hanja = FontFamily(Font(R.font.piece_hanja))
    val hangul = FontFamily(Font(R.font.piece_hangul))
    val call = FontFamily(Font(R.font.check_call))
}

internal fun DrawScope.drawPiece(p: Piece, center: Offset, cell: Float, measurer: TextMeasurer, fonts: PieceFonts, hanja: Boolean, rim: Color?, blank: Boolean = false) {
    val radius = radiusOf(p.type, cell)
    drawPath(octagon(center + Offset(0f, cell * 0.035f), radius), BoardColors.shadow)
    val body = octagon(center, radius)
    drawPath(body, BoardColors.face)
    drawPath(body, rim ?: BoardColors.rim, style = Stroke(cell * if (rim != null) 0.04f else 0.02f))
    if (blank) {
        // 무엇이 올지 모르는 말. 가운데 점만 찍는다.
        drawCircle((if (p.side == Side.CHO) BoardColors.cho else BoardColors.han).copy(alpha = 0.5f), radius * 0.16f, center)
        return
    }
    val em = radius * if (hanja) 1.36f else 1.24f
    val t = measurer.measure(
        if (hanja) p.hanja else p.hangul,
        TextStyle(
            color = if (p.side == Side.CHO) BoardColors.cho else BoardColors.han,
            fontSize = em.toSp(),
            fontFamily = if (hanja) fonts.hanja else fonts.hangul,
        ),
    )
    // 두 글꼴 모두 글자가 기준선 위 0.38em을 중심으로 그려져 있다.
    drawText(t, topLeft = Offset(center.x - t.size.width / 2f, center.y + em * 0.38f - t.firstBaseline))
}

/** 말 둘레의 팔각 테두리 */
private fun DrawScope.drawRing(p: Piece, center: Offset, cell: Float, color: Color) =
    drawPath(octagon(center, radiusOf(p.type, cell) + cell * 0.045f), color, style = Stroke(cell * 0.055f))

/** 판 밖에서 말 하나만 보여 줄 때 쓴다. */
@Composable
fun PieceIcon(piece: Piece, hanja: Boolean, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val fonts = remember { PieceFonts() }
    Canvas(modifier) { drawPiece(piece, center, size.minDimension, measurer, fonts, hanja, null) }
}

/**
 * [route]의 자리들을 차례로 잇는 화살표. 마와 상은 가는 길대로 한 번 꺾인다.
 * [gap]은 화살촉이 도착점에서 떨어질 거리. 잡는 말의 글자를 가리지 않게 말 가장자리에서 멈춘다.
 */
internal fun DrawScope.drawArrow(route: List<Offset>, color: Color, cell: Float, gap: Float) {
    fun direction(a: Offset, b: Offset) = (b - a).let { it / hypot(it.x, it.y) }
    val u = direction(route[route.size - 2], route.last())
    val n = Offset(-u.y, u.x)
    val head = cell * 0.28f
    val start = route[0] + direction(route[0], route[1]) * (cell * 0.34f)
    // 한 칸짜리 수는 화살표가 너무 짧아지지 않게 말 쪽으로 조금 더 들어간다.
    val tip = route.last() - u * (if (route.size == 2) minOf(gap, cell * 0.34f) else gap)
    val neck = tip - u * head
    val c = color.copy(alpha = 0.8f)
    // 꺾이는 곳이 겹쳐서 진해지지 않도록 한 줄로 이어 그린다.
    drawPath(Path().apply {
        moveTo(start.x, start.y)
        for (p in route.subList(1, route.size - 1)) lineTo(p.x, p.y)
        lineTo(neck.x, neck.y)
    }, c, style = Stroke(cell * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(neck.x + n.x * head * 0.55f, neck.y + n.y * head * 0.55f)
        lineTo(neck.x - n.x * head * 0.55f, neck.y - n.y * head * 0.55f)
        close()
    }, c)
}
