package kr.janggicoach.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale

/** 말을 받아 적는 귀. 모든 함수와 알림은 화면 스레드에서 오간다. */
interface Ear {
    interface Listener {
        /** 말하는 동안 바뀌어 가는 글 */
        fun onText(text: String)
        /** 다 들은 글. 그럴듯한 것부터 */
        fun onDone(texts: List<String>)
        fun onFail(message: String)
        /** 목소리 크기(0~1) */
        fun onLevel(level: Float)
    }

    val available: Boolean
    fun start(to: Listener)
    /** 듣기를 마치고 지금까지 들은 말을 정리한다. */
    fun finish()
    /** 들은 말을 버리고 멈춘다. */
    fun cancel()
}

/** 글을 읽어 주는 입 */
interface Mouth {
    /** [after]면 하던 말을 마친 뒤에 이어서 읽는다. */
    fun speak(text: String, after: Boolean = false)
    fun stop()
}

/** 휴대폰에 든 음성 인식기를 쓴다. 대개 Google 음성 인식이다. */
class PhoneEar(private val context: Context) : Ear {
    private var recognizer: SpeechRecognizer? = null
    private var to: Ear.Listener? = null
    private var last = ""

    override val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    override fun start(to: Ear.Listener) {
        cancel()
        this.to = to
        last = ""
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            private fun texts(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() }
            private fun end(tell: (Ear.Listener) -> Unit) {
                if (recognizer !== r) return
                val l = this@PhoneEar.to
                release()
                l?.let(tell)
            }
            override fun onPartialResults(b: Bundle?) {
                if (recognizer === r) texts(b).firstOrNull()?.let { last = it; this@PhoneEar.to?.onText(it) }
            }
            override fun onResults(b: Bundle?) = end { l ->
                val all = texts(b).ifEmpty { listOf(last).filter { it.isNotBlank() } }
                if (all.isEmpty()) l.onFail(NOT_HEARD) else l.onDone(all)
            }
            // 말은 들었는데 마무리만 못 한 경우에는 들은 데까지 쓴다.
            override fun onError(code: Int) = end { l ->
                if (last.isNotBlank() && (code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) l.onDone(listOf(last)) else l.onFail(message(code))
            }
            override fun onRmsChanged(db: Float) { if (recognizer === r) this@PhoneEar.to?.onLevel(((db + 2f) / 12f).coerceIn(0f, 1f)) }
            override fun onReadyForSpeech(b: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(type: Int, b: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            if (Build.VERSION.SDK_INT >= 33) putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(WORDS))
        })
    }

    override fun finish() { recognizer?.stopListening() }

    override fun cancel() {
        recognizer?.cancel()
        release()
    }

    private fun release() {
        recognizer?.destroy()
        recognizer = null
        to = null
    }

    private fun message(code: Int) = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> NOT_HEARD
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> "음성 인식에 연결하지 못했습니다. 인터넷을 확인해 주세요."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "마이크 권한이 없어 들을 수 없습니다."
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "휴대폰의 음성 인식에 한국어가 없습니다. 휴대폰 설정에서 한국어를 받아 주세요."
        else -> "음성 인식이 잠시 멈췄습니다. 다시 눌러 주세요."
    }

    private companion object {
        const val NOT_HEARD = "잘 못 들었습니다. 다시 말씀해 주세요."
        val WORDS = listOf("왼쪽 마를 올려줘", "오른쪽 마", "졸을 옆으로", "졸", "병", "차", "포", "마", "상", "사", "궁", "장군", "멍군", "무르기", "무를래", "한 수 쉬기", "그 수로 두자", "다음 수는 뭐야")
    }
}

/** 휴대폰에 든 한국어 목소리로 읽는다. 목소리가 없으면 조용히 넘어간다. */
class PhoneMouth(private val context: Context) : Mouth {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val waiting = ArrayList<String>()

    override fun speak(text: String, after: Boolean) {
        if (!after) stop()
        if (tts == null) tts = TextToSpeech(context) { status ->
            if (status != TextToSpeech.SUCCESS || (tts?.setLanguage(Locale.KOREAN) ?: -1) < TextToSpeech.LANG_AVAILABLE) return@TextToSpeech
            ready = true
            waiting.forEach(::say)
            waiting.clear()
        }
        if (ready) say(text) else waiting += text
    }

    private fun say(text: String) { tts?.speak(forEar(text), TextToSpeech.QUEUE_ADD, null, "코치") }

    override fun stop() {
        waiting.clear()
        if (ready) tts?.stop()
    }
}

/** 화면의 글을 소리로 들었을 때 자연스럽게 바꾼다. */
internal fun forEar(text: String): String = text
    .replace("−", "마이너스 ").replace("%p", "퍼센트포인트").replace("%", "퍼센트").replace("→", "에서 ").replace("·", ", ")
    .replace(Regex("[‘’“”\"()]"), " ").replace(Regex(" {2,}"), " ").trim()
