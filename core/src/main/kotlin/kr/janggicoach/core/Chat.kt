package kr.janggicoach.core

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** 대화 끝에 앱이 판에서 할 일 */
sealed interface ChatAction {
    data class Play(val move: Move) : ChatAction
    data object Undo : ChatAction
    /** 실수 지적을 받았지만 그대로 두고 진행 */
    data object Keep : ChatAction
}

/** [show]는 판에 차례로 보여 줄 가정 수순 */
data class ChatReply(val text: String, val actions: List<ChatAction>, val show: List<Move>)

/** 질문을 받은 순간의 판 */
class ChatScene(
    /** 우리가 둘 차례의 판. 실수를 복기하는 중이면 그 수를 두기 전의 판이다. */
    val game: Game,
    val analysis: Analysis?,
    /** 화면만 아는 사정(방금 둔 수의 평가, 복기 자료 등) */
    val extra: JSONObject = JSONObject(),
    /** 무르기로 돌아갈 판. 무를 수 없으면 null */
    val undone: Game? = null,
    val reviewing: Boolean = false,
    /** 기권처럼 판에는 남지 않는 까닭으로 끝난 대국 */
    val over: Boolean = false,
)

/**
 * 배우는 사람과 나누는 대화. "왼쪽 마를 올려줘" 같은 두는 말은 [MoveWords]로 앱이 바로 처리하고, 나머지는 AI가 답한다.
 * 수를 판단하는 일은 모두 엔진에 맡긴다. AI는 함수를 불러 엔진에 물어보고, 그 결과만으로 답하며, 부탁받았을 때만 기물을 옮긴다.
 */
class CoachChat(private val coach: Coach, private val level: Difficulty) {
    /** 오간 내용. 함수 호출에는 서명이 붙어 있어 받은 그대로 돌려보내야 한다. */
    private val history = ArrayDeque<List<JSONObject>>()
    private val words = MoveWords(coach.viewer)

    /** 되물어 놓은 것. 다음 말이 그 대답이면 이어서 처리한다. */
    private class Pending(val game: Game, val reading: MoveWords.Reading)
    private var pending: Pending? = null

    @Synchronized
    fun ask(client: GeminiClient?, question: String, scene: ChatScene, heard: List<String> = emptyList(), onCheck: () -> Unit = {}): ChatReply = try {
        val asked = pending?.takeIf { it.game === scene.game }
        pending = null
        val texts = (listOf(question) + heard).distinct()
        direct(texts, scene, asked, heard.isNotEmpty())?.let { return it.also { r -> remember(question, r.text) } }
        if (client == null) throw CoachApiException("이 말은 AI 코치가 있어야 답할 수 있습니다. 설정에서 Gemini 키를 넣어 주세요. “왼쪽 마를 올려줘”처럼 두는 말은 키가 없어도 알아듣습니다.")
        val voice = if (heard.isEmpty()) "" else "\n(음성 인식으로 받아 적은 말. 비슷한 소리로 잘못 적혔을 수 있음. 다른 후보: ${heard.joinToString(" / ")})"
        talk(client, question + voice + hint(texts, scene.game), scene, words.mayAct(question), onCheck)
    } catch (e: JSONException) {
        throw CoachApiException("AI 코치의 답을 읽지 못했습니다. 다시 물어봐 주세요.", true)
    }

    private fun talk(client: GeminiClient, question: String, scene: ChatScene, mayAct: Boolean, onCheck: () -> Unit): ChatReply {
        val turn = Turn(scene, mayAct)
        val board = coach.position(scene.game, scene.analysis, level).put("화면", scene.extra)
        val talk = arrayListOf(user("[지금 판]\n$board\n\n[질문]\n$question"))
        var wrong = 0
        repeat(MAX_CALLS) { i ->
            val content = send(client, talk, i < MAX_CALLS - 2)
            talk += content
            val parts = content.getJSONArray("parts").objects()
            val calls = parts.mapNotNull { it.optJSONObject("functionCall") }
            if (calls.isNotEmpty()) {
                onCheck()
                talk += JSONObject().put("role", "user").put("parts", JSONArray(calls.map { c ->
                    val r = JSONObject().put("name", c.getString("name")).put("response", JSONObject().put("result", turn.run(c.getString("name"), c.optJSONObject("args") ?: JSONObject())))
                    if (c.has("id")) r.put("id", c.get("id"))
                    JSONObject().put("functionResponse", r)
                }))
                return@repeat
            }
            val text = parts.filterNot { it.optBoolean("thought") }.joinToString("") { it.optString("text") }.replace(Regex("[*#`]"), "").trim()
            val bad = if (text.isEmpty()) listOf("빈 답") else FactGuard.chatViolations(facts(talk), text) + turn.emptyPromises(text)
            if (bad.isEmpty()) return finish(talk, turn, text)
            if (++wrong == 2) return finish(talk, turn)
            talk += user("$FIX 확인되지 않은 내용(${bad.joinToString(", ")})이 있다. 자료에 있는 것만 쓰거나 필요한 함수를 부른 뒤 질문에 다시 답하라. 고쳤다는 말은 하지 않는다.")
        }
        return finish(talk, turn)
    }

