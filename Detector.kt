package com.example.aim

import java.nio.ByteBuffer

object Cfg {
    // экран 2460x1080 как на твоих скринах. если у тебя другой, пересчитай все пиксельные значения пропорционально
    const val W = 2460
    const val H = 1080
    const val S = 2                        // во сколько раз уменьшаем кадр для скорости

    const val CX = 1229f                   // центр прицела
    const val CY = 540f

    // зона поиска: без миникарты и кнопок
    const val RX0 = 650
    const val RY0 = 200
    const val RX1 = 2200
    const val RY1 = 900

    const val MIN_AREA = 40                // минимум пикселей в треугольнике (в уменьшенном кадре)
    const val SMOOTH = 0.4f                // 0.3-0.5, больше будет дёргаться
    const val SENS_X = 1.0f                // калибруется
    const val SENS_Y = 1.0f                // калибруется, минус = инверсия
    const val MAX_STEP = 220f              // максимум пикселей за один свайп

    const val SWIPE_X = 1750f              // FILL: точка в зоне камеры, где нет кнопок
    const val SWIPE_Y = 750f
}

// FILL: если не ловит треугольник, возьми RGB пипеткой со скрина и поправь пороги
fun isRed(r: Int, g: Int, b: Int) = r > 190 && g < 95 && b < 95 && r - g > 110

// смещение от низа треугольника до головы, в пикселях экрана (по двум замерам, потом уточним)
fun headOffset(triH: Float) = (47f + (triH - 25f) * 8.3f).coerceIn(30f, 140f)

class Detector(private val w: Int, private val h: Int) {
    private val mask = BooleanArray(w * h)
    private val stack = IntArray(w * h)
    private val dxs = intArrayOf(1, -1, 0, 0)
    private val dys = intArrayOf(0, 0, 1, -1)

    // возвращает [x центра, y низа, высота треугольника] в координатах экрана, либо null
    fun findTriangle(buf: ByteBuffer, rowStride: Int): FloatArray? {
        java.util.Arrays.fill(mask, false)
        val x0 = Cfg.RX0 / Cfg.S
        val x1 = Cfg.RX1 / Cfg.S
        val y0 = Cfg.RY0 / Cfg.S
        val y1 = Cfg.RY1 / Cfg.S

        for (y in y0 until y1) {
            for (x in x0 until x1) {
                val i = y * rowStride + x * 4
                val r = buf.get(i).toInt() and 255
                val g = buf.get(i + 1).toInt() and 255
                val b = buf.get(i + 2).toInt() and 255
                mask[y * w + x] = isRed(r, g, b)
            }
        }

        var best: FloatArray? = null
        var bestD = Float.MAX_VALUE

        for (y in y0 until y1) {
            for (x in x0 until x1) {
                if (!mask[y * w + x]) continue
                var sp = 0
                stack[sp++] = y * w + x
                mask[y * w + x] = false
                var minX = x; var maxX = x; var minY = y; var maxY = y
                var area = 0
                while (sp > 0) {
                    val p = stack[--sp]
                    val px = p % w
                    val py = p / w
                    area++
                    if (px < minX) minX = px
                    if (px > maxX) maxX = px
                    if (py < minY) minY = py
                    if (py > maxY) maxY = py
                    for (d in 0..3) {
                        val nx = px + dxs[d]
                        val ny = py + dys[d]
                        if (nx < x0 || nx >= x1 || ny < y0 || ny >= y1) continue
                        val n = ny * w + nx
                        if (mask[n]) { mask[n] = false; stack[sp++] = n }
                    }
                }
                val bw = maxX - minX + 1f
                val bh = maxY - minY + 1f
                val ratio = bw / bh
                val fill = area / (bw * bh)
                // треугольник: почти квадратный bbox, заполнен примерно наполовину
                if (area < Cfg.MIN_AREA || ratio < 0.8f || ratio > 1.5f || fill < 0.35f || fill > 0.7f) continue
                val cx = (minX + maxX) / 2f * Cfg.S
                val bottom = maxY * Cfg.S.toFloat()
                val d = Math.hypot((cx - Cfg.CX).toDouble(), (bottom - Cfg.CY).toDouble()).toFloat()
                if (d < bestD) { bestD = d; best = floatArrayOf(cx, bottom, bh * Cfg.S) }
            }
        }
        return best
    }
}
