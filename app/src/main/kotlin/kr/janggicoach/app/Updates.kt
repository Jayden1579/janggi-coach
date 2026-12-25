package kr.janggicoach.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import kr.janggicoach.core.Release
import java.io.File

/** 설정 화면의 업데이트 칸이 거치는 단계 */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Latest : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    data class Ready(val release: Release, val apk: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

fun updateDir(context: Context) = File(context.cacheDir, "update")

/** 안드로이드의 설치 화면을 연다. 같은 서명 키로 만든 앱인지는 안드로이드가 검사한다. */
fun installIntent(apk: Uri): Intent =
    Intent(Intent.ACTION_VIEW)
        .setDataAndType(apk, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
