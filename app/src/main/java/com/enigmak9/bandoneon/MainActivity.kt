package com.enigmak9.bandoneon

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity(), ScoreSequencer.Listener {

    private lateinit var audio: BandoneonAudioEngine
    private lateinit var sequencer: ScoreSequencer
    private lateinit var leftHand: BandoneonHandView
    private lateinit var rightHand: BandoneonHandView
    private lateinit var bellowsStrip: BellowsStripView

    private lateinit var topBar: LinearLayout
    private lateinit var btnRestoreBar: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnEngine: TextView
    private lateinit var btnScore: TextView
    private lateinit var btnPlay: TextView
    private lateinit var btnLoop: TextView
    private lateinit var btnPractice: TextView
    private lateinit var btnFingers: TextView
    private lateinit var btnLayout: TextView
    private lateinit var btnNotation: TextView
    private lateinit var btnTempo: TextView

    private var baseOrder: Map<String, Int> = emptyMap()
    private var scores: List<TutorialScore> = emptyList()
    private var selectedScoreIdx = 0
    private var closing = false
    private val tempoSteps = intArrayOf(60, 75, 85, 100, 115)
    private var tempoStepIdx = 3

    // Track active manual notes per button id so direction flips cleanly re-trigger
    private val manualActiveNote = HashMap<String, Pair<Int, Int>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveFullscreen()

        audio = BandoneonAudioEngine(assets)
        sequencer = ScoreSequencer(audio, this)

        setContentView(buildUi())

        // Load real Anibal Troilo WAVs + 26 scores on background thread, then start low-latency AudioTrack
        Thread {
            val loadedZones = audio.loadSamples()
            val (defaultKey, loadedScores) = ScoreRepository.loadAll(assets)
            audio.start()
            runOnUiThread {
                baseOrder = loadedScores.withIndex().associate { (i, sc) -> sc.key to i }
                scores = loadedScores
                sortScoresByPopularity(selectedKey = null, defaultKey = defaultKey)
                updateScoreButtonLabel()
                tvStatus.text = "Doble A listo ($loadedZones Troilo · ${scores.size} canciones)"
            }
        }.start()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullscreen()
    }

    override fun onDestroy() {
        sequencer.stop()
        audio.stop()
        super.onDestroy()
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun dp(v: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics
    ).toInt()

    private fun makePill(
        text: String,
        bgHex: String = "#281D17",
        strokeHex: String = "#55D4A359",
        textHex: String = "#F5EBD9",
    ): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.parseColor(textHex))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(9f), dp(5f), dp(9f), dp(5f))
        background = GradientDrawable().apply {
            cornerRadius = dp(8f).toFloat()
            setColor(Color.parseColor(bgHex))
            setStroke(dp(1f), Color.parseColor(strokeHex))
        }
    }

    private fun stylePill(tv: TextView, active: Boolean, primary: Boolean = false, danger: Boolean = false) {
        val bg = when {
            primary -> "#C79447"
            danger -> "#3A1717"
            active -> "#264CD97B"
            else -> "#281D17"
        }
        val stroke = when {
            primary -> "#F5D28B"
            danger -> "#AAEB5E5E"
            active -> "#4CD97B"
            else -> "#55D4A359"
        }
        val fg = when {
            primary -> "#140D08"
            danger -> "#FFB3B3"
            active -> "#8DFFB5"
            else -> "#F5EBD9"
        }
        tv.setTextColor(Color.parseColor(fg))
        tv.background = GradientDrawable().apply {
            cornerRadius = dp(8f).toFloat()
            setColor(Color.parseColor(bg))
            setStroke(dp(1f), Color.parseColor(stroke))
        }
    }

    private fun buildUi(): View {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0C0807"))
        }

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }

        // Top compact control bar
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#140D0A"))
            setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        tvStatus = TextView(this).apply {
            text = "Cargando Troilo..."
            setTextColor(Color.parseColor("#F5D28B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6f)
            }
        }
        topBar.addView(tvStatus)

        fun addControl(v: View, marginStartDp: Float = 5f, maxWidthDp: Float = -1f) {
            val lp = LinearLayout.LayoutParams(
                if (maxWidthDp > 0) dp(maxWidthDp) else LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(32f),
            ).apply {
                marginStart = dp(marginStartDp)
            }
            topBar.addView(v, lp)
        }

        btnEngine = makePill("Fila 4x").apply {
            setOnClickListener {
                audio.mode = if (audio.mode == BandoneonAudioEngine.EngineMode.FILA_DARIENZO) {
                    BandoneonAudioEngine.EngineMode.TROILO_SOLO
                } else {
                    BandoneonAudioEngine.EngineMode.FILA_DARIENZO
                }
                text = if (audio.mode == BandoneonAudioEngine.EngineMode.FILA_DARIENZO) "Fila 4x" else "Troilo"
                tvStatus.text = "Motor: ${audio.mode.label}"
            }
        }
        addControl(btnEngine)

        btnScore = makePill("Canciones").apply {
            setOnClickListener { showScorePicker() }
        }
        addControl(btnScore, maxWidthDp = 210f)

        btnPlay = makePill("▶", "#C79447", "#F5D28B", "#140D08").apply {
            setOnClickListener {
                val sc = scores.getOrNull(selectedScoreIdx) ?: return@setOnClickListener
                if (sequencer.mode == ScoreSequencer.Mode.PLAY) {
                    sequencer.stop()
                } else {
                    recordSongUsage(sc.key)
                    sequencer.startPlay(sc)
                }
            }
        }
        addControl(btnPlay)

        btnLoop = makePill("🔁").apply {
            stylePill(this, active = true)
            setOnClickListener {
                sequencer.loopEnabled = !sequencer.loopEnabled
                stylePill(this, active = sequencer.loopEnabled)
            }
        }
        addControl(btnLoop)

        btnPractice = makePill("🎯").apply {
            setOnClickListener {
                val sc = scores.getOrNull(selectedScoreIdx) ?: return@setOnClickListener
                if (sequencer.mode == ScoreSequencer.Mode.PRACTICE) {
                    sequencer.stop()
                } else {
                    recordSongUsage(sc.key)
                    sequencer.startPractice(sc)
                }
            }
        }
        addControl(btnPractice)

        btnTempo = makePill("100%").apply {
            setOnClickListener {
                tempoStepIdx = (tempoStepIdx + 1) % tempoSteps.size
                val pct = tempoSteps[tempoStepIdx]
                sequencer.tempoPct = pct
                text = "$pct%"
                tvStatus.text = "Tempo: $pct%"
            }
        }
        addControl(btnTempo)

        btnFingers = makePill("🖐️ Dedos").apply {
            stylePill(this, active = true)
            setOnClickListener {
                val next = !leftHand.showFingers
                leftHand.showFingers = next
                rightHand.showFingers = next
                stylePill(this, active = next)
            }
        }
        addControl(btnFingers)

        btnLayout = makePill("🎹 Tradicional").apply {
            setOnClickListener {
                val next = !leftHand.keyboardLayout
                leftHand.keyboardLayout = next
                rightHand.keyboardLayout = next
                text = if (next) "🎹 Teclado" else "🎹 Tradicional"
                stylePill(this, active = next)
                tvStatus.text = if (next) {
                    "Modo Teclado (manos paradas): D5 afuera · D2 junto al fuelle"
                } else {
                    "Modo Tradicional: disposición vertical Doble A"
                }
            }
        }
        addControl(btnLayout)

        btnNotation = makePill("Do·Re").apply {
            setOnClickListener {
                val next = !leftHand.latinNotation
                leftHand.latinNotation = next
                rightHand.latinNotation = next
                text = if (next) "Do·Re" else "C·D·E"
            }
        }
        addControl(btnNotation)

        val btnHideBar = makePill("▲").apply {
            setOnClickListener {
                topBar.visibility = View.GONE
                btnRestoreBar.visibility = View.VISIBLE
            }
        }
        addControl(btnHideBar)

        val btnPanic = makePill("■").apply {
            stylePill(this, active = false, danger = true)
            setOnClickListener {
                sequencer.stop()
                leftHand.releaseAllManual()
                rightHand.releaseAllManual()
                audio.allNotesOff()
                tvStatus.text = "Silenciado"
            }
        }
        addControl(btnPanic)

        shell.addView(topBar)

        // Main playing surface: Left Hand (33 Bass) | Center Bellows Strip | Right Hand (38 Treble)
        val surface = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }

        val handTouch = object : BandoneonHandView.TouchListener {
            override fun onButtonDown(btn: BandoneonButton) {
                val note = btn.noteFor(closing)
                manualActiveNote[btn.id] = Pair(btn.channel, note)
                audio.noteOn(btn.channel, note, 0.92f)
                sequencer.onManualNoteHit(btn.channel, note)
                if (sequencer.mode == ScoreSequencer.Mode.IDLE) {
                    val hand = if (btn.isLeft) "Bajo" else "Tiple"
                    val name = BandoneonLayout.midiToName(note, leftHand.latinNotation)
                    tvStatus.text = "$hand $name · D${btn.finger} (${BandoneonLayout.fingerName(btn.finger)})"
                }
            }

            override fun onButtonUp(btn: BandoneonButton) {
                val prev = manualActiveNote.remove(btn.id)
                if (prev != null) audio.noteOff(prev.first, prev.second)
            }
        }

        leftHand = BandoneonHandView(this, BandoneonLayout.BASS_BUTTONS, true).apply {
            touchListener = handTouch
        }
        rightHand = BandoneonHandView(this, BandoneonLayout.TREBLE_BUTTONS, false).apply {
            touchListener = handTouch
        }

        bellowsStrip = BellowsStripView(this).apply {
            listener = object : BellowsStripView.BellowsListener {
                override fun onDirectionChanged(closing: Boolean) {
                    applyDirection(closing)
                }

                override fun onPressureChanged(pressure: Float) {
                    audio.bellowsPressure = pressure
                }

                override fun onAirValveChanged(open: Boolean) {
                    audio.airValveOpen = open
                }
            }
        }

        surface.addView(leftHand, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        surface.addView(
            bellowsStrip,
            LinearLayout.LayoutParams(dp(92f), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                marginStart = dp(4f)
                marginEnd = dp(4f)
            },
        )
        surface.addView(rightHand, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))

        shell.addView(surface)
        root.addView(shell)

        // Floating restore button when top bar is hidden for 100% edge-to-edge giant keys
        btnRestoreBar = makePill("▼ Menú", "#DD140D0A", "#D4A359", "#F5D28B").apply {
            visibility = View.GONE
            setOnClickListener {
                topBar.visibility = View.VISIBLE
                visibility = View.GONE
            }
        }
        root.addView(
            btnRestoreBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply {
                topMargin = dp(2f)
            },
        )

        return root
    }

    private fun applyDirection(nextClosing: Boolean) {
        if (closing == nextClosing) return
        // Re-trigger held manual buttons with the new bisonoric tone!
        val heldIds = manualActiveNote.keys.toList()
        for (id in heldIds) {
            val prev = manualActiveNote[id] ?: continue
            audio.noteOff(prev.first, prev.second)
        }
        closing = nextClosing
        leftHand.closing = nextClosing
        rightHand.closing = nextClosing
        bellowsStrip.closing = nextClosing
        for (id in heldIds) {
            val btn = BandoneonLayout.BASS_BUTTONS.firstOrNull { it.id == id }
                ?: BandoneonLayout.TREBLE_BUTTONS.firstOrNull { it.id == id } ?: continue
            val note = btn.noteFor(nextClosing)
            manualActiveNote[id] = Pair(btn.channel, note)
            audio.noteOn(btn.channel, note, 0.88f)
        }
    }

    private fun getSongPlayCount(key: String): Int {
        val prefs = getSharedPreferences("bandoneon_song_stats", MODE_PRIVATE)
        return prefs.getInt("cnt_$key", 0)
    }

    private fun getSongLastUsed(key: String): Long {
        val prefs = getSharedPreferences("bandoneon_song_stats", MODE_PRIVATE)
        return prefs.getLong("ts_$key", 0L)
    }

    private fun recordSongUsage(key: String) {
        val prefs = getSharedPreferences("bandoneon_song_stats", MODE_PRIVATE)
        val nextCount = prefs.getInt("cnt_$key", 0) + 1
        prefs.edit()
            .putInt("cnt_$key", nextCount)
            .putLong("ts_$key", System.currentTimeMillis())
            .apply()
        sortScoresByPopularity(selectedKey = key, defaultKey = null)
        updateScoreButtonLabel()
    }

    private fun sortScoresByPopularity(selectedKey: String?, defaultKey: String?) {
        if (scores.isEmpty()) return
        val prefs = getSharedPreferences("bandoneon_song_stats", MODE_PRIVATE)
        scores = scores.sortedWith(
            compareByDescending<TutorialScore> { prefs.getInt("cnt_${it.key}", 0) }
                .thenByDescending { prefs.getLong("ts_${it.key}", 0L) }
                .thenBy { baseOrder[it.key] ?: Int.MAX_VALUE }
        )
        val targetKey = when {
            selectedKey != null -> selectedKey
            prefs.getInt("cnt_${scores[0].key}", 0) > 0 -> scores[0].key
            defaultKey != null -> defaultKey
            else -> scores[0].key
        }
        val idx = scores.indexOfFirst { it.key == targetKey }
        selectedScoreIdx = if (idx >= 0) idx else 0
    }

    private fun updateScoreButtonLabel() {
        val sc = scores.getOrNull(selectedScoreIdx)
        if (sc == null) {
            btnScore.text = "Canciones"
            return
        }
        val cnt = getSongPlayCount(sc.key)
        btnScore.text = if (cnt > 0) "★$cnt · ${sc.title}" else sc.title
    }

    private fun showScorePicker() {
        if (scores.isEmpty()) return
        val titles = scores.map { sc ->
            val cnt = getSongPlayCount(sc.key)
            if (cnt > 0) "★ $cnt · ${sc.title}" else sc.title
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Partituras por popularidad (${scores.size})")
            .setSingleChoiceItems(titles, selectedScoreIdx) { dlg, which ->
                selectedScoreIdx = which
                updateScoreButtonLabel()
                if (sequencer.mode != ScoreSequencer.Mode.IDLE) sequencer.stop()
                tvStatus.text = scores[which].title
                dlg.dismiss()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ScoreSequencer.Listener callbacks (invoked on UI thread)
    override fun onDirectionChanged(closing: Boolean) {
        this.closing = closing
        leftHand.closing = closing
        rightHand.closing = closing
        bellowsStrip.closing = closing
    }

    override fun onPressureChanged(pressure: Float) {
        bellowsStrip.pressure = pressure
    }

    override fun onAutoNotesChanged(activeKeys: Set<String>) {
        leftHand.autoActiveKeys = activeKeys
        rightHand.autoActiveKeys = activeKeys
    }

    override fun onTargetNotesChanged(targetKeys: Set<String>) {
        leftHand.targetKeys = targetKeys
        rightHand.targetKeys = targetKeys
    }

    override fun onCoachMessage(message: String) {
        tvStatus.text = message
    }

    override fun onModeChanged(mode: ScoreSequencer.Mode) {
        btnPlay.text = if (mode == ScoreSequencer.Mode.PLAY) "⏸" else "▶"
        stylePill(btnPlay, active = mode == ScoreSequencer.Mode.PLAY, primary = mode != ScoreSequencer.Mode.PLAY)
        stylePill(btnPractice, active = mode == ScoreSequencer.Mode.PRACTICE)
    }
}
