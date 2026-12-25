package uz.namoz.livewallpaper

import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.*
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject
import kotlin.concurrent.thread
import kotlin.random.Random

// Shahrisabz
const val LAT = 39.058
const val LON = 66.834
const val FAJR_ANGLE = 15.0
const val ISHA_ANGLE = 15.0
val NAMES = arrayOf("Bomdod", "Quyosh", "Peshin", "Asr", "Shom", "Xufton")
// Minutes to add to each time, to match the local mosque
val FIX = intArrayOf(0, 0, 0, 0, 0, 0)

/** Times in minutes after midnight, Uzbekistan time (UTC+5). */
fun prayerTimes(day: Int): IntArray {
    val g = 2 * PI / 365 * (day - 1)
    val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) -
        0.006758 * cos(2 * g) + 0.000907 * sin(2 * g)
    val eq = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) -
        0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
    val noon = 720 - 4 * LON - eq + 300
    val lat = Math.toRadians(LAT)
    fun offset(altitude: Double): Double {
        val x = (sin(altitude) - sin(lat) * sin(decl)) / (cos(lat) * cos(decl))
        return Math.toDegrees(acos(x.coerceIn(-1.0, 1.0))) * 4
    }
    val rise = offset(Math.toRadians(-0.833))
    val asr = offset(atan(1.0 / (2 + tan(abs(lat - decl)))))  // Hanafi
    val t = doubleArrayOf(noon - offset(Math.toRadians(-FAJR_ANGLE)), noon - rise,
        noon + 2, noon + asr, noon + rise + 2, noon + offset(Math.toRadians(-ISHA_ANGLE)))
    return IntArray(6) { t[it].roundToInt() + FIX[it] }
}

class NamozService : WallpaperService() {
    override fun onCreateEngine(): Engine = NamozEngine()

    inner class NamozEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private var visible = false
        private var t = 0f
        @Volatile private var code = -1  // WMO weather code, -1 = unknown
        @Volatile private var temp = 0
        @Volatile private var updated = 0L
        private var tried = 0L
        private val drops = List(90) { FloatArray(3) { Random.nextFloat() } }
        private val task = object : Runnable {
            override fun run() {
                draw()
                if (visible) handler.postDelayed(this, 40L)
            }
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            handler.removeCallbacks(task)
            if (visible) handler.post(task)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(task)
            super.onSurfaceDestroyed(holder)
        }

        private fun loadWeather() {
            val time = System.currentTimeMillis()
            // Every 30 minutes; after a failure, retry in 2 minutes
            if (time - updated < 1_800_000 || time - tried < 120_000) return
            tried = time
            thread {
                try {
                    val con = URL("https://api.open-meteo.com/v1/forecast?latitude=$LAT&longitude=$LON&current=temperature_2m,weather_code")
                        .openConnection() as HttpURLConnection
                    con.connectTimeout = 10000
                    con.readTimeout = 10000
                    val now = JSONObject(con.inputStream.bufferedReader().use { it.readText() })
                        .getJSONObject("current")
                    temp = now.getDouble("temperature_2m").roundToInt()
                    code = now.getInt("weather_code")
                    updated = System.currentTimeMillis()
                } catch (_: Exception) {
                }
            }
        }

        private fun draw() {
            loadWeather()
            val c = surfaceHolder.lockCanvas() ?: return
            try { render(c) } finally { surfaceHolder.unlockCanvasAndPost(c) }
        }

