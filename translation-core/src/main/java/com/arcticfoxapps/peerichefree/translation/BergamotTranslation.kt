package com.arcticfoxapps.peerichefree.translation

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import io.github.yinvoker.foxlet.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

class WifiRequiredException : IOException("Model download requires an unmetered network")
data class ModelInfo(val source: String, val target: String, val version: String, val bytes: Long)
data class ModelEstimate(val bytes: Long, val directions: List<Direction>)
data class ModelProgress(val direction: Direction, val stage: String, val downloaded: Long, val total: Long)
data class DownloadAsset(val name: String,val bytes: Long,val sha256: String,val url: String)
data class DownloadBundle(val source: String,val target: String,val version: String,val identity: String,val assets: List<DownloadAsset>)

/** Process-owned client; callers serialize through this facade, never create another Foxlet alongside it. */
class BergamotTranslation private constructor(private val app: Context, private val client: Foxlet) {
    /** Host transport can install the pinned manifest using its existing authenticated proxy router. */
    var downloadTransport: (suspend (DownloadBundle, java.io.File, (Long,Long)->Unit)->Unit)? = null
    private val operations = Mutex()
    suspend fun estimate(source: String, target: String): ModelEstimate = operations.withLock {
        val route = translationRoute(source, target)
        var bytes = 0L
        for (d in route) {
            val descriptor = client.models.findBundled(LanguagePair(d.source, d.target))
                ?: error("Unsupported model direction: $d")
            bytes += descriptor.assets.sumOf { it.sizeBytes }
        }
        ModelEstimate(bytes, route)
    }
    suspend fun installed(): List<ModelInfo> = operations.withLock {
        client.models.listInstalled().map { ModelInfo(it.pair.source, it.pair.target, it.version, it.sizeBytes) }
    }
    suspend fun download(source: String, target: String, wifiOnly: Boolean = true, progress: (ModelProgress) -> Unit = {}) = operations.withLock {
        val route = translationRoute(source, target)
        // Validate the entire route before downloading its first leg.
        for (d in route) requireNotNull(client.models.findBundled(LanguagePair(d.source, d.target))) { "Unsupported direction: $d" }
        for (d in route) {
            val pair = LanguagePair(d.source, d.target)
            if (client.models.findUsable(pair) == null) {
                fun checkNetwork() {
                    if (wifiOnly && app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) throw WifiRequiredException()
                }
                checkNetwork()
                val hostTransport=downloadTransport
                if(hostTransport!=null) {
                    val model=requireNotNull(client.models.findBundled(pair))
                    val bundle=DownloadBundle(d.source,d.target,model.version,model.identity,model.assets.map { DownloadAsset(it.name,it.sizeBytes,it.sha256,it.url) })
                    withContext(Dispatchers.IO) { hostTransport(bundle,java.io.File(app.noBackupFilesDir,"translation-models")) { done,total ->
                        checkNetwork(); progress(ModelProgress(d,"Downloading",done,total))
                    } }
                    client.models.prepare(pair,PreparePolicy.LocalOnly)
                } else client.models.prepare(pair) { update ->
                    checkNetwork()
                    progress(ModelProgress(d, update.stage.toString(), update.downloadedBytes, update.totalBytes))
                }
            }
        }
    }
    /** LocalOnly guarantees translation never starts a download or queries a remote index. */
    suspend fun translate(text: String, source: String, target: String): String = translate(listOf(text), source, target).single()
    suspend fun translate(texts: List<String>, source: String, target: String): List<String> = operations.withLock {
        val route = translationRoute(source, target)
        if (route.isEmpty() || texts.isEmpty()) return@withLock texts.toList()
        require(texts.size <= 100 && texts.sumOf { it.length } <= 50_000) { "Batch too large" }
        val models = route.map { client.models.prepare(LanguagePair(it.source, it.target), PreparePolicy.LocalOnly) }
        if (models.size == 1) client.translator.translate(texts, models[0])
        else client.translator.translatePivot(texts, models[0], models[1])
    }
    suspend fun translateCues(cues: List<SubtitleCue>, source: String, target: String): List<SubtitleCue> =
        replaceCueText(cues, translate(cues.map { it.text }, source, target))
    /** Unload first and serialize with inference so files cannot disappear from active requests. */
    suspend fun delete(source: String, target: String): Long = operations.withLock {
        check(client.translator.unloadModels().allReleased) { "Models are still in use" }
        val report = client.models.deleteAll(LanguagePair(normalizeLanguage(source), normalizeLanguage(target)))
        check(report.results.all { it.status == DeleteStatus.Deleted || it.status == DeleteStatus.AlreadyAbsent }) { "Some model files could not be deleted" }
        report.freedBytes
    }
    suspend fun unload() = operations.withLock { client.translator.unloadModels().allReleased }
    suspend fun shutdown() = creation.withLock { operations.withLock {
        client.shutdown()
        if (instance === this) instance = null
    } }
    companion object {
        private val creation = Mutex()
        private var instance: BergamotTranslation? = null
        fun supported(): Boolean = Build.VERSION.SDK_INT >= 28 && android.os.Process.is64Bit() && "arm64-v8a" in Build.SUPPORTED_ABIS
        suspend fun get(context: Context): BergamotTranslation = creation.withLock {
            check(supported()) { "Requires Android 9+ and an arm64 Android system" }
            instance ?: withContext(Dispatchers.IO) {
                val app = context.applicationContext
                val client = Foxlet.create(app, FoxletConfig(translation = TranslationConfig(threading = Threading.Fixed(1))))
                BergamotTranslation(app, client).also { instance = it }
            }
        }
    }
}
