package com.arcticfoxapps.peerichefree

import android.app.Activity
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.*
import com.arcticfoxapps.peerichefree.translation.*
import kotlinx.coroutines.*
import java.util.Locale

/** A small diagnostic UI; no player/account/navigation code is shared with the production apps. */
class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val languages = listOf("en", "ru", "uk", "de", "es", "fr", "pt", "tr", "zh-Hans", "ar", "he")
    private lateinit var videoContainer: FrameLayout
    private var videoSession: BenchmarkPlayback? = null
    private lateinit var source: Spinner
    private lateinit var target: Spinner
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var models: TextView
    private lateinit var wifi: CheckBox
    private lateinit var estimate: TextView
    private val buttons = mutableListOf<Button>()
    private var client: BergamotTranslation? = null
    private var busy = false
    private var job: Job? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = (16 * resources.displayMetrics.density).toInt()
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        videoContainer=FrameLayout(this).apply { visibility=View.GONE }
        root.addView(videoContainer,LinearLayout.LayoutParams(-1,(200*resources.displayMetrics.density).toInt()))
        val scroll = ScrollView(this)
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(padding,padding,padding,padding) }
        scroll.addView(column)
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                view.setPadding(0, bars.top, 0, bars.bottom)
            } else view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        fun label(text: String): TextView = TextView(this).apply { this.text = text; textSize = 16f; setPadding(0,12,0,12); column.addView(this) }
        label("PeerIcheFree · Bergamot").apply { textSize = 24f; setTypeface(null, Typeface.BOLD) }
        label("Отдельный прототип · Android 9+ · arm64\nЯзык исходного текста выбирается вручную.")
        fun picker(title: String, selection: Int): Spinner {
            label(title)
            return Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                    languages.map { Locale.forLanguageTag(it).getDisplayName(Locale.forLanguageTag("ru")) })
                setSelection(selection); column.addView(this)
            }
        }
        source = picker("С языка", 0); target = picker("На язык", 1)
        input = EditText(this).apply {
            id = View.generateViewId(); hint = "Текст для перевода"; minLines = 3; maxLines = 8
            setText("Hello! This video is about science and technology.")
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            column.addView(this, ViewGroup.LayoutParams(-1,-2))
        }
        wifi = CheckBox(this).apply { text = "Загружать модели только в сети без тарификации"; isChecked = true; column.addView(this) }
        estimate = label("Модели скачиваются отдельно от APK. Перевод не отправляет текст в интернет.")
        fun action(title: String, block: suspend () -> Unit) {
            val button = Button(this).apply { text = title; isAllCaps = false; setOnClickListener { perform(block) } }
            buttons += button; column.addView(button)
        }
        action("Размер нужных моделей") {
            val plan = requireNotNull(client).estimate(from(), to())
            estimate.text = "${plan.directions.joinToString { it.source + " → " + it.target }} · ${size(plan.bytes)}"
        }
        action("Скачать модели") {
            requireNotNull(client).download(from(), to(), wifi.isChecked) { p -> runOnUiThread {
                if (!isDestroyed) status.text = "${p.direction.source} → ${p.direction.target}: ${p.stage} ${size(p.downloaded)} / ${size(p.total)}"
            } }
            refreshModels(); status.text = "Модели проверены. Можно переводить без интернета."
        }
        action("Перевести офлайн") {
            val started = SystemClock.elapsedRealtime()
            output.text = requireNotNull(client).translate(input.text.toString(), from(), to())
            status.text = "${SystemClock.elapsedRealtime()-started} мс · PSS процесса ${Debug.getPss()/1024} МБ"
        }
        action("Проверить перевод субтитров") {
            val cues = input.text.toString().lines().filter { it.isNotBlank() }.take(50).mapIndexed { i, text -> SubtitleCue(i*4000L, i*4000L+3500, text) }
            val started = SystemClock.elapsedRealtime()
            output.text = requireNotNull(client).translateCues(cues, from(), to()).joinToString("\n") { "${it.startMs}–${it.endMs} мс: ${it.text}" }
            status.text = "${SystemClock.elapsedRealtime()-started} мс · ${cues.size} фраз, время сохранено"
        }
        action("Тест длинных субтитров: 600 фраз × 3") { runLongBenchmark() }
        action("Тест перевода с видео 1080p") { runLongBenchmark(playback=true) }
        action("Плеер · перевод субтитров Bergamot") {
            startActivity(android.content.Intent(this,SubtitlePlayerActivity::class.java).putExtra("source",from()).putExtra("target",to()))
        }
        action("Обновить список моделей") { refreshModels(); status.text = "Список обновлён" }
        action("Выгрузить модели из памяти") { status.text = "Модели выгружены: ${requireNotNull(client).unload()}" }
        action("Удалить модели выбранного направления") {
            val directions = translationRoute(from(), to())
            android.app.AlertDialog.Builder(this).setTitle("Удалить модели?")
                .setMessage("${directions.joinToString { it.source + " → " + it.target }}. Для следующего перевода понадобится загрузка.")
                .setNegativeButton("Отмена", null).setPositiveButton("Удалить") { _, _ -> perform {
                    var freed = 0L
                    for (d in directions) freed += requireNotNull(client).delete(d.source, d.target)
                    refreshModels(); status.text = "Освобождено ${size(freed)}"
                } }.show()
        }
        Button(this).apply { text = "Отменить операцию"; setOnClickListener { job?.cancel() }; column.addView(this) }
        Button(this).apply {
            text = "Лицензии и исходный код"; isAllCaps = false
            setOnClickListener {
                val notices = assets.open("licenses/NOTICE.txt").bufferedReader().use { it.readText() }
                val upstream = javaClass.classLoader?.getResourceAsStream("io/github/yinvoker/foxlet/licenses/THIRD_PARTY_NOTICES.txt")
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                val view = TextView(this@MainActivity).apply { text = notices + "\n\n" + upstream; setTextIsSelectable(true); setPadding(24,24,24,24) }
                val holder = ScrollView(this@MainActivity).apply { addView(view) }
                android.app.AlertDialog.Builder(this@MainActivity).setTitle("Лицензии").setView(holder).setPositiveButton("Закрыть", null).show()
            }
            column.addView(this)
        }
        status = label("Запуск движка…")
        output = label("").apply { setTextIsSelectable(true) }
        models = label("")
        setContentView(root)
        buttons.forEach { it.isEnabled = false }
        if (!BergamotTranslation.supported()) {
            status.text = "Нужно устройство с Android 9+ и 64-битной системой arm64. Этот процессор не поддерживается."
        } else perform {
            client = BergamotTranslation.get(applicationContext)
            refreshModels(); status.text = "Готово. Сначала скачайте модели нужного направления."
            if(BuildConfig.DEBUG && intent.getBooleanExtra("subtitleSmoke",false)) {
                startActivity(android.content.Intent(this,SubtitlePlayerActivity::class.java).putExtra("subtitleSmoke",true))
            }
            if(BuildConfig.DEBUG && intent.getBooleanExtra("videoSmoke",false)) {
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                try {
                    videoSession=BenchmarkPlayback(this,videoContainer); videoSession!!.start()
                    val before=videoSession!!.snapshot()
                    status.text="Проверка видео 1080p: 25 секунд…"
                    delay(25_000)
                    val after=videoSession!!.snapshot()
                    check(after.getLong("renderedFrames")-before.getLong("renderedFrames")>0)
                    SubtitleBenchmark.savePlaybackSmoke(applicationContext,org.json.JSONObject().put("before",before).put("after",after))
                    status.text="Видео проверено"
                } finally { videoSession?.close(); videoSession=null; window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
            if (BuildConfig.DEBUG && intent.getBooleanExtra("benchmark", false)) {
                try {
                    SubtitleBenchmark.state(applicationContext,"preparing","Preparing English to Russian models")
                    if (intent.getBooleanExtra("prepareModels",false)) {
                        status.text = "Загрузка модели английский → русский перед тестом…"
                        requireNotNull(client).download("en","ru",wifiOnly=true) { p -> runOnUiThread {
                            if (!isDestroyed) status.text = "Модель: ${size(p.downloaded)} / ${size(p.total)}"
                        } }
                    }
                    if(intent.getBooleanExtra("paired",false)) {
                        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        try {
                            SubtitleBenchmark.sequence(applicationContext,"control_running")
                            val control=runLongBenchmark()
                            SubtitleBenchmark.sequence(applicationContext,"video_preparing",control.getString("reportFile"))
                            val video=runLongBenchmark(playback=true)
                            SubtitleBenchmark.sequence(applicationContext,"complete",control.getString("reportFile"),video.getString("reportFile"))
                        } finally { window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
                    } else runLongBenchmark(playback=intent.getBooleanExtra("playback",false))
                } catch (error: Exception) {
                    SubtitleBenchmark.sequence(applicationContext,"failed")
                    SubtitleBenchmark.state(applicationContext,"failed",error.javaClass.simpleName + ": " + error.message)
                    throw error
                }
            }
        }
    }
    private suspend fun runLongBenchmark(playback: Boolean = false): org.json.JSONObject {
        require(from() == "en") { "Для теста выберите английский исходный язык" }
        val alreadyKept = window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        try {
            if(playback) {
                videoSession=BenchmarkPlayback(this,videoContainer)
                videoSession!!.start()
            }
            val probe: (suspend () -> org.json.JSONObject)? = videoSession?.let { session -> { session.snapshot() } }
            val report = SubtitleBenchmark.run(applicationContext,requireNotNull(client),to(),playbackProbe=probe) { message ->
                runOnUiThread { if (!isDestroyed) status.text = message }
            }
            output.text = SubtitleBenchmark.summary(report)
            status.text = "Тест завершён"
            return report
        } finally { videoSession?.close(); videoSession=null; if (!alreadyKept) window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    private fun from() = languages[source.selectedItemPosition]
    private fun to() = languages[target.selectedItemPosition]
    private fun size(bytes: Long) = android.text.format.Formatter.formatFileSize(this, bytes)
    private suspend fun refreshModels() {
        models.text = requireNotNull(client).installed().joinToString("\n", prefix="Модели на устройстве:\n") { "${it.source} → ${it.target} · ${it.version} · ${size(it.bytes)}" }
    }
    private fun perform(block: suspend () -> Unit) {
        if (busy) return
        job = scope.launch {
            busy = true; buttons.forEach { it.isEnabled = false }; source.isEnabled = false; target.isEnabled = false
            try { block() }
            catch (cancelled: CancellationException) { status.text = "Операция отменена"; throw cancelled }
            catch (error: LinkageError) { status.text = "Не удалось загрузить нативный движок: ${error.javaClass.simpleName}" }
            catch (error: Exception) { status.text = "Ошибка: ${error.message ?: error.javaClass.simpleName}" }
            finally { busy = false; buttons.forEach { it.isEnabled = client != null }; source.isEnabled = true; target.isEnabled = true }
        }
    }
    override fun onDestroy() { scope.cancel(); videoSession?.close(); videoSession=null; super.onDestroy() }
}
