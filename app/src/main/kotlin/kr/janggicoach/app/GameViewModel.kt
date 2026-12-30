package kr.janggicoach.app

import android.app.Application
import android.content.ActivityNotFoundException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.janggicoach.core.Analysis
import kr.janggicoach.core.Board
import kr.janggicoach.core.ChatAction
import kr.janggicoach.core.ChatScene
import kr.janggicoach.core.Coach
import kr.janggicoach.core.CoachChat
import kr.janggicoach.core.CoachApiException
import kr.janggicoach.core.CoachModel
import kr.janggicoach.core.CoachReport
import kr.janggicoach.core.EndReason
import kr.janggicoach.core.Explanation
import kr.janggicoach.core.Game
import kr.janggicoach.core.GameResult
import kr.janggicoach.core.GeminiClient
import kr.janggicoach.core.GeminiCoach
import kr.janggicoach.core.Grade
import kr.janggicoach.core.Move
import kr.janggicoach.core.Release
import kr.janggicoach.core.ReportKind
import kr.janggicoach.core.Setup
import kr.janggicoach.core.Shift
import kr.janggicoach.core.Side
import kr.janggicoach.core.Tactics
import kr.janggicoach.core.Threat
import kr.janggicoach.core.UpdateClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException

enum class Screen { SETUP, GAME, SETTINGS, INFO, LICENSE }

enum class Phase { USER_TURN, CHECKING, REVIEW, AI_THINKING, OVER }

/** 판에 그릴 화살표. 권하는 수, 상대의 노림수, 또는 실수를 되짚을 때의 둘 다 */
enum class Look { MOVE, THREAT, REVIEW }

data class Preview(val board: Board, val move: Move?, val step: Int, val total: Int)

/** 대화 칸에 차례로 쌓이는 것들 */
sealed interface ChatItem {
    val id: Long

    /** 판에 둔 수. [shift]는 그 수로 움직인 승리 확률 */
    data class Moved(override val id: Long, val mine: Boolean, val text: String, val grade: Grade? = null, val shift: String? = null) : ChatItem
    data class Coached(override val id: Long, val report: CoachReport, val explanation: Explanation) : ChatItem
    data class Asked(override val id: Long, val text: String) : ChatItem
    /** [text]가 null이면 답을 기다리는 중 */
    data class Told(override val id: Long, val text: String?, val checking: Boolean = false, val failed: Boolean = false) : ChatItem
    data class Notice(override val id: Long, val text: String) : ChatItem
}

data class UiState(
    val screen: Screen = Screen.SETUP,
    /** 첫 화면에서 고르는 다음 대국의 설정 */
    val config: GameConfig = GameConfig(),
    /** 지금 두고 있는 대국의 설정. 첫 화면에서 설정을 바꿔도 두던 판에는 영향이 없다. */
    val active: GameConfig = GameConfig(),
    val settings: Settings = Settings(),
    val savedGame: Boolean = false,
    val game: Game? = null,
    val result: GameResult? = null,
    val resultDismissed: Boolean = false,
    val phase: Phase = Phase.USER_TURN,
    val selected: Int? = null,
    val targets: List<Int> = emptyList(),
    /** 엔진이 본 우리 쪽 승리 확률(0~1) */
    val win: Double? = null,
    /** 마지막으로 둔 내 수와 상대 수가 승리 확률을 움직인 정도 */
    val myShift: String? = null,
    val rivalShift: String? = null,
    val chat: List<ChatItem> = emptyList(),
    /** AI가 답하는 중 */
    val answering: Boolean = false,
    /** 듣는 중이면 지금까지 들은 말, 아니면 null */
    val hearing: String? = null,
    /** 음성 인식에 대한 안내 */
    val earNote: String? = null,
    /** 분석이 끝나 물으면 바로 보여 줄 수 있는가 */
    val analysed: Boolean = false,
    /** 분석이 끝나기 전에 물어본 것 */
    val wanted: Look? = null,
    val look: Look? = null,
    val threat: Threat? = null,
    /** 큰 위협이 없을 때 상대가 두고 싶어 하는 수 */
    val plan: Move? = null,
    /** 내가 둔 수에 상대가 할 것으로 보이는 응수 */
    val reply: Move? = null,
    /** 잠깐 떠 있는 말. [chat]의 번호 */
    val toast: Long? = null,
    /** 대화 칸을 펼쳤는가 */
    val chatOpen: Boolean = false,
    val report: CoachReport? = null,
    val explanation: Explanation? = null,
    val explaining: Boolean = false,
    /** AI 해설을 받지 못한 까닭 */
    val coachNote: String? = null,
    val lastGrade: Grade? = null,
    val preview: Preview? = null,
    val engineError: String? = null,
    val keyCheck: String? = null,
    val keyChecking: Boolean = false,
    val update: UpdateState = UpdateState.Idle,
)

