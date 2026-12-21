package org.mlhakts.gezinik

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import org.mlhakts.gezinik.auto.GezinikAutoBridge //Android Auto

class TrackingService : Service() {

    companion object {
        const val ACTION_START = "org.mlhakts.gezinik.ACTION_START"
        const val ACTION_STOP = "org.mlhakts.gezinik.ACTION_STOP"
        const val EXTRA_ARAC_ADI = "extra_arac_adi"
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            kaydiDurdurVeKapat()
            return START_NOT_STICKY
        }

        // İşlemciyi Uyanık Tut (WakeLock)
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GezintiTakip::WakeLock")
        wakeLock?.acquire(10 * 60 * 60 * 1000L) // Maksimum 10 saatlik güvenlik kilidi

        // Android 8+ için zorunlu olan Bildirim Kanalı
        val channelId = "tracking_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Gezinti Takibi",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }

        // Arka planda görünecek olan sabit bildirimi
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Kaydediliyor - gezinik")
            .setContentText("Arka planda konum ve sensör verisi alınıyor...")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation) // Geçici bir Android ikonu
            .setOngoing(true) // Kullanıcının sağa kaydırıp kapatmasını engeller
            .build()

        // 4. Uygulamayı "Ön Plan (Foreground)" statüsüne yükselt
        startForeground(1, notification)

        return START_STICKY // Sistem, servisi kazara öldürürse hemen yeniden başlat
    }

    //Android Auto
    private fun kaydiDurdurVeKapat() {
        GezinikAutoBridge.kayitDurdu()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        //Android Auto
        GezinikAutoBridge.kayitDurdu()
        super.onDestroy()
        // Servis durduğunda kilitleri serbest bırak (Şarj bitirmemesi için)
        wakeLock?.let {
            if (it.isHeld) {
                it.release()
            }
        }
    }
}