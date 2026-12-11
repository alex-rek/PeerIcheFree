package com.arcticfoxapps.peeriche

import com.arcticfoxapps.peerichefree.translation.DownloadBundle
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Foxlet 0.5 pinned TSV layout; SDK LocalOnly subsequently re-verifies every byte. No direct fallback. */
internal class ModelProxyDownload(private val calls: (Request)->Call = { request -> ProxyNetwork.newCall(client,request) }) {
    companion object {
        private val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(20,TimeUnit.SECONDS).readTimeout(60,TimeUnit.SECONDS).callTimeout(20,TimeUnit.MINUTES).build()
        private fun digest(file: File): String {
            val hash=MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input -> val b=ByteArray(65536); while(true) { val n=input.read(b); if(n<0) break; hash.update(b,0,n) } }
            return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }
    }
    suspend fun install(model: DownloadBundle,root: File,progress: (Long,Long)->Unit) {
        require(listOf(model.source,model.target,model.version,model.identity).all { it.matches(Regex("[A-Za-z0-9.-]+")) && !it.startsWith('.') })
        require(model.assets.isNotEmpty())
        root.mkdirs(); val canonical=root.canonicalFile
        val name="${model.source}-${model.target}-${model.version}-${model.identity}"
        val stage=File(canonical,".download-proxy-$name").apply { mkdirs() }
        check(stage.canonicalFile.parentFile==canonical)
        val total=model.assets.sumOf { it.bytes }; var completed=0L
        for(asset in model.assets) {
            currentCoroutineContext().ensureActive()
            require(asset.name==File(asset.name).name && asset.name !in setOf(".","..","foxlet.manifest.tsv") && !asset.name.contains('\\'))
            require(asset.bytes in 1..1_073_741_824 && asset.sha256.matches(Regex("[a-f0-9]{64}")))
            val uri=java.net.URI(asset.url)
            require(uri.scheme=="https" && uri.host=="firefox-settings-attachments.cdn.mozilla.net" && uri.userInfo==null)
            val target=File(stage,asset.name)
            if(!(target.isFile && target.length()==asset.bytes && digest(target)==asset.sha256)) {
                val partial=File(stage,asset.name+".part")
                val call=calls(Request.Builder().url(asset.url).header("Accept-Encoding","identity").build())
                val monitor=CoroutineScope(currentCoroutineContext()).launch(Dispatchers.IO,start=CoroutineStart.UNDISPATCHED) {
                    try { awaitCancellation() } finally { call.cancel() }
                }
                try {
                    call.execute().use { response ->
                        check(response.isSuccessful) { "Model download HTTP ${response.code}" }
                        requireNotNull(response.body).byteStream().use { input -> FileOutputStream(partial).use { out ->
                            val buffer=ByteArray(65536); var count=0L
                            while(true) {
                                currentCoroutineContext().ensureActive()
                                val n=input.read(buffer); if(n<0) break
                                count+=n; require(count<=asset.bytes) { "Model exceeds pinned size" }
                                out.write(buffer,0,n); progress(completed+count,total)
                            }
                            out.fd.sync(); check(count==asset.bytes) { "Incomplete model" }
                        } }
                    }
                    check(digest(partial)==asset.sha256) { "Model checksum mismatch" }
                    check(partial.renameTo(target))
                } finally { monitor.cancel(); partial.delete() }
            }
            completed+=asset.bytes; progress(completed,total)
        }
        val manifest=model.assets.sortedBy { it.name }.joinToString("\n",postfix="\n") { asset ->
            listOf(model.source,model.target,model.version,asset.name,asset.bytes.toString(),asset.sha256,asset.url).also { row -> require(row.all { value -> value.none { it=='\t' || it=='\n' || it=='\r' } }) }.joinToString("\t")
        }
        FileOutputStream(File(stage,"foxlet.manifest.tsv")).use { it.write(manifest.toByteArray()); it.fd.sync() }
        val destination=File(canonical,name).let { if(it.exists()) File(canonical,"$name-${UUID.randomUUID()}") else it }
        check(stage.renameTo(destination)) { "Cannot publish downloaded model" }
    }
}
