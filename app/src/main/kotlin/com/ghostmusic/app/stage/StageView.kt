package com.ghostmusic.app.stage

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import com.ghostmusic.app.session.TrackingSession
import com.ghostmusic.handtracking.HandLandmarkIndex
import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.piano.PianoLayout
import com.ghostmusic.piano.PianoPlayer
import com.ghostmusic.piano.PianoVisualState
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Kamera görüntüsü + el iskeleti + parmak uçlarında nota halkaları + nota efektleri.
 * Kamera görüntüsü, el takibine verilen bitmap'in kendisidir (aynı koordinat sistemi → birebir hizalı).
 * onDraw sırasında nesne ayırmaz (efekt havuzu ve Paint'ler önceden oluşturulur).
 */
class StageView(context: Context) : View(context) {
    enum class Mode { PLAY, SKELETON }

    @Volatile var session: TrackingSession? = null
    @Volatile var player: PianoPlayer? = null
    @Volatile var showCamera = true
    @Volatile var effects = true
    @Volatile var mode = Mode.PLAY
    /** Kalibrasyonda vurgulanacak parmak (global kimlik) veya -1. */
    @Volatile var highlightFinger = -1

    private val density = resources.displayMetrics.density
    private val cyan = Color.rgb(56, 232, 255)
    private val magenta = Color.rgb(255, 79, 216)

    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint().apply { color = Color.argb(70, 0, 0, 0) }
    private val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * density; strokeCap = Paint.Cap.ROUND
    }
    private val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * density }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = 11f * density; isFakeBoldText = true
    }
    private val whiteKey = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blackKey = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(230, 10, 12, 20) }
    private val windowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f * density }
    private val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 22f * density }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4f * density; color = Color.YELLOW
    }

    private val src = Rect()
    private val dst = RectF()
    private val tmpRect = RectF()
    private var scale = 1f
    private var offX = 0f
    private var offY = 0f
    private var imgW = 1
    private var imgH = 1

    // efekt havuzu
    private val maxFx = 96
    private val fxX = FloatArray(maxFx)
    private val fxY = FloatArray(maxFx)
    private val fxVy = FloatArray(maxFx)
    private val fxLife = FloatArray(maxFx)
    private val fxColor = IntArray(maxFx)
    private val fxRing = BooleanArray(maxFx)
    private var lastPressCounts = IntArray(10)
    private var lastDrawNs = 0L
    private var animating = false

    init {
        keepScreenOn = true
    }

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val dt = if (lastDrawNs == 0L) 0.016f else ((now - lastDrawNs) / 1e9f).coerceIn(0f, 0.1f)
        lastDrawNs = now
        canvas.drawColor(Color.rgb(7, 9, 15))
        val s = session
        val pb = s?.converter?.latest?.get()
        if (pb != null && pb.tryRetain()) {
            try {
                layoutFor(pb.bitmap.width, pb.bitmap.height)
                if (showCamera) {
                    src.set(0, 0, pb.bitmap.width, pb.bitmap.height)
                    canvas.drawBitmap(pb.bitmap, src, dst, bmpPaint)
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
                }
            } finally {
                pb.release()
            }
        }
        val vs = player?.visual?.get()
        if (mode == Mode.PLAY && vs != null) {
            drawHands(canvas, vs)
            spawnEffects(vs)
        } else {
            drawSkeletonOnly(canvas)
        }
        if (effects) drawEffects(canvas, dt)
        if (animating) postInvalidateOnAnimation()
    }

    private fun layoutFor(bw: Int, bh: Int) {
        imgW = bw
        imgH = bh
        val w = width.toFloat()
        val h = height.toFloat()
        scale = maxOf(w / bw, h / bh)
        offX = (w - bw * scale) / 2f
        offY = (h - bh * scale) / 2f
        dst.set(offX, offY, offX + bw * scale, offY + bh * scale)
    }

    private fun sx(nx: Float) = offX + nx * imgW * scale
    private fun sy(ny: Float) = offY + ny * imgH * scale

    private fun drawSkeleton(canvas: Canvas, img: FloatArray, color: Int) {
        bonePaint.color = Color.argb(150, Color.red(color), Color.green(color), Color.blue(color))
        val c = HandLandmarkIndex.CONNECTIONS
        var i = 0
        while (i < c.size) {
            val a = c[i]
            val b = c[i + 1]
            canvas.drawLine(sx(img[a * 2]), sy(img[a * 2 + 1]), sx(img[b * 2]), sy(img[b * 2 + 1]), bonePaint)
            i += 2
        }
        jointPaint.color = Color.argb(200, 255, 255, 255)
        for (k in 0 until 21) canvas.drawCircle(sx(img[k * 2]), sy(img[k * 2 + 1]), 2.5f * density, jointPaint)
    }

    private fun drawSkeletonOnly(canvas: Canvas) {
        val f = session?.lastFrame?.get() ?: return
        for (h in f.hands) {
            val col = if (h.labelSide == HandSide.LEFT) magenta else cyan
            drawSkeleton(canvas, h.image, col)
            if (highlightFinger >= 0) {
                val side = if (highlightFinger < 5) HandSide.LEFT else HandSide.RIGHT
                if (h.labelSide == side) {
                    val tip = HandLandmarkIndex.TIPS[highlightFinger % 5]
                    val pulse = 14f + 6f * ((System.nanoTime() / 1_000_000L % 600L) / 600f)
                    canvas.drawCircle(sx(h.image[tip * 2]), sy(h.image[tip * 2 + 1]), pulse * density, highlightPaint)
                    animating = true
                }
            }
        }
    }

    /** Her parmak ucunda bir halka + nota adı. Parmak kapanınca halka dolar ve parlar. (Dikdörtgen/klavye yok.) */
    private fun drawHands(canvas: Canvas, vs: PianoVisualState) {
        for (hv in vs.hands) {
            hv ?: continue
            val col = if (hv.side == HandSide.LEFT) magenta else cyan
            val img = hv.image
            drawSkeleton(canvas, img, col)
            for (k in 0 until 5) {
                val tip = HandLandmarkIndex.TIPS[k]
                val tx = sx(img[tip * 2])
                val ty = sy(img[tip * 2 + 1])
                val pressed = hv.pressed[k]
                val r = 13f * density
                if (pressed) {
                    if (effects) {
                        glowPaint.color = Color.argb(90, Color.red(col), Color.green(col), Color.blue(col))
                        canvas.drawCircle(tx, ty, r * 1.9f, glowPaint)
                    }
                    keyFill.color = Color.argb(220, Color.red(col), Color.green(col), Color.blue(col))
                    canvas.drawCircle(tx, ty, r, keyFill)
                } else {
                    // kapanma oranı: halkanın içi eşiğe yaklaştıkça dolar
                    val fill = (hv.flex[k] / hv.onAngle[k].coerceAtLeast(1f)).coerceIn(0f, 1f)
                    keyFill.color = Color.argb((40 + 80 * fill).toInt(), Color.red(col), Color.green(col), Color.blue(col))
                    canvas.drawCircle(tx, ty, r * (0.35f + 0.65f * fill), keyFill)
                }
                keyStroke.color = Color.argb(if (pressed) 255 else 170, Color.red(col), Color.green(col), Color.blue(col))
                canvas.drawCircle(tx, ty, r, keyStroke)
                canvas.drawText(PianoLayout.NOTE_NAMES[hv.fingerMidi[k]], tx, ty - r - 5f * density, labelPaint)
            }
        }
    }

    private fun spawnEffects(vs: PianoVisualState) {
        for (f in 0 until 10) {
            val c = vs.pressCounts[f]
            if (c > lastPressCounts[f]) {
                val side = if (f < 5) 0 else 1
                val hv = vs.hands[side]
                if (hv != null && effects) {
                    val tip = HandLandmarkIndex.TIPS[f % 5]
                    val x = sx(hv.image[tip * 2])
                    val y = sy(hv.image[tip * 2 + 1])
                    val col = if (side == 0) magenta else cyan
                    addFx(x, y, 0f, col, ring = true)
                    addFx(x, y, -90f * density, col, ring = false)
                }
            }
            lastPressCounts[f] = c
        }
    }

    private fun addFx(x: Float, y: Float, vy: Float, color: Int, ring: Boolean) {
        var slot = -1
        var oldest = Float.MAX_VALUE
        for (i in 0 until maxFx) {
            if (fxLife[i] <= 0f) { slot = i; break }
            if (fxLife[i] < oldest) { oldest = fxLife[i]; slot = i }
        }
        fxX[slot] = x; fxY[slot] = y; fxVy[slot] = vy; fxLife[slot] = 1f; fxColor[slot] = color; fxRing[slot] = ring
        animating = true
    }

    private fun drawEffects(canvas: Canvas, dt: Float) {
        var any = false
        for (i in 0 until maxFx) {
            if (fxLife[i] <= 0f) continue
            any = true
            fxLife[i] -= dt * 1.6f
            if (fxLife[i] <= 0f) continue
            val a = (fxLife[i] * 255).toInt().coerceIn(0, 255)
            val col = fxColor[i]
            if (fxRing[i]) {
                ringPaint.color = Color.argb(a, Color.red(col), Color.green(col), Color.blue(col))
                canvas.drawCircle(fxX[i], fxY[i], (1f - fxLife[i]) * 46f * density + 6f * density, ringPaint)
            } else {
                fxY[i] += fxVy[i] * dt
                notePaint.color = Color.argb(a, Color.red(col), Color.green(col), Color.blue(col))
                canvas.drawText("♪", fxX[i], fxY[i], notePaint)
            }
        }
        animating = any || highlightFinger >= 0
    }
}
