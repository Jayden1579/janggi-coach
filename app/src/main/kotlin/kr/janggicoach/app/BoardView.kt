package kr.janggicoach.app

import android.content.res.Resources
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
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
    val line = Color(0xFF6B5030)
    val label = Color(0x996B5030)
    val shadow = Color(0xFF3A2A10)
    val cho = Color(0xFF1C3F87)
    val han = Color(0xFFC8102E)
    val threat = Color(0xFFE5484D)
    val advice = Color(0xFF2B7DE9)
    val focus = Color(0xFFF2A516)
    /** 고른 말과 마지막으로 움직인 말 둘레의 빛 */
    val picked = Color(0xFF00E5FF)
    val moved = Color(0xFFFF7A00)
}

// 말이 되도록 크게 보이게 여백을 줄인다. 좌표 숫자가 놓이는 왼쪽·아래쪽만 조금 넓다.
internal const val LEFT = 0.62f
private const val RIGHT = 0.5f
internal const val TOP = 0.54f
private const val BOTTOM = 0.68f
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
    onTap: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** 아직 정해지지 않아 글자 없이 그릴 자리 */
    blank: Set<Int> = emptySet(),
    /** 움직이던 말이 놓일 때 부른다. 상대 말을 잡았으면 true */
    onLand: (Boolean) -> Unit = {},
) {
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val art = rememberArt()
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

        drawWood(cell, art, ::at)
        drawLabels(cell, measurer, ::at, flipped)

        val last = lastMove?.takeIf { !it.isPass }
        last?.let { drawCircle(BoardColors.moved.copy(alpha = 0.6f), cell * 0.09f, at(it.from)) }

        fun piece(sq: Int) {
            val p = board[sq] ?: return
            val light = when (sq) {
                selected -> BoardColors.picked
                last?.to -> BoardColors.moved
                else -> null
            }
            // 고른 말은 손에 든 것처럼 조금 커진다.
            drawPiece(p, at(sq), if (sq == selected) cell * 1.08f else cell, art, light, blank = sq in blank)
        }
        // 화살표가 뛰어넘는 말은 글자가 가려지지 않게 화살표 위에 그린다.
        val ends = arrows.flatMap { listOf(it.move.from, it.move.to) }
        val jumped = arrows.flatMap { it.move.path }.filter { it !in ends }
        for (sq in 0 until Sq.COUNT) if (sq !in jumped && sq != moving?.to) piece(sq)
        if (moving != null) {
            val a = at(moving.from)
            val b = at(moving.to)
            drawPiece(board[moving.to]!!, a + (b - a) * progress, cell, art, BoardColors.moved)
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
        checked?.let { drawCheckCall(call.value * CHECK_CALL_MS, it, at(board.king(it)), cell, measurer) }
    }
}

private val CALL_FONT = FontFamily(Font(R.font.check_call))

/** 장군 알림이 보이는 시간 */
const val CHECK_CALL_MS = 1300

/** 장군을 받은 궁 둘레로 물결이 퍼지고, 판 가운데에 부른 쪽 색으로 "장군!"이 찍혔다가 사라진다. */
private fun DrawScope.drawCheckCall(ms: Float, checked: Side, king: Offset, cell: Float, measurer: TextMeasurer) {
    val color = if (checked == Side.CHO) BoardColors.han else BoardColors.cho
    val radius = radiusOf(PieceType.KING, cell)
    for (i in 0..1) {
        val t = (ms - i * 380f) / 700f
        if (t in 0f..1f) drawPath(octagon(king, radius * (1f + 0.9f * t)), color.copy(alpha = 0.85f * (1f - t)), style = Stroke(cell * 0.09f * (1f - 0.5f * t)))
    }
    val shown = (ms / 130f).coerceAtMost(1f) * ((CHECK_CALL_MS - ms) / 260f).coerceIn(0f, 1f)
    val press = 1f - (ms / 190f).coerceAtMost(1f)
    val em = cell * 2.2f
    val t = measurer.measure("장군!", TextStyle(fontSize = em.toSp(), fontFamily = CALL_FONT))
    val at = center - Offset(t.size.width / 2f, t.size.height / 2f)
    // 큰 글자가 내려와 찍히는 느낌. 말 위에서도 읽히도록 흰 테두리를 두른다.
    scale(1f + 0.7f * press * press, center) {
        drawText(t, Color.White, at, alpha = shown, drawStyle = Stroke(cell * 0.3f, join = StrokeJoin.Round))
        drawText(t, color, at, alpha = shown, drawStyle = Fill)
    }
}

private fun DrawScope.drawWood(cell: Float, art: Art, at: (Int) -> Offset) {
    drawImage(art.board, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium)
    val w = cell * 0.026f
    fun line(c1: Int, r1: Int, c2: Int, r2: Int) = drawLine(BoardColors.line, at(Sq.of(c1, r1)), at(Sq.of(c2, r2)), w, StrokeCap.Round)
    for (r in 0..9) line(0, r, 8, r)
    for (c in 0..8) line(c, 0, c, 9)
    for (top in intArrayOf(0, 7)) { line(3, top, 5, top + 2); line(5, top, 3, top + 2) }
    // 포와 졸·병이 놓이는 자리의 표시
    for (sq in MARKS) for (d in listOf(Offset(1f, 1f), Offset(1f, -1f))) drawLine(BoardColors.line, at(sq) - d * (cell * 0.07f), at(sq) + d * (cell * 0.07f), w, StrokeCap.Round)
}