class GameViewModel(app: Application) : AndroidViewModel(app) {
    private val engines = getApplication<JanggiApp>().engines
    private val sounds = getApplication<JanggiApp>().sounds
    private val ear = getApplication<JanggiApp>().ear
    private val store = Store(app, getApplication<JanggiApp>().secretBox)
    private val _state = MutableStateFlow(UiState(config = store.config, settings = store.settings, savedGame = store.loadGame()?.let { it.ply > 0 && it.result == null } == true))
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** 개발용 빌드에서 시험 서버를 쓸 때만 바뀐다. */
    var apiBaseUrl: String = GeminiCoach.DEFAULT_URL

    /** 지금 차례의 흐름(분석, 상대 착수). 새 흐름이 시작되면 이전 것은 취소한다. */
    private var turnJob: Job? = null
    private var explainJob: Job? = null
    private var previewJob: Job? = null
    private var toastJob: Job? = null
    private var analysis: Deferred<Analysis>? = null
    /** 끝난 [analysis] */
    private var ready: Analysis? = null

    /** 실수를 복기하는 중일 때, 그 수를 두기 전의 분석 */
    private var reviewed: Analysis? = null
    /** 방금 둔 내 수에 대한 예상 응수 */
    private var expected: Move? = null
    /** 내가 둔 뒤의 승리 확률. 몇 번째 수인지로 찾는다. */
    private val wins = HashMap<Int, Double>()
    private var talk: CoachChat? = null
    private var chatJob: Job? = null
    private var lastId = 0L

    /** 듣는 동안의 목소리 크기(0~1) */
    val level = MutableStateFlow(0f)

    private val s get() = _state.value
    private val coach get() = Coach(engines.coach, s.active.side)

    // ------------------------------------------------------------ 화면 이동

    fun open(screen: Screen) { quiet(); _state.update { it.copy(screen = screen, keyCheck = null) } }

    fun back(): Boolean {
        quiet()
        if (s.screen == Screen.GAME && s.chatOpen) { setChat(false); return true }
        val to = when (s.screen) {
            Screen.LICENSE -> Screen.INFO
            Screen.INFO -> Screen.SETTINGS
            Screen.SETTINGS -> if (s.game != null) Screen.GAME else Screen.SETUP
            Screen.GAME -> Screen.SETUP
            Screen.SETUP -> return false
        }
        _state.update { it.copy(screen = to, keyCheck = null, savedGame = it.game?.let { g -> g.ply > 0 && it.result == null } ?: it.savedGame) }
        return true
    }

    /** 첫 화면에 작게 보여 줄, 두던 판 */
    fun saved(): Pair<Game, GameConfig>? = (s.game ?: store.loadGame())?.let { it to if (s.game != null) s.active else store.activeConfig }

    fun setConfig(c: GameConfig) { store.config = c; _state.update { it.copy(config = c) } }

    fun setSettings(v: Settings) { store.settings = v; _state.update { it.copy(settings = v) } }

