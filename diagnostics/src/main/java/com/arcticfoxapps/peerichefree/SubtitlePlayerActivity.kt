@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.arcticfoxapps.peerichefree

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.ui.PlayerView
import androidx.media3.exoplayer.ExoPlayer
import com.arcticfoxapps.peerichefree.translation.*
import kotlinx.coroutines.*
import java.io.File

/** Local playback sandbox. Production PeerIche player and account data are untouched. */
class SubtitlePlayerActivity : Activity() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    private lateinit var player: ExoPlayer
    private lateinit var caption: TextView
    private lateinit var status: TextView
    private lateinit var translate: CheckBox
    private var cues=emptyList<SubtitleCue>()
    private val translated=mutableMapOf<Int,String>()
    private var translationJob: Job?=null
    private var loadJob: Job?=null
    private var videoUri: Uri?=null
    private var subtitleUri: Uri?=null
    private var resume=false
    private val from get()=intent.getStringExtra("source") ?: "en"
    private val to get()=intent.getStringExtra("target") ?: "ru"
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player=ExoPlayer.Builder(this).build()
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        root.setOnApplyWindowInsetsListener { v,i -> v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom); i }
        val controls=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        fun button(text: String, action: ()->Unit) { controls.addView(Button(this).apply { this.text=text; isAllCaps=false; setOnClickListener { action() } }) }
        button("Назад") { finish() }
        val frame=FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        frame.addView(PlayerView(this).apply { player=this@SubtitlePlayerActivity.player },FrameLayout.LayoutParams(-1,-1))
        caption=TextView(this).apply { textSize=20f; setTextColor(Color.WHITE); gravity=Gravity.CENTER; setShadowLayer(4f,1f,1f,Color.BLACK); setPadding(16,8,16,8) }
        frame.addView(caption,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply { bottomMargin=(64*resources.displayMetrics.density).toInt() })
        root.addView(frame,LinearLayout.LayoutParams(-1,0,2f))
        root.addView(ScrollView(this).apply { addView(controls) },LinearLayout.LayoutParams(-1,0,1f))
        button("Выбрать видео") { pick(10,arrayOf("video/*")) }
        button("Выбрать субтитры SRT / WebVTT") { pick(11,arrayOf("*/*")) }
        translate=CheckBox(this).apply { text="Перевод Bergamot: $from → $to"; isChecked=true }
        controls.addView(translate)
        button("Перевести / повторить") { startTranslation() }
        button("Тестовый ролик с субтитрами") { demo() }
        status=TextView(this).apply { setPadding(16,8,16,8); text="Выберите видео и UTF-8 субтитры. Модели $from → $to скачайте на предыдущем экране." }
        controls.addView(status,ViewGroup.LayoutParams(-1,-2)); setContentView(root)
        player.addListener(object: Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { frame.keepScreenOn=playing }
            override fun onPlayerError(error: PlaybackException) { status.text="Ошибка видео: ${error.errorCodeName}" }
        })
        scope.launch { while(isActive) { caption.text=subtitleTextAt(cues,translated,player.currentPosition,translate.isChecked); delay(100) } }
        if(savedInstanceState!=null) {
            videoUri=savedInstanceState.getString("video")?.let(Uri::parse)
            subtitleUri=savedInstanceState.getString("subtitle")?.let(Uri::parse)
            translate.isChecked=savedInstanceState.getBoolean("translated",true)
            videoUri?.let { play(it,savedInstanceState.getLong("position"),savedInstanceState.getBoolean("playing")) }
            subtitleUri?.let { load(it) }
        }
        if(BuildConfig.DEBUG && intent.getBooleanExtra("subtitleSmoke",false)) {
            demo()
            scope.launch {
                delay(12_000)
                val text=subtitleTextAt(cues,translated,player.currentPosition,true)
                val result=org.json.JSONObject().put("positionMs",player.currentPosition).put("isPlaying",player.isPlaying)
                    .put("translatedCount",translated.size).put("caption",text).put("renderedFrames",player.videoDecoderCounters?.renderedOutputBufferCount)
                    .put("displayedCaption",caption.text.toString()).put("error",status.text.toString())
                player.pause(); val paused=player.currentPosition; delay(600)
                result.put("pauseStable",kotlin.math.abs(player.currentPosition-paused)<50)
                player.seekTo(1500); delay(600)
                result.put("seekPositionMs",player.currentPosition).put("seekCaption",caption.text.toString())
                    .put("seekMatchesTranslation",caption.text.toString()==translated[0])
                translate.isChecked=false; delay(200)
                result.put("originalCaption",caption.text.toString()).put("originalMatches",caption.text.toString()==cues.firstOrNull()?.text)
                translate.isChecked=true; player.play()
                File(filesDir,"subtitle-player-smoke.json").writeText(result.toString(2))
            }
        }
    }
    private fun pick(request: Int, types: Array<String>) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type="*/*"; putExtra(Intent.EXTRA_MIME_TYPES,types); addCategory(Intent.CATEGORY_OPENABLE); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) },request)
    }
    @Deprecated("Legacy Activity result API")
    override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(resultCode!=RESULT_OK) return
        val uri=data?.data ?: return
        runCatching { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        if(requestCode==10) { videoUri=uri; play(uri) } else if(requestCode==11) { subtitleUri=uri; load(uri) }
    }
    private fun play(uri: Uri, position: Long=0, autoplay: Boolean=true) {
        player.setMediaItem(MediaItem.fromUri(uri)); player.prepare(); player.seekTo(position); player.playWhenReady=autoplay
    }
    private fun load(uri: Uri) {
        loadJob?.cancel(); translationJob?.cancel(); cues=emptyList(); translated.clear(); caption.text=""
        loadJob=scope.launch {
            try {
                val text=withContext(Dispatchers.IO) {
                    requireNotNull(contentResolver.openInputStream(uri)).use { stream ->
                        val output=java.io.ByteArrayOutputStream()
                        val buffer=ByteArray(8192)
                        while(true) {
                            val count=stream.read(buffer); if(count<0) break
                            require(output.size()+count<=2_000_000) { "Файл больше 2 МБ" }
                            output.write(buffer,0,count)
                        }
                        val bytes=output.toByteArray()
                        Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                    }
                }
                cues=withContext(Dispatchers.Default) { parseSubtitleFile(text) }; startTranslation()
            } catch(e: CancellationException) { throw e } catch(e: Exception) { status.text="Ошибка субтитров: ${e.message}" }
        }
    }
    private fun startTranslation() {
        translationJob?.cancel(); translated.clear()
        if(cues.isEmpty()) { status.text="Сначала выберите субтитры"; return }
        val input=cues
        translationJob=scope.launch {
            try {
                val client=BergamotTranslation.get(applicationContext)
                // Small batches keep the first captions responsive; subsequent cues translate ahead.
                for(batch in input.indices.chunked(5)) {
                    val result=client.translateCues(batch.map { input[it] },from,to)
                    ensureActive()
                    batch.zip(result).forEach { (index,cue) -> translated[index]=cue.text }
                    status.text="Переведено ${translated.size}/${input.size}. Пока перевод готовится, показывается оригинал."
                }
                status.text="Переведено ${input.size} фраз · $from → $to · офлайн"
            } catch(e: CancellationException) { throw e } catch(e: Exception) { status.text="Перевод недоступен: ${e.message}. Оригинальные субтитры сохранены; скачайте модели и повторите." }
        }
    }
    private fun demo() {
        val file=File(getExternalFilesDir(null),"benchmark-video.mp4")
        if(!file.isFile) { status.text="Тестовый ролик не установлен. Выберите своё видео."; return }
        loadJob?.cancel(); translationJob?.cancel(); subtitleUri=null; videoUri=Uri.fromFile(file)
        cues=parseSubtitleFile(assets.open("player-demo.srt").bufferedReader().use { it.readText() })
        play(requireNotNull(videoUri)); startTranslation()
    }
    override fun onSaveInstanceState(out: Bundle) {
        out.putString("video",videoUri?.toString()); out.putString("subtitle",subtitleUri?.toString())
        out.putLong("position",player.currentPosition); out.putBoolean("playing",player.playWhenReady); out.putBoolean("translated",translate.isChecked)
        super.onSaveInstanceState(out)
    }
    override fun onStop() { resume=player.playWhenReady; player.pause(); super.onStop() }
    override fun onStart() { super.onStart(); if(resume) player.play() }
    override fun onDestroy() { scope.cancel(); player.release(); super.onDestroy() }
}
