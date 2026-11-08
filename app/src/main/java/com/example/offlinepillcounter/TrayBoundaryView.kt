package com.example.offlinepillcounter

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.min

class TrayBoundaryView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99000000.toInt()
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(38, 210, 156)
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private var imageWidth = 0
    private var imageHeight = 0
    private var boundary = ImageRegion(0.05f, 0.05f, 0.95f, 0.95f)
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var originalBoundary = boundary
    private var activeEdges = 0
    private var adjustable = true
    private var showOutsideShade = true

    val region: ImageRegion
        get() = boundary

    fun setImageSize(
        width: Int,
        height: Int,
        initialRegion: ImageRegion = ImageRegion(0.05f, 0.05f, 0.95f, 0.95f)
    ) {
        imageWidth = width
        imageHeight = height
        boundary = initialRegion
        invalidate()
    }

    fun setAdjustable(enabled: Boolean) {
        adjustable = enabled
        isClickable = enabled
        invalidate()
    }

    fun setShowOutsideShade(enabled: Boolean) {
        showOutsideShade = enabled
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (imageWidth <= 0 || imageHeight <= 0) return

        val imageRect = imageRect()
        val rect = boundaryRect(imageRect)
        if (showOutsideShade) {
            canvas.drawRect(imageRect.left, imageRect.top, imageRect.right, rect.top, shadePaint)
            canvas.drawRect(imageRect.left, rect.bottom, imageRect.right, imageRect.bottom, shadePaint)
            canvas.drawRect(imageRect.left, rect.top, rect.left, rect.bottom, shadePaint)
            canvas.drawRect(rect.right, rect.top, imageRect.right, rect.bottom, shadePaint)
        }
        canvas.drawRect(rect, borderPaint)

        if (adjustable) {
            val radius = 8f * resources.displayMetrics.density
            canvas.drawCircle(rect.left, rect.top, radius, handlePaint)
            canvas.drawCircle(rect.right, rect.top, radius, handlePaint)
            canvas.drawCircle(rect.left, rect.bottom, radius, handlePaint)
            canvas.drawCircle(rect.right, rect.bottom, radius, handlePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!adjustable || imageWidth <= 0 || imageHeight <= 0) return false
        val imageRect = imageRect()
        val imageX = ((event.x - imageRect.left) / imageRect.width()).coerceIn(0f, 1f)
        val imageY = ((event.y - imageRect.top) / imageRect.height()).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeEdges = edgesAt(event.x, event.y, boundaryRect(imageRect))
                if (activeEdges == 0) return false
                dragStartX = imageX
                dragStartY = imageY
                originalBoundary = boundary
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                updateBoundary(imageX - dragStartX, imageY - dragStartY)
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }

    private fun edgesAt(x: Float, y: Float, rect: RectF): Int {
        val hitRadius = 28f * resources.displayMetrics.density
        val nearLeft = abs(x - rect.left) <= hitRadius
        val nearRight = abs(x - rect.right) <= hitRadius
        val nearTop = abs(y - rect.top) <= hitRadius
        val nearBottom = abs(y - rect.bottom) <= hitRadius
        var edges = 0
        if (nearLeft && y >= rect.top - hitRadius && y <= rect.bottom + hitRadius) {
            edges = edges or LEFT
        }
        if (nearRight && y >= rect.top - hitRadius && y <= rect.bottom + hitRadius) {
            edges = edges or RIGHT
        }
        if (nearTop && x >= rect.left - hitRadius && x <= rect.right + hitRadius) {
            edges = edges or TOP
        }
        if (nearBottom && x >= rect.left - hitRadius && x <= rect.right + hitRadius) {
            edges = edges or BOTTOM
        }
        if (edges != 0) return edges
        return if (rect.contains(x, y)) MOVE else 0
    }

    private fun updateBoundary(deltaX: Float, deltaY: Float) {
        val minSize = 0.12f
        var left = originalBoundary.left
        var top = originalBoundary.top
        var right = originalBoundary.right
        var bottom = originalBoundary.bottom

        if (activeEdges == MOVE) {
            val width = right - left
            val height = bottom - top
            left = (left + deltaX).coerceIn(0f, 1f - width)
            top = (top + deltaY).coerceIn(0f, 1f - height)
            right = left + width
            bottom = top + height
        } else {
            if (activeEdges and LEFT != 0) {
                left = (left + deltaX).coerceIn(0f, right - minSize)
            }
            if (activeEdges and RIGHT != 0) {
                right = (right + deltaX).coerceIn(left + minSize, 1f)
            }
            if (activeEdges and TOP != 0) {
                top = (top + deltaY).coerceIn(0f, bottom - minSize)
            }
            if (activeEdges and BOTTOM != 0) {
                bottom = (bottom + deltaY).coerceIn(top + minSize, 1f)
            }
        }
        boundary = ImageRegion(left, top, right, bottom)
    }

    private fun imageRect(): RectF {
        val scale = min(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
        val displayWidth = imageWidth * scale
        val displayHeight = imageHeight * scale
        val left = (width - displayWidth) / 2f
        val top = (height - displayHeight) / 2f
        return RectF(left, top, left + displayWidth, top + displayHeight)
    }

    private fun boundaryRect(imageRect: RectF): RectF = RectF(
        imageRect.left + boundary.left * imageRect.width(),
        imageRect.top + boundary.top * imageRect.height(),
        imageRect.left + boundary.right * imageRect.width(),
        imageRect.top + boundary.bottom * imageRect.height()
    )

    companion object {
        private const val LEFT = 1
        private const val TOP = 1 shl 1
        private const val RIGHT = 1 shl 2
        private const val BOTTOM = 1 shl 3
        private const val MOVE = 1 shl 4
    }
}
