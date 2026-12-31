package com.enigmak9.bandoneon

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View

/**
 * Center multi-touch bellows control strip:
 * - Top pad: Toggle or hold Abriendo / Cerrando direction
 * - Middle pad: Vertical continuous Bellows Pressure slider (FUELLE %)
 * - Bottom pad: 1 · AIRE thumb air valve button
 */
class BellowsStripView(context: Context) : View(context) {

    interface BellowsListener {
        fun onDirectionChanged(closing: Boolean)
        fun onPressureChanged(pressure: Float)
        fun onAirValveChanged(open: Boolean)
    }

    var listener: BellowsListener? = null
    var holdToClose: Boolean = false

    var closing: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var pressure: Float = 0.82f
        set(value) {
            val c = value.coerceIn(0.05f, 1.0f)
            if (kotlin.math.abs(field - c) > 0.004f) {
                field = c
                invalidate()
            }
        }

    var airOpen: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val dirRect = RectF()
    private val pressRect = RectF()
    private val fillRect = RectF()
    private val airRect = RectF()

    private val dirPointerIds = HashSet<Int>()
    private var pressPointerId: Int = -1
    private val airPointerIds = HashSet<Int>()

    private val boxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val boxStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#D6C5AE")
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val pad = 4f
        val gap = 10f
        val dirH = (h * 0.14f).coerceIn(90f, 140f)
        val airH = (h * 0.11f).coerceIn(72f, 110f)
        dirRect.set(pad, pad, w - pad, pad + dirH)
        airRect.set(pad, h - pad - airH, w - pad, h - pad)
        pressRect.set(pad, dirRect.bottom + gap, w - pad, airRect.top - gap)
        fillPaint.shader = LinearGradient(
            0f, pressRect.bottom, 0f, pressRect.top,
            intArrayOf(Color.parseColor("#665A3D17"), Color.parseColor("#88D4A359"), Color.parseColor("#AAFFE39F")),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val r = 18f
        val cx = width * 0.5f

        // 1. Direction pad
        boxFill.color = if (closing) Color.parseColor("#44E05252") else Color.parseColor("#38F5B942")
        boxStroke.color = if (closing) Color.parseColor("#E05252") else Color.parseColor("#D4A359")
        canvas.drawRoundRect(dirRect, r, r, boxFill)
        canvas.drawRoundRect(dirRect, r, r, boxStroke)

        titlePaint.color = if (closing) Color.parseColor("#FFC2C2") else Color.parseColor("#F5D28B")
        titlePaint.textSize = (width * 0.155f).coerceIn(16f, 24f)
        canvas.drawText(if (closing) "CERRANDO →" else "← ABRIENDO", cx, dirRect.centerY() - 2f, titlePaint)
        subPaint.textSize = (width * 0.115f).coerceIn(12f, 16f)
        val subText = if (holdToClose) "Mantén" else (if (closing) "Toca abrir" else "Toca cerrar")
        canvas.drawText(subText, cx, dirRect.centerY() + 22f, subPaint)

        // 2. Pressure slider
        boxFill.color = Color.parseColor("#140E0B")
        boxStroke.color = Color.parseColor("#55D4A359")
        canvas.drawRoundRect(pressRect, r, r, boxFill)
        val fillTop = pressRect.bottom - pressRect.height() * pressure
        fillRect.set(pressRect.left + 2f, fillTop, pressRect.right - 2f, pressRect.bottom - 2f)
        canvas.save()
        canvas.clipRect(pressRect)
        canvas.drawRoundRect(fillRect, r * 0.7f, r * 0.7f, fillPaint)
        canvas.restore()
        canvas.drawRoundRect(pressRect, r, r, boxStroke)

        titlePaint.color = Color.parseColor("#F5D28B")
        titlePaint.textSize = (width * 0.15f).coerceIn(15f, 22f)
        canvas.drawText("FUELLE", cx, pressRect.centerY() - 14f, titlePaint)
        canvas.drawText("${(pressure * 100).toInt()}%", cx, pressRect.centerY() + 12f, titlePaint)
        subPaint.textSize = (width * 0.11f).coerceIn(11f, 15f)
        canvas.drawText("Desliza ↕", cx, pressRect.centerY() + 34f, subPaint)

        // 3. Air valve pad (Thumb 1)
        boxFill.color = if (airOpen) Color.parseColor("#7764D2FF") else Color.parseColor("#33223C4A")
        boxStroke.color = if (airOpen) Color.parseColor("#9CE4FF") else Color.parseColor("#7764D2FF")
        canvas.drawRoundRect(airRect, r, r, boxFill)
        canvas.drawRoundRect(airRect, r, r, boxStroke)
        titlePaint.color = if (airOpen) Color.WHITE else Color.parseColor("#9CE4FF")
        titlePaint.textSize = (width * 0.155f).coerceIn(16f, 22f)
        canvas.drawText("1 · AIRE", cx, airRect.centerY() + 7f, titlePaint)
    }

    private fun updatePressureFromY(y: Float) {
        val h = pressRect.height().coerceAtLeast(1f)
        val p = (1f - (y - pressRect.top) / h).coerceIn(0.05f, 1.0f)
        pressure = p
        listener?.onPressureChanged(p)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                when {
                    dirRect.contains(x, y) -> {
                        dirPointerIds.add(pid)
                        val next = if (holdToClose) true else !closing
                        closing = next
                        listener?.onDirectionChanged(next)
                    }
                    airRect.contains(x, y) -> {
                        airPointerIds.add(pid)
                        airOpen = true
                        listener?.onAirValveChanged(true)
                    }
                    pressRect.contains(x, y) -> {
                        pressPointerId = pid
                        updatePressureFromY(y)
                    }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressPointerId != -1) {
                    val idx = event.findPointerIndex(pressPointerId)
                    if (idx >= 0) updatePressureFromY(event.getY(idx))
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                if (pid == pressPointerId) pressPointerId = -1
                if (dirPointerIds.remove(pid) && holdToClose && dirPointerIds.isEmpty()) {
                    closing = false
                    listener?.onDirectionChanged(false)
                }
                if (airPointerIds.remove(pid) && airPointerIds.isEmpty()) {
                    airOpen = false
                    listener?.onAirValveChanged(false)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressPointerId = -1
                dirPointerIds.clear()
                if (airOpen) {
                    airPointerIds.clear()
                    airOpen = false
                    listener?.onAirValveChanged(false)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
