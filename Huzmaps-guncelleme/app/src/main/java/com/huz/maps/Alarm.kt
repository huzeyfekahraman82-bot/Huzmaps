package com.huz.maps

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager

class AlarmService : Service(), LocationListener {
    private var player: MediaPlayer? = null
    private val inside = HashSet<String>()
    private var listening = false

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "sus") stopSound()
        runCatching {
            startForeground(1, notification("Konum alarmı açık"))
            if (!listening) {
                val lm = getSystemService(LocationManager::class.java)
                listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                    .filter { it in lm.allProviders }
                    .forEach { lm.requestLocationUpdates(it, 3000L, 0f, this) }
                listening = true
            }
        }.onFailure { stopSelf() }
        return START_STICKY
    }

    @Suppress("DEPRECATION")
    private fun notification(text: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("alarm", "Konum alarmı", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "alarm")
        } else Notification.Builder(this)
        val stop = PendingIntent.getService(this, 0, Intent(this, AlarmService::class.java).setAction("sus"),
            PendingIntent.FLAG_IMMUTABLE)
        return builder.setSmallIcon(android.R.drawable.ic_dialog_map).setContentTitle("Huzmaps").setContentText(text)
            .addAction(Notification.Action.Builder(null, "Sesi durdur", stop).build()).build()
    }

    override fun onLocationChanged(location: Location) {
        Store(this).load("saved").filter { it.radius > 0 && it.sound.isNotEmpty() }.forEach { p ->
            // Aynı yer için farklı mesafe seçilirse yeniden tetiklenebilsin
            val key = "${p.coords}/${p.radius}/${p.sound}"
            val d = FloatArray(1)
            Location.distanceBetween(location.latitude, location.longitude, p.lat, p.lon, d)
            if (d[0] <= p.radius && location.accuracy <= maxOf(p.radius, 50)) {
                if (inside.add(key)) play(p)
            } else if (d[0] > p.radius * 1.2f + 30) inside.remove(key)
        }
    }

    private fun play(p: Place) {
        stopSound()
        runCatching {
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
                setDataSource(p.sound)
                setOnCompletionListener { stopSound() }
                prepare()
                start()
            }
        }
        getSystemService(NotificationManager::class.java).notify(1, notification("Yaklaştın: ${p.name}"))
    }

    private fun stopSound() { player?.release(); player = null }

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
    @Deprecated("Eski Android sürümleri için")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    override fun onDestroy() {
        getSystemService(LocationManager::class.java).removeUpdates(this)
        stopSound()
        super.onDestroy()
    }
}