        private fun render(c: Canvas) {
            val w = c.width.toFloat()
            val h = c.height.toFloat()
            val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Tashkent"))
            val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val times = prayerTimes(cal.get(Calendar.DAY_OF_YEAR))
            val season = (cal.get(Calendar.MONTH) + 1) % 12 / 3  // 0 winter .. 3 autumn
            val night = now < times[0] || now >= times[4] + 30

            val (top, bottom) = when {
                night -> 0xFF050A24 to 0xFF25305E
                now < times[1] -> 0xFF283B72 to 0xFFF2A085
                now < times[3] -> 0xFF2F86D6 to 0xFFBFE4F7
                now < times[4] -> 0xFF4C72B8 to 0xFFF6CB82
                else -> 0xFF39245E to 0xFFF07248
            }
            p.shader = LinearGradient(0f, 0f, 0f, h, top.toInt(), bottom.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p)
            p.shader = null

            // Stars, then sun or crescent
            p.color = Color.WHITE
            if (night) for (i in 0..99) {
                p.alpha = (150 + 100 * sin(t + i)).toInt().coerceIn(0, 255)
                c.drawCircle(w * ((i * 73) % 101) / 101f, h * ((i * 37) % 97) / 180f, w * 0.002f, p)
            }
            p.alpha = 255
            val day = now >= times[1] && now < times[4]
            if (day) {
                val k = (now - times[1]).toFloat() / (times[4] - times[1])
                val x = w * (0.10f + 0.80f * k)
                val y = h * (0.15f - 0.07f * sin(k * 3.14f))
                p.shader = RadialGradient(x, y, w * 0.16f, 0xAAFFE9A0.toInt(),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP)
                c.drawCircle(x, y, w * 0.16f, p)
                p.shader = null
                p.color = 0xFFFFE27A.toInt()
                c.drawCircle(x, y, w * 0.06f, p)
            } else {
                val moon = Path().apply { addCircle(w * 0.84f, h * 0.12f, w * 0.07f, Path.Direction.CW) }
                val cut = Path().apply { addCircle(w * 0.81f, h * 0.112f, w * 0.062f, Path.Direction.CW) }
                moon.op(cut, Path.Op.DIFFERENCE)
                p.color = 0xFFFFF3C4.toInt()
                c.drawPath(moon, p)
            }

            drawMosque(c, w, h, night)
            val fresh = code >= 0 && System.currentTimeMillis() - updated < 10_800_000
            if (fresh) drawSky(c, w, h) else drawWeather(c, w, h, season)
            drawTable(c, w, h, now, times)
            t += 0.04f
        }

        private fun drawMosque(c: Canvas, w: Float, h: Float, night: Boolean) {
            val base = h * 0.90f
            val wall = if (night) 0xFF0C1230.toInt() else 0xFF1E3A52.toInt()
            fun dome(cx: Float, y: Float, r: Float) {
                p.color = wall
                val path = Path().apply {
                    moveTo(cx - r, y)
                    cubicTo(cx - r * 1.3f, y - r, cx - r * 0.2f, y - r * 1.2f, cx, y - r * 1.7f)
                    cubicTo(cx + r * 0.2f, y - r * 1.2f, cx + r * 1.3f, y - r, cx + r, y)
                    close()
                }
                c.drawPath(path, p)
            }
            p.color = wall
            c.drawRect(0f, base, w, h, p)
            c.drawRect(w * 0.22f, h * 0.80f, w * 0.78f, base, p)
            dome(w * 0.5f, h * 0.80f, w * 0.17f)
            for (cx in floatArrayOf(0.10f, 0.90f)) {
                p.color = wall
                c.drawRect(w * (cx - 0.035f), h * 0.70f, w * (cx + 0.035f), base, p)
                c.drawRect(w * (cx - 0.055f), h * 0.73f, w * (cx + 0.055f), h * 0.74f, p)
                dome(w * cx, h * 0.70f, w * 0.045f)
            }
            p.color = 0xFFE9B949.toInt()
            for ((cx, y) in listOf(0.5f to h * 0.80f - w * 0.289f,
                0.10f to h * 0.70f - w * 0.0765f, 0.90f to h * 0.70f - w * 0.0765f)) {
                c.drawRect(w * cx - w * 0.004f, y - w * 0.04f, w * cx + w * 0.004f, y + w * 0.01f, p)
                c.drawCircle(w * cx, y - w * 0.05f, w * 0.014f, p)
            }
            val month = Calendar.getInstance().get(Calendar.MONTH)
            if (month == 11 || month < 2) {
                p.color = 0xFFEAF2FF.toInt()
                c.drawRoundRect(0f, base - h * 0.004f, w, base + h * 0.006f, 20f, 20f, p)
                c.drawRoundRect(w * 0.22f, h * 0.797f, w * 0.78f, h * 0.805f, 20f, 20f, p)
            }
            p.color = if (night) 0xFFFFC95C.toInt() else 0xFF8FB8C8.toInt()
            for (i in 0..4) {
                val left = w * (0.27f + i * 0.10f)
                c.drawRoundRect(left, h * 0.83f, left + w * 0.06f, h * 0.88f, w * 0.03f, w * 0.03f, p)
            }
        }

        private fun drawWeather(c: Canvas, w: Float, h: Float, season: Int) {
            val color = intArrayOf(Color.WHITE, 0xFFFFB3CF.toInt(), 0xFFFFF2A8.toInt(), 0xFFE08A32.toInt())
            p.color = color[season]
            for ((i, d) in drops.withIndex()) {
                if (season == 2 && i > 25) break  // summer: only a few light specks
                val speed = floatArrayOf(0.05f, 0.04f, -0.015f, 0.07f)[season]
                val y = ((d[1] + t * speed * (0.5f + d[2])) % 1f + 1f) % 1f * h
                val x = d[0] * w + sin(t + i) * w * 0.02f
                val r = w * (0.003f + d[2] * 0.006f)
                if (season == 0 || season == 2) c.drawCircle(x, y, r, p)
                else c.drawOval(x - r * 1.6f, y - r, x + r * 1.6f, y + r, p)
            }
        }