    /** 음성 전용 화면과 대화 화면을 오간다. */
    fun setVoice(on: Boolean) {
        quiet()
        setSettings(s.settings.copy(voice = on))
    }

    /** 말로 두기 기능을 꺼내 놓거나 숨긴다. */
    fun toggleVoice() {
        quiet()
        setSettings(s.settings.copy(voiceOn = !s.settings.voiceOn, voice = false))
    }

    fun toggleRival() = setSettings(s.settings.copy(showRival = !s.settings.showRival))

    fun toggleWin() = setSettings(s.settings.copy(showWin = !s.settings.showWin))

    fun setChat(on: Boolean) {
        if (!on) quiet()
        _state.update { it.copy(chatOpen = on) }
        if (on) hideToast()
    }

    /** 고른 소리를 바로 들려준다. */
    fun setSound(v: MoveSound) {
        setSettings(s.settings.copy(sound = v))
        landed(taking = false)
    }

    /** 말이 판에 놓이는 순간 화면이 알려 준다. */
    fun landed(taking: Boolean) { if (s.settings.soundOn) sounds.play(s.settings.sound, taking) }

    /** 소리를 켜고 끈다. 켤 때는 켜진 것을 알 수 있게 한 번 들려준다. */
    fun toggleSound() {
        setSettings(s.settings.copy(soundOn = !s.settings.soundOn))
        landed(taking = false)
    }

    fun saveKey(key: String) {
        try {
            store.apiKey = key
        } catch (e: GeneralSecurityException) {
            _state.update { it.copy(keyCheck = "이 휴대폰의 보안 저장소를 쓸 수 없어 키를 저장하지 못했습니다.") }
            return
        }
        _state.update { it.copy(settings = store.settings, keyCheck = null) }
        if (key.isNotBlank()) checkKey()
    }

    fun deleteKey() {
        store.apiKey = null
        _state.update { it.copy(settings = store.settings, keyCheck = "키를 지웠습니다.") }
    }

    fun checkKey() {
        val g = gemini() ?: return
        _state.update { it.copy(keyChecking = true, keyCheck = null) }
        viewModelScope.launch {
            val message = try {
                withContext(Dispatchers.IO) { g.ping() }
                "연결되었습니다. 이제 코치와 대화하며 둘 수 있습니다."
            } catch (e: IOException) {
                e.message
            }
            _state.update { it.copy(keyChecking = false, keyCheck = message) }
        }
    }

    /** 저장된 키가 없거나 열 수 없으면 null이고, 그때는 기본 해설만 쓴다. */
    private fun client(): GeminiClient? = store.apiKey?.let { GeminiClient(it, s.settings.model, apiBaseUrl) }
    private fun gemini(): GeminiCoach? = client()?.let(::GeminiCoach)

    // ------------------------------------------------------------ 업데이트

    fun checkUpdate() = runUpdate(UpdateState.Checking) {
        val r = getApplication<JanggiApp>().updates.latest()
        if (UpdateClient.isNewer(r.version, BuildConfig.VERSION_NAME)) UpdateState.Available(r)
        else UpdateState.Latest.also { updateDir(getApplication()).deleteRecursively() }
    }

    fun downloadUpdate(r: Release) = runUpdate(UpdateState.Downloading(r, 0f)) {
        val job = coroutineContext.job
        var shown = 0f
        val apk = getApplication<JanggiApp>().updates.download(r, updateDir(getApplication())) { p ->
            job.ensureActive()
            if (p - shown >= 0.01f) { shown = p; _state.update { it.copy(update = UpdateState.Downloading(r, p)) } }
        }
        UpdateState.Ready(r, apk)
    }

