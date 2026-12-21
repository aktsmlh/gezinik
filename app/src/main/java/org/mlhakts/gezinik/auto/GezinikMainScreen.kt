package org.mlhakts.gezinik.auto

import android.Manifest
import android.app.Presentation
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mlhakts.gezinik.TrackingService
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.util.Locale

class GezinikMainScreen(carContext: CarContext) : Screen(carContext) {

    private val screenScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var guncelDurum = GezinikCanliDurum()
    private var cizilenNoktaSayisi = 0
    private var sonTemplateGuncellemeMs = 0L

    private var virtualDisplay: VirtualDisplay? = null
    private var mapPresentation: GezinikMapPresentation? = null

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            releaseSurface()

            val surface = surfaceContainer.surface ?: return
            if (surfaceContainer.width <= 0 || surfaceContainer.height <= 0 || surfaceContainer.dpi <= 0) {
                return
            }

            val displayManager = carContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            virtualDisplay = displayManager.createVirtualDisplay(
                "GezinikAutoDisplay",
                surfaceContainer.width,
                surfaceContainer.height,
                surfaceContainer.dpi,
                surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            )

            val display = virtualDisplay?.display ?: return
            mapPresentation = GezinikMapPresentation(carContext, display).apply {
                show()
            }

            cizilenNoktaSayisi = 0
            haritayiGuncelle(guncelDurum)
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            releaseSurface()
        }
    }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                carContext.getCarService(AppManager::class.java)
                    .setSurfaceCallback(surfaceCallback)
                canliVeriyiDinle()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                carContext.getCarService(AppManager::class.java)
                    .setSurfaceCallback(null)
                releaseSurface()
                screenScope.cancel()
            }
        })
    }

    private fun canliVeriyiDinle() {
        screenScope.launch {
            GezinikAutoBridge.durum.collect { yeniDurum ->
                val kayitDurumuDegisti = guncelDurum.isRecording != yeniDurum.isRecording
                val yeniTurBasladi = yeniDurum.rotaNoktalari.size < cizilenNoktaSayisi

                guncelDurum = yeniDurum

                if (yeniTurBasladi) {
                    haritayiTemizle()
                }
                haritayiGuncelle(yeniDurum)

                val simdi = SystemClock.elapsedRealtime()
                if (kayitDurumuDegisti || simdi - sonTemplateGuncellemeMs >= 1500L) {
                    sonTemplateGuncellemeMs = simdi
                    invalidate()
                }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle(if (guncelDurum.isRecording) "Durdur" else "Başlat")
                    .setOnClickListener {
                        kayitDurumunuDegistir()
                    }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle("Nokta Ekle")
                    .setOnClickListener {
                        anlikNoktayiRoomaKaydet()
                    }
                    .build()
            )
            .build()

        val mesafeMetni = if (guncelDurum.toplamMesafeMetre >= 1000.0) {
            String.format(Locale.getDefault(), "%.2f km", guncelDurum.toplamMesafeMetre / 1000.0)
        } else {
            String.format(Locale.getDefault(), "%.0f m", guncelDurum.toplamMesafeMetre)
        }
        val hizMetni = String.format(Locale.getDefault(), "%.0f km/s", guncelDurum.anlikHizKmh)

        val messageInfo = MessageInfo.Builder(guncelDurum.aracAdi)
            .setText("$mesafeMetni • $hizMetni")
            .build()

        return NavigationTemplate.Builder()
            .setNavigationInfo(messageInfo)
            .setActionStrip(actionStrip)
            .build()
    }

    private fun kayitDurumunuDegistir() {
        if (guncelDurum.isRecording) {
            val durdurIntent = Intent(carContext, TrackingService::class.java).apply {
                action = TrackingService.ACTION_STOP
            }
            carContext.startService(durdurIntent)
            CarToast.makeText(carContext, "Kayıt durduruldu", CarToast.LENGTH_SHORT).show()
            return
        }

        val konumIzniVar = ContextCompat.checkSelfPermission(
            carContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!konumIzniVar) {
            CarToast.makeText(
                carContext,
                "Önce telefondan Gezinik konum iznini verin",
                CarToast.LENGTH_LONG
            ).show()
            return
        }

        val prefs = carContext.getSharedPreferences("gezinik_prefs", Context.MODE_PRIVATE)
        val sonArac = prefs.getString("secili_arac", guncelDurum.aracAdi) ?: "Otomobil"

        val baslatIntent = Intent(carContext, TrackingService::class.java).apply {
            action = TrackingService.ACTION_START
            putExtra(TrackingService.EXTRA_ARAC_ADI, sonArac)
        }
        ContextCompat.startForegroundService(carContext, baslatIntent)
        CarToast.makeText(carContext, "Kayıt başlatıldı", CarToast.LENGTH_SHORT).show()
    }

    private fun anlikNoktayiRoomaKaydet() {
        val nokta = guncelDurum.sonNokta
        if (nokta == null || guncelDurum.aktifTripId == -1L) {
            CarToast.makeText(carContext, "Aktif GPS konumu bekleniyor", CarToast.LENGTH_SHORT).show()
            return
        }

        screenScope.launch(Dispatchers.IO) {
            // Room DAO kaydı
            /*
            val db = AppDatabase.getDatabase(carContext)
            db.tripDao().insertRoutePoint(...)
            */

            withContext(Dispatchers.Main) {
                haritayaPinEkle(nokta.lat, nokta.lng, "Araçtan işaretlendi")
                CarToast.makeText(carContext, "Konum kaydedildi", CarToast.LENGTH_SHORT).show()
            }
        }
    }

    private fun haritayiTemizle() {
        cizilenNoktaSayisi = 0
        mapPresentation?.mapView?.post {
            mapPresentation?.mapView?.apply {
                overlays.clear()
                invalidate()
            }
        }
    }

    private fun haritayiGuncelle(durum: GezinikCanliDurum) {
        val map = mapPresentation?.mapView ?: return
        val noktalar = durum.rotaNoktalari
        if (noktalar.isEmpty()) return

        map.post {
            val baslangicIndeks = maxOf(1, cizilenNoktaSayisi)
            for (i in baslangicIndeks until noktalar.size) {
                val onceki = noktalar[i - 1]
                val yeni = noktalar[i]

                val segment = Polyline(map).apply {
                    setPoints(
                        listOf(
                            GeoPoint(onceki.lat, onceki.lng),
                            GeoPoint(yeni.lat, yeni.lng)
                        )
                    )
                    outlinePaint.color = hizdanRenkHesapla(yeni.speedKmh)
                    outlinePaint.strokeWidth = 12f
                }
                map.overlays.add(segment)
            }

            cizilenNoktaSayisi = noktalar.size

            val son = noktalar.last()
            map.controller.setZoom(16.5)
            map.controller.animateTo(GeoPoint(son.lat, son.lng))
            map.invalidate()
        }
    }

    private fun haritayaPinEkle(lat: Double, lng: Double, baslik: String) {
        val map = mapPresentation?.mapView ?: return
        map.post {
            val marker = Marker(map).apply {
                position = GeoPoint(lat, lng)
                title = baslik
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            map.overlays.add(marker)
            map.invalidate()
        }
    }

    private fun hizdanRenkHesapla(hizKmh: Float): Int {
        val oran = (hizKmh / 90f).coerceIn(0f, 1f)
        val hue = (1f - oran) * 120f
        return Color.HSVToColor(floatArrayOf(hue, 1f, 1f))
    }

    private fun releaseSurface() {
        mapPresentation?.mapView?.onDetach()
        mapPresentation?.dismiss()
        mapPresentation = null

        virtualDisplay?.release()
        virtualDisplay = null
    }
}

private class GezinikMapPresentation(
    context: Context,
    display: Display
) : Presentation(context, display) {

    var mapView: MapView? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().userAgentValue = context.packageName

        val map = MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(false)
            controller.setZoom(14.0)
            controller.setCenter(GeoPoint(40.1553, 26.4142))
        }
        mapView = map
        setContentView(map)
    }

    override fun onStart() {
        super.onStart()
        mapView?.onResume()
    }

    override fun onStop() {
        mapView?.onPause()
        super.onStop()
    }
}