package com.arcticfoxapps.peerichefree

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.*
import com.arcticfoxapps.peerichefree.translation.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.*

/** Fixed synthetic corpus, one thread, no network, no forced GC. PSS sampling is explicitly included overhead. */
object SubtitleBenchmark {
    private const val BATCH = 20
    private const val SAMPLE_MS = 250L
    private fun folder(context: Context) = File(context.filesDir, "benchmarks").apply { mkdirs() }
    private fun write(context: Context, name: String, value: JSONObject) {
        val target = File(folder(context), name)
        val part = File(target.path + ".part")
        part.writeText(value.toString(2)); check(part.renameTo(target))
    }
    fun state(context: Context, phase: String, message: String) = write(context, "status.json",
        JSONObject().put("state",phase).put("message",message))
    fun savePlaybackSmoke(context: Context, report: JSONObject) = write(context,"playback-smoke.json",report)
    fun sequence(context: Context, phase: String, control: String? = null, video: String? = null) = write(context,"sequence.json",
        JSONObject().put("state",phase).put("control",control).put("video",video))
    private fun memory(): JSONObject {
        val runtime = Runtime.getRuntime()
        val rss = runCatching { File("/proc/self/status").useLines { lines -> lines.firstOrNull { it.startsWith("VmRSS:") }
            ?.trim()?.split(Regex("\\s+"))?.getOrNull(1)?.toLongOrNull() } }.getOrNull()
        return JSONObject().put("elapsedMs",SystemClock.elapsedRealtime()).put("pssKiB",Debug.getPss())
            .put("rssKiB",rss ?: JSONObject.NULL).put("javaHeapBytes",runtime.totalMemory()-runtime.freeMemory())
            .put("nativeAllocatedBytes",Debug.getNativeHeapAllocatedSize())
    }
    private fun environment(context: Context): JSONObject {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        val battery = context.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val thermal = if (Build.VERSION.SDK_INT >= 29) context.getSystemService(PowerManager::class.java).currentThermalStatus else -1
        return JSONObject().put("availableRamBytes",info.availMem).put("totalRamBytes",info.totalMem)
            .put("lowMemory",info.lowMemory).put("batteryTemperatureTenthsC",battery?.getIntExtra("temperature",-1))
            .put("thermalStatus",thermal)
    }
    suspend fun run(context: Context, client: BergamotTranslation, target: String,
        playbackProbe: (suspend () -> JSONObject)? = null,
        progress: (String) -> Unit): JSONObject = withContext(Dispatchers.Default) {
        require(normalizeLanguage(target) != "en") { "Choose a target language other than English" }
        val raw = context.assets.open("benchmark-en.tsv").use { it.readBytes() }
        val cues = raw.toString(Charsets.UTF_8).lineSequence().filter(String::isNotBlank).map { line ->
            val fields = line.split('\t',limit=3)
            SubtitleCue(fields[0].toLong(),fields[1].toLong(),fields[2])
        }.toList()
        check(cues.size == 600)
        val inputHash = MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it.toInt() and 255) }
        val reports = JSONArray()
        val report = JSONObject().put("protocol",if(playbackProbe==null) "peerichefree-subtitles-v1" else "peerichefree-subtitles-video-v1").put("status","running")
            .put("playbackEnabled",playbackProbe!=null)
            .put("appVersion",BuildConfig.VERSION_NAME).put("runtime","Foxlet 0.5.0, one thread, cacheSize=0, idle retention 60s")
            .put("manufacturer",Build.MANUFACTURER).put("model",Build.MODEL).put("hardware",Build.HARDWARE)
            .put("android",Build.VERSION.RELEASE).put("sdk",Build.VERSION.SDK_INT).put("abis",JSONArray(Build.SUPPORTED_ABIS.toList()))
            .put("source","en").put("target",normalizeLanguage(target)).put("cueCount",cues.size)
            .put("sourceCharacters",cues.sumOf { it.text.length }).put("corpusSha256",inputHash)
            .put("mediaDurationMs",cues.last().endMs).put("batchSize",BATCH).put("memorySampleIntervalMs",SAMPLE_MS)
            .put("environmentStart",environment(context)).put("passes",reports)
        if(playbackProbe!=null) report.put("playbackStart",playbackProbe())
        val models = client.installed()
        report.put("models",JSONArray(models.map { JSONObject().put("from",it.source).put("to",it.target).put("version",it.version).put("bytes",it.bytes) }))
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS",Locale.US).apply { timeZone=TimeZone.getTimeZone("UTC") }.format(Date())
        val name = "benchmark-$stamp.json"
        report.put("reportFile",name)
        try {
            state(context,"running","Preparing memory baseline")
            check(client.unload()) { "Native models were not fully unloaded" }
            delay(1000)
            for (pass in 1..3) {
                coroutineContext.ensureActive()
                val videoBefore=playbackProbe?.invoke()
                val playbackSamples=JSONArray()
                val before = memory()
                val samples = Collections.synchronizedList(mutableListOf(before))
                val latency = mutableListOf<Long>()
                val outputHash = MessageDigest.getInstance("SHA-256")
                val examples = JSONArray()
                val sampler = CoroutineScope(coroutineContext).launch(Dispatchers.IO) {
                    while (isActive) { delay(SAMPLE_MS); samples += memory() }
                }
                var fullMs = 0L
                val started = SystemClock.elapsedRealtime()
                try {
                    for ((index,batch) in cues.chunked(BATCH).withIndex()) {
                        coroutineContext.ensureActive()
                        val batchStart = SystemClock.elapsedRealtime()
                        val translated = client.translateCues(batch,"en",target)
                        latency += SystemClock.elapsedRealtime()-batchStart
                        check(translated.size == batch.size)
                        translated.zip(batch).forEach { (out,input) ->
                            check(out.startMs == input.startMs && out.endMs == input.endMs)
                            check(out.text.isNotBlank()) { "Empty translation" }
                            outputHash.update((out.text + "\n").toByteArray(Charsets.UTF_8))
                            if (examples.length() < 3) examples.put(JSONObject().put("source",input.text).put("translation",out.text))
                        }
                        if(playbackProbe!=null) playbackSamples.put(playbackProbe())
                        val message = "Проход $pass/3 · ${(index+1)*BATCH}/${cues.size} фраз"
                        progress(message); state(context,"running",message)
                    }
                    fullMs = SystemClock.elapsedRealtime()-started
                } finally { withContext(NonCancellable) { sampler.cancelAndJoin() } }
                val after = memory(); samples += after
                val snapshot = synchronized(samples) { samples.toList() }
                val videoAfter=playbackProbe?.invoke()
                if(videoBefore!=null && videoAfter!=null) check(videoAfter.getLong("renderedFrames")>videoBefore.getLong("renderedFrames")) { "Video did not render frames during translation" }
                val summary = summarizeLatencies(latency)
                reports.put(JSONObject().put("pass",pass).put("kind",if(pass==1) "models_unloaded" else "models_resident")
                    .put("elapsedMs",fullMs).put("cuesPerSecond",throughputPerSecond(cues.size,fullMs))
                    .put("charactersPerSecond",throughputPerSecond(cues.sumOf { it.text.length },fullMs))
                    .put("mediaSpeedRatio",cues.last().endMs.toDouble()/fullMs.coerceAtLeast(1))
                    .put("firstBatchMs",latency.first()).put("medianBatchMs",summary.medianMs).put("p95BatchMs",summary.p95Ms).put("maxBatchMs",summary.maxMs)
                    .put("baseline",before).put("end",after).put("sampledPeakPssKiB",snapshot.maxOf { it.getLong("pssKiB") })
                    .put("sampleCount",snapshot.size).put("memorySamples",JSONArray(snapshot)).put("batchTimesMs",JSONArray(latency))
                    .put("translationSha256",outputHash.digest().joinToString("") { "%02x".format(it.toInt() and 255) })
                    .put("examples",examples).put("environmentEnd",environment(context))
                    .put("playbackStart",videoBefore).put("playbackEnd",videoAfter).put("playbackSamples",playbackSamples))
                write(context,name,report)
            }
            report.put("environmentEnd",environment(context)).put("status","complete")
            write(context,name,report); write(context,"latest.json",report)
            state(context,"complete",name)
            report
        } catch (error: Throwable) {
            report.put("status",if(error is CancellationException) "cancelled" else "failed").put("error",error.javaClass.simpleName + ": " + error.message)
            withContext(NonCancellable + Dispatchers.IO) {
                write(context,name,report); write(context,"latest.json",report)
                state(context,report.getString("status"),report.optString("error"))
            }
            throw error
        }
    }
    fun summary(report: JSONObject): String = buildString {
        append("600 фраз · около 40 минут субтитров · пакеты по 20\n")
        val passes = report.getJSONArray("passes")
        for (i in 0 until passes.length()) {
            val p = passes.getJSONObject(i)
            append(String.format(Locale.US,"Проход %d: %.2f с · %.1f фраз/с · медиана %d мс · P95 %d мс · пик PSS %.1f МБ\n",
                i+1,p.getLong("elapsedMs")/1000.0,p.getDouble("cuesPerSecond"),p.getLong("medianBatchMs"),p.getLong("p95BatchMs"),p.getLong("sampledPeakPssKiB")/1024.0))
        }
        append("Отчёт сохранён в files/benchmarks/latest.json. Пик измерен с шагом 250 мс; первый проход после выгрузки моделей, не холодный старт процесса.")
    }
}
