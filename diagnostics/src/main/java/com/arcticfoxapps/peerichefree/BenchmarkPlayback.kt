@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.arcticfoxapps.peerichefree

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.os.SystemClock
import android.widget.FrameLayout
import androidx.media3.common.*
import androidx.media3.exoplayer.*
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.IdentityHashMap

/** All player access is on Main. Counters cover real surface rendering, not just an advancing clock. */
class BenchmarkPlayback(private val context: Context, private val container: FrameLayout) {
    private val player = ExoPlayer.Builder(context).build()
    private val view = PlayerView(context).apply { useController=false; player=this@BenchmarkPlayback.player }
    private val firstFrame = CompletableDeferred<Unit>()
    private val counters = IdentityHashMap<DecoderCounters,Boolean>()
    private var decoder = ""
    private var error: PlaybackException? = null
    private var bufferingStart: Long? = null
    private var bufferingMs = 0L
    private var repeats = 0
    private val file = File(context.getExternalFilesDir(null),"benchmark-video.mp4")
    private var hash = ""
    private var closed=false
    init {
        container.removeAllViews(); container.addView(view,FrameLayout.LayoutParams(-1,-1)); container.visibility=android.view.View.VISIBLE
        player.volume=0f // Audio track remains enabled and decoded; do not play the synthetic tone through speakers.
        player.repeatMode=Player.REPEAT_MODE_ONE
        player.addListener(object: Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                val now=SystemClock.elapsedRealtime()
                bufferingStart?.let { bufferingMs+=now-it }; bufferingStart=null
                if(state==Player.STATE_BUFFERING) bufferingStart=now
            }
            override fun onMediaItemTransition(item: MediaItem?,reason: Int) { if(reason==Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) repeats++ }
            override fun onPlayerError(value: PlaybackException) { error=value; firstFrame.completeExceptionally(value) }
        })
        player.addAnalyticsListener(object: AnalyticsListener {
            override fun onVideoEnabled(time: AnalyticsListener.EventTime,value: DecoderCounters) { counters[value]=true }
            override fun onVideoDisabled(time: AnalyticsListener.EventTime,value: DecoderCounters) { counters[value]=true }
            override fun onVideoDecoderInitialized(time: AnalyticsListener.EventTime,name: String,at: Long,duration: Long) { decoder=name }
            override fun onRenderedFirstFrame(time: AnalyticsListener.EventTime,output: Any,renderTimeMs: Long) { firstFrame.complete(Unit) }
        })
    }
    suspend fun start() {
        check(!context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) { "Unlock the phone screen for a visible playback test" }
        check(context.getSystemService(android.os.PowerManager::class.java).isInteractive) { "Turn on the screen for the playback test" }
        check(file.isFile) { "Missing benchmark-video.mp4 in this app external files directory" }
        hash=withContext(Dispatchers.IO) { MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) } }
        player.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file))); player.prepare(); player.play()
        withTimeout(30_000) { firstFrame.await() }
        check(player.videoFormat?.width==1920 && player.videoFormat?.height==1080) { "Expected 1080p fixture" }
    }
    suspend fun snapshot(): JSONObject = withContext(Dispatchers.Main) {
        error?.let { throw it }
        player.videoDecoderCounters?.let { counters[it]=true }
        counters.keys.forEach { it.ensureUpdated() }
        val format=player.videoFormat
        val hardware=if(Build.VERSION.SDK_INT>=29) runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.firstOrNull { it.name==decoder }?.isHardwareAccelerated }.getOrNull() else null
        JSONObject().put("elapsedMs",SystemClock.elapsedRealtime()).put("isPlaying",player.isPlaying).put("state",player.playbackState)
            .put("positionMs",player.currentPosition).put("durationMs",player.duration).put("repeats",repeats)
            .put("renderedFrames",counters.keys.sumOf { it.renderedOutputBufferCount }).put("droppedFrames",counters.keys.sumOf { it.droppedBufferCount })
            .put("bufferingMs",bufferingMs+(bufferingStart?.let { SystemClock.elapsedRealtime()-it } ?: 0))
            .put("decoder",decoder).put("hardwareAccelerated",hardware ?: JSONObject.NULL)
            .put("width",format?.width).put("height",format?.height).put("fps",format?.frameRate)
            .put("audioMime",player.audioFormat?.sampleMimeType).put("volume",player.volume)
            .put("videoSha256",hash).put("videoBytes",file.length()).put("source","local generated 20s test pattern; looped; no streaming")
    }
    fun close() { if(closed) return; closed=true; view.player=null; player.release(); container.removeAllViews(); container.visibility=android.view.View.GONE }
}
