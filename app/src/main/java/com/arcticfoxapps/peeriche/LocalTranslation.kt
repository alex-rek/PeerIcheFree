package com.arcticfoxapps.peeriche

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.arcticfoxapps.peerichefree.translation.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal val LocalMetadataTranslationPaused = staticCompositionLocalOf { false }

object LocalTranslation {
    private lateinit var app: Context
    fun initialize(context: Context) { app=context.applicationContext }
    private val modelDownload=ModelProxyDownload()
    private suspend fun engine() = BergamotTranslation.get(app).also { it.downloadTransport=modelDownload::install }
    private val subtitleMutex=Mutex()
    private val cache=object: LinkedHashMap<String,String>(128,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,String>?)=size>300
    }
    val status=MutableStateFlow("")
    val modelRevision=MutableStateFlow(0)
    fun modelsChanged() { modelRevision.value++ }
    private val http=OkHttpClient.Builder().callTimeout(40,TimeUnit.SECONDS).build()
    internal suspend fun installedLanguages(): Set<String> = (engine().installed().flatMap { listOf(it.source,it.target) }.toSet()-"en")
    internal suspend fun modelCoverage(): Map<String,Int> {
        val pairs=engine().installed().map { Direction(it.source,it.target) }.toSet()
        return BergamotCatalog.languages.filter { it!="en" }.associateWith { language ->
            listOf(Direction("en",language),Direction(language,"en")).count { it in pairs }
        }
    }
    suspend fun downloaded(): Set<String> = modelCoverage().filterValues { it==2 }.keys
    suspend fun download(language: String,wifi: Boolean) {
        require(language!="en" && language in BergamotCatalog.languages)
        val release=TranslationModels.acquire(setOf(language))
        try {
            status.value="downloading"
            engine().download("en",language,wifi); engine().download(language,"en",wifi)
            TranslationModels.pin(language,true); modelsChanged(); status.value="ready"
        } catch(e: CancellationException) { status.value=""; throw e }
        catch(e: Exception) { status.value="error"; throw e }
        finally { release() }
    }
    internal suspend fun removeLanguage(language: String) {
        val engine=engine()
        for(pair in engine.installed().filter { it.source==language || it.target==language }) engine.delete(pair.source,pair.target)
        synchronized(cache) { cache.clear() }
    }
    suspend fun delete(language: String) { TranslationModels.delete(language); modelsChanged(); status.value="ready" }
    suspend fun clearSubtitleCache(context: Context)=subtitleMutex.withLock {
        withContext(Dispatchers.IO) { File(context.cacheDir,"translated-subtitles").deleteRecursively() }
    }
    private suspend fun resolveSource(text: String,hint: String?): String =
        hint?.takeIf { it.isNotBlank() && it!="und" }?.let { runCatching { normalizeLanguage(it) }.getOrNull() }
            ?: OfflineLanguageId.detect(text).let { if(it.isBlank()) "" else normalizeLanguage(it) }
    internal suspend fun translateAheadBatch(context: Context,cues: List<SpeechCue>,source: String,target: String): List<SpeechCue> {
        val release=TranslationModels.acquire(setOf(source,target))
        try {
            val client=engine(); status.value="downloading"
            client.download(source,target,AppPreferences.get(context).options.value.modelsWifiOnly)
            status.value="translating"
            val texts=if(cues.sumOf { it.text.length }<=50_000) client.translate(cues.map { it.text },source,target)
                else cues.map { cue -> cue.text.chunked(1000).map { client.translate(it,source,target) }.joinToString("") }
            return cues.zip(texts).map { (cue,text) -> cue.copy(text=text,language=target) }.also { status.value="ready" }
        } finally { release() }
    }
    private suspend fun render(context: Context,text: String,source: String,target: String): String {
        val release=TranslationModels.acquire(setOf(source,target))
        try {
            val client=engine()
            status.value="downloading"
            client.download(source,target,AppPreferences.get(context).options.value.modelsWifiOnly)
            status.value="translating"
            val translated=text.chunked(1000).map { client.translate(it,source,target) }.joinToString("")
            status.value="ready"; return translated
        } catch(e: CancellationException) { status.value=""; throw e }
        catch(e: Exception) { status.value="error"; throw e }
        finally { release() }
    }
    suspend fun translate(context: Context,text: String,sourceHint: String?=null,targetLanguage: String?=null): String {
        if(text.isBlank()) return text
        val target=normalizeLanguage(targetLanguage ?: AppPreferences.get(context).options.value.translateTo)
        val source=resolveSource(text,sourceHint)
        if(source.isBlank() || source==target || !BergamotCatalog.supports(source,target)) return text
        val key="$source:$target:$text"
        synchronized(cache) { cache[key] }?.let { return it }
        return withContext(Dispatchers.Default) { render(context,text,source,target).also { result -> synchronized(cache) { cache[key]=result } } }
    }
    suspend fun subtitle(context: Context,caption: VideoCaption,server: String,
        targetLanguage: String=AppPreferences.get(context).options.value.translateTo): File? = subtitleMutex.withLock { withContext(Dispatchers.IO) {
        val url=caption.resolvedUrl(server) ?: return@withContext null
        val destination=normalizeLanguage(targetLanguage)
        if(caption.language?.id?.let { runCatching { normalizeLanguage(it) }.getOrNull() }==destination) return@withContext null
        val hash=MessageDigest.getInstance("SHA-256").digest(("bergamot-0.5.0:"+url+":"+caption.language?.id+":"+destination).toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
        val target=File(context.cacheDir,"translated-subtitles/$hash.vtt")
        if(target.isFile) { target.setLastModified(System.currentTimeMillis()); return@withContext target }
        val raw=ProxyNetwork.newCall(http,Request.Builder().url(url).build()).execute().use { response ->
            check(response.isSuccessful) { "Caption download HTTP ${response.code}" }
            requireNotNull(response.body).byteStream().use { it.readBytesLimited(5_000_000).toString(Charsets.UTF_8) }
        }
        val sample=SubtitleCueAdapter.parse(raw,"").take(10).joinToString(" ") { it.text }
        val source=resolveSource(sample,caption.language?.id)
        require(source.isNotBlank() && BergamotCatalog.supports(source,destination)) { "Unsupported or unknown subtitle language: $source" }
        if(source==destination) return@withContext null
        val translated=translateSubtitlePayload(context,raw,source,destination)
        target.parentFile?.mkdirs()
        val partial=File.createTempFile("subtitle-",".part",target.parentFile)
        try { partial.writeText(translated); check(partial.renameTo(target) || target.isFile) }
        finally { partial.delete() }
        runCatching { trimTranslatedSubtitles(context,keep=target) }
        target
    } }
    internal suspend fun translateSubtitlePayload(context: Context,raw: String,source: String,destination: String): String {
        val release=TranslationModels.acquire(setOf(source,destination))
        return try {
            val client=engine(); status.value="downloading"
            client.download(source,destination,AppPreferences.get(context).options.value.modelsWifiOnly)
            status.value="translating"
            translateVttPayloads(raw) { text ->
                currentCoroutineContext().ensureActive()
                if(text.isBlank()) text else text.chunked(1000).map { client.translate(it,source,destination) }.joinToString("")
            }.also { status.value="ready" }
        } catch(e: CancellationException) { status.value=""; throw e }
        catch(e: Exception) { status.value="error"; throw e }
        finally { release() }
    }

}

