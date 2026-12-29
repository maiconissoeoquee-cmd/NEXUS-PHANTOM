package com.nexus.phantom

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.BlurMaskFilter
import android.view.View
import kotlin.math.max

class FaceMaskOverlay(context: Context) : View(context) {
    private var faceRect: RectF? = null
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(235, 34, 48)
        style = Paint.Style.STROKE
        strokeWidth = dp(2.2f)
    }
    private val redGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 28, 48)
        style = Paint.Style.FILL
        maskFilter = BlurMaskFilter(dp(10f), BlurMaskFilter.Blur.NORMAL)
    }
    private val redEye = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 45, 58)
        style = Paint.Style.FILL
    }
    private val detail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(145, 18, 30)
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = dp(12f)
        textAlign = Paint.Align.CENTER
        alpha = 190
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        isClickable = false
    }

    fun updateFace(face: Rect, sourceWidth: Int, sourceHeight: Int, mirrored: Boolean) {
        if (width <= 0 || height <= 0 || sourceWidth <= 0 || sourceHeight <= 0) return

        val scale = max(width.toFloat() / sourceWidth, height.toFloat() / sourceHeight)
        val offsetX = (width - sourceWidth * scale) / 2f
        val offsetY = (height - sourceHeight * scale) / 2f

        var left = face.left * scale + offsetX
        var right = face.right * scale + offsetX
        val top = face.top * scale + offsetY
        val bottom = face.bottom * scale + offsetY

        if (mirrored) {
            val mirroredLeft = width - right
            val mirroredRight = width - left
            left = mirroredLeft
            right = mirroredRight
        }

        val marginX = (right - left) * 0.07f
        val marginTop = (bottom - top) * 0.035f
        val target = RectF(left - marginX, top - marginTop, right + marginX, bottom + marginTop)
        val previous = faceRect
        if (previous == null) {
            faceRect = target
        } else {
            val smoothing = 0.58f
            faceRect = RectF(
                previous.left + (target.left - previous.left) * smoothing,
                previous.top + (target.top - previous.top) * smoothing,
                previous.right + (target.right - previous.right) * smoothing,
                previous.bottom + (target.bottom - previous.bottom) * smoothing
            )
        }
        postInvalidateOnAnimation()
    }

    fun clearFace() {
        faceRect = null
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val face = faceRect
        if (face == null || face.width() < dp(70f) || face.height() < dp(90f)) {
            textPaint.alpha = 180
            canvas.drawText("POSICIONE O ROSTO NA CÂMERA", width / 2f, height / 2f, textPaint)
            return
        }

        val w = face.width()
        val h = face.height()
        val l = face.left
        val t = face.top
        val r = face.right
        val b = face.bottom

        val mask = Path().apply {
            moveTo(l + w * 0.18f, t)
            lineTo(r - w * 0.18f, t)
            lineTo(r, t + h * 0.16f)
            lineTo(r - w * 0.035f, t + h * 0.84f)
            lineTo(l + w * 0.5f, b)
            lineTo(l + w * 0.035f, t + h * 0.84f)
            lineTo(l, t + h * 0.16f)
            close()
        }

        plate.shader = LinearGradient(
            l, t, r, b,
            intArrayOf(Color.rgb(15, 18, 23), Color.rgb(3, 5, 8), Color.rgb(22, 8, 13)),
            null,
            Shader.TileMode.CLAMP
        )
        plate.style = Paint.Style.FILL
        canvas.drawPath(mask, plate)
        plate.shader = null

        edge.strokeWidth = dp(2.2f)
        canvas.drawPath(mask, edge)

        // Red optical slits that read as mask lenses rather than exposed eyes.
        val eyeY = t + h * 0.35f
        val eyeHeight = h * 0.045f
        val eyeLeftA = RectF(l + w * 0.20f, eyeY, l + w * 0.45f, eyeY + eyeHeight)
        val eyeRightA = RectF(l + w * 0.55f, eyeY, l + w * 0.80f, eyeY + eyeHeight)
        canvas.drawRoundRect(eyeLeftA, eyeHeight, eyeHeight, redGlow)
        canvas.drawRoundRect(eyeRightA, eyeHeight, eyeHeight, redGlow)
        canvas.drawRoundRect(eyeLeftA, eyeHeight, eyeHeight, redEye)
        canvas.drawRoundRect(eyeRightA, eyeHeight, eyeHeight, redEye)

        // Brow and cheek circuits.
        val centerX = face.centerX()
        val brow = Path().apply {
            moveTo(l + w * 0.12f, t + h * 0.25f)
            lineTo(centerX, t + h * 0.19f)
            lineTo(r - w * 0.12f, t + h * 0.25f)
        }
        canvas.drawPath(brow, detail)
        canvas.drawLine(l + w * 0.11f, t + h * 0.57f, l + w * 0.31f, t + h * 0.62f, detail)
        canvas.drawLine(r - w * 0.11f, t + h * 0.57f, r - w * 0.31f, t + h * 0.62f, detail)

        // Central respirator and horizontal vents.
        val ventTop = t + h * 0.70f
        val ventBottom = t + h * 0.82f
        val vent = RectF(l + w * 0.34f, ventTop, r - w * 0.34f, ventBottom)
        canvas.drawRoundRect(vent, dp(5f), dp(5f), detail)
        for (i in 0..2) {
            val y = ventTop + (i + 1) * (ventBottom - ventTop) / 4f
            canvas.drawLine(l + w * 0.39f, y, r - w * 0.39f, y, detail)
        }

        // Small illuminated side markers.
        val markerY = t + h * 0.53f
        canvas.drawCircle(l + w * 0.095f, markerY, dp(2.6f), redEye)
        canvas.drawCircle(r - w * 0.095f, markerY, dp(2.6f), redEye)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
