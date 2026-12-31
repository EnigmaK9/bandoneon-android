package com.enigmak9.bandoneon

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Custom hardware-accelerated multi-touch Doble A Bandoneon hand surface.
 * Dynamically maximizes button radius to fill the entire panel with zero overlaps,
 * supporting both Traditional (vertical) and Keyboard (90-deg upright hands) layouts
 * with smooth animated transitions and ergonomic finger rings (D2-D5).
 */
class BandoneonHandView(
    context: Context,
    private val buttons: List<BandoneonButton>,
    private val isLeft: Boolean,
) : View(context) {

    interface TouchListener {
        fun onButtonDown(btn: BandoneonButton)
        fun onButtonUp(btn: BandoneonButton)
    }

    var touchListener: TouchListener? = null

    var closing: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var latinNotation: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var showFingers: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var keyboardLayout: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                animateLayoutTransition()
            }
        }

    var autoActiveKeys: Set<String> = emptySet()
        set(value) {
            field = value
            invalidate()
        }

    var targetKeys: Set<String> = emptySet()
        set(value) {
            field = value
            invalidate()
        }

    private data class Pos(var x: Float = 0f, var y: Float = 0f)

    private val currentPos = Array(buttons.size) { Pos() }
    private val startPos = Array(buttons.size) { Pos() }
    private val endPos = Array(buttons.size) { Pos() }
    private var rOuter = 44f
    private var rCap = 38f
    private var rHit = 48f
    private var startRadius = 44f
    private var endRadius = 44f
    private var layoutAnim: ValueAnimator? = null

    // Multi-touch pointerId -> button index
    private val pointerToBtn = HashMap<Int, Int>()
    private val manualCounts = IntArray(buttons.size)

    // Reusable paints (zero per-frame allocations)
    private val bgRect = RectF()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.parseColor("#D4A359")
    }
    private val outerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#241711")
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#18100B")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val fingerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private var pearlShader: RadialGradient? = null
    private var openShader: RadialGradient? = null
    private var closeShader: RadialGradient? = null
    private var targetShader: RadialGradient? = null
    private var shaderRadius = -1f

    private fun computeTargets(w: Float, h: Float, kb: Boolean): Pair<Array<Pos>, Float> {
        val raw = Array(buttons.size) { i ->
            val b = buttons[i]
            val rx = if (kb) (if (b.isLeft) -b.y else b.y) else b.x
            val ry = if (kb) (if (b.isLeft) b.x else -b.x) else b.y
            Pos(rx, ry)
        }
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (p in raw) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val dxSpan = max(1f, maxX - minX)
        val dySpan = max(1f, maxY - minY)

        var pad = min(w, h) * 0.08f
        var bestR = 32f
        val pts = Array(buttons.size) { Pos() }

        for (pass in 0 until 3) {
            val wSpan = max(40f, w - pad * 2f)
            val hSpan = max(40f, h - pad * 2f)
            for (i in raw.indices) {
                pts[i].x = pad + ((raw[i].x - minX) / dxSpan) * wSpan
                pts[i].y = pad + ((raw[i].y - minY) / dySpan) * hSpan
            }
            var minD = Float.POSITIVE_INFINITY
            for (i in pts.indices) {
                for (j in i + 1 until pts.size) {
                    val d = hypot((pts[i].x - pts[j].x).toDouble(), (pts[i].y - pts[j].y).toDouble()).toFloat()
                    if (d < minD) minD = d
                }
            }
            val gap = max(6f, minD * 0.075f)
            bestR = ((minD - gap) / 2f).coerceIn(20f, min(w, h) * 0.11f)
            pad = bestR + 10f
        }
        return Pair(pts, bestR)
    }

    private fun animateLayoutTransition() {
        if (width <= 0 || height <= 0) return
        layoutAnim?.cancel()
        for (i in buttons.indices) {
            startPos[i].x = currentPos[i].x
            startPos[i].y = currentPos[i].y
        }
        startRadius = rOuter
        val (targets, targetR) = computeTargets(width.toFloat(), height.toFloat(), keyboardLayout)
        for (i in buttons.indices) {
            endPos[i].x = targets[i].x
            endPos[i].y = targets[i].y
        }
        endRadius = targetR

        layoutAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                for (i in buttons.indices) {
                    currentPos[i].x = startPos[i].x + (endPos[i].x - startPos[i].x) * t
                    currentPos[i].y = startPos[i].y + (endPos[i].y - startPos[i].y) * t
                }
                applyRadius(startRadius + (endRadius - startRadius) * t)
                invalidate()
            }
            start()
        }
    }

    private fun applyRadius(r: Float) {
        rOuter = r
        rCap = r * 0.855f
        rHit = r * 1.07f
        if (kotlin.math.abs(rCap - shaderRadius) > 0.5f) {
            shaderRadius = rCap
            val gx = -rCap * 0.28f
            val gy = -rCap * 0.28f
            val gr = rCap * 1.35f
            pearlShader = RadialGradient(
                gx, gy, gr,
                intArrayOf(Color.parseColor("#FFFDF8"), Color.parseColor("#EADEC8"), Color.parseColor("#B59E80")),
                floatArrayOf(0f, 0.62f, 1f),
                Shader.TileMode.CLAMP,
            )
            openShader = RadialGradient(
                gx, gy, gr,
                intArrayOf(Color.parseColor("#FFF5CC"), Color.parseColor("#F7C454"), Color.parseColor("#C4821C")),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            closeShader = RadialGradient(
                gx, gy, gr,
                intArrayOf(Color.parseColor("#FFD9D9"), Color.parseColor("#EB5E5E"), Color.parseColor("#A82424")),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            targetShader = RadialGradient(
                gx, gy, gr,
                intArrayOf(Color.parseColor("#EAFFF4"), Color.parseColor("#B6F7D8"), Color.parseColor("#5CD99E")),
                floatArrayOf(0f, 0.62f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        bgRect.set(2f, 2f, w - 2f, h - 2f)
        bgPaint.shader = RadialGradient(
            w * 0.5f, h * 0.45f, max(w, h) * 0.72f,
            Color.parseColor("#2F1D14"),
            Color.parseColor("#130B08"),
            Shader.TileMode.CLAMP,
        )
        val (pts, r) = computeTargets(w.toFloat(), h.toFloat(), keyboardLayout)
        for (i in buttons.indices) {
            currentPos[i].x = pts[i].x
            currentPos[i].y = pts[i].y
        }
        applyRadius(r)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val corner = 24f
        canvas.drawRoundRect(bgRect, corner, corner, bgPaint)
        canvas.drawRoundRect(bgRect, corner, corner, borderPaint)

        notePaint.textSize = rOuter * 0.52f
        fingerPaint.textSize = rOuter * 0.35f
        val noteYOffset = if (showFingers) -rOuter * 0.14f else rOuter * 0.16f
        val fingerYOffset = rOuter * 0.50f
        val baseStroke = max(4f, rOuter * 0.095f)

        for (i in buttons.indices) {
            val btn = buttons[i]
            val p = currentPos[i]
            val note = btn.noteFor(closing)
            val key = "${btn.channel}:$note"
            val isPressed = manualCounts[i] > 0 || autoActiveKeys.contains(key)
            val isTarget = targetKeys.contains(key) && !isPressed

            canvas.save()
            canvas.translate(p.x, p.y)

            // Active / target outer glow
            if (isPressed || isTarget) {
                glowPaint.strokeWidth = baseStroke * 2.1f
                glowPaint.color = when {
                    isPressed && !closing -> Color.argb(120, 255, 201, 77)
                    isPressed && closing -> Color.argb(130, 255, 98, 98)
                    else -> Color.argb(145, 76, 242, 161)
                }
                canvas.drawCircle(0f, 0f, rOuter + baseStroke * 0.45f, glowPaint)
            }

            // Dark rim & colored finger / state ring
            canvas.drawCircle(0f, 0f, rOuter, outerFillPaint)
            ringPaint.strokeWidth = if (isPressed || isTarget) baseStroke * 1.45f else baseStroke
            ringPaint.color = when {
                isPressed && !closing -> Color.parseColor("#FFC94D")
                isPressed && closing -> Color.parseColor("#FF6262")
                isTarget -> Color.parseColor("#4CF2A1")
                showFingers -> BandoneonLayout.fingerRingColor(btn.finger)
                else -> Color.parseColor("#9C7740")
            }
            canvas.drawCircle(0f, 0f, rOuter - ringPaint.strokeWidth * 0.35f, ringPaint)

            // Mother-of-pearl cap
            capPaint.shader = when {
                isPressed && !closing -> openShader
                isPressed && closing -> closeShader
                isTarget -> targetShader
                else -> pearlShader
            }
            canvas.drawCircle(0f, 0f, rCap, capPaint)

            // Note name
            val label = BandoneonLayout.midiToName(note, latinNotation)
            canvas.drawText(label, 0f, noteYOffset, notePaint)

            // Finger badge (D2-D5)
            if (showFingers) {
                fingerPaint.color = BandoneonLayout.fingerTextColor(btn.finger)
                canvas.drawText("D${btn.finger}", 0f, fingerYOffset, fingerPaint)
            }

            canvas.restore()
        }
    }

    private fun hitTest(x: Float, y: Float): Int {
        var bestIdx = -1
        var bestD = rHit
        for (i in currentPos.indices) {
            val d = hypot((x - currentPos[i].x).toDouble(), (y - currentPos[i].y).toDouble()).toFloat()
            if (d <= bestD) {
                bestD = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    fun releaseAllManual() {
        var changed = false
        for (i in manualCounts.indices) {
            if (manualCounts[i] > 0) {
                manualCounts[i] = 0
                touchListener?.onButtonUp(buttons[i])
                changed = true
            }
        }
        pointerToBtn.clear()
        if (changed) invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val hit = hitTest(event.getX(idx), event.getY(idx))
                if (hit >= 0) {
                    pointerToBtn[pid] = hit
                    manualCounts[hit]++
                    touchListener?.onButtonDown(buttons[hit])
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                var changed = false
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val prev = pointerToBtn[pid]
                    val hit = hitTest(event.getX(i), event.getY(i))
                    if (hit != prev) {
                        if (prev != null) {
                            manualCounts[prev] = max(0, manualCounts[prev] - 1)
                            if (manualCounts[prev] == 0) touchListener?.onButtonUp(buttons[prev])
                            pointerToBtn.remove(pid)
                            changed = true
                        }
                        if (hit >= 0) {
                            pointerToBtn[pid] = hit
                            manualCounts[hit]++
                            touchListener?.onButtonDown(buttons[hit])
                            changed = true
                        }
                    }
                }
                if (changed) invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val prev = pointerToBtn.remove(pid)
                if (prev != null) {
                    manualCounts[prev] = max(0, manualCounts[prev] - 1)
                    if (manualCounts[prev] == 0) touchListener?.onButtonUp(buttons[prev])
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                releaseAllManual()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
