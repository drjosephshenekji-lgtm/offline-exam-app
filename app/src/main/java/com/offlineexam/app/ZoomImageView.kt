package com.offlineexam.app

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.ColorDrawable
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView

/** An image you can pinch to zoom, drag, and double-tap to reset. */
class ZoomImageView(context: Context) : ImageView(context) {
    private val m = Matrix()
    private var scale = 1f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val f = d.scaleFactor
            val newScale = (scale * f).coerceIn(1f, 6f)
            val real = newScale / scale
            scale = newScale
            m.postScale(real, real, d.focusX, d.focusY)
            imageMatrix = m
            return true
        }
    })

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (scale > 1.01f) fit() else {
                scale = 2.5f
                m.postScale(2.5f, 2.5f, e.x, e.y)
                imageMatrix = m
            }
            return true
        }
    })

    init {
        scaleType = ScaleType.MATRIX
        setBackgroundColor(Color.BLACK)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit()
    }

    override fun setImageBitmap(bm: Bitmap?) {
        super.setImageBitmap(bm)
        fit()
    }

    private fun fit() {
        val d = drawable ?: return
        if (width == 0 || height == 0) return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        val s = minOf(width / dw, height / dh)
        m.reset()
        m.postScale(s, s)
        m.postTranslate((width - dw * s) / 2f, (height - dh * s) / 2f)
        scale = 1f
        imageMatrix = m
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaler.onTouchEvent(event)
        taps.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                dragging = true
            }
            MotionEvent.ACTION_POINTER_DOWN -> dragging = false
            MotionEvent.ACTION_MOVE -> if (dragging && !scaler.isInProgress && scale > 1.01f) {
                m.postTranslate(event.x - lastX, event.y - lastY)
                imageMatrix = m
                lastX = event.x
                lastY = event.y
            } else {
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }

    companion object {
        /**
         * Shows a picture full screen. [secure] blocks screenshots of it (exam pictures).
         * [onShown]/[onClosed] let the exam screen ignore the focus change this causes.
         */
        fun show(context: Context, bitmap: Bitmap, secure: Boolean, onShown: () -> Unit = {}, onClosed: () -> Unit = {}) {
            val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            if (secure) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            dialog.window?.setBackgroundDrawable(ColorDrawable(Color.BLACK))
            val root = FrameLayout(context)
            val img = ZoomImageView(context)
            img.setImageBitmap(bitmap)
            root.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            val close = TextView(context)
            close.text = "✕"
            close.textSize = 26f
            close.setTextColor(Color.WHITE)
            close.setPadding(context.dp(20), context.dp(14), context.dp(20), context.dp(14))
            close.setOnClickListener { dialog.dismiss() }
            val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.gravity = android.view.Gravity.TOP or android.view.Gravity.END
            root.addView(close, lp)
            val hint = TextView(context)
            hint.text = t("Pinch to zoom · double-tap to reset", "باعد إصبعيك للتكبير · انقر مرتين للعودة")
            hint.setTextColor(Color.parseColor("#BBBBBB"))
            hint.textSize = 13f
            hint.setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(16))
            val lp2 = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp2.gravity = android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
            root.addView(hint, lp2)
            dialog.setContentView(root)
            dialog.setOnDismissListener { onClosed() }
            onShown()
            dialog.show()
        }
    }
}
