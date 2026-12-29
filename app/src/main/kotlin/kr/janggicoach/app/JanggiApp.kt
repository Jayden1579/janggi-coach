package kr.janggicoach.app

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kr.janggicoach.core.Opponent
import kr.janggicoach.core.UciEngine
import kr.janggicoach.core.UpdateClient
import java.io.File

open class JanggiApp : Application() {
    val engines: Engines by lazy { createEngines() }

    open val secretBox: SecretBox = KeystoreBox()

    open val updates = UpdateClient()

    val sounds by lazy { SoundPlayer(this) }

    open val ear: Ear by lazy { PhoneEar(this) }
    open val mouth: Mouth by lazy { PhoneMouth(this) }

    /** 설치 화면이 읽을 수 있도록 받은 파일을 content 주소로 바꾼다. */
    open fun shareUri(apk: File): Uri = FileProvider.getUriForFile(this, "$packageName.update", apk)

    protected open fun createEngines(): Engines {
        val network = installNetwork(this)
        return Engines(File(applicationInfo.nativeLibraryDir, "libfairystockfish.so"), network)
    }

    /** 엔진은 파일 경로로만 신경망을 읽으므로 처음 한 번 앱 저장소에 풀어 둔다. */
    private fun installNetwork(context: Context): File {
        val target = File(context.filesDir, NETWORK)
        val size = context.assets.openFd(NETWORK).use { it.length }
        if (target.length() != size) {
            val part = File(context.filesDir, "$NETWORK.part")
            context.assets.open(NETWORK).use { i -> part.outputStream().use { o -> i.copyTo(o) } }
            part.renameTo(target)
        }
        return target
    }

    private companion object {
        const val NETWORK = "janggi-85de3dae670a.nnue"
    }
}

/** 대국 상대용과 코칭용 엔진을 따로 둔다. 상대를 약하게 해도 코치는 항상 최대 기력으로 분석한다. */
class Engines(private val binary: File, private val network: File) {
    private val cores = Runtime.getRuntime().availableProcessors()

    private fun engine(threads: Int, hashMb: Int) = UciEngine(
        listOf(binary.path),
        mapOf("Threads" to "$threads", "Hash" to "$hashMb", "EvalFile" to network.path.replace('\\', '/')),
        network.parentFile,
    )

    private val playing = engine(threads = 1, hashMb = 16)
    val coach = engine(threads = (cores / 2).coerceIn(1, 4), hashMb = 64)
    val opponent = Opponent(playing)

    fun stopSearches() {
        playing.stop()
        coach.stop()
    }
}
