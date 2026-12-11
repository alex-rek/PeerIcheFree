package com.arcticfoxapps.peeriche

import android.content.Context
import androidx.media3.common.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal data class AheadSubtitleView(val mediaId: String="",val target: String="",val cue: SpeechCue?=null,val state: String="off")
internal object AheadSubtitleRuntime { val view=MutableStateFlow(AheadSubtitleView()) }

/** Service-owned so translation/position tracking survive PiP, background playback and view recreation. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class AheadSubtitleManager(private val context: Context,private val player: Player,initial: AppOptions): Player.Listener {
    private var options=initial
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var job: Job?=null
    private var session: AheadSubtitleSession?=null
    init { player.addListener(this); load() }
    fun configure(next: AppOptions) {
        val changed=next.translateSubtitles!=options.translateSubtitles || next.translateTo!=options.translateTo || next.subtitleLanguage!=options.subtitleLanguage || next.modelsWifiOnly!=options.modelsWifiOnly
        options=next; if(changed) load()
    }
    private fun load() {
        job?.cancel(); session?.close(); session=null; AheadSubtitleRuntime.view.value=AheadSubtitleView()
        val item=player.currentMediaItem ?: return
        if(!options.translateSubtitles) return
        val target=options.translateTo
        val tracks=item.localConfiguration?.subtitleConfigurations.orEmpty()
        if(tracks.any { it.language?.substringBefore('-')==target.substringBefore('-') }) return
        val source=tracks.firstOrNull { it.language?.substringBefore('-')==options.subtitleLanguage.substringBefore('-') }
            ?: tracks.firstOrNull { it.language=="en" } ?: tracks.firstOrNull() ?: return
        val id=item.mediaId
        job=scope.launch {
            try {
                AheadSubtitleRuntime.view.value=AheadSubtitleView(id,target,state="loading")
                val originals=SubtitleCueAdapter.load(source.uri.toString(),source.language.orEmpty())
                val from=source.language?.takeIf { it.isNotBlank() } ?: SubtitleCueAdapter.detectLanguage(originals.take(10).joinToString(" ") { it.text })
                require(from.isNotBlank())
                val current=AheadSubtitleSession(context,originals,from,target,position = { player.currentPosition })
                session=current
                while(isActive) {
                    AheadSubtitleRuntime.view.value=AheadSubtitleView(id,target,SubtitleCueAdapter.current(current.cues.value,player.currentPosition),current.state.value)
                    delay(100)
                }
            } catch(e: CancellationException) { throw e }
            catch(_: Exception) { AheadSubtitleRuntime.view.value=AheadSubtitleView(id,target,state="error") }
        }
    }
    override fun onMediaItemTransition(item: MediaItem?,reason: Int) { SubtitleDisplaySelection.newMedia(item?.mediaId.orEmpty()); load() }
    fun close() { job?.cancel(); session?.close(); scope.cancel(); player.removeListener(this); AheadSubtitleRuntime.view.value=AheadSubtitleView() }
}
