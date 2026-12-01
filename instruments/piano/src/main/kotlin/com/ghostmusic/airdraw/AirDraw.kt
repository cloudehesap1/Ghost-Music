package com.ghostmusic.airdraw

import com.ghostmusic.handtracking.HandFrame
import com.ghostmusic.handtracking.TrackedHand
import com.ghostmusic.piano.HandSideAssigner
import com.ghostmusic.piano.OneEuroFilter
import com.ghostmusic.settings.HandMode
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.hypot

/** Kalem türleri (üst çubuk). */
enum class Brush(val label: String) { PEN("Kalem"), BRUSH("Fırça"), NEON("Neon"), SPRAY("Sprey"), ERASER("Silgi") }

/** Üst çubuktaki öğeler: kalemler + 3D anahtarı + işlemler. */
enum class ToolItem(val label: String) {
    PEN("Kalem"), BRUSH("Fırça"), NEON("Neon"), SPRAY("Sprey"), ERASER("Silgi"), THREE_D("3D"), UNDO("Geri al"), CLEAR("Temizle");

    val brush: Brush? get() = when (this) {
        PEN -> Brush.PEN
        BRUSH -> Brush.BRUSH
        NEON -> Brush.NEON
        SPRAY -> Brush.SPRAY
        ERASER -> Brush.ERASER
        else -> null
    }
}

object Palette {
    /** ARGB renkler (alt çubuk). */
    val COLORS = intArrayOf(
        0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFD60A.toInt(),
        0xFF34C759.toInt(), 0xFF38E8FF.toInt(), 0xFF0A84FF.toInt(), 0xFFAF52DE.toInt(), 0xFFFF4FD8.toInt(),
    )
}

/**
 * Ekran yerleşimi (görünüm koordinatları 0..1). Üst çubuk ve alt palet; hem çizim hem isabet testi bunu kullanır.
 */
object DrawLayout {
    const val TOOL_TOP = 0.085f
    const val TOOL_BOTTOM = 0.145f
    const val PALETTE_TOP = 0.875f
    const val PALETTE_BOTTOM = 0.945f
    const val SIDE = 0.02f

    fun toolRect(i: Int, out: FloatArray) = cell(i, ToolItem.entries.size, TOOL_TOP, TOOL_BOTTOM, out)
    fun colorRect(i: Int, out: FloatArray) = cell(i, Palette.COLORS.size, PALETTE_TOP, PALETTE_BOTTOM, out)

    private fun cell(i: Int, n: Int, top: Float, bottom: Float, out: FloatArray) {
        val w = (1f - 2 * SIDE) / n
        out[0] = SIDE + i * w + w * 0.06f
        out[1] = top
        out[2] = SIDE + (i + 1) * w - w * 0.06f
        out[3] = bottom
    }

    fun inBars(y: Float) = y < TOOL_BOTTOM + 0.01f || y > PALETTE_TOP - 0.01f
}

/** Görüntü (0..1) -> görünüm (0..1) dönüşümü: ekrandaki kamera görüntüsü ortadan kırpılarak sığdırılır. */
data class ViewMapping(val imageW: Int, val imageH: Int, val viewW: Int, val viewH: Int) {
    private val scale = maxOf(viewW.toFloat() / imageW, viewH.toFloat() / imageH)
    private val offX = (viewW - imageW * scale) / 2f
    private val offY = (viewH - imageH * scale) / 2f
    fun x(nx: Float) = (offX + nx * imageW * scale) / viewW
    fun y(ny: Float) = (offY + ny * imageH * scale) / viewH
    val aspect: Float get() = viewW.toFloat() / viewH.coerceAtLeast(1)
}

/**
 * Bir çizgi. [pts]: (x, y, z) üçlüleri — x, y görünüm koordinatı 0..1; z derinlik −1 (uzak) … +1 (yakın), 2B çizgide 0.
 * Bitmiş çizgiler değişmezdir (ekran iş parçacığı güvenle okur).
 */
class Stroke(val brush: Brush, val color: Int, val threeD: Boolean, val pts: FloatArray, val count: Int, val seed: Int)

class DrawVisual(
    val strokes: List<Stroke>,
    val active: List<Stroke>,
    val brush: Brush,
    val color: Int,
    val threeD: Boolean,
    /** el başına kalem imleci (x, y, basılı mı 1/0) — görünüm koordinatı */
    val cursors: List<FloatArray>,
    /** serçe ucu imleçleri (x, y) */
    val pinkies: List<FloatArray>,
    /** bekleme ilerlemesi: hangi öğe (araç: 0.., renk: 100+i), 0..1 */
    val hoverItem: Int,
    val hoverProgress: Float,
    val hands: List<TrackedHand>,
)