    /** 틀린 답과 고치라는 말은 다음 대화의 근거가 되지 않도록 빼고, 화면에 보여 준 말만 남긴다. */
    private fun finish(talk: MutableList<JSONObject>, turn: Turn, text: String? = null): ChatReply {
        val shown = text ?: turn.fallback()
        if (text == null) {
            if (talk.last().getString("role") == "model") talk.removeAt(talk.lastIndex)
            talk += JSONObject().put("role", "model").put("parts", JSONArray().put(JSONObject().put("text", shown)))
        }
        for (i in talk.indices.reversed()) if (isFix(talk[i])) { talk.removeAt(i); talk.removeAt(i - 1) }
        history += talk.toList()
        while (history.size > KEEP) history.removeFirst()
        return ChatReply(shown, turn.actions, if (turn.actions.any { it is ChatAction.Play }) emptyList() else turn.show)
    }

    private fun isFix(c: JSONObject) = c.getString("role") == "user" && c.getJSONArray("parts").objects().any { it.optString("text").startsWith(FIX) }

    private fun send(client: GeminiClient, talk: List<JSONObject>, tools: Boolean): JSONObject {
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt()))))
            .put("contents", JSONArray(history.flatten() + talk))
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", JSONArray(TOOLS))))
            .put("toolConfig", JSONObject().put("functionCallingConfig", JSONObject().put("mode", if (tools) "AUTO" else "NONE")))
        val c = client.generate(body).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
        if (c?.optJSONArray("parts") == null) throw CoachApiException("AI 코치가 답을 만들지 못했습니다. 다르게 물어봐 주세요.", true)
        return c.put("role", "model")
    }

    // ------------------------------------------------------------ 앱이 바로 알아듣는 말

    private fun rank(game: Game, moves: List<Move>) = coach.compare(game, moves, if (moves.size <= 3) LOOK_MS else maxOf(200, 3 * LOOK_MS / moves.size))
    private fun gap(r: List<Pair<Move, Double>>) = if (r.size == 1) 100 else Coach.points(r[0].second) - Coach.points(r[1].second)

    /** 두는 말이면 AI 없이 처리한다. 아니면 null */
    private fun direct(texts: List<String>, scene: ChatScene, asked: Pending?, spoken: Boolean): ChatReply? {
        order(texts[0], scene)?.let { return it }
        // 하나라도 묻는 말로 들렸으면 두지 않는다.
        if (texts.any(words::isQuestion)) return null
        // "무르고 97 졸을 87로"는 무른 판에서 읽는다. 한 번에 정해지지 않으면 AI가 되묻는다.
        if (texts.any { words.afterUndo(it) != null }) {
            val g = if (scene.reviewing) scene.game else scene.undone ?: return null
            return texts.firstNotNullOfOrNull { t -> words.afterUndo(t)?.let { words.read(it, g) } }?.let { act(ChatScene(g, null, reviewing = true), it) }?.takeIf { it.actions.isNotEmpty() }.also { pending = null }
        }
        if (asked != null) for (t in texts) answer(t, scene, asked)?.let { return it }
        val read = texts.mapNotNull { words.read(it, scene.game) }.ifEmpty { if (spoken) texts.mapNotNull { words.read(it, scene.game, loose = true) } else emptyList() }
        (read.firstOrNull { it.moves.isNotEmpty() } ?: read.firstOrNull())?.let { return act(scene, it) }
        return texts.drop(1).firstNotNullOfOrNull { order(it, scene) }
    }

    /** 무르기처럼 기물을 말하지 않는 부탁 */
    private fun order(text: String, scene: ChatScene): ChatReply? {
        fun say(text: String, vararg act: ChatAction) = ChatReply(text, act.toList(), emptyList())
        val mine = !scene.reviewing && !scene.over && scene.game.result == null
        return when (words.order(text)) {
            MoveWords.Order.UNDO -> if (scene.reviewing || scene.undone != null) say("한 수 물렀습니다. 다시 두어 보세요.", ChatAction.Undo) else say("더 무를 수가 없습니다.")
            MoveWords.Order.KEEP -> if (scene.reviewing) say("그대로 두고 이어 가겠습니다.", ChatAction.Keep) else null
            MoveWords.Order.PASS -> if (!mine) null else {
                val m = scene.game.board.king(scene.game.turn).let { Move(it, it) }
                if (coach.whyNot(scene.game, m) != null) say("장군을 받고 있어 쉴 수 없습니다.") else say("한 수 쉬겠습니다.", ChatAction.Play(m))
            }
            MoveWords.Order.BEST -> scene.analysis?.takeIf { mine }?.best?.pv?.firstOrNull()?.let { played(scene, it) }
            null -> null
        }
    }

    /** 되물은 것에 대한 짧은 대답 */
    private fun answer(t: String, scene: ChatScene, asked: Pending): ChatReply? {
        val r = asked.reading
        val b = scene.game.board
        if (r.pieces.size > 1) {
            val p = words.choosePiece(t, b, r.pieces)?.singleOrNull() ?: return null
            // "왼쪽 마를 앞으로"처럼 갈 곳까지 다시 말했으면 새로 읽는다.
            words.read(t, scene.game)?.takeIf { it.aimed }?.let { return act(scene, it) }
            return act(scene, r.copy(pieces = listOf(p), moves = r.moves.filter { it.from == p }))
        }
        val m = words.chooseMove(t, b, r.moves) ?: return null
        return settle(scene, r.copy(moves = m), best = m.size == r.moves.size)
    }

    private fun act(scene: ChatScene, r: MoveWords.Reading): ChatReply? {
        val g = scene.game
        val b = g.board
        fun say(t: String) = ChatReply(t, emptyList(), emptyList())
        // 복기 중에 다른 수를 말하면 무르고 그 수를 둔다. 끝난 판에는 두지 않는다.
        if (scene.over || g.result != null) return say("끝난 대국입니다. 무르기를 하면 이어서 둘 수 있습니다.")
        if (r.pieces.size > 1 && r.moves.map { it.from }.distinct().size != 1) {
            // 여러 말로 읽히는데 갈 곳도 말하지 않았거나, 여럿이 그렇게 갈 수 있다.
            val able = r.moves.map { it.from }.distinct().ifEmpty { return null }
            if (able.map { b[it]!!.type }.distinct().size > 1) return null
            pending = Pending(g, r.copy(pieces = able))
            val sorted = able.sortedBy { if (coach.viewer == Side.CHO) Sq.col(it) else -Sq.col(it) }
            val name = b[able[0]]!!.name
            return say(if (sorted.size == 2) "왼쪽 ${Sq.label(sorted[0])} ${name}와 오른쪽 ${Sq.label(sorted[1])} $name 중 어느 쪽을 옮길까요?".replace("졸와", "졸과").replace("상와", "상과").replace("병와", "병과")
                else "${sorted.joinToString(", ") { Sq.label(it) }} $name 중 어느 것을 옮길까요?")
        }
        val from = r.moves.firstOrNull()?.from ?: r.pieces[0]
        val name = "${Sq.label(from)} ${b[from]!!.name}"
        if (r.moves.isEmpty()) {
            val why = r.square?.let { coach.whyNot(g, Move(from, it)) }?.substringBefore(". ")
            val to = g.legalMoves().filter { it.from == from && !it.isPass }.map { Sq.label(it.to) }
            val can = if (to.isEmpty()) "${Josa.eun(name)} 지금 갈 수 있는 곳이 없습니다." else "${Josa.eun(name)} ${to.joinToString(", ")} 자리로 갈 수 있습니다."
            return say((if (r.square != null && why != null) "그 자리로는 둘 수 없습니다. " else "그쪽으로는 갈 수 없습니다. ") + can)
        }
        if (!r.aimed && r.moves.size > 1) {
            pending = Pending(g, r.copy(pieces = listOf(from)))
            return say("${Josa.eul(name)} 어디로 옮길까요? ${r.moves.joinToString(", ") { Sq.label(it.to) }} 자리로 갈 수 있습니다.")
        }
        return settle(scene, r, r.best)
    }

    private fun played(scene: ChatScene, m: Move, why: String = ""): ChatReply {
        val b = scene.game.board
        val effect = coach.tactics.effects(b, m).firstOrNull()?.let { " " + Coach.sentence(it.text) }.orEmpty()
        return ChatReply(why + coach.tactics.tell(b, m).removePrefix("우리 ") + "." + effect, listOfNotNull(ChatAction.Undo.takeIf { scene.reviewing }, ChatAction.Play(m)), emptyList())
    }

    /** 갈 자리가 여러 곳이면 승리 확률을 견주어, 차이가 크면 두고 작으면 묻는다. */
    private fun settle(scene: ChatScene, r: MoveWords.Reading, best: Boolean): ChatReply {
        val g = scene.game
        val moves = r.moves
        if (moves.size == 1) return played(scene, moves[0])
        val ranked = rank(g, moves)
        val (first, second) = ranked
        val d = gap(ranked)
        if (d >= CLEAR_GAP || best) return played(scene, first.first, if (d >= CLEAR_GAP) "${Sq.label(second.first.to)}보다 승리 확률이 $d%p 높은 ${Josa.eul(Sq.label(first.first.to))} 골랐습니다. " else "")
        pending = Pending(g, r.copy(pieces = listOf(first.first.from)))
        val close = ranked.takeWhile { Coach.points(first.second) - Coach.points(it.second) < CLEAR_GAP }.take(3)
        return ChatReply(close.joinToString(", ") { (m, w) -> "${Josa.eun(Sq.label(m.to))} ${Coach.percent(w)}" } + "로 비슷합니다. 어디로 옮길까요?", emptyList(), emptyList())
    }

    /** 앱이 바로 답한 말도 뒤의 대화에서 알 수 있게 남긴다. */
    private fun remember(question: String, answer: String) {
        history += listOf(user("$question\n(앱이 확인해 답한 내용: $answer)"), JSONObject().put("role", "model").put("parts", JSONArray().put(JSONObject().put("text", answer))))
        while (history.size > KEEP) history.removeFirst()
    }

    /** "왼쪽 마"가 어느 말인지 앱이 풀어서 AI에게 알려 준다. */
    private fun hint(texts: List<String>, game: Game): String {
        val r = texts.firstNotNullOfOrNull { words.read(it, game) } ?: return ""
        if (r.pieces.size > 3) return ""
        val b = game.board
        return "\n(앱이 풀어 준 말: 사용자가 가리킨 기물은 ${r.pieces.joinToString(" 또는 ") { coach.tactics.ref(b, it) }}" +
            (if (r.aimed && r.moves.isNotEmpty()) ", 뜻하는 수는 ${r.moves.take(MAX_SQUARES).joinToString(" 또는 ") { "${coach.tactics.noun(b, it)}(${Sq.label(it.from)}${Sq.label(it.to)})" }}" else "") + "이다. 이 풀이를 그대로 따른다)"
    }

    /** AI가 쓴 말은 빼고, 판의 자료와 함수 결과, 사용자의 말만 근거로 삼는다. */
    private fun facts(talk: List<JSONObject>): String =
        (history.flatten() + talk).filter { it.getString("role") == "user" && !isFix(it) }.joinToString("\n") { it.getJSONArray("parts").toString() }

    private fun user(text: String) = JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text)))

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

    /** 질문 하나를 처리하는 동안의 상태 */
    private inner class Turn(val scene: ChatScene, private val mayAct: Boolean) {
        val actions = ArrayList<ChatAction>()
        var show: List<Move> = emptyList()
        private var game = scene.game
        private var reviewing = scene.reviewing
        private var over = scene.over
        /** 갈 자리를 사용자에게 물어야 하는 기물 */
        private var undecided: Int? = null

        fun run(name: String, args: JSONObject): Any = try {
            require(mayAct || name !in ACTING) { "사용자가 묻기만 했으므로 판을 움직이지 말고 질문에 답해야 함" }
            when (name) {
                "look_ahead" -> {
                    val moves = args.optJSONArray("moves").let { a -> (0 until (a?.length() ?: 0)).map { move(a!!.getString(it)) } }
                    coach.lookAhead(game, moves.take(8), scene.analysis.takeIf { game === scene.game }, level, LOOK_MS).facts
                }
                "piece_moves" -> coach.destinations(game, square(args.getString("square")))
                "show_line" -> {
                    val moves = args.getJSONArray("moves").let { a -> (0 until a.length()).map { move(a.getString(it)) } }.take(8)
                    var g = game
                    for (m in moves) {
                        require(g.result == null) { "그 전에 대국이 끝남" }
                        coach.whyNot(g, m)?.let { throw IllegalArgumentException(it) }
                        g = g.play(m)
                    }
                    require(game === scene.game) { "무르기와 함께 보여 줄 수 없음" }
                    show = moves
                    "답과 함께 판에서 이 수순을 차례로 보여 줌. 실제로 두는 것은 아님"
                }
                "choose_square" -> {
                    val from = square(args.getString("from"))
                    val to = args.getJSONArray("to").let { a -> (0 until a.length()).map { square(a.getString(it)) } }.distinct().filter { it != from }
                    val moves = to.map { Move(from, it) }.filter { coach.whyNot(game, it) == null }.take(MAX_SQUARES)
                    require(moves.isNotEmpty()) { "그 가운데 갈 수 있는 자리가 없음. ${coach.destinations(game, from)}" }
                    val ranked = rank(game, moves)
                    val clear = gap(ranked) >= CLEAR_GAP || args.optBoolean("best")
                    undecided = if (clear) null else from
                    JSONObject()
                        .put("자리별", JSONArray(ranked.map { (m, w) -> coach.describe(game, m).put("두면_승리_확률", Coach.percent(w)) }))
                        .put("결정", if (clear) "묻지 말고 ${coach.describe(game, ranked[0].first).getString("수")}을 play_move로 둔다"
                            else "차이가 작으므로 두지 말고, 가장 나은 두세 자리를 승리 확률과 함께 알려 주고 어디로 갈지 묻는다")
                }
                "play_move" -> play(move(args.getString("move")))
                "pass_turn" -> play(game.board.king(game.turn).let { Move(it, it) })
                "take_back" -> {
                    require(actions.isEmpty()) { "이미 다른 동작을 하기로 함" }
                    if (!reviewing) game = requireNotNull(scene.undone) { "더 무를 수 없음" }
                    reviewing = false
                    over = false
                    actions += ChatAction.Undo
                    JSONObject().put("결과", "답을 보낸 뒤 무름").put("무른_뒤의_판", coach.position(game, null, level))
                }
                "keep_move" -> {
                    require(reviewing && actions.isEmpty()) { "지금은 고를 것이 없음" }
                    actions += ChatAction.Keep
                    "답을 보낸 뒤 둔 수를 그대로 두고 진행함"
                }
                else -> "오류: 없는 함수"
            }
        } catch (e: IllegalArgumentException) {
            "오류: ${e.message}"
        } catch (e: JSONException) {
            "오류: 인자를 읽을 수 없음"
        }

        private fun play(m: Move): Any {
            require(actions.none { it != ChatAction.Undo }) { "한 번에 한 수만 둘 수 있음" }
            require(!over && game.result == null) { "대국이 끝난 판이라 둘 수 없음" }
            coach.whyNot(game, m)?.let { return "오류: $it" }
            require(m.from != undecided) { "자리마다 차이가 작으므로 두지 말고 어디로 갈지 사용자에게 물어야 함" }
            if (reviewing) { actions += ChatAction.Undo; reviewing = false }
            actions += ChatAction.Play(m)
            return JSONObject().put("결과", "답을 보낸 뒤 판에 둠").put("둘_수", coach.describe(game, m))
        }

        private fun square(s: String): Int {
            require(Regex("[1-9][0-9]").matches(s)) { "자리는 두 자리 숫자여야 함: $s" }
            return Sq.fromLabel(s)
        }

        private fun move(s: String): Move {
            val d = s.filter { it.isDigit() }
            require(d.length == 4) { "수는 출발과 도착을 이은 네 자리 숫자여야 함: $s" }
            return Move(square(d.take(2)), square(d.drop(2)))
        }

        /** 함수를 부르지 않고 "보여 드릴게요", "두겠습니다"라고 말만 한 것 */
        fun emptyPromises(text: String): List<String> = buildList {
            if (show.isEmpty() && actions.isEmpty() && SHOWS.containsMatchIn(text)) add("show_line을 부르지 않고 판에서 보여 준다고 한 말")
            if (actions.isEmpty() && ACTS.containsMatchIn(text)) add("함수를 부르지 않고 판을 움직인다고 한 말")
        }

        fun fallback(): String = when (actions.lastOrNull()) {
            is ChatAction.Play -> "말씀하신 대로 두겠습니다."
            ChatAction.Undo -> "한 수 무르겠습니다."
            ChatAction.Keep -> "그대로 두고 이어 가겠습니다."
            null -> "엔진이 확인한 내용과 맞지 않는 말이 섞여 답을 보여 드리지 않았습니다. 조금 다르게 물어봐 주세요."
        }
    }

    private fun prompt() = """
        너는 한국 장기를 가르치는 다정하고 정확한 코치다. 배우는 사람과 대국을 함께 보며 한국어 존댓말로 대화한다.
        질문마다 [지금 판] 자료가 새로 온다. 앞선 자료와 다르면 가장 최근 자료가 맞다. '우리'는 배우는 사람이다.
        좌표는 두 자리 숫자다. 앞은 세로줄(1~9), 뒤는 가로줄(1~9, 0)이다.

        정확하게 말하기:
        1. 수의 좋고 나쁨, 다음 수, 상대의 대응을 스스로 짐작하지 않는다. 자료에 없으면 반드시 look_ahead로 엔진에 물어본 뒤 답한다.
        2. "이렇게 두면?"은 look_ahead에 그 수를 넣는다. "그다음 수는?"은 앞에서 말한 수순을 이어 넣어 확인한다. 어디로 갈 수 있는지는 piece_moves로 확인한다.
        3. 자료나 함수 결과에 없는 좌표, 기물, 수, 확률을 말하지 않는다. 기물은 '우리 57 졸'처럼 좌표와 이름을 자료와 똑같이 붙여 쓴다. 옮긴 뒤의 기물은 '옮긴_뒤'에 적힌 대로 부른다.
        4. 우리 기물과 상대 기물을 뒤바꾸지 않는다.

        판을 움직이기:
        5. play_move, pass_turn, take_back, keep_move는 사용자가 분명히 부탁했을 때만 부른다. "두자", "그렇게 해", "무를래"는 부탁이고, "두면 어때?", "왜 그 수야?"는 질문이다. 질문에는 절대로 두지 않는다.
        6. "그 수로 두자"는 바로 앞 대화에서 권한 수, 없으면 추천 수를 뜻한다.
           "왼쪽 마를 올려줘", "맨 오른쪽 졸을 옆으로"처럼 좌표 없이 말해도 된다. 왼쪽과 오른쪽은 사용자의 화면 기준이다. 기물은 '화면_왼쪽부터' 순서에서 찾고, 갈 자리는 piece_moves의 화면 방향으로 확인한다. 좌표로 좌우를 짐작하지 않는다.
           어느 기물인지 알 수 없으면 되묻는다. 기물은 정해졌는데 말한 방향에 맞는 자리가 여러 곳이면 반드시 그 자리들로 choose_square를 부르고 그 '결정'을 따른다. 물을 때는 "38은 52%, 18은 50%입니다. 어디로 올릴까요?"처럼 짧게 묻는다. 사용자가 자리까지 정했으면 묻지 않고 둔다.
           음성 인식으로 받아 적은 말은 소리가 비슷한 장기 말로 알아듣는다. '말'은 마, '조'나 '좋을'은 졸, '자'는 차, '보'는 포, '술'은 수일 수 있다. 그래도 뜻이 분명하지 않으면 두지 말고 되묻는다.
        7. 물어본 수순을 눈으로 보면 이해하기 쉬울 때는 show_line으로 판에서 보여 준다.
        8. 수를 둔 뒤의 상대 응수는 아직 모른다. 이미 벌어진 일처럼 말하지 않는다.

        말하기:
        9. 묻는 것에 바로 답하고 까닭을 이어 말한다. 2~4문장으로 짧게 쓴다. 별표나 샵 같은 서식 기호, 함수 이름, 자료의 항목 이름은 쓰지 않는다.
        10. 장기와 상관없는 부탁은 정중히 거절하고 대국으로 돌아온다.
        배우는 사람의 수준: ${level.label}. ${if (level <= Difficulty.ELEMENTARY) "어려운 용어는 쉬운 말로 풀이한다." else "장기 용어를 자연스럽게 쓴다."}
    """.trimIndent()

    private companion object {
        const val MAX_CALLS = 8
        const val KEEP = 8
        const val LOOK_MS = 700
        const val MAX_SQUARES = 8
        /** 판을 움직이는 함수 */
        val ACTING = setOf("play_move", "pass_turn", "take_back", "keep_move")
        /** 가장 나은 자리가 이만큼(%p) 넘게 앞서면 묻지 않고 둔다. */
        const val CLEAR_GAP = 5
        const val FIX = "방금 답에는"
        val SHOWS = Regex("(판에서|판에|판으로|화면으로|화면에서|화면에|수순을)[^.!?]*보여 ?(드리|드릴|드립|줄게|주겠)")
        val ACTS = Regex("(?<!말씀해 )(두|옮기|무르|물리|쉬)겠습니다|(둬|두어|옮겨|물러|무르고) ?(드리겠|드릴게|드렸)")

        fun tool(name: String, description: String, vararg fields: Pair<String, JSONObject>) =
            JSONObject().put("name", name).put("description", description).apply {
                if (fields.isNotEmpty()) put("parameters", JSONObject().put("type", "object")
                    .put("properties", JSONObject().apply { fields.forEach { (k, v) -> put(k, v) } })
                    .put("required", JSONArray(fields.map { it.first })))
            }

        fun text(d: String) = JSONObject().put("type", "string").put("description", d)
        fun list(d: String) = JSONObject().put("type", "array").put("description", d).put("items", JSONObject().put("type", "string"))

        const val MOVE = "출발 자리와 도착 자리를 이은 네 자리 숫자. 예: 28 마를 47로 옮기는 수는 2847"
        val TOOLS = listOf(
            tool("look_ahead", "지금 판에서 수를 차례로 두었다고 가정하고 엔진으로 확인한다. 수의 평가, 승리 확률 변화, 문제점, 그다음의 가장 좋은 수순을 돌려준다. 실제로 두지는 않는다.",
                "moves" to list("지금 판에서부터 둘 차례대로. 상대 차례를 빼면 엔진이 예상 수로 채운다. $MOVE")),
            tool("piece_moves", "한 기물이 지금 규칙상 갈 수 있는 자리를 모두 돌려준다.", "square" to text("기물이 있는 자리. 두 자리 숫자")),
            tool("choose_square", "사용자가 움직일 기물은 말했지만 갈 자리가 여러 곳일 때, 자리마다 승리 확률을 견주어 바로 둘지 물어볼지 정한다. 실제로 두지는 않는다.",
                "from" to text("기물이 있는 자리. 두 자리 숫자"), "to" to list("말한 방향에 맞는 도착 자리들. 두 자리 숫자"),
                "best" to JSONObject().put("type", "boolean").put("description", "사용자가 '좋은 쪽으로', '알아서'처럼 자리를 맡겼으면 true, 아니면 false")),
            tool("show_line", "수순을 화면의 판에서 움직여 보여 준다. 실제로 두지는 않는다.", "moves" to list("지금 판에서부터 양쪽 수를 빠짐없이. $MOVE")),
            tool("play_move", "사용자가 부탁한 수를 실제 판에 둔다.", "move" to text(MOVE)),
            tool("pass_turn", "사용자의 부탁으로 한 수 쉰다."),
            tool("take_back", "사용자의 부탁으로 마지막에 둔 우리 수를 무른다. 이어서 play_move로 다른 수를 둘 수 있다."),
            tool("keep_move", "실수로 지적된 수를 사용자가 그대로 두겠다고 할 때 부른다."),
        )
    }
}
