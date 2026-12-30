package kr.janggicoach.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kr.janggicoach.core.CoachModel
import kr.janggicoach.core.Difficulty
import kr.janggicoach.core.Game
import kr.janggicoach.core.Rank
import kr.janggicoach.core.Setup
import kr.janggicoach.core.Side
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class LearnMode(val label: String) {
    /** 내 차례마다 권하는 수를 먼저 보여 준다. */
    GUIDED("바로 알려주기"),
    /** 실수했을 때만 짚어 준다. */
    PRACTICE("먼저 두고 배우기"),
}

data class GameConfig(
    val side: Side = Side.CHO,
    val rank: Rank = Rank.of(Difficulty.BEGINNER),
    val mode: LearnMode = LearnMode.GUIDED,
    val mySetup: Setup = Setup.MA_SANG_SANG_MA,
    /** null이면 대국마다 무작위 */
    val aiSetup: Setup? = null,
) {
    /** 해설의 눈높이 */
    val difficulty: Difficulty get() = rank.difficulty
}

data class Settings(
    val hasKey: Boolean = false,
    val model: CoachModel = CoachModel.LITE,
    val sound: MoveSound = MoveSound.REAL,
    val soundOn: Boolean = true,
    val showWin: Boolean = true,
    /** 상대가 다음에 둘 것으로 보이는 수를 늘 화살표로 보여 주는가 */
    val showRival: Boolean = true,
    /** 말로 두기 기능을 꺼내 놓았는가 */
    val voiceOn: Boolean = false,
    /** 음성 전용 화면으로 두는가 */
    val voice: Boolean = false,
)

private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default

class Store(context: Context, private val secret: SecretBox) {
    private val prefs = context.getSharedPreferences("janggi", Context.MODE_PRIVATE)

    var settings: Settings
        get() = Settings(
            hasKey = prefs.contains("key"),
            // 1.6까지의 "model"에는 고르지 않아도 옛 기본값이 적혔으므로 새 이름으로 다시 시작한다.
            model = enumOr(prefs.getString("coachModel", null), CoachModel.LITE),
            sound = enumOr(prefs.getString("sound", null), MoveSound.REAL),
            // 1.3까지는 끈 상태를 소리 이름 "OFF"로 저장했다.
            soundOn = prefs.getBoolean("soundOn", prefs.getString("sound", null) != "OFF"),
            showWin = prefs.getBoolean("showWin", true),
            showRival = prefs.getBoolean("showRival", true),
            voiceOn = prefs.getBoolean("voiceOn", false),
            voice = prefs.getBoolean("voiceOn", false) && prefs.getBoolean("voice", false),
        )
        set(v) = prefs.edit().putString("coachModel", v.model.name)
            .putString("sound", v.sound.name).putBoolean("soundOn", v.soundOn)
            .putBoolean("showWin", v.showWin).putBoolean("showRival", v.showRival).putBoolean("voiceOn", v.voiceOn).putBoolean("voice", v.voice).apply()

    /** 휴대폰의 보안 저장소 키로 암호화해 저장한다. */
    var apiKey: String?
        get() = prefs.getString("key", null)?.let(secret::open)
        set(v) {
            if (v.isNullOrBlank()) prefs.edit().remove("key").apply()
            else prefs.edit().putString("key", secret.seal(v.trim())).apply()
        }

    var config: GameConfig
        get() = readConfig("")
        set(v) = writeConfig("", v)

    /** 저장된 대국을 시작할 때 고른 설정 */
    var activeConfig: GameConfig
        get() = readConfig("game.")
        set(v) = writeConfig("game.", v)

    private fun readConfig(at: String) = GameConfig(
        side = enumOr(prefs.getString(at + "side", null), Side.CHO),
        // 2.1까지는 네 단계 난이도로 저장했다.
        rank = prefs.getInt(at + "rank", -1).takeIf { it in 0..Rank.MAX }?.let(::Rank) ?: Rank.of(enumOr(prefs.getString(at + "difficulty", null), Difficulty.BEGINNER)),
        mode = enumOr(prefs.getString(at + "mode", null), LearnMode.GUIDED),
        mySetup = enumOr(prefs.getString(at + "mySetup", null), Setup.MA_SANG_SANG_MA),
        aiSetup = prefs.getString(at + "aiSetup", null)?.let { n -> Setup.entries.firstOrNull { it.name == n } },
    )

    private fun writeConfig(at: String, v: GameConfig) = prefs.edit()
        .putString(at + "side", v.side.name).putInt(at + "rank", v.rank.step).putString(at + "mode", v.mode.name)
        .putString(at + "mySetup", v.mySetup.name).putString(at + "aiSetup", v.aiSetup?.name).apply()

    fun saveGame(g: Game?) {
        if (g == null) prefs.edit().remove("fen").remove("moves").apply()
        else prefs.edit().putString("fen", g.startFen).putString("moves", g.moves.joinToString(" ") { it.uci }).apply()
    }

    fun loadGame(): Game? = prefs.getString("fen", null)?.let { fen ->
        runCatching { Game.replay(fen, prefs.getString("moves", "")!!.split(' ').filter { it.isNotEmpty() }) }.getOrNull()
    }
}

/** API 키를 잠그고 여는 방법. [open]은 열지 못하면 null을 돌려준다. */
interface SecretBox {
    @Throws(GeneralSecurityException::class)
    fun seal(text: String): String
    fun open(sealed: String): String?
}

class KeystoreBox : SecretBox {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    override fun seal(text: String): String {
        val c = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    override fun open(sealed: String): String? = try {
        val raw = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12)) }
        String(c.doFinal(raw, 12, raw.size - 12))
    } catch (e: GeneralSecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    private companion object {
        const val ALIAS = "janggi_coach_api"
        const val MODE = "AES/GCM/NoPadding"
    }
}
