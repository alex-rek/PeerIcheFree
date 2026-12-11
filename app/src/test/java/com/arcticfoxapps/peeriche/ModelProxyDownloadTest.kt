package com.arcticfoxapps.peeriche

import com.arcticfoxapps.peerichefree.translation.*
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

class ModelProxyDownloadTest {
    private fun model(bytes: ByteArray)=DownloadBundle("en","ru","2.1","0123456789abcdef0123",listOf(DownloadAsset("model.bin",bytes.size.toLong(),MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) },"https://firefox-settings-attachments.cdn.mozilla.net/test.bin")))
    private class Fake(private val req: Request,private val bytes: ByteArray,private val fail: Boolean=false): Call {
        override fun request()=req
        override fun execute(): Response { if(fail) throw IOException("Proxy refused"); return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(bytes.toResponseBody()).build() }
        override fun enqueue(callback: Callback) { error("Blocking test only") }
        override fun cancel() {}
        override fun isExecuted()=false
        override fun isCanceled()=false
        override fun timeout()=Timeout()
        override fun clone(): Call=Fake(req,bytes,fail)
    }
    @Test fun verifiesBeforeAtomicPublicationAndWritesPinnedManifest()=runBlocking {
        val root=Files.createTempDirectory("model-test").toFile()
        try {
            val bytes="test model bytes".toByteArray(); var calls=0
            ModelProxyDownload { req -> calls++; Fake(req,bytes) }.install(model(bytes),root) { _,_-> }
            val published=root.listFiles()!!.single { !it.name.startsWith('.') }
            assertArrayEquals(bytes,published.resolve("model.bin").readBytes())
            assertTrue(published.resolve("foxlet.manifest.tsv").readText().contains("en\tru\t2.1\tmodel.bin")); assertEquals(1,calls)
        } finally { root.deleteRecursively() }
    }
    @Test fun rejectsBadChecksumAndNeverFallsBackAfterProxyFailure()=runBlocking {
        val root=Files.createTempDirectory("model-test").toFile()
        try {
            val bytes="original".toByteArray()
            assertTrue(runCatching { ModelProxyDownload { Fake(it,"wrong!!!".toByteArray()) }.install(model(bytes),root) { _,_-> } }.isFailure)
            assertTrue(root.listFiles()!!.none { !it.name.startsWith('.') })
            var attempts=0
            assertTrue(runCatching { ModelProxyDownload { attempts++; Fake(it,bytes,true) }.install(model(bytes),root) { _,_-> } }.isFailure)
            assertEquals(1,attempts); assertTrue(root.walkTopDown().none { it.name=="foxlet.manifest.tsv" })
        } finally { root.deleteRecursively() }
    }
    @Test(timeout=10000) fun modelHttpsRequestUsesAuthenticatedProxyConnect()=runBlocking {
        val root=Files.createTempDirectory("model-proxy-test").toFile()
        val server=java.net.ServerSocket(0,1,java.net.InetAddress.getByName("127.0.0.1"))
        val headers=java.util.concurrent.CopyOnWriteArrayList<String>()
        val thread=Thread {
            server.accept().use { socket ->
                socket.soTimeout=5000
                val reader=socket.getInputStream().bufferedReader()
                while(true) { val line=reader.readLine() ?: break; if(line.isEmpty()) break; headers+=line }
                socket.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            }
        }.apply { isDaemon=true; start() }
        try {
            val router=ProxyRouter({ ProxyConfiguration("http","127.0.0.1",server.localPort,"model-fixture-user","model-fixture-password") })
            val base=OkHttpClient.Builder().callTimeout(5,java.util.concurrent.TimeUnit.SECONDS).build()
            assertTrue(runCatching { ModelProxyDownload { router.client(base).newCall(it) }.install(model("model".toByteArray()),root) { _,_-> } }.isFailure)
            thread.join(5000)
            assertEquals("CONNECT firefox-settings-attachments.cdn.mozilla.net:443 HTTP/1.1",headers.first())
            assertTrue(headers.contains("Proxy-Authorization: "+Credentials.basic("model-fixture-user","model-fixture-password",Charsets.UTF_8)))
            assertTrue(root.listFiles()!!.none { !it.name.startsWith('.') })
        } finally { server.close(); root.deleteRecursively() }
    }
}
