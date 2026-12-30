package com.wattscharge.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build

enum class IconLayout {
    UNIT_BOTTOM,
    UNIT_TOP,
    UNIT_RIGHT,
    UNIT_LEFT
}

/**
 * Renders a high-contrast, edge-to-edge monochrome status-bar icon displaying "N" and "w"
 * maximized for legibility inside Android's 24dp status bar slot.
 */
class WattsIconGenerator {

    private var lastWatts: Int = -1
    private var lastLayout: IconLayout? = null
    private var cachedIcon: Icon? = null

    private val numberTypeface: Typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Typeface.create(Typeface.create("sans-serif-condensed", Typeface.BOLD), 800, false)
    } else {
        Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

    private val unitTypeface: Typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Typeface.create(Typeface.SANS_SERIF, 800, false)
    } else {
        Typeface.DEFAULT_BOLD
    }

    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = Color.WHITE
        typeface = numberTypeface
    }

    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = Color.WHITE
        typeface = unitTypeface
    }

    private val numberBounds = Rect()
    private val unitBounds = Rect()

    fun getIconForWatts(watts: Int, layout: IconLayout = IconLayout.UNIT_BOTTOM): Icon {
        val safeWatts = watts.coerceIn(0, 999)
        if (safeWatts == lastWatts && layout == lastLayout && cachedIcon != null) {
            return cachedIcon!!
        }

        val bitmap = renderBitmap(safeWatts, layout)
        val icon = Icon.createWithBitmap(bitmap)
        lastWatts = safeWatts
        lastLayout = layout
        cachedIcon = icon
        return icon
    }

    fun renderBitmap(watts: Int, layout: IconLayout = IconLayout.UNIT_BOTTOM): Bitmap {
        val size = ICON_SIZE_PX
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val numberText = watts.coerceIn(0, 999).toString()

        when (layout) {
            IconLayout.UNIT_BOTTOM -> drawStacked(canvas, size, numberText, unitOnTop = false)
            IconLayout.UNIT_TOP -> drawStacked(canvas, size, numberText, unitOnTop = true)
            IconLayout.UNIT_RIGHT -> drawHorizontal(canvas, size, numberText, unitOnLeft = false)
            IconLayout.UNIT_LEFT -> drawHorizontal(canvas, size, numberText, unitOnLeft = true)
        }

        return bitmap
    }

    private fun drawStacked(canvas: Canvas, size: Int, numberText: String, unitOnTop: Boolean) {
        numberPaint.textAlign = Paint.Align.CENTER
        unitPaint.textAlign = Paint.Align.CENTER
        numberPaint.textScaleX = 1.0f
        unitPaint.textScaleX = 1.0f

        val maxWidth = size - (EDGE_PADDING * 2f)

        // Size the number so its actual inked height fills ~66% of the icon canvas
        fitPaintToHeight(numberPaint, numberText, targetHeightPx = size * 0.66f, outBounds = numberBounds)
        if (numberBounds.width() > maxWidth) {
            numberPaint.textScaleX = maxWidth / numberBounds.width().toFloat()
            numberPaint.getTextBounds(numberText, 0, numberText.length, numberBounds)
        }

        // Size "w" compactly (~24% of icon height) so the digits stay large and dominant
        fitPaintToHeight(unitPaint, UNIT_TEXT, targetHeightPx = size * 0.24f, outBounds = unitBounds)

        val gap = 4f
        val totalHeight = numberBounds.height() + gap + unitBounds.height()
        val startY = (size - totalHeight) / 2f

        if (unitOnTop) {
            val unitTopY = startY
            val unitBaseline = unitTopY - unitBounds.top
            val numberTopY = unitTopY + unitBounds.height() + gap
            val numberBaseline = numberTopY - numberBounds.top

            canvas.drawText(UNIT_TEXT, size / 2f, unitBaseline, unitPaint)
            canvas.drawText(numberText, size / 2f, numberBaseline, numberPaint)
        } else {
            val numberTopY = startY
            val numberBaseline = numberTopY - numberBounds.top
            val unitTopY = numberTopY + numberBounds.height() + gap
            val unitBaseline = unitTopY - unitBounds.top

            canvas.drawText(numberText, size / 2f, numberBaseline, numberPaint)
            canvas.drawText(UNIT_TEXT, size / 2f, unitBaseline, unitPaint)
        }
    }

    private fun drawHorizontal(canvas: Canvas, size: Int, numberText: String, unitOnLeft: Boolean) {
        numberPaint.textAlign = Paint.Align.LEFT
        unitPaint.textAlign = Paint.Align.LEFT
        numberPaint.textScaleX = 1.0f
        unitPaint.textScaleX = 1.0f

        val maxWidth = size - (EDGE_PADDING * 2f)

        // Maximize vertical digit height (~78% of canvas) while keeping "w" legible beside it
        val targetNumberHeight = when (numberText.length) {
            1 -> size * 0.80f
            2 -> size * 0.76f
            else -> size * 0.68f
        }
        val targetUnitHeight = size * 0.34f

        fitPaintToHeight(numberPaint, numberText, targetNumberHeight, numberBounds)
        fitPaintToHeight(unitPaint, UNIT_TEXT, targetUnitHeight, unitBounds)

        val gap = if (numberText.length >= 3) 2f else 3f
        val rawTotalWidth = numberBounds.width() + gap + unitBounds.width()

        if (rawTotalWidth > maxWidth) {
            val scaleX = (maxWidth - gap) / (numberBounds.width() + unitBounds.width()).toFloat()
            numberPaint.textScaleX = scaleX.coerceAtLeast(0.55f)
            unitPaint.textScaleX = scaleX.coerceAtLeast(0.60f)
            numberPaint.getTextBounds(numberText, 0, numberText.length, numberBounds)
            unitPaint.getTextBounds(UNIT_TEXT, 0, UNIT_TEXT.length, unitBounds)
        }

        val totalWidth = numberBounds.width() + gap + unitBounds.width()
        val startX = (size - totalWidth) / 2f

        // Vertically center the digits and align "w" cleanly on the same baseline
        val numberBaseline = (size / 2f) - numberBounds.exactCenterY()
        val unitBaseline = numberBaseline

        if (unitOnLeft) {
            val unitDrawX = startX - unitBounds.left
            val numberDrawX = startX + unitBounds.width() + gap - numberBounds.left
            canvas.drawText(UNIT_TEXT, unitDrawX, unitBaseline, unitPaint)
            canvas.drawText(numberText, numberDrawX, numberBaseline, numberPaint)
        } else {
            val numberDrawX = startX - numberBounds.left
            val unitDrawX = startX + numberBounds.width() + gap - unitBounds.left
            canvas.drawText(numberText, numberDrawX, numberBaseline, numberPaint)
            canvas.drawText(UNIT_TEXT, unitDrawX, unitBaseline, unitPaint)
        }
    }

    /**
     * Scales [paint]'s textSize so the actual inked bounding-box height of [text]
     * matches [targetHeightPx] accurately, eliminating wasted font ascent/descent padding.
     */
    private fun fitPaintToHeight(paint: Paint, text: String, targetHeightPx: Float, outBounds: Rect) {
        val probeSize = 100f
        paint.textSize = probeSize
        paint.getTextBounds(text, 0, text.length, outBounds)
        val measuredHeight = outBounds.height().coerceAtLeast(1)
        paint.textSize = probeSize * (targetHeightPx / measuredHeight)
        paint.getTextBounds(text, 0, text.length, outBounds)
    }

    companion object {
        private const val ICON_SIZE_PX = 96
        private const val EDGE_PADDING = 2f
        private const val UNIT_TEXT = "w"
    }
}
