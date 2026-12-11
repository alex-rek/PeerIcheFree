@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.arcticfoxapps.peeriche

import android.app.Activity
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.*
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.arcticfoxapps.peerichefree.translation.BergamotTranslation
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** No account, uploads, or model downloads: the selected device must already have en→ru. */
internal fun bergamotSmoke(test: Instrumentation) {
    val context=test.targetContext
    val result=Bundle(); var code=Activity.RESULT_OK
    var controller: MediaController?=null
    val subtitle=File(context.cacheDir,"bergamot-smoke.vtt")
    val originalSubtitle=File(context.cacheDir,"bergamot-smoke-original.vtt")
    val savedOptions=AppPreferences.get(context).options.value
    val report=JSONObject()
    try {
        val video=File(context.getExternalFilesDir(null),"benchmark-video.mp4")
        check(video.isFile)
        runBlocking {
            val engine=BergamotTranslation.get(context)
            check(engine.installed().any { it.source=="en" && it.target=="ru" })
            val raw="WEBVTT\n\n00:00:00.000 --> 00:00:04.000\nHello! This video is about science and technology.\n\n00:00:04.000 --> 00:00:14.000\nSubtitles are translated on this device without the internet.\n"
            val value=LocalTranslation.translateSubtitlePayload(context,raw,"en","ru")
            originalSubtitle.writeText(raw)
            val before=SubtitleCueAdapter.parse(raw,"en"); val after=SubtitleCueAdapter.parse(value,"ru")
            check(before.map { it.startMs to it.endMs }==after.map { it.startMs to it.endMs })
            check(after.size==2 && after.all { cue -> cue.text.any { it in 'А'..'я' } })
            subtitle.writeText(value)
            val metadata=LocalTranslation.translate(context,"This video explains science and technology.","en","ru")
            check(metadata.any { it in 'А'..'я' })
            check(OfflineLanguageId.detect("This video explains the world of science and technology. People learn new things every day.")=="en")
            check(OfflineLanguageId.detect("Это видео рассказывает о науке и технике. Люди каждый день узнают много нового.")=="ru")
            report.put("timingsPreserved",true).put("translatedCues",after.size).put("metadata",metadata)
        }
        test.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        lateinit var future: com.google.common.util.concurrent.ListenableFuture<MediaController>
        test.runOnMainSync { future=MediaController.Builder(context,SessionToken(context,ComponentName(context,PlaybackService::class.java))).buildAsync() }
        controller=future.get(15,TimeUnit.SECONDS)
        test.runOnMainSync {
            controller!!.volume=0f
            controller!!.setMediaItem(MediaItem.Builder().setMediaId("bergamot-smoke").setUri(Uri.fromFile(video))
                .setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subtitle))
                    .setMimeType(MimeTypes.TEXT_VTT).setLanguage("ru").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build())).build())
            controller!!.trackSelectionParameters=controller!!.trackSelectionParameters.buildUpon().setPreferredTextLanguage("ru").setTrackTypeDisabled(C.TRACK_TYPE_TEXT,false).build()
            controller!!.prepare(); controller!!.play()
        }
        Thread.sleep(6500)
        test.runOnMainSync {
            check(controller!!.isPlaying && controller!!.currentPosition>3000)
            val shown=controller!!.currentCues.cues.mapNotNull { it.text?.toString() }.joinToString(" ")
            check(shown.any { it in 'А'..'я' })
            report.put("servicePositionMs",controller!!.currentPosition).put("serviceCaption",shown)
            controller!!.seekTo(1500); controller!!.pause()
        }
        Thread.sleep(600)
        test.runOnMainSync {
            check(controller!!.currentPosition in 1400..1600)
            check(controller!!.currentCues.cues.any { it.text?.contains("Привет")==true })
            report.put("seekAndPause",true)
            controller!!.play()
        }
        runBlocking {
            val position=java.util.concurrent.atomic.AtomicLong(0)
            val nonce=System.nanoTime()
            val input=(0..39).map { SpeechCue(it*4000L,it*4000L+3500,"Science and technology help us understand the world. Sample $it, test $nonce.","en") }
            val ahead=withContext(Dispatchers.Main) { AheadSubtitleSession(context,input,"en","ru",position = { position.get() }) }
            var cached=emptyList<SpeechCue>()
            try {
                withTimeout(30_000) { while(ahead.cues.value.none { it.startMs==0L }) delay(100) }
                check(ahead.cues.value.none { it.startMs>=140_000 })
                position.set(140_000)
                withTimeout(30_000) { while(ahead.cues.value.none { it.startMs==140_000L }) delay(100) }
                delay(700); cached=ahead.cues.value
                check(cached.first { it.startMs==140_000L }.text.any { it in 'А'..'я' })
            } finally { withContext(Dispatchers.Main) { ahead.close() } }
            val restored=withContext(Dispatchers.Main) { AheadSubtitleSession(context,input,"en","ru",position = { 140_000L },translate = { batch ->
                check(batch.none { request -> cached.any { it.startMs==request.startMs } }) { "Cached cue translated twice" }
                batch.map { it.copy(text="Тест",language="ru") }
            }) }
            try {
                withTimeout(5000) { while(restored.cues.value.none { it.startMs==140_000L }) delay(100) }
                check(restored.cues.value.first { it.startMs==140_000L }.text==cached.first { it.startMs==140_000L }.text)
                report.put("aheadSeekPriority",true).put("partialCacheRestored",true)
            } finally { withContext(Dispatchers.Main) { restored.close() } }
            val before=BergamotTranslation.get(context).installed().any { it.source=="en" && it.target=="uk" }
            val ukrainian=LocalTranslation.translate(context,"This video explains science and technology.","en","uk")
            check(ukrainian.contains("відео",ignoreCase=true))
            report.put("modelDownloadAdapter",if(before) "existing en-uk verified" else "new en-uk downloaded and SDK verified").put("ukrainian",ukrainian)
        }
        test.runOnMainSync {
            AppPreferences.get(context).update { it.copy(translateSubtitles=true,translateTo="ru",translationFollowsInterface=false) }
            controller!!.setMediaItem(MediaItem.Builder().setMediaId("bergamot-ahead-smoke").setUri(Uri.fromFile(video))
                .setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(originalSubtitle))
                    .setMimeType(MimeTypes.TEXT_VTT).setLanguage("en").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build())).build())
            controller!!.prepare(); controller!!.play()
        }
        runBlocking {
            withTimeout(20_000) { while(AheadSubtitleRuntime.view.value.takeIf { it.mediaId=="bergamot-ahead-smoke" }?.cue==null) delay(100) }
            report.put("serviceAheadCue",requireNotNull(AheadSubtitleRuntime.view.value.cue).text)
        }
        report.put("passed",true)
        File(context.filesDir,"bergamot-integration-smoke.json").writeText(report.toString(2))
        result.putString("stream","PASS: Bergamot subtitles, metadata, offline language ID, playback service captions, seek/pause\n$report\n")
    } catch(e: Throwable) {
        code=Activity.RESULT_CANCELED; result.putString("stream","FAIL Bergamot: ${e.javaClass.simpleName}: ${e.message}\n${e.stackTraceToString()}\n")
    } finally {
        test.runOnMainSync { controller?.stop(); controller?.clearMediaItems(); controller?.release() }
        context.stopService(Intent(context,PlaybackService::class.java)); subtitle.delete(); originalSubtitle.delete()
        AppPreferences.get(context).update { savedOptions }
    }
    test.finish(code,result)
}