/**
 * Havada çizim:
 *  - Baş + işaret parmağı birleşince (tutma) parmak uçlarının buluştuğu noktadan çizer; bırakınca kalem kalkar.
 *  - Serçe parmağı ucu alttaki bir rengin veya üstteki bir aracın üzerinde [DWELL_NS] kadar durursa seçilir.
 *  - Silgi: kalem gibi kullanılır; dokunduğu çizgi parçalarını siler.
 *  - 3D: yeni çizgiler derinlik taşır (el kameraya yaklaştıkça öne gelir) ve boru gibi gölgelendirilir.
 * Yalnızca el takip sonuç iş parçacığından çağrılır ([mapping] ekran iş parçacığından güncellenir).
 */
class AirDrawController {
    companion object {
        const val PINCH_ON = 0.35f
        const val PINCH_OFF = 0.55f
        const val DWELL_NS = 350_000_000L
        const val MIN_STEP = 0.004f
        const val ERASER_RADIUS = 0.035f
        const val MAX_POINTS = 30_000
        /** Avuç genişliği (görünüm genişliği oranı) bu değerdeyken derinlik 0. */
        const val PALM_MID = 0.16f
        const val PALM_RANGE = 0.08f

        fun pinchRatio(img: FloatArray, aspect: Float): Float {
            val w = hypot((img[5 * 2] - img[17 * 2]) * aspect, img[5 * 2 + 1] - img[17 * 2 + 1])
            val l = hypot((img[0] - img[9 * 2]) * aspect, img[1] - img[9 * 2 + 1])
            val ref = maxOf(w, 0.5f * l)
            if (ref < 1e-4f) return 99f
            return hypot((img[4 * 2] - img[8 * 2]) * aspect, img[4 * 2 + 1] - img[8 * 2 + 1]) / ref
        }
    }

    @Volatile var mapping: ViewMapping? = null
    val visual = AtomicReference<DrawVisual?>(null)

    private val assigner = HandSideAssigner()
    private val strokes = ArrayList<Stroke>()
    private var brush = Brush.PEN
    private var color = Palette.COLORS[6]
    private var threeD = false
    private var seed = 1
    private val pinched = BooleanArray(2)
    private val current = arrayOfNulls<Builder>(2)
    private val fx = Array(2) { OneEuroFilter(1.5f, 6f, 1f) }
    private val fy = Array(2) { OneEuroFilter(1.5f, 6f, 1f) }
    private val fz = Array(2) { OneEuroFilter(1.0f, 2f, 1f) }
    private var hoverItem = -1
    private var hoverStart = 0L
    private var hoverDone = false
    @Volatile private var pendingAction: ToolItem? = null

    private class Builder(val brush: Brush, val color: Int, val threeD: Boolean, val seed: Int) {
        var pts = FloatArray(3 * 64)
        var n = 0
        fun add(x: Float, y: Float, z: Float) {
            if (n * 3 + 3 > pts.size) pts = pts.copyOf(pts.size * 2)
            pts[n * 3] = x; pts[n * 3 + 1] = y; pts[n * 3 + 2] = z
            n++
        }
        fun lastX() = pts[(n - 1) * 3]
        fun lastY() = pts[(n - 1) * 3 + 1]
        fun build() = Stroke(brush, color, threeD, pts.copyOf(n * 3), n, seed)
    }

    /** Ekrandan (ör. bir düğmeyle) çağrılabilir. */
    fun requestAction(item: ToolItem) {
        pendingAction = item
    }

