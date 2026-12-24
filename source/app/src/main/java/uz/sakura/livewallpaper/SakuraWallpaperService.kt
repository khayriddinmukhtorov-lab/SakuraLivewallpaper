package uz.sakura.livewallpaper

import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.util.Calendar
import kotlin.math.sin
import kotlin.random.Random

class SakuraWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = SakuraEngine()

    inner class SakuraEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var visible = false
        private var background: Bitmap? = null
        private var time = 0f
        private var drawnHour = -1

        // x, y: 0..1, speed, swing phase, size, angle
        private val petals = List(60) { FloatArray(6) { Random.nextFloat() } }

        private val drawTask = object : Runnable {
            override fun run() {
                drawFrame()
                if (visible) handler.postDelayed(this, 40L)
            }
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            handler.removeCallbacks(drawTask)
            if (visible) {
                background = null
                handler.post(drawTask)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            background = null
            drawFrame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(drawTask)
            super.onSurfaceDestroyed(holder)
        }

        private fun petalColor(): Int {
            val style = getSharedPreferences("sakura", MODE_PRIVATE).getInt("style", 0)
            return if (style == 0) Color.rgb(255, 170, 200) else Color.rgb(215, 180, 240)
        }

        private fun drawFrame() {
            var canvas: Canvas? = null
            try {
                canvas = surfaceHolder.lockCanvas()
                if (canvas != null) render(canvas)
            } catch (_: Exception) {
            } finally {
                if (canvas != null) surfaceHolder.unlockCanvasAndPost(canvas)
            }
        }

        private fun render(c: Canvas) {
            val w = c.width.toFloat()
            val h = c.height.toFloat()
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (hour != drawnHour) {
                background = null
                drawnHour = hour
            }
            val bg = background ?: makeBackground(c.width, c.height).also { background = it }
            c.drawBitmap(bg, 0f, 0f, null)

            paint.color = Color.rgb(200, 215, 255)
            for (i in 0..24) {
                paint.alpha = (60 + 60 * sin(time * 2f + i * 1.7f)).toInt().coerceIn(0, 255)
                val x = w * (0.62f + ((i * 37) % 32) / 100f) + sin(time + i) * w * 0.01f
                val y = h * (0.83f + ((i * 13) % 16) / 100f)
                c.drawRoundRect(x, y, x + w * 0.05f, y + h * 0.0022f, 4f, 4f, paint)
            }

            paint.color = petalColor()
            for (p in petals) {
                p[1] += 0.0012f + p[2] * 0.0018f
                p[0] += 0.0004f + sin(time + p[3] * 6.28f) * 0.0012f
                if (p[1] > 1.03f || p[0] > 1.05f) {
                    p[0] = Random.nextFloat() * 0.75f
                    p[1] = 0.15f + Random.nextFloat() * 0.2f
                }
                val s = w * (0.008f + p[4] * 0.010f)
                val x = p[0] * w
                val y = p[1] * h
                c.save()
                c.rotate(p[5] * 360f + time * 40f, x, y)
                c.drawOval(x - s, y - s * 0.55f, x + s, y + s * 0.55f, paint)
                c.restore()
            }
            time += 0.04f
        }

        private fun makeBackground(width: Int, height: Int): Bitmap {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val c = Canvas(bitmap)
            val image = BitmapFactory.decodeResource(resources, R.drawable.sakura_bg)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

            // Fill the screen without stretching the picture
            val scale = maxOf(width.toFloat() / image.width, height.toFloat() / image.height)
            val dw = image.width * scale
            val dh = image.height * scale
            val left = (width - dw) / 2f
            val top = (height - dh) / 2f
            c.drawBitmap(image, null, RectF(left, top, left + dw, top + dh), p)
            image.recycle()

            // Colour of the light follows the clock
            val tint = when (drawnHour) {
                in 5..8 -> Color.argb(60, 255, 150, 120)
                in 9..16 -> Color.argb(55, 190, 230, 255)
                in 17..19 -> Color.argb(70, 255, 110, 40)
                else -> Color.TRANSPARENT
            }
            c.drawColor(tint)
            return bitmap
        }
    }
}
