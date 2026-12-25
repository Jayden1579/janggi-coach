package kr.janggicoach.core

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest

/** GitHub에 올라온 배포판 하나 */
data class Release(val version: String, val notes: String, val apkUrl: String, val size: Long, val sha256: String)

/** 화면에 그대로 보여 줄 수 있는 문구를 담는다. */
class UpdateException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** GitHub의 최신 배포판을 확인하고 설치 파일을 내려받는다. 로그인은 필요 없다. */
class UpdateClient(private val latestUrl: String = LATEST_URL) {

    fun latest(): Release = connect(latestUrl) { conn ->
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        when (val code = conn.responseCode) {
            200 -> parse(conn.inputStream.bufferedReader().use { it.readText() })
            403, 429 -> throw UpdateException("확인 요청이 너무 많았습니다. 한 시간쯤 뒤에 다시 시도해 주세요.")
            404 -> throw UpdateException("아직 올라온 배포판이 없습니다.")
            else -> throw UpdateException("업데이트 서버가 응답하지 않습니다(오류 $code).")
        }
    }

    /**
     * 설치 파일을 [dir]에 받는다. GitHub이 알려 준 SHA-256과 다르면 지우고 오류를 낸다.
     * 이미 온전히 받아 둔 파일이 있으면 다시 받지 않는다.
     */
    fun download(release: Release, dir: File, onProgress: (Float) -> Unit = {}): File {
        val target = File(dir, "janggi-coach-${release.version}.apk")
        if (target.length() == release.size && sha256(target) == release.sha256) return target
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        val part = File(dir, "${target.name}.part")
        try {
            connect(release.apkUrl) { conn ->
                if (conn.responseCode != 200) throw UpdateException("설치 파일을 받지 못했습니다(오류 ${conn.responseCode}).")
                conn.inputStream.use { input ->
                    part.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            done += n
                            onProgress((done.toFloat() / release.size).coerceAtMost(1f))
                        }
                    }
                }
            }
            if (sha256(part) != release.sha256) throw UpdateException("받은 파일이 원본과 달라 지웠습니다. 다시 시도해 주세요.")
            if (!part.renameTo(target)) throw UpdateException("설치 파일을 저장하지 못했습니다.")
            return target
        } finally {
            part.delete()
        }
    }

    private fun <T> connect(url: String, block: (HttpURLConnection) -> T): T {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", "janggi-coach")
            return block(conn)
        } catch (e: UpdateException) {
            throw e
        } catch (e: UnknownHostException) {
            throw UpdateException("인터넷에 연결되어 있지 않습니다.", e)
        } catch (e: SocketTimeoutException) {
            throw UpdateException("업데이트 서버의 응답이 늦습니다. 잠시 후 다시 시도해 주세요.", e)
        } catch (e: IOException) {
            throw UpdateException("업데이트 서버에 연결하지 못했습니다.", e)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val REPOSITORY = "github.com/Jayden1579/janggi-coach"
        const val LATEST_URL = "https://api.github.com/repos/Jayden1579/janggi-coach/releases/latest"

        internal fun parse(json: String): Release = try {
            val o = JSONObject(json)
            val assets = o.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }
                ?: throw UpdateException("새 배포판에 설치 파일이 없습니다.")
            val digest = apk.optString("digest")
            if (!digest.startsWith("sha256:")) throw UpdateException("설치 파일을 검사할 값이 없어 받지 않았습니다.")
            Release(
                version = o.getString("tag_name").removePrefix("v"),
                notes = if (o.isNull("body")) "" else o.optString("body").replace("\r\n", "\n").trim(),
                apkUrl = apk.getString("browser_download_url"),
                size = apk.getLong("size"),
                sha256 = digest.removePrefix("sha256:").lowercase(),
            )
        } catch (e: JSONException) {
            throw UpdateException("업데이트 정보를 읽지 못했습니다.", e)
        }

        /** "1.10"이 "1.9"보다 새 버전이 되도록 자리마다 숫자로 비교한다. */
        fun isNewer(candidate: String, current: String): Boolean {
            fun parts(v: String) = v.split('.').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
            val a = parts(candidate)
            val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
                if (d != 0) return d > 0
            }
            return false
        }

        internal fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    md.update(buffer, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
