package com.openminis.app.accessibility

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect

/**
 * Set-of-Mark 标注：把每个可操作节点的序号画到截图上。
 *
 * 纯文字模型看无障碍树的 JSON，视觉模型看这张带编号的图；两条通道指向同一批
 * 节点（序号 → nodeId），所以模型说「点 7 号」，CLI 就能落到具体节点上。
 */
object SomOverlay {

    data class Item(
        val index: Int,
        val label: String,
        val bounds: Rect,
        val nodeId: String,
        val kind: String,
    )

    private const val BADGE_COLOR = "#E53935"

    fun render(src: Bitmap, items: List<Item>, ringTargets: Boolean = true): Bitmap {
        val out = if (src.isMutable && src.config == Bitmap.Config.ARGB_8888) src
        else src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(BADGE_COLOR)
            style = Paint.Style.FILL
        }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(140, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
            isSubpixelText = true
        }
        val w = out.width
        val h = out.height
        for (item in items) {
            val r = Rect(item.bounds)
            if (!r.intersect(0, 0, w, h)) continue
            if (r.width() <= 0 || r.height() <= 0) continue
            if (ringTargets) canvas.drawRect(r, ring)
            val pad = if (item.index >= 100) 15f else 12f
            val cx = (r.left + pad).coerceAtMost((w - pad).toFloat())
            val cy = (r.top + pad).coerceAtMost((h - pad).toFloat())
            canvas.drawCircle(cx, cy, pad, fill)
            text.textSize = if (item.index >= 100) 15f else 18f
            canvas.drawText(item.index.toString(), cx, cy + text.textSize / 3f, text)
        }
        return out
    }
}
