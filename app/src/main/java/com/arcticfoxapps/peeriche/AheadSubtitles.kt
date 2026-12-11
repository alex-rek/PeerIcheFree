package com.arcticfoxapps.peeriche

import android.content.Context
import android.util.AtomicFile
import com.arcticfoxapps.peerichefree.translation.normalizeLanguage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Re-evaluated after every short batch: a seek cannot leave the worker translating the old location. */
internal fun aheadIndices(cues: List<SpeechCue>,done: Set<Int>,position: Long): List<Int> = cues.indices
    .filter { it !in done && cues[it].endMs>position-5_000 && cues[it].startMs<position+90_000 }
    .sortedWith(compareBy<Int> { if(cues[it].endMs>position) 0 else 1 }.thenBy { cues[it].startMs }).take(3)

internal class AheadSubtitleSession(context: Context,private val originals: List<SpeechCue>,source: String,target: String,
    private val position: ()->Long,
    private val translate: suspend (List<SpeechCue>)->List<SpeechCue> = { LocalTranslation.translateAheadBatch(context,it,normalizeLanguage(source),normalizeLanguage(target)) }) {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val values=mutableMapOf<Int,String>()
    val cues=MutableStateFlow<List<SpeechCue>>(emptyList())
    val state=MutableStateFlow("loading")
    private val language=normalizeLanguage(target)
    private val key=MessageDigest.getInstance("SHA-256").digest(buildString {
        append("bergamot-0.5.0-ahead-v1:$source:$language\n")
        originals.forEach { append("${it.startMs}:${it.endMs}:${it.text.length}:${it.text}\n") }
    }.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
    private val file=File(context.cacheDir,"translated-subtitles/ahead-$key.json")
    private fun publish() { cues.value=values.toSortedMap().map { (i,text) -> originals[i].copy(text=text,language=language) } }
    init { scope.launch {
        values.putAll(withContext(Dispatchers.IO) { disk.withLock { read() } }); publish()
        while(isActive) {
            val batch=aheadIndices(originals,values.keys,position())
            if(batch.isEmpty()) { state.value="ready"; delay(250); continue }
            try {
                state.value="translating"
                val result=translate(batch.map { originals[it] })
                ensureActive(); check(result.size==batch.size)
                batch.zip(result).forEach { (i,cue) -> check(cue.startMs==originals[i].startMs && cue.endMs==originals[i].endMs && cue.text.isNotBlank()); values[i]=cue.text }
                publish()
                val snapshot=values.toMap()
                withContext(Dispatchers.IO) { disk.withLock {
                    val combined=read()+snapshot
                    val json=JSONObject().put("key",key).put("values",JSONObject(combined.mapKeys { it.key.toString() }))
                    file.parentFile?.mkdirs()
                    val atomic=AtomicFile(file); val out=atomic.startWrite()
                    try { out.write(json.toString().toByteArray()); atomic.finishWrite(out) }
                    catch(e: Throwable) { atomic.failWrite(out); throw e }
                    trimTranslatedSubtitles(context,keep=file)
                } }
            } catch(e: CancellationException) { throw e }
            catch(_: Exception) { state.value="error"; delay(5000) }
        }
    } }
    private fun read(): Map<Int,String> = runCatching {
        val atomic=AtomicFile(file)
        val bytes=atomic.openRead().use { input ->
            val out=java.io.ByteArrayOutputStream(); val buffer=ByteArray(8192)
            while(true) { val n=input.read(buffer); if(n<0) break; require(out.size()+n<=10_000_000); out.write(buffer,0,n) }; out.toByteArray()
        }
        val json=JSONObject(bytes.toString(Charsets.UTF_8)); require(json.getString("key")==key)
        val entries=json.getJSONObject("values"); file.setLastModified(System.currentTimeMillis())
        entries.keys().asSequence().mapNotNull { name -> name.toIntOrNull()?.takeIf { it in originals.indices }?.let { index ->
            entries.optString(name).takeIf { it.isNotBlank() && it.length<=100_000 }?.let { index to it }
        } }.toMap()
    }.getOrDefault(emptyMap())
    fun close() { scope.cancel() }
    companion object { private val disk=Mutex() }
}
