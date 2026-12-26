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

val NAMES = arrayOf("Bomdod", "Quyosh", "Peshin", "Asr", "Shom", "Xufton")
// Minutes to add to each time, to match the local mosque
val FIX = intArrayOf(0, 0, 0, 0, 0, 0)

/** Times in minutes after local midnight. Asr follows the Hanafi school. */
fun prayerTimes(day: Int, latitude: Double, lon: Double, zone: Int): IntArray {
    val g = 2 * PI / 365 * (day - 1)
    val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) -
        0.006758 * cos(2 * g) + 0.000907 * sin(2 * g)
    val eq = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) -
        0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
    val noon = 720 - 4 * lon - eq + zone
    // Polar regions have no sunrise on some days: calculate as at 65 degrees
    val lat = Math.toRadians(latitude.coerceIn(-65.0, 65.0))
    // Uzbekistan uses 15/15; elsewhere Muslim World League 18/17
    val uz = latitude in 37.0..45.7 && lon in 56.0..73.2
    val fajr = if (uz) 15.0 else 18.0
    val isha = if (uz) 15.0 else 17.0
    fun offset(altitude: Double): Double {
        val x = (sin(altitude) - sin(lat) * sin(decl)) / (cos(lat) * cos(decl))
        return Math.toDegrees(acos(x.coerceIn(-1.0, 1.0))) * 4
    }
    val rise = offset(Math.toRadians(-0.833))
    val asr = offset(atan(1.0 / (2 + tan(abs(lat - decl)))))  // Hanafi
    // Far north and south: limit the twilight to a part of the night
    val night = 1440 - 2 * rise
    fun twilight(angle: Double): Double {
        val x = (sin(Math.toRadians(-angle)) - sin(lat) * sin(decl)) / (cos(lat) * cos(decl))
        val limit = rise + angle / 60 * night
        return if (x < -1) limit else minOf(offset(Math.toRadians(-angle)), limit)
    }
    val t = doubleArrayOf(noon - twilight(fajr), noon - rise, noon + 2,
        noon + asr, noon + rise + 2, noon + twilight(isha))
    return IntArray(6) { (t[it].roundToInt() + FIX[it] + 1440) % 1440 }
}

class NamozService : WallpaperService() {
    override fun onCreateEngine(): Engine = NamozEngine()

    inner class NamozEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private var visible = false
        private var t = 0f
        private var season = -1  // 0 winter, 1 spring, 2 summer, 3 autumn
        @Volatile private var code = -1
        @Volatile private var temp = 0
        @Volatile private var wind = 0  // km/h
        @Volatile private var updated = 0L
        private var tried = 0L
        @Volatile private var lat = 39.058
        @Volatile private var lon = 66.834
        private var city = "Shahrisabz"