    private fun runUpdate(first: UpdateState, block: suspend CoroutineScope.() -> UpdateState) {
        if (s.update is UpdateState.Checking || s.update is UpdateState.Downloading) return
        _state.update { it.copy(update = first) }
        viewModelScope.launch {
            val next = try {
                withContext(Dispatchers.IO, block)
            } catch (e: IOException) {
                UpdateState.Failed(e.message ?: "업데이트하지 못했습니다.")
            }
            _state.update { it.copy(update = next) }
            if (next is UpdateState.Ready) install(next.apk)
        }
    }

    fun install(apk: File) {
        try {
            getApplication<JanggiApp>().run { startActivity(installIntent(shareUri(apk))) }
        } catch (e: ActivityNotFoundException) {
            _state.update { it.copy(update = UpdateState.Failed("이 휴대폰에서 설치 화면을 열 수 없습니다.")) }
        }
    }

    // ------------------------------------------------------------ 대국 진행

    fun newGame() {
        val c = s.config
        val ai = c.aiSetup ?: Setup.entries.random()
        begin(if (c.side == Side.CHO) Game.start(cho = c.mySetup, han = ai) else Game.start(cho = ai, han = c.mySetup), c)
    }

    fun resume() {
        if (s.game != null) _state.update { it.copy(screen = Screen.GAME) } else store.loadGame()?.let { begin(it, store.activeConfig) }
    }

    private fun begin(g: Game, c: GameConfig) {
        stopAll()
        quiet()
        chatJob?.cancel()
        wins.clear()
        store.activeConfig = c
        _state.update {
            UiState(screen = Screen.GAME, config = it.config, active = c, settings = it.settings, savedGame = true, update = it.update)
        }
        talk = CoachChat(coach, c.difficulty)
        advance(g)
    }

    /** [g]를 현재 국면으로 삼고 차례에 맞는 다음 단계를 시작한다. [reply]는 상대가 할 것으로 보이는 응수 */
    private fun advance(g: Game, reply: Move? = null) {
        stopAll()
        reviewed = null
        ready = null
        store.saveGame(g)
        val over = g.result
        _state.update {
            it.copy(
                game = g, result = over, resultDismissed = false, selected = null, targets = emptyList(), report = null, explanation = null,
                explaining = false, coachNote = null, analysed = false, wanted = null, look = null, threat = null, plan = null, reply = reply, engineError = null,
                win = over?.let { r -> if (r.winner == it.active.side) 1.0 else 0.0 } ?: it.win,
                phase = when { over != null -> Phase.OVER; g.turn == it.active.side -> Phase.USER_TURN; else -> Phase.AI_THINKING },
            )
        }
        if (over != null) return
        if (g.turn == s.active.side) startUserTurn(g) else startAiTurn(g)
    }

    private fun stopAll() {
        turnJob?.cancel(); explainJob?.cancel(); analysis?.cancel()
        stopPreview()
        engines.stopSearches()
    }

    private fun startUserTurn(g: Game) {
        val task = viewModelScope.async(SupervisorJob() + Dispatchers.IO) { coach.analyse(g, ANALYSE_MS) }
        analysis = task
        turnJob = viewModelScope.launch {
            val a = guard { task.await() } ?: return@launch
            val now = Coach.winRate(a.best.score)
            val shift = wins[g.ply - 1]?.let { Coach.change(it, now) }
            ready = a
            _state.update { it.copy(analysed = true, threat = a.threat, plan = a.plan, win = now, rivalShift = shift) }
            wins[g.ply - 1]?.let { was -> markMove(false) { it.copy(shift = "${Coach.percent(was)} → ${Coach.percent(now)} ($shift)") } }
            val wanted = s.wanted
            if (s.active.mode == LearnMode.GUIDED || wanted == Look.MOVE) reveal(Look.MOVE, a)
            if (wanted == Look.THREAT) reveal(Look.THREAT, a)
        }
    }

