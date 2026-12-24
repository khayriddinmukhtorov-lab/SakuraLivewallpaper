package uz.sakura.livewallpaper

import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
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
            val bg = background ?: makeBackground(c.width, c.height).also { background = it }
            c.drawBitmap(bg, 0f, 0f, null)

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
            val w = width.toFloat()
            val h = height.toFloat()
            val r = Random(7)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)

            // Night sky
            p.shader = LinearGradient(0f, 0f, 0f, h,
                Color.rgb(5, 8, 30), Color.rgb(45, 40, 90), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p)
            p.shader = null

            // Stars
            p.color = Color.WHITE
            repeat(150) {
                p.alpha = 80 + r.nextInt(175)
                c.drawCircle(r.nextFloat() * w, r.nextFloat() * h * 0.75f,
                    w * (0.001f + r.nextFloat() * 0.002f), p)
            }
            p.alpha = 255

            // Big moon with glow
            val mx = w * 0.68f
            val my = h * 0.24f
            val mr = w * 0.23f
            p.shader = RadialGradient(mx, my, mr * 2f,
                Color.argb(130, 255, 245, 215), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawCircle(mx, my, mr * 2f, p)
            p.shader = null
            p.color = Color.rgb(255, 246, 220)
            c.drawCircle(mx, my, mr, p)
            p.color = Color.argb(45, 150, 130, 110)
            c.drawCircle(mx - mr * 0.3f, my - mr * 0.2f, mr * 0.22f, p)
            c.drawCircle(mx + mr * 0.35f, my + mr * 0.25f, mr * 0.16f, p)
            c.drawCircle(mx - mr * 0.05f, my + mr * 0.5f, mr * 0.11f, p)

            // Ground
            p.color = Color.rgb(10, 12, 28)
            val ground = Path().apply {
                moveTo(0f, h * 0.83f)
                quadTo(w * 0.4f, h * 0.80f, w, h * 0.90f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            c.drawPath(ground, p)

            // Tree on the left
            p.color = Color.rgb(35, 20, 30)
            val trunk = Path().apply {
                moveTo(0f, h * 0.86f)
                quadTo(w * 0.14f, h * 0.82f, w * 0.12f, h * 0.60f)
                quadTo(w * 0.10f, h * 0.46f, w * 0.20f, h * 0.36f)
                lineTo(w * 0.24f, h * 0.38f)
                quadTo(w * 0.20f, h * 0.50f, w * 0.23f, h * 0.62f)
                quadTo(w * 0.24f, h * 0.80f, w * 0.36f, h * 0.85f)
                close()
            }
            c.drawPath(trunk, p)
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            fun branch(x1: Float, y1: Float, cx: Float, cy: Float, x2: Float, y2: Float) {
                p.strokeWidth = w * 0.022f
                c.drawPath(Path().apply {
                    moveTo(w * x1, h * y1)
                    quadTo(w * cx, h * cy, w * x2, h * y2)
                }, p)
            }
            branch(0.18f, 0.42f, 0.10f, 0.30f, 0.00f, 0.29f)
            branch(0.21f, 0.39f, 0.28f, 0.27f, 0.42f, 0.24f)
            branch(0.18f, 0.48f, 0.34f, 0.40f, 0.52f, 0.41f)
            branch(0.21f, 0.37f, 0.18f, 0.24f, 0.22f, 0.18f)
            p.style = Paint.Style.FILL

            // Blossom clusters
            val clusters = arrayOf(
                0.02f to 0.28f, 0.11f to 0.31f, 0.22f to 0.18f, 0.10f to 0.21f,
                0.30f to 0.27f, 0.42f to 0.24f, 0.33f to 0.40f, 0.51f to 0.41f,
                0.20f to 0.34f, 0.04f to 0.38f)
            val colors = intArrayOf(petalColor(),
                Color.rgb(235, 130, 175), Color.rgb(255, 205, 225))
            for ((cx, cy) in clusters) {
                repeat(130) {
                    p.color = colors[r.nextInt(colors.size)]
                    p.alpha = 190 + r.nextInt(65)
                    val dx = (r.nextFloat() + r.nextFloat() - 1f) * w * 0.12f
                    val dy = (r.nextFloat() + r.nextFloat() - 1f) * w * 0.09f
                    c.drawCircle(w * cx + dx, h * cy + dy,
                        w * (0.006f + r.nextFloat() * 0.01f), p)
                }
            }
            return bitmap
        }
    }
}
