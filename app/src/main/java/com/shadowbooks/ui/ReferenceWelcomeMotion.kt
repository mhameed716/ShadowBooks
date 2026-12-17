package com.shadowbooks.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.sin

/** Real positional motion, not opacity-only pulsing. Bitmaps/paint/mesh are reused across frames. */
internal class ReferenceWelcomeMotion(private val artwork: Bitmap) {
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, intArrayOf(0xE6D9FFFF.toInt(), 0xB300CBFF.toInt(), 0x0000CBFF),
            floatArrayOf(0f, .18f, 1f), Shader.TileMode.CLAMP)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val point = FloatArray(2)
    private var lightAlpha = 1f
    private val previous = FloatArray(2)
    private val rect = RectF(0f, 0f, WELCOME_REFERENCE_WIDTH, WELCOME_REFERENCE_HEIGHT)
    private val cols = 32
    private val rows = 8
    private val waveTop = 1610
    private val wave = Bitmap.createBitmap(artwork, 0, waveTop, artwork.width, artwork.height - waveTop)
    private val vertices = FloatArray((cols + 1) * (rows + 1) * 2)

    private fun glow(canvas: Canvas, x: Float, y: Float, radius: Float, alpha: Int = 255) {
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.scale(radius, radius)
        glowPaint.alpha = (alpha * lightAlpha).toInt()
        canvas.drawCircle(0f, 0f, 1f, glowPaint)
        canvas.restoreToCount(save)
    }

    private fun track(which: Int, phase: Float, out: FloatArray) {
        when (which) {
            0 -> welcomeOrbitPoint(phase, false, out)
            1 -> welcomeOrbitPoint(phase, true, out)
            2 -> welcomeBorderPoint(phase, 282f, 262f, 280f, 274f, 70f, out)
            else -> welcomeBorderPoint(phase, 50f, 1408f, 742f, 120f, 60f, out)
        }
    }

    private fun trail(canvas: Canvas, which: Int, phase: Float) {
        val steps = 28
        val length = if (which == 3) .09f else .065f
        track(which, phase - length, previous)
        for (i in 1..steps) {
            val strength = i.toFloat() / steps
            track(which, phase - length + length * strength, point)
            linePaint.color = 0xFF00CBFF.toInt()
            linePaint.alpha = (strength * 65 * lightAlpha).toInt()
            linePaint.strokeWidth = 10f
            canvas.drawLine(previous[0], previous[1], point[0], point[1], linePaint)
            linePaint.color = 0xFFE4FFFF.toInt()
            linePaint.alpha = (strength * 210 * lightAlpha).toInt()
            linePaint.strokeWidth = 2.3f
            canvas.drawLine(previous[0], previous[1], point[0], point[1], linePaint)
            previous[0] = point[0]; previous[1] = point[1]
        }
        glow(canvas, point[0], point[1], if (which == 3) 24f else 18f)
    }

    @Suppress("DEPRECATION") // Region.Op.DIFFERENCE supports minSdk24, unlike clipOutRect(API26).
    fun draw(canvas: Canvas, width: Float, height: Float, phase: Float) {
        if (width <= 0 || height <= 0) return
        val save = canvas.save()
        try {
            canvas.scale(width / WELCOME_REFERENCE_WIDTH, height / WELCOME_REFERENCE_HEIGHT)
            canvas.clipRect(rect)
            canvas.drawBitmap(artwork, null, rect, imagePaint)
            // System-disabled animation / background: keep the exact approved still composition.
            if (phase <= 0f || !phase.isFinite()) return
            val p = phase % 1f
            lightAlpha = (minOf(p, 1f - p) / .035f).coerceIn(0f, 1f)
            val orbitSave = canvas.save()
            // Orbits pass BEHIND the book and S badge, never over their fixed artwork.
            canvas.clipRect(280f, 260f, 565f, 538f, Region.Op.DIFFERENCE)
            canvas.clipRect(480f, 240f, 585f, 340f, Region.Op.DIFFERENCE)
            trail(canvas, 0, p)
            trail(canvas, 1, p + .37f)
            canvas.restoreToCount(orbitSave)
            val frameSave = canvas.save()
            canvas.clipRect(480f, 240f, 585f, 340f, Region.Op.DIFFERENCE)
            trail(canvas, 2, p + .15f)
            canvas.restoreToCount(frameSave)
            trail(canvas, 3, p)
            trail(canvas, 3, p + .5f)
            // Move the ORIGINAL lower ribbon pixels; logos, all labels and credit are above this mesh.
            for (row in 0..rows) for (col in 0..cols) {
                val u = col.toFloat() / cols
                val v = row.toFloat() / rows
                val index = (row * (cols + 1) + col) * 2
                vertices[index] = u * WELCOME_REFERENCE_WIDTH
                vertices[index + 1] = waveTop + v * wave.height + welcomeWaveOffset(u, v, p)
            }
            val waveSave = canvas.save()
            canvas.clipRect(0f, waveTop.toFloat(), WELCOME_REFERENCE_WIDTH, WELCOME_REFERENCE_HEIGHT)
            canvas.drawBitmapMesh(wave, cols, rows, vertices, 0, null, 0, imagePaint)
            canvas.restoreToCount(waveSave)
            // Traveling sparkle on the ribbon, rather than blinking at one fixed point.
            val x = 421f + 290f * sin(2f * PI.toFloat() * p)
            val y = 1662f + 28f * (1f - ((x - 421f) / 360f) * ((x - 421f) / 360f))
            glow(canvas, x, y, 30f, 180)
        } finally { canvas.restoreToCount(save) }
    }
}