    fun process(frame: HandFrame) {
        val map = mapping ?: return
        val t = frame.captureNs
        val aspect = map.aspect
        pendingAction?.let { pendingAction = null; apply(it) }
        val slots = assigner.assign(frame.hands, HandMode.TWO_HANDS)
        val cursors = ArrayList<FloatArray>(2)
        val pinkies = ArrayList<FloatArray>(2)
        var hoverCandidate = -1
        for (s in 0..1) {
            val h = slots[s]
            if (h == null) {
                endStroke(s)
                pinched[s] = false
                fx[s].reset(); fy[s].reset(); fz[s].reset()
                continue
            }
            // görünüm koordinatına çevir
            val img = FloatArray(42)
            for (i in 0 until 21) {
                img[i * 2] = map.x(h.image[i * 2])
                img[i * 2 + 1] = map.y(h.image[i * 2 + 1])
            }
            val r = pinchRatio(img, aspect)
            pinched[s] = if (pinched[s]) r < PINCH_OFF else r < PINCH_ON
            val px = fx[s].filter((img[8] + img[16]) / 2f, t)
            val py = fy[s].filter((img[9] + img[17]) / 2f, t)
            val palmW = hypot((img[5 * 2] - img[17 * 2]), (img[5 * 2 + 1] - img[17 * 2 + 1]) / aspect)
            val pz = fz[s].filter(((palmW - PALM_MID) / PALM_RANGE).coerceIn(-1f, 1f), t)
            cursors.add(floatArrayOf(px, py, if (pinched[s]) 1f else 0f))
            // serçe ucu ile seçim
            val kx = img[40]
            val ky = img[41]
            pinkies.add(floatArrayOf(kx, ky))
            if (!pinched[s]) {
                val hit = hitTest(kx, ky)
                if (hit >= 0) hoverCandidate = hit
            }
            // çizim
            if (pinched[s]) {
                val b = current[s]
                if (b == null) {
                    if (!DrawLayout.inBars(py)) {
                        val nb = Builder(brush, color, threeD && brush != Brush.ERASER, seed++)
                        nb.add(px, py, if (nb.threeD) pz else 0f)
                        current[s] = nb
                        if (brush == Brush.ERASER) erase(px, py, aspect)
                    }
                } else if (hypot((px - b.lastX()) * aspect, py - b.lastY()) >= MIN_STEP) {
                    b.add(px, py, if (b.threeD) pz else 0f)
                    if (b.brush == Brush.ERASER) erase(px, py, aspect)
                }
            } else {
                endStroke(s)
            }
        }
        // bekleme ile seçim
        if (hoverCandidate != hoverItem) {
            hoverItem = hoverCandidate
            hoverStart = t
            hoverDone = false
        }
        var progress = 0f
        if (hoverItem >= 0 && !hoverDone) {
            progress = ((t - hoverStart).toFloat() / DWELL_NS).coerceIn(0f, 1f)
            if (t - hoverStart >= DWELL_NS) {
                hoverDone = true
                select(hoverItem)
            }
        } else if (hoverDone) {
            progress = 1f
        }
        val active = current.filterNotNull().filter { it.brush != Brush.ERASER && it.n > 0 }.map { it.build() }
        visual.set(DrawVisual(strokes.toList(), active, brush, color, threeD, cursors, pinkies, hoverItem, progress, frame.hands))
    }

    /** Araç: 0..7, renk: 100 + indeks; boşta −1. */
    private fun hitTest(x: Float, y: Float): Int {
        val r = FloatArray(4)
        for (i in ToolItem.entries.indices) {
            DrawLayout.toolRect(i, r)
            if (x in r[0]..r[2] && y in r[1]..r[3]) return i
        }
        for (i in Palette.COLORS.indices) {
            DrawLayout.colorRect(i, r)
            if (x in r[0]..r[2] && y in r[1]..r[3]) return 100 + i
        }
        return -1
    }

    private fun select(item: Int) {
        if (item >= 100) {
            color = Palette.COLORS[item - 100]
            if (brush == Brush.ERASER) brush = Brush.PEN
            return
        }
        apply(ToolItem.entries[item])
    }

    private fun apply(item: ToolItem) {
        when (item) {
            ToolItem.THREE_D -> threeD = !threeD
            ToolItem.UNDO -> if (strokes.isNotEmpty()) strokes.removeAt(strokes.size - 1)
            ToolItem.CLEAR -> strokes.clear()
            else -> brush = item.brush!!
        }
    }

    private fun endStroke(s: Int) {
        val b = current[s] ?: return
        current[s] = null
        if (b.brush == Brush.ERASER || b.n == 0) return
        strokes.add(b.build())
        // nokta sınırı: en eski çizgileri at
        var total = strokes.sumOf { it.count }
        while (total > MAX_POINTS && strokes.size > 1) total -= strokes.removeAt(0).count
    }

    /** Silgi çemberinin içindeki noktaları siler; çizgiyi gerekirse parçalara böler. */
    private fun erase(x: Float, y: Float, aspect: Float) {
        val out = ArrayList<Stroke>(strokes.size)
        var changed = false
        for (st in strokes) {
            var keepStart = -1
            var cut = false
            val parts = ArrayList<Stroke>()
            for (i in 0 until st.count) {
                val inside = hypot((st.pts[i * 3] - x) * aspect, st.pts[i * 3 + 1] - y) < ERASER_RADIUS
                if (inside) {
                    cut = true
                    if (keepStart >= 0) parts.add(slice(st, keepStart, i))
                    keepStart = -1
                } else if (keepStart < 0) {
                    keepStart = i
                }
            }
            if (!cut) {
                out.add(st)
                continue
            }
            changed = true
            if (keepStart >= 0) parts.add(slice(st, keepStart, st.count))
            out.addAll(parts.filter { it.count >= 2 || it.brush == Brush.SPRAY })
        }
        if (changed) {
            strokes.clear()
            strokes.addAll(out)
        }
    }

    private fun slice(st: Stroke, from: Int, to: Int) =
        Stroke(st.brush, st.color, st.threeD, st.pts.copyOfRange(from * 3, to * 3), to - from, st.seed + from)
}
