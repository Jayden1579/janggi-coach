package kr.janggicoach.app

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/** 말 놓는 소리. 소리 파일은 tools/make_move_sounds.py로 만든다. */
enum class MoveSound(val label: String, val place: Int, val take: Int) {
    CRISP("또렷하게", R.raw.move_crisp, R.raw.take_crisp),
    DEEP("묵직하게", R.raw.move_deep, R.raw.take_deep),
    SOFT("부드럽게", R.raw.move_soft, R.raw.take_soft),
    OFF("끔", 0, 0),
}

/** 짧은 효과음을 지연 없이 내기 위해 앱을 켤 때 미리 읽어 둔다. 크기는 휴대폰의 미디어 음량을 따른다. */
class SoundPlayer(context: Context) {
    internal val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(3)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val ids = MoveSound.entries.filter { it != MoveSound.OFF }.flatMap { listOf(it.place, it.take) }
        .associateWith { pool.load(context, it, 1) }

    fun play(sound: MoveSound, taking: Boolean) {
        ids[if (taking) sound.take else sound.place]?.let { pool.play(it, 1f, 1f, 1, 0, 1f) }
    }
}
