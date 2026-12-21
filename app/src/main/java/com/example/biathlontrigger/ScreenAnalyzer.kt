package com.example.biathlontrigger

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.hypot

object ScreenAnalyzer {

    data class TargetSlot(
        val index: Int,
        val cx: Float,
        val cy: Float,
        val isOpen: Boolean
    )

    data class ShootingState(
        val isShooting: Boolean,
        val targets: List<TargetSlot> = emptyList(),
        val aimX: Float = 0f,
        val aimY: Float = 0f,
        val hasYellowHint: Boolean = false,
        val allCleared: Boolean = false
    )

    fun ringScore(bitmap: Bitmap, cxRatio: Float, cyRatio: Float, cfg: GameConfig): Float {
        val w = bitmap.width
        val h = bitmap.height
        val cx = (w * cxRatio).toInt()
        val cy = (h * cyRatio).toInt()
        val radius = (minOf(w, h) * cfg.ringRadiusRatio).toInt().coerceAtLeast(12)

        val x0 = (cx - radius - 8).coerceAtLeast(0)
        val x1 = (cx + radius + 8).coerceAtMost(w - 1)
        val y0 = (cy - radius - 8).coerceAtLeast(0)
        val y1 = (cy + radius + 8).coerceAtMost(h - 1)

        var sum = 0f
        var count = 0
        for (y in y0..y1 step 3) {
            for (x in x0..x1 step 3) {
                val dist = hypot((x - cx).toDouble(), (y - cy).toDouble())
                if (dist in (radius - 10.0)..(radius + 6.0)) {
                    val px = bitmap.getPixel(x, y)
                    val r = Color.red(px)
                    val g = Color.green(px)
                    sum += (g - 0.55f * r)
                    count++
                }
            }
        }
        return if (count == 0) 0f else sum / count
    }

    fun analyzeShooting(bitmap: Bitmap, cfg: GameConfig): ShootingState {
        val w = bitmap.width
        val h = bitmap.height

        val tx0 = (w * cfg.targetsLeftRatio).toInt()
        val tx1 = (w * cfg.targetsRightRatio).toInt()
        val ty0 = (h * cfg.targetsTopRatio).toInt()
        val ty1 = (h * cfg.targetsBottomRatio).toInt()
        val barW = (tx1 - tx0).coerceAtLeast(5)
        val targetCy = (ty0 + ty1) * 0.5f

        var lumaSum = 0f
        var lumaSq = 0f
        var n = 0
        for (y in ty0..ty1 step 5) {
            for (x in tx0..tx1 step 6) {
                val px = bitmap.getPixel(x, y)
                val lum = 0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)
                lumaSum += lum
                lumaSq += lum * lum
                n++
            }
        }
        if (n == 0) return ShootingState(false)
        val mean = lumaSum / n
        val variance = (lumaSq / n - mean * mean).coerceAtLeast(0f)
        if (variance < 800f) return ShootingState(false)

        val slotW = barW / 5f
        val targets = mutableListOf<TargetSlot>()
        for (i in 0 until 5) {
            val sx0 = (tx0 + i * slotW).toInt()
            val sx1 = (tx0 + (i + 1) * slotW).toInt().coerceAtMost(w - 1)
            val sCx = (sx0 + sx1) * 0.5f

            var dark = 0
            var total = 0
            val padX = ((sx1 - sx0) * 0.2f).toInt()
            val padY = ((ty1 - ty0) * 0.2f).toInt()
            for (y in (ty0 + padY)..(ty1 - padY) step 3) {
                for (x in (sx0 + padX)..(sx1 - padX) step 3) {
                    val px = bitmap.getPixel(x, y)
                    val lum = 0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)
                    if (lum < 90f) dark++
                    total++
                }
            }
            val darkRatio = if (total > 0) dark.toFloat() / total else 0f
            val isOpen = darkRatio > 0.30f
            targets.add(TargetSlot(i, sCx, targetCy, isOpen))
        }

        val firstOpen = targets.firstOrNull { it.isOpen }
            ?: return ShootingState(isShooting = true, targets = targets, allCleared = true)

        val hx0 = (w * 0.18f).toInt()
        val hx1 = (w * 0.82f).toInt()
        val hy0 = (h * 0.30f).toInt()
        val hy1 = (h * 0.68f).toInt()

        var yellowSumX = 0.0
        var yellowSumY = 0.0
        var yellowWeight = 0.0

        for (y in hy0..hy1 step 3) {
            for (x in hx0..hx1 step 3) {
                val px = bitmap.getPixel(x, y)
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                if (r > 190 && g > 165 && b < 95 && (r - b) > 100) {
                    val weight = ((r + g) - 2 * b).toDouble()
                    yellowSumX += x * weight
                    yellowSumY += y * weight
                    yellowWeight += weight
                }
            }
        }

        return if (yellowWeight > 1500.0) {
            ShootingState(
                isShooting = true,
                targets = targets,
                aimX = (yellowSumX / yellowWeight).toFloat(),
                aimY = (yellowSumY / yellowWeight).toFloat(),
                hasYellowHint = true
            )
        } else {
            ShootingState(
                isShooting = true,
                targets = targets,
                aimX = firstOpen.cx,
                aimY = firstOpen.cy,
                hasYellowHint = false
            )
        }
    }
}
