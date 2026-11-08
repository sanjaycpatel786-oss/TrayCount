package com.example.offlinepillcounter

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

class CountOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(0, 100, 60)
    }
    private var marks: List<PillMark> = emptyList()
    private var imageWidth = 0
    private var imageHeight = 0
    fun showMarks(newMarks: List<PillMark>, width: Int, height: Int) {
        marks = newMarks
        imageWidth = width
        imageHeight = height
        invalidate()
    }

    fun clearMarks() {
        marks = emptyList()
        imageWidth = 0
        imageHeight = 0
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (imageWidth <= 0 || imageHeight <= 0 || marks.isEmpty()) return

        val scale = min(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
        val leftOffset = (width - imageWidth * scale) / 2f
        val topOffset = (height - imageHeight * scale) / 2f
        val dotRadius = 2f * resources.displayMetrics.density
        for (mark in marks) {
            val centerX = leftOffset + mark.centerX * imageWidth * scale
            val centerY = topOffset + mark.centerY * imageHeight * scale
            canvas.drawCircle(centerX, centerY, dotRadius, dotPaint)
        }
    }

}