private fun java.io.InputStream.readBytesLimited(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(output.size() + count <= limit) { "Subtitle file too large" }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

internal suspend fun translateVttPayloads(raw: String, translate: suspend (String) -> String): String {
    val blocks = raw.removePrefix("\uFEFF").replace("\r\n", "\n").split(Regex("\n[ \t]*\n"))
    val result = blocks.map { block ->
        val lines = block.lines()
        val timing = lines.indexOfFirst { it.contains(" --> ") || it.contains("-->") }
        if (timing < 0 || lines.firstOrNull()?.trimStart()?.let { it.startsWith("NOTE") || it.startsWith("STYLE") || it.startsWith("REGION") || it.startsWith("WEBVTT") } == true) block
        else {
            val text = lines.drop(timing + 1).joinToString("\n").replace(Regex("<[^>]*>"), "")
            lines.take(timing + 1).joinToString("\n") + "\n" + translate(text)
        }
    }.joinToString("\n\n")
    return if (result.startsWith("WEBVTT")) result else "WEBVTT\n\n$result"
}

@Composable internal fun translatedMetadata(text: String): String {
    val context = LocalContext.current
    val options by AppPreferences.get(context).options.collectAsState()
    val revision by LocalTranslation.modelRevision.collectAsState()
    val paused = LocalMetadataTranslationPaused.current
    val translated by produceState(text, text, options.translateMetadata, options.translateTo, revision, paused) {
        value = text
        if (options.translateMetadata && !paused) try { value = LocalTranslation.translate(context, text) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { value = text }
    }
    return translated
}
