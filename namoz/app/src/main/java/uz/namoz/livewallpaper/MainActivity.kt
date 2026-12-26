package uz.namoz.livewallpaper

import android.Manifest
import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply {
            textSize = 18f
            gravity = Gravity.CENTER
            text = "Joylashuv: " + getSharedPreferences("place", MODE_PRIVATE).getString("city", "Shahrisabz")
        }
        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { action() }
        }
        val name = EditText(this).apply { hint = "Shahar nomi, masalan: Shahrisabz" }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(status)
            addView(button("Joylashuvni aniqlash") { locate() })
            addView(name)
            addView(button("Nomni saqlash") {
                val city = name.text.toString().trim()
                if (city.isNotEmpty()) {
                    getSharedPreferences("place", MODE_PRIVATE).edit().putString("city", city).apply()
                    status.text = "Joylashuv: $city"
                }
            })
            addView(button("Jonli fonni o‘rnatish") {
                startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    ComponentName(this@MainActivity, NamozService::class.java)))
            })
        })
    }

    private fun locate() {
        val permission = Manifest.permission.ACCESS_COARSE_LOCATION
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(permission), 1)
            return
        }
        val manager = getSystemService(LOCATION_SERVICE) as LocationManager
        if (!manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            status.text = "Telefonda joylashuvni (GPS) yoqing"
            return
        }
        status.text = "Aniqlanmoqda…"
        manager.requestSingleUpdate(LocationManager.NETWORK_PROVIDER, object : LocationListener {
            override fun onLocationChanged(location: Location) = save(location)
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }, Looper.getMainLooper())
    }

    private fun save(location: Location) {
        thread {
            val city = try {
                Geocoder(this).getFromLocation(location.latitude, location.longitude, 1)
                    ?.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
            } catch (_: Exception) {
                null
            } ?: "%.2f, %.2f".format(location.latitude, location.longitude)
            getSharedPreferences("place", MODE_PRIVATE).edit()
                .putFloat("lat", location.latitude.toFloat())
                .putFloat("lon", location.longitude.toFloat())
                .putString("city", city).apply()
            runOnUiThread { status.text = "Joylashuv: $city" }
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) locate()
    }
}
