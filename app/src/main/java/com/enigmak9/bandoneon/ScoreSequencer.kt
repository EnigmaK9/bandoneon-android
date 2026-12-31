package com.enigmak9.bandoneon

import android.os.Handler
import android.os.Looper
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * High-precision native Kotlin score playback & step-by-step Practice Coach.
 * Supports independent right/left articulation, legato ties (tieRight/tieLeft),
 * bellows swells, exact loopStartStep seamless looping, and variable tempo.
 */
class ScoreSequencer(
    private val audio: BandoneonAudioEngine,
    private val listener: Listener,
) {
    interface Listener {
        fun onDirectionChanged(closing: Boolean)
        fun onPressureChanged(pressure: Float)
        fun onAutoNotesChanged(activeKeys: Set<String>)
        fun onTargetNotesChanged(targetKeys: Set<String>)
        fun onCoachMessage(message: String)
        fun onModeChanged(mode: Mode)
    }

    enum class Mode { IDLE, PLAY, PRACTICE }

    private data class ScheduledEvent(
        val timeNs: Long,
        val action: () -> Unit,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile var mode: Mode = Mode.IDLE
        private set
    @Volatile var loopEnabled: Boolean = true
    @Volatile var tempoPct: Int = 100

    private var playThread: Thread? = null
    private val activeAutoNotes = LinkedHashSet<String>()
    private var practiceScore: TutorialScore? = null
    private var practiceStepIdx = 0
    private val practiceTargets = LinkedHashSet<String>()
    private val practiceHits = LinkedHashSet<String>()

    fun startPlay(score: TutorialScore) {
        stop()
        mode = Mode.PLAY
        postUi { listener.onModeChanged(Mode.PLAY) }

        val thread = Thread({
            var startIdx = 0
            var passOriginNs = System.nanoTime() + 25_000_000L

            while (mode == Mode.PLAY) {
                val effectiveBpm = score.bpm * (tempoPct / 100.0)
                val secPerBeat = 60.0 / max(20.0, effectiveBpm)
                val events = ArrayList<ScheduledEvent>(score.steps.size * 3)
                var cursorBeats = 0.0

                for (idx in startIdx until score.steps.size) {
                    val step = score.steps[idx]
                    val prev = if (idx > startIdx) score.steps[idx - 1] else null
                    val next = if (idx + 1 < score.steps.size) score.steps[idx + 1] else null
                    val tiedRPrev = step.tieRight && prev != null && prev.dir == step.dir
                    val keepRNext = next != null && next.tieRight && next.dir == step.dir
                    val tiedLPrev = step.tieLeft && prev != null && prev.dir == step.dir
                    val keepLNext = next != null && next.tieLeft && next.dir == step.dir

                    val startSec = cursorBeats * secPerBeat
                    val durSec = max(0.024, step.beats * secPerBeat)
                    val offR = min(max(0.018, durSec - 0.008), max(0.032, durSec * step.artic))
                    val offL = min(max(0.018, durSec - 0.008), max(0.032, durSec * step.articL))
                    val startNs = passOriginNs + (startSec * 1e9).toLong()

                    events.add(ScheduledEvent(startNs) {
                        val closing = step.dir == "close"
                        audio.bellowsPressure = step.expr
                        val vL = (0.62f + step.expr * 0.32f).coerceIn(0.2f, 1f)
                        val vR = (0.68f + step.expr * 0.32f).coerceIn(0.2f, 1f)
                        for (n in step.left) {
                            if (tiedLPrev && prev!!.left.contains(n)) continue
                            audio.noteOn(0, n, vL)
                            activeAutoNotes.add("0:$n")
                        }
                        for (n in step.right) {
                            if (tiedRPrev && prev!!.right.contains(n)) continue
                            audio.noteOn(1, n, vR)
                            activeAutoNotes.add("1:$n")
                        }
                        val snap = HashSet(activeAutoNotes)
                        val prefix = if (loopEnabled) "[🔁] " else ""
                        val msg = "$prefix${step.tip.ifEmpty { score.title }} (${idx + 1}/${score.steps.size})"
                        postUi {
                            listener.onDirectionChanged(closing)
                            listener.onPressureChanged(step.expr)
                            listener.onAutoNotesChanged(snap)
                            listener.onCoachMessage(msg)
                        }
                    })

                    if (step.swell >= 0f && durSec >= 0.32) {
                        val swellNs = startNs + (durSec * 0.52 * 1e9).toLong()
                        events.add(ScheduledEvent(swellNs) {
                            audio.bellowsPressure = step.swell
                            postUi { listener.onPressureChanged(step.swell) }
                        })
                    }

                    if (abs(offL - offR) < 0.002) {
                        events.add(ScheduledEvent(startNs + (offR * 1e9).toLong()) {
                            for (n in step.left) {
                                if (keepLNext && next!!.left.contains(n)) continue
                                audio.noteOff(0, n)
                                activeAutoNotes.remove("0:$n")
                            }
                            for (n in step.right) {
                                if (keepRNext && next!!.right.contains(n)) continue
                                audio.noteOff(1, n)
                                activeAutoNotes.remove("1:$n")
                            }
                            val snap = HashSet(activeAutoNotes)
                            postUi { listener.onAutoNotesChanged(snap) }
                        })
                    } else {
                        events.add(ScheduledEvent(startNs + (offL * 1e9).toLong()) {
                            for (n in step.left) {
                                if (keepLNext && next!!.left.contains(n)) continue
                                audio.noteOff(0, n)
                                activeAutoNotes.remove("0:$n")
                            }
                            val snap = HashSet(activeAutoNotes)
                            postUi { listener.onAutoNotesChanged(snap) }
                        })
                        events.add(ScheduledEvent(startNs + (offR * 1e9).toLong()) {
                            for (n in step.right) {
                                if (keepRNext && next!!.right.contains(n)) continue
                                audio.noteOff(1, n)
                                activeAutoNotes.remove("1:$n")
                            }
                            val snap = HashSet(activeAutoNotes)
                            postUi { listener.onAutoNotesChanged(snap) }
                        })
                    }

                    cursorBeats += step.beats
                }

                events.sortBy { it.timeNs }
                val totalPassNs = (cursorBeats * secPerBeat * 1e9).toLong()

                for (ev in events) {
                    if (mode != Mode.PLAY) break
                    while (mode == Mode.PLAY) {
                        val remainNs = ev.timeNs - System.nanoTime()
                        if (remainNs <= 800_000L) break
                        val sleepMs = (remainNs / 1_000_000L) - 1L
                        if (sleepMs > 0) {
                            try { Thread.sleep(min(sleepMs, 15L)) } catch (_: InterruptedException) { break }
                        } else {
                            Thread.yield()
                        }
                    }
                    if (mode == Mode.PLAY) ev.action()
                }

                if (mode != Mode.PLAY) break
                val endTargetNs = passOriginNs + totalPassNs
                while (mode == Mode.PLAY && System.nanoTime() < endTargetNs) {
                    val ms = (endTargetNs - System.nanoTime()) / 1_000_000L
                    if (ms > 1) try { Thread.sleep(min(ms, 15L)) } catch (_: InterruptedException) { break }
                }

                if (mode != Mode.PLAY) break
                if (loopEnabled) {
                    startIdx = score.loopStartStep.coerceIn(0, max(0, score.steps.size - 1))
                    passOriginNs = endTargetNs
                } else {
                    activeAutoNotes.clear()
                    audio.allNotesOff()
                    mode = Mode.IDLE
                    postUi {
                        listener.onAutoNotesChanged(emptySet())
                        listener.onModeChanged(Mode.IDLE)
                        listener.onCoachMessage("Completado: ${score.title}")
                    }
                    break
                }
            }
        }, "BandoneonSequencerThread")
        playThread = thread
        thread.isDaemon = true
        thread.start()
    }

    fun startPractice(score: TutorialScore) {
        stop()
        mode = Mode.PRACTICE
        practiceScore = score
        postUi { listener.onModeChanged(Mode.PRACTICE) }
        showPracticeStep(0)
    }

    private fun showPracticeStep(idx: Int) {
        val sc = practiceScore ?: return
        var i = idx
        while (i < sc.steps.size && sc.steps[i].right.isEmpty() && sc.steps[i].left.isEmpty()) i++
        if (i >= sc.steps.size) {
            if (loopEnabled) {
                showPracticeStep(sc.loopStartStep.coerceIn(0, max(0, sc.steps.size - 1)))
            } else {
                stop()
                postUi { listener.onCoachMessage("Práctica completada: ${sc.title}") }
            }
            return
        }
        practiceStepIdx = i
        val step = sc.steps[i]
        practiceTargets.clear()
        practiceHits.clear()
        for (n in step.left) practiceTargets.add("0:$n")
        for (n in step.right) practiceTargets.add("1:$n")
        val targetsCopy = HashSet(practiceTargets)
        val closing = step.dir == "close"
        val dirTxt = if (closing) "CERRANDO" else "ABRIENDO"
        postUi {
            listener.onDirectionChanged(closing)
            listener.onTargetNotesChanged(targetsCopy)
            listener.onCoachMessage("Práctica ($dirTxt) ${i + 1}/${sc.steps.size}: ${step.tip.ifEmpty { sc.title }}")
        }
    }

    fun onManualNoteHit(channel: Int, midi: Int) {
        if (mode != Mode.PRACTICE) return
        val key = "$channel:$midi"
        if (!practiceTargets.contains(key)) return
        practiceHits.add(key)
        if (practiceTargets.all { practiceHits.contains(it) }) {
            val next = practiceStepIdx + 1
            mainHandler.postDelayed({
                if (mode == Mode.PRACTICE) showPracticeStep(next)
            }, 170L)
        }
    }

    fun stop() {
        val wasActive = mode != Mode.IDLE
        mode = Mode.IDLE
        playThread?.interrupt()
        playThread = null
        activeAutoNotes.clear()
        practiceTargets.clear()
        practiceHits.clear()
        audio.allNotesOff()
        if (wasActive) {
            postUi {
                listener.onAutoNotesChanged(emptySet())
                listener.onTargetNotesChanged(emptySet())
                listener.onModeChanged(Mode.IDLE)
            }
        }
    }

    private fun postUi(block: () -> Unit) {
        mainHandler.post(block)
    }
}