    private fun startAiTurn(g: Game) {
        turnJob = viewModelScope.launch {
            val started = System.currentTimeMillis()
            val m = guard { withContext(Dispatchers.IO) { engines.opponent.chooseMove(g, s.active.rank) } } ?: return@launch
            // 예상한 응수를 볼 틈을 준다.
            val least = if (s.settings.showRival && s.reply != null) SHOW_REPLY_MS else MIN_AI_MS
            delay((least - (System.currentTimeMillis() - started)).coerceAtLeast(0))
            say { ChatItem.Moved(it, false, Tactics(s.active.side).describe(g.board, m)) }
            advance(g.play(m))
        }
    }

    /** 엔진 오류를 화면에 알리고 null을 돌려준다. */
    private suspend fun <T> guard(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        _state.update { it.copy(engineError = e.message) }
        null
    }

    fun retry() { s.game?.let(::advance) }

    fun tap(sq: Int) {
        if (s.preview != null) { stopPreview(); return }
        val g = s.game ?: return
        if (s.phase != Phase.USER_TURN) return
        val sel = s.selected
        if (sel != null && sq in s.targets) { play(Move(sel, sq)); return }
        val own = g.board[sq]?.side == s.active.side
        _state.update {
            if (!own || sq == sel) it.copy(selected = null, targets = emptyList())
            else it.copy(selected = sq, targets = g.legalMoves().filter { m -> m.from == sq && !m.isPass }.map { m -> m.to })
        }
    }

    val canPass: Boolean get() = s.phase == Phase.USER_TURN && s.game?.inCheck == false

    fun pass() {
        val g = s.game ?: return
        if (canPass) g.board.king(s.active.side).let { play(Move(it, it)) }
    }

    private fun play(m: Move) {
        val g = s.game ?: return
        val task = analysis
        stopPreview(); hideToast(); explainJob?.cancel(); turnJob?.cancel()
        ready = null
        val next = g.play(m)
        wins.remove(next.ply)
        say { ChatItem.Moved(it, true, Tactics(s.active.side).describe(g.board, m)) }
        _state.update {
            it.copy(myShift = null, rivalShift = null, game = next, phase = Phase.CHECKING, selected = null, targets = emptyList(), report = null, explanation = null, explaining = false, coachNote = null, lastGrade = null, look = null, wanted = null, threat = null, plan = null, reply = null)
        }
        next.result?.let { r ->
            // 승부를 끝낸 수는 엔진에 묻지 않아도 평가할 수 있다.
            s.win?.let { was -> judged(next, Shift(was, if (r.winner == s.active.side) 1.0 else 0.0, wins[g.ply - 1])) }
            advance(next)
            return
        }
        if (task == null) { advance(next); return }
        turnJob = viewModelScope.launch {
            val a = guard { task.await() }
            val review = a?.let { guard { withContext(Dispatchers.IO) { coach.review(it, m, REVIEW_MS, s.active.difficulty, wins[g.ply - 1]) } } }
            val report = review?.report
            if (review != null) judged(next, review.shift, review.grade)
            val reply = if (a != null && m == a.best.pv.first()) a.best.pv.getOrNull(1) else review?.reply?.pv?.first()
            expected = reply?.takeIf { !it.isPass && next.board.isLegal(it, next.turn) }
            if (report != null) {
                reviewed = a
                _state.update { it.copy(phase = Phase.REVIEW) }
                present(report)
            } else advance(next, expected)
        }
    }

    /** 방금 둔 내 수의 등급과 승리 확률 변화를 화면에 적는다. */
    private fun judged(next: Game, w: Shift, grade: Grade = Coach.grade(w, best = w.after == 1.0)) {
        wins[next.ply] = w.after
        _state.update { it.copy(win = w.after, myShift = Coach.change(w.before, w.after), lastGrade = grade) }
        val from = if (grade.rises) w.floor else w.before
        markMove(true) {
            it.copy(grade = grade, shift = (if (grade.rises) "지난 차례보다 " else "") + "${Coach.percent(from)} → ${Coach.percent(w.after)} (${Coach.change(from, w.after)})")
        }
    }