        private fun loadPlace() {
            val prefs = getSharedPreferences("place", MODE_PRIVATE)
            val newLat = prefs.getFloat("lat", 39.058f).toDouble()
            val newLon = prefs.getFloat("lon", 66.834f).toDouble()
            city = prefs.getString("city", "Shahrisabz") ?: ""
            if (abs(newLat - lat) > 0.05 || abs(newLon - lon) > 0.05) {
                lat = newLat
                lon = newLon
                code = -1
                updated = 0L
                tried = 0L
                season = -1
            }
        }
        private val drops = List(45) { FloatArray(3) { Random.nextFloat() } }
        private val cache = HashMap<Int, Bitmap>()
        private val images = intArrayOf(R.drawable.bg_bomdod, R.drawable.bg_tong,
            R.drawable.bg_kun, R.drawable.bg_asr, R.drawable.bg_shom, R.drawable.bg_tun)
        private val task = object : Runnable {
            override fun run() {
                draw()
                if (visible) handler.postDelayed(this, 40L)
            }
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            handler.removeCallbacks(task)
            if (visible) {
                loadPlace()
                handler.post(task)
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(task)
            cache.clear()
            super.onSurfaceDestroyed(holder)
        }

        private fun draw() {
            val c = surfaceHolder.lockCanvas() ?: return
            try { render(c) } finally { surfaceHolder.unlockCanvasAndPost(c) }
        }

        private fun picture(i: Int) = cache.getOrPut(i) {
            val source = BitmapFactory.decodeResource(resources, images[i])
            if (season == 0 || season == 3) recolor(source) else source
        }

        // Green leaves and grass turn snowy in winter and golden in autumn
        private fun recolor(source: Bitmap): Bitmap {
            val w = source.width
            val h = source.height
            val px = IntArray(w * h)
            source.getPixels(px, 0, w, 0, 0, w, h)
            for (i in px.indices) {
                val r = Color.red(px[i])
                val g = Color.green(px[i])
                val b = Color.blue(px[i])
                if (g > b + 12 && g > r * 0.9f) {
                    px[i] = if (season == 0) {
                        val v = (g * 0.75f + 70).toInt().coerceAtMost(255)
                        Color.rgb((v * 0.90f).toInt(), (v * 0.95f).toInt(), v)
                    } else {
                        Color.rgb((g * 1.15f + 20).toInt().coerceAtMost(255), (g * 0.68f).toInt(), b / 2)
                    }
                }
            }
            return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        }

        private fun loadWeather() {
            val time = System.currentTimeMillis()
            if (time - updated < 1_800_000 || time - tried < 120_000) return
            tried = time
            thread {
                try {
                    val con = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code,wind_speed_10m")
                        .openConnection() as HttpURLConnection
                    con.connectTimeout = 10000
                    con.readTimeout = 10000
                    val json = JSONObject(con.inputStream.bufferedReader().use { it.readText() })
                        .getJSONObject("current")
                    temp = json.getDouble("temperature_2m").roundToInt()
                    code = json.getInt("weather_code")
                    wind = json.getDouble("wind_speed_10m").roundToInt()
                    updated = System.currentTimeMillis()
                } catch (_: Exception) {
                }
            }
        }

        // Fill the screen without stretching
        private fun background(c: Canvas, i: Int, alpha: Int) {
            val b = picture(i)
            val s = maxOf(c.width.toFloat() / b.width, c.height.toFloat() / b.height)
            val x = (c.width - b.width * s) / 2
            val y = (c.height - b.height * s) / 2
            p.alpha = alpha
            c.drawBitmap(b, null, RectF(x, y, x + b.width * s, y + b.height * s), p)
            p.alpha = 255
        }

        private fun render(c: Canvas) {
            val w = c.width.toFloat()
            val h = c.height.toFloat()
            val cal = Calendar.getInstance()
            val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val times = prayerTimes(cal.get(Calendar.DAY_OF_YEAR), lat, lon,
                (cal.get(Calendar.ZONE_OFFSET) + cal.get(Calendar.DST_OFFSET)) / 60000)
            loadWeather()
            val north = (cal.get(Calendar.MONTH) + 1) % 12 / 3
            val current = if (lat < 0) (north + 2) % 4 else north
            if (current != season) {
                season = current
                cache.clear()
            }

            // When each picture starts
            val start = intArrayOf(times[0], times[1] - 15, times[1] + 100,
                times[3], times[4] - 25, times[5])
            var scene = 5
            for (i in 0..5) if (now >= start[i]) scene = i
            val next = (scene + 1) % 6
            val wait = (start[next] - now + 1440) % 1440
            cache.keys.retainAll(setOf(scene, next))
            background(c, scene, 255)
            if (wait <= 10) background(c, next, (11 - wait) * 23)  // slow cross-fade

            drawWeather(c, w, h)
            drawText(c, w, h, now, times, cal)
            t += 0.04f
        }

        private fun drawWeather(c: Canvas, w: Float, h: Float) {
            val fresh = code >= 0 && System.currentTimeMillis() - updated < 10_800_000
            var sky = if (fresh) code else -1
            var air = if (fresh) wind else 8
            // The preview screen shows every kind of weather, 5 seconds each
            run {  // effects always show a demo; the text shows the real weather
                val demo = (System.currentTimeMillis() / 5000 % 6).toInt()
                sky = intArrayOf(3, 63, 73, 95, 45, 0)[demo]
                air = if (demo == 5) 40 else 12
            }
            val rain = sky in 51..67 || sky in 80..82 || sky >= 95
            val snow = sky in 71..77 || sky in 85..86
            val slant = (air / 40f).coerceAtMost(1f)

            if (sky >= 2) {
                // Overcast shade and drifting clouds
                c.drawColor(if (rain) 0x50202838 else 0x28404858)
                p.color = if (rain) 0x66707C90 else 0x66F0F4FF
                p.maskFilter = BlurMaskFilter(w * 0.04f, BlurMaskFilter.Blur.NORMAL)
                for (i in 0..5) {
                    val x = ((i * 0.31f + t * (0.004f + slant * 0.02f)) % 1.6f - 0.3f) * w
                    val y = h * (0.04f + (i % 3) * 0.05f)
                    c.drawOval(x, y, x + w * 0.36f, y + w * 0.11f, p)
                    c.drawCircle(x + w * 0.17f, y + w * 0.02f, w * 0.085f, p)
                }
                p.maskFilter = null
            }
            if (sky in 45..48) c.drawColor(0x55C8D0DC)  // fog

            if (rain) {
                p.color = 0xAAC4DCFF.toInt()
                p.strokeWidth = w * 0.003f
                for (i in 0..129) {
                    val y = (((i * 37) % 97) / 97f + t * (0.55f + (i % 5) * 0.05f)) % 1f
                    val x = w * ((((i * 73) % 131) / 100f + y * slant * 0.4f) % 1.3f - 0.15f)
                    c.drawLine(x, y * h, x + w * (0.004f + slant * 0.02f), y * h + h * 0.025f, p)
                }
                // Lightning flash every few seconds
                if (sky >= 95 && t % 7f < 0.25f) c.drawColor(0x66FFFFFF)
            } else {
                // Snow, or the season's petals, light specks and leaves, blown by the wind
                val kind = if (snow) 0 else season
                p.color = intArrayOf(Color.WHITE, 0xFFFFC4DA.toInt(), 0xFFFFF2A8.toInt(), 0xFFE08A32.toInt())[kind]
                for ((i, d) in drops.withIndex()) {
                    if (kind == 2 && i > 18) break
                    val speed = floatArrayOf(0.04f, 0.035f, -0.012f, 0.06f)[kind]
                    val y = ((d[1] + t * speed * (0.5f + d[2])) % 1f + 1f) % 1f * h
                    val x = ((d[0] + t * slant * 0.12f * (0.5f + d[2])) % 1f) * w + sin(t + i) * w * 0.02f
                    val r = w * (0.002f + d[2] * 0.004f)
                    p.alpha = 210
                    if (kind == 0 || kind == 2) c.drawCircle(x, y, r, p)
                    else c.drawOval(x - r * 1.8f, y - r, x + r * 1.8f, y + r, p)
                }
                p.alpha = 255
            }
            if (air >= 25) {  // wind streaks
                p.color = 0x55FFFFFF
                p.strokeWidth = w * 0.004f
                for (i in 0..7) {
                    val x = ((i * 0.23f + t * 0.25f) % 1.5f - 0.25f) * w
                    val y = h * (0.28f + i * 0.055f) + sin(t * 3 + i) * h * 0.006f
                    c.drawLine(x, y, x + w * 0.14f, y - h * 0.003f, p)
                }
            }
        }

        private fun drawText(c: Canvas, w: Float, h: Float, now: Int, times: IntArray, cal: Calendar) {
            fun clock(m: Int) = "%02d:%02d".format(m / 60, m % 60)
            val next = intArrayOf(0, 2, 3, 4, 5).firstOrNull { times[it] > now } ?: 0
            val left = (times[next] - now + 1440) % 1440
            val week = arrayOf("Yakshanba", "Dushanba", "Seshanba", "Chorshanba", "Payshanba", "Juma", "Shanba")
            val months = arrayOf("yanvar", "fevral", "mart", "aprel", "may", "iyun",
                "iyul", "avgust", "sentabr", "oktabr", "noyabr", "dekabr")

            p.textAlign = Paint.Align.CENTER
            p.color = Color.WHITE
            p.setShadowLayer(14f, 0f, 3f, Color.BLACK)
            p.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            p.textSize = w * 0.19f
            c.drawText(clock(now), w / 2, h * 0.165f, p)
            p.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            p.textSize = w * 0.038f
            c.drawText("${week[cal.get(Calendar.DAY_OF_WEEK) - 1]}, ${cal.get(Calendar.DAY_OF_MONTH)}-${months[cal.get(Calendar.MONTH)]} • $city",
                w / 2, h * 0.195f, p)
            p.textSize = w * 0.045f
            c.drawText("${NAMES[next]}gacha ${left / 60} soat ${left % 60} daqiqa", w / 2, h * 0.232f, p)
            val seasons = arrayOf("Qish", "Bahor", "Yoz", "Kuz")
            val sky = when {
                updated == 0L -> ""
                code == 0 -> "Ochiq"
                code <= 3 -> "Bulutli"
                code <= 48 -> "Tuman"
                code in 71..77 || code in 85..86 -> "Qor"
                code >= 95 -> "Momaqaldiroq"
                else -> "Yomg‘ir"
            }
            p.textSize = w * 0.034f
            c.drawText(if (updated == 0L) seasons[season] else "${seasons[season]}  •  $temp°C  $sky  •  Shamol $wind km/soat",
                w / 2, h * 0.262f, p)
            p.clearShadowLayer()

            // Compact table: two rows of three
            val top = h * 0.75f
            p.color = 0x8006122E.toInt()
            c.drawRoundRect(w * 0.12f, top, w * 0.88f, top + h * 0.092f, 36f, 36f, p)
            for (i in 0..5) {
                val x = w * (0.25f + (i % 3) * 0.25f)
                val y = top + h * (0.021f + (i / 3) * 0.043f)
                p.color = if (i == next) 0xFFFFD45A.toInt() else 0xFFCFE0FF.toInt()
                p.textSize = w * 0.027f
                c.drawText(NAMES[i], x, y, p)
                if (i != next) p.color = Color.WHITE
                p.textSize = w * 0.037f
                c.drawText(clock(times[i]), x, y + h * 0.018f, p)
            }
        }
    }
}