        private fun drawSky(c: Canvas, w: Float, h: Float) {
            val rain = code in 51..67 || code in 80..82 || code >= 95
            val snow = code in 71..77 || code in 85..86
            if (code >= 2) {  // clouds
                p.color = if (rain || code >= 95) 0xCC5A6478.toInt() else 0x99E6EAF2.toInt()
                for (i in 0..4) {
                    val x = ((i * 0.27f + t * 0.006f) % 1.4f - 0.2f) * w
                    val y = h * (0.05f + (i % 3) * 0.035f)
                    c.drawCircle(x, y, w * 0.07f, p)
                    c.drawCircle(x + w * 0.08f, y - w * 0.03f, w * 0.09f, p)
                    c.drawCircle(x + w * 0.17f, y, w * 0.065f, p)
                }
            }
            if (rain) {
                p.color = 0xAAB8D4FF.toInt()
                p.strokeWidth = w * 0.003f
                for (d in drops) {
                    val y = ((d[1] + t * (0.5f + d[2] * 0.3f)) % 1f) * h
                    c.drawLine(d[0] * w, y, d[0] * w - w * 0.008f, y + h * 0.025f, p)
                }
            }
            if (snow) drawWeather(c, w, h, 0)
        }

        private fun drawTable(c: Canvas, w: Float, h: Float, now: Int, times: IntArray) {
            fun clock(m: Int) = "%02d:%02d".format(m / 60, m % 60)
            // Next prayer (sunrise is not a prayer)
            val next = intArrayOf(0, 2, 3, 4, 5).firstOrNull { times[it] > now } ?: 0
            val left = (times[next] - now + 1440) % 1440

            p.textAlign = Paint.Align.CENTER
            p.color = Color.WHITE
            p.setShadowLayer(8f, 0f, 2f, Color.BLACK)
            p.textSize = w * 0.14f
            c.drawText(clock(now), w / 2, h * 0.20f, p)
            val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Tashkent"))
            val week = arrayOf("Yakshanba", "Dushanba", "Seshanba", "Chorshanba", "Payshanba", "Juma", "Shanba")
            val months = arrayOf("yanvar", "fevral", "mart", "aprel", "may", "iyun",
                "iyul", "avgust", "sentabr", "oktabr", "noyabr", "dekabr")
            p.textSize = w * 0.038f
            c.drawText("${week[cal.get(Calendar.DAY_OF_WEEK) - 1]}, ${cal.get(Calendar.DAY_OF_MONTH)}-${months[cal.get(Calendar.MONTH)]} • Shahrisabz",
                w / 2, h * 0.075f + w * 0.02f, p)
            p.textSize = w * 0.045f
            c.drawText("${NAMES[next]}gacha ${left / 60} soat ${left % 60} daqiqa", w / 2, h * 0.24f, p)
            if (updated > 0) {
                val sky = when {
                    code == 0 -> "Ochiq"
                    code <= 3 -> "Bulutli"
                    code <= 48 -> "Tuman"
                    code in 71..77 || code in 85..86 -> "Qor"
                    code >= 95 -> "Momaqaldiroq"
                    else -> "Yomg‘ir"
                }
                c.drawText("Shahrisabz  $temp°C  $sky", w / 2, h * 0.265f, p)
            }
            p.clearShadowLayer()

            p.color = 0x99000000.toInt()
            c.drawRoundRect(w * 0.08f, h * 0.28f, w * 0.92f, h * 0.59f, 40f, 40f, p)
            p.textSize = w * 0.05f
            for (i in 0..5) {
                val y = h * (0.33f + i * 0.047f)
                p.color = if (i == next) 0xFFFFD45A.toInt() else Color.WHITE
                if (i == next) {
                    p.color = 0x33FFD45A
                    c.drawRoundRect(w * 0.11f, y - w * 0.065f, w * 0.89f, y + w * 0.033f, 24f, 24f, p)
                    p.color = 0xFFFFD45A.toInt()
                }
                p.textAlign = Paint.Align.LEFT
                c.drawText(NAMES[i], w * 0.15f, y, p)
                p.textAlign = Paint.Align.RIGHT
                c.drawText(clock(times[i]), w * 0.85f, y, p)
            }
        }
    }
}