    /** 실수 해설을 본 뒤 그대로 진행한다. */
    fun keepMove() { if (s.phase == Phase.REVIEW) s.game?.let { advance(it, expected) } }

    val canUndo: Boolean
        get() = s.game?.let { g ->
            val mine = if (s.active.side == Side.CHO) 0 else 1
            s.phase != Phase.CHECKING && g.ply > mine
        } == true

    /** 내가 마지막으로 두기 직전으로 되돌린다. */
    fun undo() {
        val g = s.game ?: return
        if (!canUndo) return
        hideToast()
        _state.update { it.copy(lastGrade = null, win = null, myShift = null, rivalShift = null) }
        advance(beforeMyMove(g))
    }

    private fun beforeMyMove(g: Game): Game {
        var back = g.undo(1)
        while (back.ply > 0 && back.turn != s.active.side) back = back.undo(1)
        return back
    }

    fun resign() {
        val g = s.game ?: return
        if (s.phase == Phase.OVER) return
        stopAll()
        store.saveGame(null)
        _state.update { it.copy(phase = Phase.OVER, result = GameResult(it.active.side.other, EndReason.RESIGN), resultDismissed = false, selected = null, targets = emptyList(), game = g) }
    }

    fun dismissResult() = _state.update { it.copy(resultDismissed = true) }

    // ------------------------------------------------------------ 코칭

    /** 어디에 둘지, 또는 상대가 무엇을 노리는지 판에 화살표로 보여 준다. */
    fun advise(look: Look) {
        if (s.phase != Phase.USER_TURN) return
        stopPreview()
        _state.update { it.copy(selected = null, targets = emptyList()) }
        ready?.let { reveal(look, it) } ?: _state.update { it.copy(wanted = look) }
    }

    private fun reveal(look: Look, a: Analysis) {
        val shown = s.report
        if (look == Look.THREAT) {
            tell { ChatItem.Told(it, coach.rival(a)) }
            _state.update { it.copy(look = look, wanted = null) }
        } else if (shown == null) present(coach.recommend(a, s.active.difficulty))
        else {
            _state.update { it.copy(look = look) }
            s.chat.lastOrNull { it is ChatItem.Coached && it.report === shown }?.let { pop(it.id) }
        }
    }

    /** 계산으로 만든 기본 해설을 바로 보여 주고, 키가 있으면 AI가 다듬은 해설로 바꾼다. */
    private fun present(r: CoachReport) {
        explainJob?.cancel()
        val g = gemini()
        tell { ChatItem.Coached(it, r, r.fallback) }
        _state.update {
            it.copy(report = r, explanation = r.fallback, explaining = g != null, wanted = null,
                look = if (r.kind == ReportKind.REVIEW) Look.REVIEW else Look.MOVE, coachNote = null)
        }
        if (g == null) return
        explainJob = viewModelScope.launch {
            var note: String? = null
            val e = try {
                withContext(Dispatchers.IO) { g.explain(r, s.active.difficulty) }
            } catch (e: CoachApiException) {
                note = e.message; null
            }
            _state.update { if (it.report === r) it.copy(explanation = e ?: r.fallback, explaining = false, coachNote = note) else it }
            if (e != null) _state.update { st -> st.copy(chat = st.chat.map { if (it is ChatItem.Coached && it.report === r) it.copy(explanation = e) else it }) }
        }
    }

    fun togglePreview() {
        if (s.preview != null) { stopPreview(); return }
        s.report?.let { show(it.board, it.pv.take(4)) }
    }

    /** 수순을 판에서 차례로 움직여 보여 준다. */
    private fun show(start: Board, line: List<Move>) {
        stopPreview()
        previewJob = viewModelScope.launch {
            val steps = ArrayList<Pair<Board, Move>>()
            var b = start
            for (m in line) {
                val side = b[m.from]?.side ?: break
                if (!b.isLegal(m, side)) break
                b = b.after(m)
                steps += b to m
            }
            _state.update { it.copy(preview = Preview(start, null, 0, steps.size), selected = null, targets = emptyList()) }
            delay(700)
            steps.forEachIndexed { i, (board, move) ->
                _state.update { it.copy(preview = Preview(board, move, i + 1, steps.size)) }
                delay(1500)
            }
            _state.update { it.copy(preview = null) }
        }
    }

