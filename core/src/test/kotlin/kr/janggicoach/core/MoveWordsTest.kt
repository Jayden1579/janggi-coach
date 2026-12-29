package kr.janggicoach.core

import org.junit.Assert.*
import org.junit.Test

/** 두는 말을 AI 없이 알아듣는지 본다. */
class MoveWordsTest {
    private val start = Game.start(Setup.MA_SANG_SANG_MA, Setup.MA_SANG_SANG_MA)

    /** 뜻할 수 있는 수를 "출발도착"으로 적는다. 못 알아들으면 null */
    private fun read(side: Side, t: String, g: Game, loose: Boolean = false) =
        MoveWords(side).read(t, g, loose)?.let { r -> r.moves.map { Sq.label(it.from) + Sq.label(it.to) }.toSortedSet().joinToString(" ") + if (r.aimed) "" else "?" }

    private fun check(side: Side, g: Game, loose: Boolean, vararg cases: Pair<String, String?>) {
        val wrong = cases.mapNotNull { (t, want) -> read(side, t, g, loose).let { got -> if (got == want) null else "$t → $got (바른 답 $want)" } }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    @Test fun `초로 둘 때 좌우와 앞뒤`() = check(Side.CHO, start, false,
        "왼쪽 마를 올려줘" to "2018 2038", "오른쪽 마를 가운데 쪽으로 올려줘" to "8078", "마를 올려줘" to "2018 2038 8078 8098",
        "맨 오른쪽 졸을 옆으로 밀어줘" to "9787", "왼쪽에서 두 번째 졸 한 칸 앞으로" to "3736", "왼쪽 차 한 칸 위로" to "1019",
        "왼쪽 마를 좋은 쪽으로 올려줘" to "2018 2038", "이십 마를 삼십팔로" to "2038", "20 마를 38로 옮겨 줘" to "2038", "20을 38로" to "2038", "20마 38" to "2038",
        "궁 앞에 있는 졸을 한 칸 앞으로 밀어" to "5756", "가운데 졸을 왼쪽으로" to "5747", "왼쪽 마 안쪽으로" to "2038", "왼쪽 마 바깥쪽으로 나가" to "2018",
        "오른쪽으로 가운데 졸을 밀어줘" to "5767", "왼쪽 마를 옮겨줘" to "2018 2038?", "왼쪽 마를 47로" to "", "가운데 졸 뒤로" to "")

    @Test fun `한으로 둘 때는 화면이 뒤집힌다`() = check(Side.HAN, start.play(Move.fromLabels("5747")), false,
        "왼쪽 마를 올려줘" to "8173 8193", "오른쪽 마를 가운데 쪽으로 올려줘" to "2133", "맨 오른쪽 병을 옆으로 밀어줘" to "1424",
        "왼쪽에서 두 번째 병 한 칸 앞으로" to "7475", "왼쪽 차 한 칸 위로" to "9192", "가운데 병을 왼쪽으로" to "5464")

    @Test fun `시키는 말이 아니면 손대지 않는다`() {
        check(Side.CHO, start, false, "안녕" to null, "마음에 들어" to null, "상대 마가 앞으로 나왔네" to null, "왼쪽 마가 위험해 보여" to null, "왼쪽 마를 올리지 마" to null,
            "왼쪽 마 말고 오른쪽 마를 올려줘" to null, "졸을 차 옆으로" to null, "마가 앞으로 나갔구나" to null, "차라리 다르게 두자" to null, "그 수로 두자" to null)
        val w = MoveWords(Side.CHO)
        for (q in listOf("왼쪽 마를 올리면 어때?", "어디에 둘까", "왜 마를 올려", "왼쪽 마 올려도 될까", "지금 위험한 말 있어")) assertTrue(q, w.isQuestion(q))
        for (q in listOf("왼쪽 마를 올려줘", "어디로든 둬 줘", "맨 오른쪽 졸을 옆으로")) assertFalse(q, w.isQuestion(q))
        assertTrue(w.mayAct("추천한 수로 두고 왜 그런지 설명해 줘")); assertFalse(w.mayAct("왜 그 수로 둬야 해?")); assertFalse(w.mayAct("왼쪽 마를 올려줘도 될까?"))
    }

    @Test fun `잡으라는 말과 짧은 부탁`() {
        // 90 차가 97 졸 위의 병을 잡을 수 있는 판
        val g = Game.from(Board.fromFen("3k5/r8/9/4p4/8R/9/4P4/9/3K5/8R"), Side.CHO)
        check(Side.CHO, g, false, "차로 병을 잡아" to "", "병을 잡아줘" to "")
        val h = Game.from(Board.fromFen("3k5/9/9/4p4/4R4/9/9/9/3K5/9"), Side.CHO)
        check(Side.CHO, h, false, "차로 병을 잡아" to "5554", "병을 차로 잡아줘" to "5554", "병을 잡아줘" to "5554", "가운데 병을 먹어" to "5554")
        val w = MoveWords(Side.CHO)
        for (t in listOf("무르기", "무를래", "한 수 물러줘", "취소", "방금 수 무르자")) assertEquals(t, MoveWords.Order.UNDO, w.order(t))
        for (t in listOf("한 수 쉴래", "쉬자", "한수쉼")) assertEquals(t, MoveWords.Order.PASS, w.order(t))
        for (t in listOf("그냥 둘래", "그대로 두자", "그대로")) assertEquals(t, MoveWords.Order.KEEP, w.order(t))
        for (t in listOf("추천한 수로 두자", "추천 수로 둬 줘", "추천대로 둬줘")) assertEquals(t, MoveWords.Order.BEST, w.order(t))
        for (t in listOf("무르면 어때?", "두자", "쉬운 수", "왼쪽 마를 올려줘")) assertNull(t, w.order(t))
    }

    @Test fun `잘못 받아 적은 말은 음성일 때만 고쳐 듣는다`() {
        check(Side.CHO, start, true, "오른쪽 말을 가운데 쪽으로 올려 줘" to "8078", "맨 오른쪽 조를 옆으로 밀어 줘" to "9787", "왼쪽 자를 한 칸 위로" to "1019")
        check(Side.CHO, start, false, "맨 오른쪽 조를 옆으로 밀어 줘" to null)
    }

    @Test fun `되묻고 짧은 대답을 이어 듣는다`() = TestSupport.engine(2).use { e ->
        val coach = Coach(e, Side.CHO)
        val a = coach.analyse(start, 400)
        val chat = CoachChat(coach, Difficulty.BEGINNER)
        val scene = ChatScene(start, a)
        fun ask(q: String) = chat.ask(null, q, scene).also { println("▶ $q\n◀ ${it.text}") }
        fun play(m: String) = listOf(ChatAction.Play(Move.fromLabels(m)))
        ask("마를 올려줘").let { assertTrue(it.text, "어느 쪽" in it.text && it.actions.isEmpty()) }
        assertEquals("말만 바뀐 것이 아니라 어느 말인지까지 이어 듣는다", 1, ask("왼쪽 마를 38로").actions.size)
        ask("가운데 졸을 옆으로").let { assertTrue(it.text, "비슷합니다" in it.text && "%" in it.text && it.actions.isEmpty()) }
        assertEquals(play("5747"), ask("47로").actions)
        ask("마를 38로").let { assertEquals("그 자리로 갈 수 있는 말이 하나면 묻지 않는다", play("2038"), it.actions) }
        // 좌우가 똑같은 판이라 가운데 졸은 어느 쪽으로 가도 비슷하다.
        ask("가운데 졸을 옆으로"); assertEquals(play("5767"), ask("오른쪽").actions)
        ask("가운데 졸을 옆으로"); assertEquals("맡기면 바로 둔다", 1, ask("좋은 쪽으로").actions.size)
        ask("가운데 졸을 옆으로"); assertEquals("새로 한 말은 대답으로 듣지 않는다", play("8078"), ask("그럼 오른쪽 마를 78로").actions)
        ask("왼쪽 마를 옮겨줘").let { assertTrue(it.text, "18" in it.text && "38" in it.text && it.actions.isEmpty()) }
        ask("20 마를 47로").let { assertTrue(it.text, "둘 수 없습니다" in it.text && it.actions.isEmpty()) }
        assertEquals(play(a.best.pv.first().let { Sq.label(it.from) + Sq.label(it.to) }), ask("추천한 수로 두자").actions)
        assertTrue("키가 없으면 질문에는 까닭을 알린다", runCatching { ask("왜 그렇게 둬야 해?") }.exceptionOrNull()!!.message!!.contains("키"))
        // 47로 가면 차에게 잡힌다. 차이가 크면 묻지 않는다.
        val sharp = Game.from(Board.fromFen("3k5/9/9/3r5/9/9/4P4/R8/4K4/9"), Side.CHO)
        CoachChat(coach, Difficulty.BEGINNER).ask(null, "졸을 옆으로", ChatScene(sharp, null)).let { println(it.text); assertEquals(play("5767"), it.actions); assertTrue("%p 높은" in it.text) }
        // 무르고 다시 두기
        val g = start.play(Move.fromLabels("1727")).play(Move.fromLabels("1424"))
        assertEquals(listOf(ChatAction.Undo) + play("9787"), chat.ask(null, "무르고 97 졸을 87로", ChatScene(g, null, undone = start)).actions)
        assertEquals(listOf(ChatAction.Undo), chat.ask(null, "무를래", ChatScene(g, null, undone = start)).actions)
        assertEquals(emptyList<ChatAction>(), chat.ask(null, "무르기", ChatScene(start, null)).actions)
        assertEquals(listOf(ChatAction.Keep), chat.ask(null, "그냥 둘래", ChatScene(start, null, reviewing = true)).actions)
        assertEquals("복기 중에 다른 수를 말하면 무르고 둔다", listOf(ChatAction.Undo) + play("9787"), chat.ask(null, "97 졸을 87로", ChatScene(start, null, reviewing = true)).actions)
        assertEquals("끝난 판에는 두지 않는다", emptyList<ChatAction>(), chat.ask(null, "97 졸을 87로", ChatScene(start, null, over = true)).actions)
    }
}
