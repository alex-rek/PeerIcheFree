@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.arcticfoxapps.peeriche

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

internal fun subtitleTtsRegressionSmoke(test: Instrumentation) {
    val context=test.targetContext
    val result=Bundle();var code=Activity.RESULT_OK
    val saved=AppPreferences.get(context).options.value
    var host: SubtitleTestActivity?=null
    var player: ExoPlayer?=null
    var ahead: AheadSubtitleManager?=null
    var speech: SubtitleSpeechManager?=null
    val prepared=CopyOnWriteArrayList<String>();val finished=AtomicInteger();val interrupted=AtomicInteger()
    val fake=object: SubtitleSpeechEngine {
        override suspend fun initialize() {}
        override suspend fun prepare(language: String,selectedVoice: String) { prepared+=language; if(language!="ru") throw SpeechUnavailable("missing_voice") }
        override suspend fun speak(part: SpeechPart,rate: Float,pitch: Float,voice: String) {
            try { delay(5000); finished.incrementAndGet() } catch(e: CancellationException) { interrupted.incrementAndGet();throw e }
        }
        override fun stop() {}
        override fun close() {}
    }
    try {
        val source="https://pt-video.fsn1.your-objectstorage.com/captions/8ea9e753-4538-45e4-a333-78f069aa6297-de.vtt"
        val originals=runBlocking { SubtitleCueAdapter.load(source,"de") }
        check(originals.size>50)
        // Download/verify required models before timed playback; no speech is sent to a remote service.
        runBlocking { LocalTranslation.translate(context,"Dies ist ein kurzer Test der deutschen Untertitel.","de","ru") }
        // A first-time model download may outlast the screen timeout. Wake the test device again.
        for(command in listOf("input keyevent KEYCODE_WAKEUP","input keyevent KEYCODE_MENU")) {
            test.uiAutomation.executeShellCommand(command).use { descriptor -> java.io.FileInputStream(descriptor.fileDescriptor).use { it.readBytes() } }
        }
        val options=saved.copy(translateSubtitles=true,translateTo="ru",translationFollowsInterface=false,subtitleLanguage="de",subtitlesEnabled=true,
            speech=SubtitleSpeechSettings(enabled=true,offeredAuto=true,mode="translated",language="ru",fallback="original"))
        test.runOnMainSync { AppPreferences.get(context).update { options } }
        host=test.startActivitySync(Intent(context,SubtitleTestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SubtitleTestActivity
        var showDialog by mutableStateOf(false)
        test.runOnMainSync {
            player=ExoPlayer.Builder(context).build().apply { volume=0f }
            ahead=AheadSubtitleManager(context,player!!,options)
            speech=SubtitleSpeechManager(context,player!!,options,fake)
            val activePlayer=player
            host!!.setContent { MaterialTheme {
                AndroidView(factory={ PlayerView(it).apply { this.player=activePlayer } },modifier=Modifier.fillMaxSize())
                if(showDialog) SubtitleTracksDialog(player) { showDialog=false }
            } }
            player!!.setMediaItem(MediaItem.Builder().setMediaId("de-ru-regression").setUri(Uri.fromFile(File(context.getExternalFilesDir(null),"benchmark-video.mp4")))
                .setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(Uri.parse(source)).setMimeType(MimeTypes.TEXT_VTT).setLanguage("de").setLabel("Deutsch").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build())).build())
            player!!.prepare();player!!.play()
        }
        runBlocking { withTimeout(40_000) { while(finished.get()<1) delay(100) } }
        check(interrupted.get()==0) { "Speech was interrupted at a subtitle boundary" }
        check(prepared.isNotEmpty() && prepared.all { it=="ru" }) { "German fallback attempted while Russian translation was preparing" }
        check(SubtitleSpeechRuntime.status.value!in listOf("missing_voice","speech_error","engine_error"))
        test.runOnMainSync { player!!.pause();showDialog=true }
        Thread.sleep(800)
        val diagnostics=JSONObject()
        test.runOnMainSync {
            diagnostics.put("choices",subtitleTrackChoices(player!!.currentTracks).joinToString { it.label })
                .put("aheadMedia",AheadSubtitleRuntime.view.value.mediaId).put("aheadState",AheadSubtitleRuntime.view.value.state)
        }
        fun texts(node: android.view.accessibility.AccessibilityNodeInfo?): List<String> = if(node==null) emptyList() else
            listOfNotNull(node.text?.toString())+(0 until node.childCount).flatMap { texts(node.getChild(it)) }
        diagnostics.put("windowText",texts(test.uiAutomation.rootInActiveWindow).joinToString(" | "))
        File(context.filesDir,"subtitle-ui-diagnostics.json").writeText(diagnostics.toString(2))
        test.uiAutomation.takeScreenshot()?.let { bitmap -> File(context.filesDir,"subtitle-ui-diagnostics.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) };bitmap.recycle() }
        fun click(text: String) {
            fun find(node: android.view.accessibility.AccessibilityNodeInfo?): android.view.accessibility.AccessibilityNodeInfo? {
                if(node==null) return null
                if(node.text?.toString()?.contains(text,ignoreCase=true)==true) return node
                for(i in 0 until node.childCount) find(node.getChild(i))?.let { return it }
                return null
            }
            var found: android.view.accessibility.AccessibilityNodeInfo?=null
            for(attempt in 0..29) {
                found=find(test.uiAutomation.rootInActiveWindow)
                if(found!=null) break
                Thread.sleep(200)
            }
            check(found!=null) { "Missing subtitle option: $text" }
            var node: android.view.accessibility.AccessibilityNodeInfo?=found
            while(node!=null && !node.isClickable) node=node.parent
            check(node?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)==true)
        }
        click("Deutsch");Thread.sleep(300)
        check(!displaysLocalTranslation(SubtitleDisplaySelection.choice.value,"de-ru-regression",true))
        test.runOnMainSync { showDialog=true };Thread.sleep(500)
        click(context.getString(R.string.translated_track));Thread.sleep(300)
        check(displaysLocalTranslation(SubtitleDisplaySelection.choice.value,"de-ru-regression",true))
        val report=JSONObject().put("sourceCues",originals.size).put("preparedLanguages",prepared.joinToString(","))
            .put("completedUtterances",finished.get()).put("boundaryInterruptions",0).put("originalAndTranslatedChoices",true).put("passed",true)
        File(context.filesDir,"subtitle-tts-regression.json").writeText(report.toString(2))
        result.putString("stream","PASS: real German captions, Russian-only speech, uninterrupted phrase, original/translated subtitle UI\n$report\n")
    } catch(e: Throwable) {
        code=Activity.RESULT_CANCELED;result.putString("stream","FAIL subtitle/TTS: ${e.stackTraceToString()}\n")
    } finally {
        test.runOnMainSync { speech?.close(false);ahead?.close();player?.release();host?.finish();AppPreferences.get(context).update { saved } }
    }
    test.finish(code,result)
}
