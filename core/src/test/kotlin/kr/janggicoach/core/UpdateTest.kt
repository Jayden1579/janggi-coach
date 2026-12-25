package kr.janggicoach.core

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress

class UpdateTest {
    @get:Rule val tmp = TemporaryFolder()
    private val apk = ByteArray(300_000) { (it * 31).toByte() }
    private lateinit var server: HttpServer
    private var status = 200
    private var downloads = 0
    private val base get() = "http://127.0.0.1:${server.address.port}"

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/latest") { x -> release().toByteArray().let { x.sendResponseHeaders(status, it.size.toLong()); x.responseBody.use { o -> o.write(it) } } }
        // GitHub처럼 다른 주소로 한 번 넘긴다.
        server.createContext("/get") { x -> x.responseHeaders.add("Location", "$base/file"); x.sendResponseHeaders(302, -1); x.close() }
        server.createContext("/file") { x -> downloads++; x.sendResponseHeaders(200, apk.size.toLong()); x.responseBody.use { it.write(apk) } }
        server.start()
    }

    @After fun stop() = server.stop(0)

    private fun release(digest: String = UpdateClient.sha256(tmp.newFile().apply { writeBytes(apk) })) =
        """{"tag_name":"v1.10","body":"첫 줄\r\n둘째 줄","assets":[{"name":"notes.txt"},{"name":"janggi-coach-1.10.apk","size":${apk.size},"digest":"sha256:$digest","browser_download_url":"$base/get"}]}"""

    @Test fun `버전은 자리마다 숫자로 비교한다`() {
        assertTrue(UpdateClient.isNewer("1.10", "1.9"))
        assertTrue(UpdateClient.isNewer("1.1.1", "1.1"))
        assertTrue(UpdateClient.isNewer("2.0", "1.99"))
        assertFalse(UpdateClient.isNewer("1.1", "1.1"))
        assertFalse(UpdateClient.isNewer("1.1.0", "1.1"))
        assertFalse(UpdateClient.isNewer("1.0", "1.1"))
    }

    @Test fun `최신 배포판을 확인하고 내려받는다`() {
        val client = UpdateClient("$base/latest")
        val r = client.latest()
        assertEquals("1.10", r.version)
        assertEquals("첫 줄\n둘째 줄", r.notes)
        var progress = 0f
        val dir = File(tmp.root, "update")
        val f = client.download(r, dir) { progress = it }
        assertArrayEquals(apk, f.readBytes())
        assertEquals(1f, progress)
        // 받아 둔 파일이 온전하면 다시 받지 않는다.
        client.download(r, dir)
        assertEquals(1, downloads)
        assertEquals(listOf(f.name), dir.list()!!.toList())
    }

    @Test fun `원본과 다른 파일은 지운다`() {
        val dir = File(tmp.root, "update")
        val e = assertThrows(UpdateException::class.java) { UpdateClient().download(UpdateClient.parse(release("0".repeat(64))), dir) }
        assertTrue(e.message!!, "원본과 달라" in e.message!!)
        assertEquals(0, dir.list()!!.size)
    }

    @Test fun `문제가 생기면 이유를 알려 준다`() {
        fun message(block: () -> Unit) = assertThrows(UpdateException::class.java) { block() }.message!!
        status = 404
        assertTrue("배포판이 없습니다" in message { UpdateClient("$base/latest").latest() })
        status = 403
        assertTrue("너무 많았습니다" in message { UpdateClient("$base/latest").latest() })
        assertTrue("설치 파일이 없습니다" in message { UpdateClient.parse("""{"tag_name":"v2","assets":[]}""") })
        assertTrue("읽지 못했습니다" in message { UpdateClient.parse("<html>") })
        server.stop(0)
        assertTrue("연결하지 못했습니다" in message { UpdateClient("http://127.0.0.1:1/latest").latest() })
    }

    /** 실제 GitHub 배포판으로 확인한다. JANGGI_LIVE_UPDATE에 기대하는 버전을 넣었을 때만 돈다. */
    @Test fun `GitHub에 올린 배포판을 1_0에서 업데이트할 수 있다`() {
        val expected = System.getenv("JANGGI_LIVE_UPDATE")
        assumeTrue(expected != null)
        val client = UpdateClient()
        val r = client.latest()
        println("GitHub 최신: ${r.version}, ${r.size}바이트\n${r.notes}")
        assertEquals(expected, r.version)
        assertTrue(UpdateClient.isNewer(r.version, "1.0"))
        val f = client.download(r, File(tmp.root, "live"))
        assertEquals(r.size, f.length())
        println("내려받아 확인함: ${f.name} sha256=${r.sha256}")
    }
}