    fun stopPreview() {
        previewJob?.cancel()
        _state.update { it.copy(preview = null) }
    }

    // ------------------------------------------------------------ 대화

    private fun say(item: (Long) -> ChatItem) = _state.update { it.copy(chat = (it.chat + item(++lastId)).takeLast(200)) }

    /** 대화에 적고, 대화 칸이 닫혀 있으면 잠깐 띄운다. */
    private fun tell(item: (Long) -> ChatItem) { say(item); pop(lastId) }

    private fun pop(id: Long) {
        if (s.chatOpen || s.settings.voice) return
        _state.update { it.copy(toast = id) }
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            val length = when (val item = s.chat.firstOrNull { it.id == id }) {
                is ChatItem.Coached -> item.explanation.headline.length
                is ChatItem.Told -> item.text?.length ?: 0
                is ChatItem.Notice -> item.text.length
                else -> 0
            }
            delay((3500L + 90L * length).coerceAtMost(20_000))
            _state.update { it.copy(toast = null) }
        }
    }

    /** 펼쳐서 읽는 동안에는 사라지지 않게 한다. */
    fun holdToast() { toastJob?.cancel() }

    fun hideToast() { toastJob?.cancel(); _state.update { it.copy(toast = null) } }

    /** 방금 둔 수의 줄에 평가를 채워 넣는다. */
    private fun markMove(mine: Boolean, change: (ChatItem.Moved) -> ChatItem.Moved) = _state.update { st ->
        val i = st.chat.indexOfLast { it is ChatItem.Moved }
        val last = st.chat.getOrNull(i) as? ChatItem.Moved
        if (last == null || last.mine != mine) st else st.copy(chat = st.chat.toMutableList().also { it[i] = change(last) })
    }

    /** AI에게 묻는다. 둘 차례가 아니면 차례가 올 때까지 기다렸다가 그때의 판으로 답한다. */
    fun ask(question: String, heard: List<String> = emptyList()) {
        val q = question.trim().take(500)
        val talk = talk ?: return
        if (q.isEmpty() || s.answering) return
        val client = client()
        say { ChatItem.Asked(it, q) }
        say { ChatItem.Told(it, null) }
        val id = lastId
        fun told(change: (ChatItem.Told) -> ChatItem.Told) = _state.update { st -> st.copy(chat = st.chat.map { if (it.id == id) change(it as ChatItem.Told) else it }) }
        _state.update { it.copy(answering = true) }
        chatJob = viewModelScope.launch {
            try {
                val scene = scene()
                val asked = s.game to s.phase
                val r = withContext(Dispatchers.IO) { talk.ask(client, q, scene, heard) { told { it.copy(checking = true) } } }
                told { it.copy(text = r.text) }
                if (r.actions.none { it is ChatAction.Play }) pop(id)
                if (r.actions.isEmpty() && r.show.isEmpty()) return@launch
                if (s.game !== asked.first || s.phase != asked.second) { tell { ChatItem.Notice(it, "그사이 판이 바뀌어 기물은 움직이지 않았습니다") }; return@launch }
                r.actions.forEach { a ->
                    when (a) {
                        is ChatAction.Play -> if (s.phase == Phase.USER_TURN) play(a.move)
                        ChatAction.Undo -> undo()
                        ChatAction.Keep -> keepMove()
                    }
                }
                if (r.show.isNotEmpty() && r.actions.isEmpty()) show(scene.game.board, r.show)
            } catch (e: IOException) {
                told { it.copy(text = e.message ?: "답을 받지 못했습니다.", failed = true) }
                pop(id)
            } finally {
                if (isActive) _state.update { it.copy(answering = false) }
            }
        }
    }

    // ------------------------------------------------------------ 말로 두기

    /** 마이크 단추. 듣는 중이면 거기까지 듣고 보낸다. */
    fun listen() {
        if (s.hearing != null) { ear.finish(); return }
        if (s.answering) return
        if (!ear.available) { hush("이 휴대폰에는 음성 인식이 없습니다. Google 앱을 설치하거나 켜 주세요."); return }
        _state.update { it.copy(hearing = "", earNote = null) }
        ear.start(object : Ear.Listener {
            override fun onText(text: String) = _state.update { it.copy(hearing = text) }
            override fun onDone(texts: List<String>) { hush(null); ask(texts.first(), texts) }
            override fun onFail(message: String) = hush(message)
            override fun onLevel(level: Float) { this@GameViewModel.level.value = level }
        })
    }

    fun micDenied() = hush("마이크 권한이 있어야 들을 수 있습니다. 휴대폰 설정의 앱 권한에서 켤 수 있습니다.")

    private fun hush(note: String?) { level.value = 0f; _state.update { it.copy(hearing = null, earNote = note) } }

    /** 듣기를 멈춘다. */
    fun quiet() {
        if (s.hearing != null) { ear.cancel(); hush(null) }
    }

    /** 지금 판과, 화면만 아는 사정을 모은다. */
    private suspend fun scene(): ChatScene {
        while (true) {
            state.first { it.engineError != null || it.phase == Phase.USER_TURN || it.phase == Phase.REVIEW || it.phase == Phase.OVER }
            s.engineError?.let { throw IOException("엔진에 문제가 있어 답할 수 없습니다. 위의 오류를 먼저 해결해 주세요.") }
            val g = s.game!!
            val phase = s.phase
            val base = reviewed.takeIf { phase == Phase.REVIEW }
            val a = when (phase) {
                Phase.REVIEW -> base
                Phase.USER_TURN -> try { analysis?.await() } catch (e: CancellationException) { currentCoroutineContext().ensureActive(); null }
                else -> null
            }
            if (s.game !== g || s.phase != phase || phase != Phase.OVER && a == null) { delay(50); continue }
            val mine = s.chat.filterIsInstance<ChatItem.Moved>().filter { it.mine && it.grade != null }
            fun line(m: ChatItem.Moved) = "${m.text}: ${m.grade!!.label}, 승리 확률 ${m.shift}"
            val extra = JSONObject()
                .put("상태", when (phase) {
                    Phase.REVIEW -> "사용자가 방금 실수를 두어 지적받았고, 다시 둘지(take_back) 그대로 둘지(keep_move) 고르는 중. [지금 판]은 그 수를 두기 전의 판"
                    Phase.OVER -> "대국이 끝남"
                    else -> "사용자가 둘 차례"
                })
                .put("우리가_둔_수의_평가", JSONArray(mine.takeLast(12).map(::line)))
            if (phase == Phase.REVIEW) s.report?.let { extra.put("방금_둔_수_복기", it.facts) }
            if (s.settings.voice) extra.put("답하는_방법", "큰 글씨로 보여 줄 답이다. 꼭 필요한 말만 한두 문장으로 짧게 한다")
            s.rivalShift?.let { extra.put("상대의_직전_수로_움직인_승리_확률", it) }
            s.result?.let { extra.put("대국_결과", (if (it.winner == s.active.side) "우리 승리: " else "상대 승리: ") + it.reason.label) }
            return ChatScene(base?.game ?: g, a, extra, undone = if (canUndo) beforeMyMove(g) else null, reviewing = base != null, over = phase == Phase.OVER)
        }
    }

    override fun onCleared() { engines.stopSearches() }

    private companion object {
        const val ANALYSE_MS = 1500
        const val REVIEW_MS = 800
        const val MIN_AI_MS = 700L
        const val SHOW_REPLY_MS = 1500L
    }
}
