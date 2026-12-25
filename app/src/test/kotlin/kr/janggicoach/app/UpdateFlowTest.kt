package kr.janggicoach.app

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.ui.test.*
import kr.janggicoach.core.UpdateClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

/** 새 버전이 올라온 상황을 흉내 내는 서버 */
object FakeGitHub {
    val apk = ByteArray(2_000_000) { (it * 7).toByte() }
    @Volatile var version = "9.9"
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${socket.localPort}"

    init {
        thread(isDaemon = true) {
            while (true) socket.accept().use { c ->
                val input = c.getInputStream().bufferedReader()
                val path = input.readLine().split(' ')[1]
                while (input.readLine().isNotEmpty()) Unit
                val body = if (path == "/latest") latest().toByteArray() else apk
                c.getOutputStream().run {
                    write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    write(body)
                    flush()
                }
            }
        }
    }

    private fun latest(): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
        return """{"tag_name":"v$version","body":"판과 말을 더 단순하게 그렸습니다.","assets":[{"name":"janggi-coach-$version.apk","size":${apk.size},"digest":"sha256:$digest","browser_download_url":"$url/apk"}]}"""
    }
}

class UpdatingApp : DesktopEngineApp() {
    override val updates = UpdateClient("${FakeGitHub.url}/latest")

    /** FileProvider는 경로를 '/'로만 비교해 윈도우에서는 쓸 수 없다. 공유 설정은 아래 테스트가 따로 본다. */
    override fun shareUri(apk: File): Uri = Uri.fromFile(apk)
}

@RunWith(RobolectricTestRunner::class)
@Config(application = UpdatingApp::class, sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class UpdateFlowTest : UiFlowBase() {
    @After fun reset() { FakeGitHub.version = "9.9" }

    @Test fun `설정에서 새 버전을 받아 설치 화면을 연다`() {
        click("설정")
        rule.onNodeWithText("현재 버전 ${BuildConfig.VERSION_NAME}").assertIsDisplayed()
        click("업데이트 확인")
        until("새 버전") { state.update is UpdateState.Available }
        rule.onNodeWithText("판과 말을 더 단순하게", substring = true).assertIsDisplayed()
        shot("12_update_available")

        click("받아서 설치")
        until("내려받기") { state.update is UpdateState.Ready }
        shot("13_update_ready")
        val intent = shadowOf(rule.activity.application).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("application/vnd.android.package-archive", intent.type)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val apk = File(intent.data!!.path!!)
        assertArrayEquals(FakeGitHub.apk, apk.readBytes())
        assertEquals(updateDir(rule.activity).canonicalPath, apk.parentFile!!.canonicalPath)

        // 업데이트를 마친 뒤: 최신이라고 알리고 받은 파일을 치운다.
        FakeGitHub.version = BuildConfig.VERSION_NAME
        rule.runOnUiThread { vm().checkUpdate() }
        until("최신") { state.update == UpdateState.Latest }
        rule.onNodeWithText("최신 버전입니다", substring = true).assertIsDisplayed()
        assertFalse(updateDir(rule.activity).exists())
    }

    @Test fun `받은 파일이 있는 폴더만 설치 화면과 공유한다`() {
        val c = rule.activity
        val p = c.packageManager.resolveContentProvider("${c.packageName}.update", PackageManager.GET_META_DATA)!!
        assertTrue(p.grantUriPermissions)
        assertFalse(p.exported)
        val shared = p.loadXmlMetaData(c.packageManager, "android.support.FILE_PROVIDER_PATHS").use { x ->
            buildList { while (x.next() != XmlPullParser.END_DOCUMENT) if (x.eventType == XmlPullParser.START_TAG && x.depth > 1) add(x.name to x.getAttributeValue(null, "path")) }
        }
        assertEquals(listOf("cache-path" to "update/"), shared)
        assertEquals(File(c.cacheDir, "update"), updateDir(c))
    }
}