private val MARKS = listOf(2, 7).flatMap { r -> listOf(Sq.of(1, r), Sq.of(7, r)) } + listOf(3, 6).flatMap { r -> (0..8 step 2).map { Sq.of(it, r) } }

private fun DrawScope.drawLabels(cell: Float, measurer: TextMeasurer, at: (Int) -> Offset, flipped: Boolean) {
    val style = TextStyle(color = BoardColors.label, fontSize = (cell * 0.2f).toSp())
    fun put(text: String, center: Offset) {
        val t = measurer.measure(text, style)
        drawText(t, topLeft = center - Offset(t.size.width / 2f, t.size.height / 2f))
    }
    for (c in 0..8) put("${c + 1}", Offset(at(Sq.of(c, 0)).x, size.height - cell * 0.12f))
    for (r in 0..9) put("${(r + 1) % 10}", Offset(cell * 0.1f, at(Sq.of(if (flipped) 8 else 0, r)).y))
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
    PieceType.KING -> 0.49f
    PieceType.GUARD, PieceType.SOLDIER -> 0.36f
    else -> 0.44f
}

/** 판과 말의 그림. `tools/make_board_art.py`가 만든다. */
internal class Art(private val resources: Resources) {
    private val loaded = HashMap<Int, ImageBitmap>()
    private fun load(id: Int) = loaded.getOrPut(id) { ImageBitmap.imageResource(resources, id) }

    val board get() = load(R.drawable.board_wood)
    val glow get() = load(R.drawable.glow)

    /** [type]이 null이면 글자 없는 말 */
    fun piece(side: Side, type: PieceType?) = load(
        if (side == Side.CHO) when (type) {
            PieceType.KING -> R.drawable.piece_cho_king
            PieceType.GUARD -> R.drawable.piece_cho_guard
            PieceType.CHARIOT -> R.drawable.piece_cho_chariot
            PieceType.CANNON -> R.drawable.piece_cho_cannon
            PieceType.HORSE -> R.drawable.piece_cho_horse
            PieceType.ELEPHANT -> R.drawable.piece_cho_elephant
            PieceType.SOLDIER -> R.drawable.piece_cho_soldier
            null -> R.drawable.piece_cho_blank
        } else when (type) {
            PieceType.KING -> R.drawable.piece_han_king
            PieceType.GUARD -> R.drawable.piece_han_guard
            PieceType.CHARIOT -> R.drawable.piece_han_chariot
            PieceType.CANNON -> R.drawable.piece_han_cannon
            PieceType.HORSE -> R.drawable.piece_han_horse
            PieceType.ELEPHANT -> R.drawable.piece_han_elephant
            PieceType.SOLDIER -> R.drawable.piece_han_soldier
            null -> R.drawable.piece_han_blank
        },
    )

    companion object { var shared: Art? = null }
}

/** 화면마다 다시 읽지 않도록 한 벌만 둔다. */
@Composable
internal fun rememberArt(): Art {
    val app = LocalContext.current.applicationContext
    return remember { Art.shared ?: Art(app.resources).also { Art.shared = it } }
}

private fun DrawScope.drawSquare(image: ImageBitmap, center: Offset, radius: Float, alpha: Float = 1f, tint: Color? = null) = drawImage(
    image, dstOffset = IntOffset((center.x - radius).roundToInt(), (center.y - radius).roundToInt()), dstSize = IntSize((radius * 2).roundToInt(), (radius * 2).roundToInt()),
    alpha = alpha, colorFilter = tint?.let { ColorFilter.tint(it) }, filterQuality = FilterQuality.Medium,
)

/** 빛 그림에서 말의 가장자리가 놓이는 자리. make_board_art.py의 GLOW_EDGE와 같다. */
private const val GLOW_EDGE = 0.70f

internal fun DrawScope.drawPiece(p: Piece, center: Offset, cell: Float, art: Art, light: Color?, blank: Boolean = false) {
    val radius = radiusOf(p.type, cell)
    drawSquare(art.glow, center + Offset(0f, cell * 0.05f), radius * 0.97f / 0.80f, 0.55f, BoardColors.shadow)
    if (light != null) drawSquare(art.glow, center, radius * 1.04f / GLOW_EDGE, tint = light)
    drawSquare(art.piece(p.side, p.type.takeIf { !blank }), center, radius)
    // 무엇이 올지 모르는 말. 가운데 점만 찍는다.
    if (blank) drawCircle((if (p.side == Side.CHO) BoardColors.cho else BoardColors.han).copy(alpha = 0.5f), radius * 0.14f, center)
}

/** 말 둘레의 팔각 테두리 */
private fun DrawScope.drawRing(p: Piece, center: Offset, cell: Float, color: Color) =
    drawPath(octagon(center, radiusOf(p.type, cell) + cell * 0.045f), color, style = Stroke(cell * 0.055f))

/** 판 밖에서 말 하나만 보여 줄 때 쓴다. */
@Composable
fun PieceIcon(piece: Piece, modifier: Modifier = Modifier) {
    val art = rememberArt()
    Canvas(modifier) { drawPiece(piece, center, size.minDimension, art, null) }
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
