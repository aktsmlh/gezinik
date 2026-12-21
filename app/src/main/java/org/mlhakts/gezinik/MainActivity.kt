package org.mlhakts.gezinik

import android.Manifest
import android.content.Intent
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.text.InputType
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.location.*
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.*
import android.widget.PopupMenu
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.overlay.Marker
import org.mlhakts.gezinik.auto.GezinikAutoBridge //Android Auto

import com.google.android.material.datepicker.MaterialDatePicker

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var mapView: org.osmdroid.views.MapView
    private lateinit var rotaPolyline: org.osmdroid.views.overlay.Polyline
    private lateinit var konumMarker: org.osmdroid.views.overlay.Marker
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback
    private lateinit var db: AppDatabase
    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null

    // UI Bileşenleri
    private lateinit var btnStart: View
    private lateinit var btnStop: View
    private lateinit var btnmenu: Button
    private lateinit var tvSpeed: TextView
    private lateinit var tvDistance: TextView
    private lateinit var tvTriptime: TextView
    //private lateinit var needle: View
    private lateinit var odemebilgisi: TextView
    private lateinit var aracbilgisi: TextView

    // Durum Değişkenleri
    private var isRecording = false
    private var isempRecording = true
    private var listegeributonu = 0
    private var currentTripId: Long = 0
    private var lastLocation: Location? = null
    private var pendingComment: String? = null
    private var totalDistanceMeters = 0.0
    private var filteredTripsdflt: List<odemeekrani> = emptyList()
    private var filteredyakitdflt: List<yakit> = emptyList()
    private var startDatedflt: Long = 0L
    private var endDatedflt: Long = 0L

    // Araç Bilgileri
    private var selectedVehicle: String = ""
    private var vehicleNameLS: String = ""
    private val PREFS_NAME = "VehiclePrefs"
    private val VEHICLE_LIST_KEY = "VehicleList"

    // Sensör ve Kalibrasyon Değişkenleri
    private var currentGx = 0f
    private var currentGy = 0f
    private var currentGz = 0f
    private var offsetX = 0f
    private var offsetY = 0f
    private var offsetZ = 0f
    private var needsCalibration = false

    private var lastFinalSpeedMs = 0f
    private var lastGx = 0f
    private var lastGy = 0f
    private var lastGz = 0f
    private var lastLocGx = 0f
    private var lastLocGy = 0f
    private var lastLocGz = 0f

    private var toneGenerator: ToneGenerator? = null
    private var tripsList: List<Trip> = emptyList()
    private var selectedTripNameToExport: String = "gezinik_veriler"
    private var selectedTripIdToExport: Long = -1L
    private val rotaCizgileriListesi = mutableListOf<org.osmdroid.views.overlay.Polyline>()
    private val markerlarListesi = mutableListOf<org.osmdroid.views.overlay.Marker>()

    private var adjustedEndDate2: String = ""
    private var startDate2: String = ""


    // Dosya oluşturma ekranını başlatan launcher
    private val createCsvDocumentLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            // Fonksiyona seçilen trip ID'yi de gönder
            exportDatabaseToCSV(uri, this@MainActivity, selectedTripIdToExport)
        } else {
            Toast.makeText(this, "Dışa aktarma iptal edildi.", Toast.LENGTH_SHORT).show()
        }
    }

    private val openCsvDocumentLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            // Varsayılan bir isim belirle (Eğer dosya adı okunamazsa bu kullanılır)
            var fileName = "Dışarıdan Gelen Gezinti"

            // Android sisteminden seçilen dosyanın gerçek adını sorgula
            val cursor = contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val displayNameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (displayNameIndex >= 0) {
                        // Dosya adını al (Örn: "Dosya.csv") ve sonundaki ".csv" yazısını sil
                        fileName = it.getString(displayNameIndex).removeSuffix(".csv")
                    }
                }
            }

            // URI, Context ve bulunan dosya adını fonksiyona gönder
            importDatabaseFromCSV(uri, this@MainActivity, fileName)
        } else {
            Toast.makeText(this, "İçe aktarma iptal edildi.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val osmConfig = org.osmdroid.config.Configuration.getInstance()
        osmConfig.load(applicationContext, getSharedPreferences("osmdroid_prefs", MODE_PRIVATE))
        osmConfig.userAgentValue = packageName // Sunucunun harita indirmeye izin vermesi

        // Depolama izni takılmalarını önlemek için önbelleği uygulama içi dizine yönlendir:
        val basePath = java.io.File(cacheDir.absolutePath, "osmdroid")
        val tileCache = java.io.File(basePath, "tiles")
        basePath.mkdirs()
        tileCache.mkdirs()
        osmConfig.osmdroidBasePath = basePath
        osmConfig.osmdroidTileCache = tileCache

        setContentView(R.layout.activity_main)

        mapView = findViewById(R.id.osmMapView)
        mapView.setTileSource(org.osmdroid.tileprovider.tilesource.TileSourceFactory.MAPNIK)
        mapView.setUseDataConnection(true) // İnternetten harita indirmeyi aktif tutar
        mapView.setMultiTouchControls(true)
        mapView.controller.setZoom(15.0)
        mapView.controller.setCenter(org.osmdroid.util.GeoPoint(40.1467, 26.4086))
        mapView.invalidate() // Haritayı yenile

        db = AppDatabase.getDatabase(this)
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        // UI Bileşenlerini Bağlama
        btnStart = findViewById(R.id.btnStart)
        btnStop = findViewById(R.id.btnStop)
        btnmenu = findViewById(R.id.btnmenu)
        tvSpeed = findViewById(R.id.tvSpeed)
        tvDistance = findViewById(R.id.tvDistance)
        tvTriptime = findViewById(R.id.tvTriptime)
        //needle = findViewById(R.id.needle)
        aracbilgisi = findViewById(R.id.aracbilgisi)
        odemebilgisi = findViewById(R.id.odemebilgisi)

        setupButtons()
        setupLocationCallback()
        loadTripsList()
        haritaKatmanlariniHazirla()
        BilgilendirmeDialog()
        checkAndRequestPermissions()
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume() // Karo indirme ve sensörleri devam ettir
    }

    override fun onPause() {
        super.onPause()
        mapView.onPause() // Arka planda pil tüketimini durdur
    }

    private fun setupButtons() {
        btnStart.setOnClickListener {
            if (!isRecording) {//gezinti kaydina baslar
                aracbilgisi.text = selectedVehicle
                startRecording()
                val button2: Button = findViewById(R.id.btnStart)
                button2.text = "İptal"
                val button3: Button = findViewById(R.id.btnmenu)
                button3.text = "Yorum"
                selectedTripNameToExport = "gezinik_veriler"
                selectedTripIdToExport = -1L
                val button: Button = findViewById(R.id.btnStop)
                button.text = "Bitir"
            }
            else {//kaydina baslanan gezintiyi iptal eder
                showCancelTripDialog(currentTripId)
            }
        }

        btnStart.setOnLongClickListener{
            haritayiTemizle()
            tvDistance.text = "0\nm"
            tvTriptime.text = "0\ndk"
            odemebilgisi.text = ""
            aracbilgisi.text = selectedVehicle
            true
        }

        btnStop.setOnClickListener {
            if (isRecording) {
                stopRecording()
                val button: Button = findViewById(R.id.btnStop)
                button.text = "Çıkış"
                val button2: Button = findViewById(R.id.btnStart)
                button2.text = "Başlat"
                val button3: Button = findViewById(R.id.btnmenu)
                button3.text = "Menu"
                OdemeDialog(this)

            }
            else{
                if(listegeributonu == 1) {
                    val button: Button = findViewById(R.id.btnStop)
                    haritayiTemizle()
                    tvDistance.text = "0\nm"
                    tvTriptime.text = "0\ndk"
                    odemebilgisi.text = ""
                    showResultsDialog(filteredTripsdflt, filteredyakitdflt, startDatedflt, endDatedflt, vehicleNameLS)
                    listegeributonu = 0
                    aracbilgisi.text = selectedVehicle
                    button.text = "Çıkış"
                }else {
                    showExitDialog()
                }
            }
        }

        btnmenu.setOnClickListener { view ->
            if (!isRecording) {
                val popupMenu = PopupMenu(this, view)
                popupMenu.menuInflater.inflate(R.menu.popup_menu, popupMenu.menu)
                popupMenu.setOnMenuItemClickListener { menuItem ->
                    when (menuItem.itemId) {
                        R.id.TripList -> {
                            loadTripsList()
                            showTripsMenu()
                            true
                        }
                        R.id.VehicleList -> {
                            showVehicleSelectionDialog()
                            true
                        }
                        R.id.rapor-> {
                            showDateRangePickerDialog()
                            true
                        }
                        R.id.importfile-> {
                            openCsvDocumentLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "*/*"))
                            true
                        }
                        R.id.exportfile -> {
                            if(selectedTripNameToExport == "gezinik_veriler"){
                                Toast.makeText(this, "Seçili gezinti bulunamadı.", Toast.LENGTH_LONG).show()
                            }else{
                                val fileName = "${selectedTripNameToExport}.csv"
                                createCsvDocumentLauncher.launch(fileName)
                            }
                            true
                        }

                        else -> false
                    }
                }
                popupMenu.show()
            }else{
                val input = EditText(this)
                AlertDialog.Builder(this)
                    .setTitle("Yorum Ekle")
                    .setView(input)
                    .setPositiveButton("Kaydet") { _, _ -> pendingComment = input.text.toString() }
                    .setNegativeButton("İptal", null)
                    .show()
            }

        }
        aracbilgisi.setOnClickListener {
            if(!isRecording) {
                haritayiTemizle()
                anlikKonumaGit()
            }
        }
    }

    fun anlikKonumaGit() {
        // İzin kontrolü
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) {
            return
        }

        // getCurrentLocation en güncel GPS verisini ister (lastLocation eski veya null kalabilir)
        fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { location ->
                if (location != null) {
                    val anlikGeoPoint = GeoPoint(location.latitude, location.longitude)
                    //val anlikPoint = RoutePoint(0,0, location.latitude, location.latitude, 0f, 0, 0f, 0f, 0f, 0.0, "Konumum")
                    mapView.post {
                        mapView.controller.animateTo(anlikGeoPoint, 18.0, 500L)
                        val marker = Marker(mapView).apply {
                            val geoPoint = GeoPoint(location.latitude, location.longitude)
                            position = geoPoint
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER) // Merkez hizalama
                            //title = "Konumum"
                            // İşarete tıklandığında AlertDialog açılır
                            setOnMarkerClickListener { _, _ ->
                                YakitTutarDialog(mapView.context)
                                haritayiTemizle()
                                true // title açılmasını engeller
                            }
                        }
                        mapView.overlays.add(marker)
                        markerlarListesi.add(marker)
                        mapView.invalidate()
                        Toast.makeText(this, "Ekranı temizlemek için 'Başlat' butonuna basılı tutun.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
    }

    fun yakitKonumaGit(locationyakit: List<yakit>) {
        val ilkNokta = locationyakit.firstOrNull() ?: return
        val geoPoint = GeoPoint(ilkNokta.lat, ilkNokta.lng)

        mapView.post {
            mapView.controller.animateTo(geoPoint, 18.0, 500L)

            val marker = Marker(mapView).apply {
                position = geoPoint
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            }

            mapView.overlays.add(marker)
            markerlarListesi.add(marker)
            mapView.invalidate()
            aracbilgisi.text = "${vehicleNameLS} (Yakıt)"
        }
    }

    private fun BilgilendirmeDialog() {
        val builder = AlertDialog.Builder(this)
        builder.setTitle("Bilgilendirme \uD83D\uDD14")
        builder.setMessage("gezinik uygulaması ile yaptığınız her gezintiyi, sadece mobil cihazınızda kalacak gizlilikte kayıt yapabilirsiniz. Uygulama kayıt sırasında mobil cihazınızın GPS ve G-sensor verilerini kullanır. Bulunduğunuz ortamda, kayıt yapılan ortamda ya da sensörlerden iletilen hatalı/eksik veriler, kayıt verilerini olumsuz etkileyebilir. Harita katmanlarının yüklenebilmesi ve daha hassas konum verisi için bir internet bağlantısı gerektirir.")
        builder.setCancelable(false)
        builder.setPositiveButton("Anladım")
        { dialog, which ->
            // "Anladım" butonuna tıklandığında yapılacak işlemler
            dialog.dismiss()
            showVehicleSelectionDialog()
        }

        // ListView oluşması için Dialogu create ve show ile ekranda gösterir
        val dialog = builder.create()
        dialog.show()
    }
    private fun OdemeDialog(context: Context) {
        val numberInput = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            //hint = "TL"
        }

        // Ekran kenarlarına yapışmaması için FrameLayout içine alınması
        val container = FrameLayout(context).apply {
            val params = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(64, 24, 64, 24)
            }
            numberInput.layoutParams = params
            addView(numberInput)
        }

        val builder = AlertDialog.Builder(context)
            .setTitle("Tutar (TL)")
            //.setMessage("Toplam tutar:")
            .setView(container)
            .setCancelable(false)
            .setNegativeButton("Tutar yok"){ dialog, _ ->
                    dialog.dismiss()
                }
            .setPositiveButton("İleri", null)

        // Diyalogu oluştur ve ekranda göster
        val dialog = builder.create()
        dialog.show()

        // "İleri" butonunu icin listener
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val odemetutar = numberInput.text.toString()

            if (odemetutar.isNotEmpty()) {
                dialog.dismiss() // Doğru giriş yapıldı, bu diyalogu kapat
                showSelectionDialog(context, odemetutar) // İkinci adımı çağır
            } else {
                Toast.makeText(context, "Değer boş bırakılamaz!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showSelectionDialog(context: Context, odemetutar: String) {
        val secenekler = arrayOf("Nakit", "Kart", "Havale/EFT")

        AlertDialog.Builder(context)
            .setTitle("Ödeme Yöntemi")
            .setCancelable(false)
            .setItems(secenekler) { dialog, which ->
                val odemeyontemi = secenekler[which]
                Toast.makeText(
                    context,
                    "$odemetutar TL, $odemeyontemi ile ödendi.",
                    Toast.LENGTH_LONG
                ).show()
                lifecycleScope.launch(Dispatchers.IO) {
                    db.tripDao().odemegiris(currentTripId, odemetutar.toInt(), odemeyontemi)
                }
            }
            .show()
    }

    private fun YakitTutarDialog(context: Context) {
        val numberInput = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "0.0"
        }

        val container = FrameLayout(context).apply {
            val params = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(64, 24, 64, 24)
            }
            numberInput.layoutParams = params
            addView(numberInput)
        }

        val builder = AlertDialog.Builder(context)
            .setTitle("Yakıt Tutar (TL)")
            //.setMessage("Toplam tutar:")
            .setView(container)
            .setCancelable(true)
            .setPositiveButton("İleri", null)

        val dialog = builder.create()
        dialog.show()

        //"İleri" butonu icin listener
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val yakittutar = numberInput.text.toString()

            if (yakittutar.isNotEmpty()) {
                dialog.dismiss()
                showyakitMiktarDialog(context, yakittutar.toDouble())
            } else {
                Toast.makeText(context, "Değer boş bırakılamaz!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showyakitMiktarDialog(context: Context, yakittutar: Double) {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val numberInput = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "0.0"
        }

        // Ekran kenarlarına yapışmaması için FrameLayout içine alma
        val container = FrameLayout(context).apply {
            val params = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(64, 24, 64, 24)
            }
            numberInput.layoutParams = params
            addView(numberInput)
        }

        val builder = AlertDialog.Builder(context)
            .setTitle("Yakıt Miktar (litre)")
            //.setMessage("Toplam tutar:")
            .setView(container)
            .setCancelable(true)
            .setPositiveButton("İleri", null)

        // Diyalogu oluştur ve ekranda göster
        val dialog = builder.create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val yakitmiktar = numberInput.text.toString()

            if (yakitmiktar.isNotEmpty()) {
                dialog.dismiss() // Doğru giriş yapıldı, bu diyalogu kapat
                fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                    .addOnSuccessListener { location ->
                        if (location != null) {
                            val yakitnoktasi = GeoPoint(location.latitude, location.longitude)
                            val timeName = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
                            var yakit = yakit(
                                lat = yakitnoktasi.latitude,
                                lng = yakitnoktasi.longitude,
                                dateName = timeName,
                                vehicleName = selectedVehicle,
                                tutar =  yakittutar,
                                litre = yakitmiktar.toDouble()
                            )
                            lifecycleScope.launch(Dispatchers.IO) {
                                db.tripDao().insertyakit(yakit)
                            }
                        }
                    }
            } else {
                Toast.makeText(context, "Boş bırakmayın!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showVehicleSelectionDialog() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val savedVehicles = prefs.getStringSet(VEHICLE_LIST_KEY, setOf("Yaya"))?.toMutableList() ?: mutableListOf("Yaya")

        val displayList = savedVehicles.toMutableList()
        displayList.add("+ Yeni Araç Ekle")

        val builder = AlertDialog.Builder(this)
        builder.setTitle("Hangi Aracı Kullanıyorsunuz?")
        builder.setCancelable(false)

        // Kısa tıklama
        builder.setItems(displayList.toTypedArray()) { _, which ->
            if (which == displayList.size - 1) {
                showAddVehicleDialog(savedVehicles)
            } else {
                selectedVehicle = displayList[which]
                Toast.makeText(this, "Seçilen Araç: $selectedVehicle", Toast.LENGTH_SHORT).show()
                aracbilgisi.text = selectedVehicle
            }
        }
        val dialog = builder.create()
        dialog.show()

        // Uzun basma (Long Click)
        dialog.listView.setOnItemLongClickListener { _, _, position, _ ->
            val clickedItem = displayList[position]

            if (position == displayList.size - 1) {
                // "+ Yeni Araç Ekle" butonuna uzun basılırsa
            } else if (clickedItem == "Yaya") {
                // Varsayılan "Yaya" profili silinmesin
                Toast.makeText(this, "Varsayılan 'Yaya' seçeneği silinemez.", Toast.LENGTH_SHORT).show()
            } else {
                // Silme onayı dialogunu göstermeden önce mevcuttaki dialogu kapat
                dialog.dismiss()
                showDeleteVehicleDialog(clickedItem, savedVehicles)
            }
            true
        }
    }

    // Silme onayı alıp SharedPreferences'tan aracı temizleyen fonksiyon
    private fun showDeleteVehicleDialog(vehicleToDelete: String, savedVehicles: MutableList<String>) {
        AlertDialog.Builder(this)
            .setTitle("Aracı Sil")
            .setMessage("'$vehicleToDelete' adlı aracı silmek istediğinize emin misiniz?\n (Artık bu araç için kayıtlı verileri göremeyebilirsiniz.)")
            .setPositiveButton("Sil") { _, _ ->
                // Aracı listeden çıkar
                savedVehicles.remove(vehicleToDelete)

                // SharedPreferences'ı yeni liste ile güncelleme işlemi
                val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                prefs.edit().putStringSet(VEHICLE_LIST_KEY, savedVehicles.toSet()).apply()

                Toast.makeText(this, "$vehicleToDelete silindi.", Toast.LENGTH_SHORT).show()

                // Şu an seçili olan araç silindiğinde "Yaya" aracını seçer
                if (selectedVehicle == vehicleToDelete) {
                    selectedVehicle = "Yaya"
                    aracbilgisi.text = "Yaya"
                }

                // Listeyi güncel haliyle yeniden aç
                showVehicleSelectionDialog()
            }
            .setNegativeButton("İptal") { _, _ ->
                // Kullanıcı silmekten vazgeçerse menüyü tekrar göster
                showVehicleSelectionDialog()
            }
            .show()
    }

    private fun showAddVehicleDialog(currentVehicles: MutableList<String>) {
        val builder = AlertDialog.Builder(this)
        builder.setTitle("Yeni Araç Ekle")
        val input = EditText(this)
        input.setPadding(40, 40, 40, 40)
        builder.setView(input)

        builder.setPositiveButton("Ekle") { _, _ ->
            val newVehicle = input.text.toString().trim()
            if (newVehicle.isNotEmpty()) {
                currentVehicles.add(newVehicle)
                val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                prefs.edit().putStringSet(VEHICLE_LIST_KEY, currentVehicles.toSet()).apply()
                selectedVehicle = newVehicle
                Toast.makeText(this, "$selectedVehicle seçildi", Toast.LENGTH_SHORT).show()
                aracbilgisi.text = "$selectedVehicle"
            } else {
                showVehicleSelectionDialog()
            }
        }
        builder.setNegativeButton("İptal") { _, _ -> showVehicleSelectionDialog() }
        builder.show()
    }

    private fun showTripsMenu() {
        if (tripsList.isEmpty()) {
            Toast.makeText(this, "Kayıtlı gezinti bulunamadı.", Toast.LENGTH_LONG).show()
            return
        }

        // Listedeki isimleri oluştur
        val tripNames = tripsList.map { "${it.dateName} - ${it.vehicleName}" }.toTypedArray()

        val builder = AlertDialog.Builder(this)
        builder.setTitle("Geçmiş Gezintiler")

        builder.setItems(tripNames) { _, which ->
            if (!isRecording) {
                val selectedTripId = tripsList[which].id

                selectedTripIdToExport = selectedTripId
                val rawTripName = tripNames[which].toString()
                selectedTripNameToExport = rawTripName.replace(" ", "_")

                loadTripToMap(selectedTripId)
                Toast.makeText(this, "Gezinti Yükleniyor...", Toast.LENGTH_SHORT).show()
                aracbilgisi.text = tripsList[which].dateName + " - " + tripsList[which].vehicleName
            } else {
                Toast.makeText(this, "Kayıt sırasında açılamaz!", Toast.LENGTH_SHORT).show()
            }
        }
        builder.setNegativeButton("Kapat", null)

        // Listeye uzun basma olayını ekleyebilmek için dialogu önce create sonra show yap
        val dialog = builder.create()
        dialog.show()

        // Uzun basma dinleyicisi
        dialog.listView.setOnItemLongClickListener { _, _, position, _ ->
            if (isRecording) {
                Toast.makeText(this, "Kayıt sırasında silme işlemi yapılamaz!", Toast.LENGTH_SHORT).show()
                return@setOnItemLongClickListener true
            }

            val selectedTrip = tripsList[position]
            val tripNameToDelete = tripNames[position]
            val selectedTripid = tripsList[position].id

            // Silme onay dialogunu açmadan önce üst üste binmemesi için mevcut gezintiler listesini kapat
            dialog.dismiss()

            // Sizin hazırlayacağınız silme fonksiyonunu çağırıyoruz
            showDeleteTripDialog(selectedTrip, tripNameToDelete, selectedTripid)

            true
        }
    }

    // Onay ve silme fonksiyonu
    private fun showDeleteTripDialog(tripToDelete: Trip, tripName: String, selectedTripid: Long) { // TripEntity kendi model sınıfınızın adı olmalı
        AlertDialog.Builder(this)
            .setTitle("Gezintiyi Sil")
            .setMessage("'$tripName' kaydını silmek istediğinize emin misiniz?")
            .setPositiveButton("Sil") { _, _ ->
                deleteTripAndPoints(selectedTripid)
                true

            }
            .setNegativeButton("İptal") { _, _ ->
                // Kullanıcı silmekten vazgeçerse ana menüyü tekrar göster
                showTripsMenu()
            }
            .show()
    }

    private fun showCancelTripDialog(selectedTripid: Long) {
        AlertDialog.Builder(this)
            .setTitle("Gezintiyi İptal Et")
            .setMessage("Kaydı iptal etmek istediğinize emin misiniz?")
            .setPositiveButton("Evet") { _, _ ->
                stopRecording()
                haritayiTemizle()
                deleteTripAndPoints(selectedTripid)
                val button2: Button = findViewById(R.id.btnStart)
                button2.text = "Başlat"
                val button3: Button = findViewById(R.id.btnmenu)
                button3.text = "Menu"
                val button: Button = findViewById(R.id.btnStop)
                button.text = "Çıkış"
                true

            }
            .setNegativeButton("Hayır") { _, _ ->
                true
            }
            .show()
    }

    private fun showExitDialog() {
        AlertDialog.Builder(this)
            .setTitle("Çıkış")
            .setMessage("Uygulamayı kapatmak istediğinize emin misiniz?")
            .setPositiveButton("Evet") { _, _ -> finishAffinity() }
            .setNegativeButton("İptal", null)
            .show()
    }

    @SuppressLint("MissingPermission")

    private fun startRecording() {
        if (selectedVehicle.isEmpty()) {
            Toast.makeText(this, "Lütfen araç seçin!", Toast.LENGTH_SHORT).show()
            showVehicleSelectionDialog()
            return
        }

        isRecording = true
        totalDistanceMeters = 0.0
        tvDistance.text = "0\nm"
        tvTriptime.text = "0\ndk"
        odemebilgisi.text = ""
        lastLocation = null
        lastFinalSpeedMs = 0f // Hız hafızasını sıfırla

        lastLocGx = currentGx
        lastLocGy = currentGy
        lastLocGz = currentGz

        needsCalibration = true // İbre kalibrasyonunu başlat

        haritayiTemizle()

        // Arka plan koruması (WakeLock Service)
        val serviceIntent = Intent(this, TrackingService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }

        val tripName = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        lifecycleScope.launch(Dispatchers.IO) {
            currentTripId = db.tripDao().insertTrip(Trip(dateName = tripName, vehicleName = selectedVehicle, odemetutar = 0, odemeyontemi = "--"))
            //Android Auto
            GezinikAutoBridge.kayitBasladi(
                tripId = currentTripId,
                aracAdi = selectedVehicle // Seçili araç adını tuttuğunuz değişken
            )
            withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Kayıt Başladı", Toast.LENGTH_SHORT).show()
                    loadTripsList()
                }
            }

        // GPS: 0.5 saniyede(500 ms) bir veri alsın
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 500)
            .setMinUpdateIntervalMillis(500)
            .build()

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper())
        }

        // G-sensor gecikmesiz oyun modu (0.02 saniye)
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    private fun stopRecording() {
        isRecording = false
        fusedLocationClient.removeLocationUpdates(locationCallback)
        sensorManager.unregisterListener(this)

        velocityCheck(currentTripId)

        val serviceIntent = Intent(this, TrackingService::class.java)
        stopService(serviceIntent)

        Toast.makeText(this, "Kayıt Durduruldu", Toast.LENGTH_SHORT).show()
        tvDistance.text = "0\nm"
        tvSpeed.text = "0\nkm/h"
        tvTriptime.text = "0\ndk"
        odemebilgisi.text = ""
    }

    private fun setupLocationCallback() {
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                locationResult.lastLocation?.let { location ->
                    if (isRecording) {
                        processNewLocation(location)
                    }
                }
            }
        }
    }

    private fun processNewLocation(location: Location) {
        var finalSpeedKmh = 0f
        var finalSpeedMs = 0f

        if (lastLocation != null) {
            val gpsDistance = lastLocation!!.distanceTo(location).toDouble()
            val timeDiff = (location.time - lastLocation!!.time) / 1000f // Geçen süre (sn)

            if (timeDiff > 0) {
                // SADECE GPS KULLANARAK HIZ HESAPLAMA
                if (location.hasSpeed() && location.speed > 0) {
                    // Cihaz donanımsal hız veriyorsa (En hassas olanı) onu kullan
                    finalSpeedMs = location.speed
                } else {
                    //Vermiyorsa koordinat farkı ve zamandan hızı bul
                finalSpeedMs = (gpsDistance / timeDiff).toFloat()
                }
                //G-sensor ile duragan konum ve hiz duzeltmesi
                if (lastFinalSpeedMs < 0.1 && finalSpeedMs < 1.35){
                    if (Math.abs((currentGx - lastGx)) < 0.1){
                        if (Math.abs((currentGy - lastGy)) < 0.1){
                            if (Math.abs((currentGz - lastGz)) < 0.1){
                                finalSpeedMs = 0f
                                location.latitude = lastLocation!!.latitude
                                location.longitude = lastLocation!!.longitude
                            }
                        }
                    } else {
                        val gsensorluhiz = Math.abs((currentGx - lastGx))*Math.abs((currentGx - lastGx)) + Math.abs((currentGy - lastGy))*Math.abs((currentGy - lastGy)) + Math.abs((currentGz - lastGz))*Math.abs((currentGz - lastGz))
                        if (gsensorluhiz < finalSpeedMs){
                            finalSpeedMs = gsensorluhiz
                            location.latitude = lastLocation!!.latitude
                            location.longitude = lastLocation!!.longitude
                        }
                    }
                }
                finalSpeedKmh = finalSpeedMs * 3.6f
                totalDistanceMeters += (finalSpeedMs * timeDiff)

            }
        }  else {
            val ilknokta: org.osmdroid.util.GeoPoint = org.osmdroid.util.GeoPoint(location.latitude, location.longitude)
            mapView.controller.animateTo(ilknokta, 19.0, 1L)
            mapView.invalidate()
        }

        // ARAYÜZÜ (GÖSTERGELERİ) GÜNCELLE
        tvSpeed.text = "${finalSpeedKmh.toInt()}\nkm/h" //String.format(Locale.getDefault(), "%.1f\nkm/h", finalSpeedKmh)
        totaltriptime(currentTripId)
        if (totalDistanceMeters < 1000.0) {
            tvDistance.text = "${totalDistanceMeters.toInt()}\nm"
        } else {
            val km = totalDistanceMeters / 1000.0
            tvDistance.text = String.format(Locale.getDefault(), "%.2f\nkm", km)
        }

        // VERİTABANINA KAYDET
        val point = RoutePoint(
            tripId = currentTripId,
            lat = location.latitude,
            lng = location.longitude,
            speedKmh = finalSpeedKmh,
            pointTime = System.currentTimeMillis(),
            gX = currentGx, // G-Sensör verileri veritabanına kaydedilmeye devam eder
            gY = currentGy,
            gZ = currentGz,
            distanceMeters = totalDistanceMeters,
            comment = pendingComment
        )

        lifecycleScope.launch(Dispatchers.IO) {
            db.tripDao().insertRoutePoint(point)
        }
        //Android Auto
        GezinikAutoBridge.yeniKonumGeldi(
            lat = location.latitude,
            lng = location.longitude,
            speedKmh = finalSpeedKmh,
            toplamMesafeMetre = totalDistanceMeters
        )

        noktaekle(point, lastLocation)

        lastLocation = location
        lastFinalSpeedMs = finalSpeedMs
        lastGx = currentGx
        lastGy = currentGy
        lastGz = currentGz
        pendingComment = null
    }

    private fun noktaekle(point: RoutePoint, prevLocation: Location?) {
        val currentLatLng = LatLng(point.lat, point.lng)

        // 0 km/h: Yeşil (Hue 120), 90 km/h: Kırmızı (Hue 0)
        val anlikHiz = (point.speedKmh / 90f).coerceIn(0f, 1f)
        val colorHue = 120f * (1f - anlikHiz)
        val routeColor = Color.HSVToColor(floatArrayOf(colorHue, 1f, 1f))
        val segmentRengi = routeColor

        if (prevLocation != null) {
            val prevLatLng = LatLng(prevLocation.latitude, prevLocation.longitude)
            val segmentPolyline = Polyline(mapView).apply {
                setPoints(
                    listOf(
                        GeoPoint(prevLatLng.latitude, prevLatLng.longitude),
                        GeoPoint(currentLatLng.latitude, currentLatLng.longitude)
                    )
                )
                outlinePaint.color = segmentRengi
                outlinePaint.strokeWidth = 14f
                outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                outlinePaint.isAntiAlias = true
            }
            segmentPolyline.setOnClickListener { _, _, _ -> true }
            segmentPolyline.infoWindow = null
            // Harita katmanlarına ekle
            mapView.overlays.add(segmentPolyline)
            rotaCizgileriListesi.add(segmentPolyline)

            val marker = Marker(mapView).apply {
                val geoPoint = GeoPoint(point.lat, point.lng)
                position = geoPoint
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER) // Merkez hizalama

                if (!point.comment.isNullOrEmpty()) {
                    // Yorum varsa
                    title = "Yorum"
                    snippet = point.comment
                    icon = getOsmSmallDotIcon(Color.BLUE)
                } else {
                    // Yorum yoksa, hıza göre renklendirilmiş nokta
                    title = "Hız Bilgisi"
                    snippet = "Hız: %.1f km/h".format(point.speedKmh)
                    icon = getOsmSmallDotIcon(routeColor)
                }
            }
            // Marker'a tıklandığında baloncuğun düzgün açılması için osmdroid otomatik yönetir
            // Harita katmanlarına ekle
            mapView.overlays.add(marker)
            markerlarListesi.add(marker)
        }
        mapView.controller.setCenter(GeoPoint(point.lat, point.lng))

        if (point.speedKmh < 10f){
            mapView.controller.setZoom(20.0)
        } else if (point.speedKmh < 30f && point.speedKmh > 10f){
            mapView.controller.setZoom(19.0)
        } else if (point.speedKmh < 50f && point.speedKmh > 30f){
            mapView.controller.setZoom(18.0)
        } else if (point.speedKmh > 50f){
            mapView.controller.setZoom(17.0)
        }
        mapView.invalidate()
    }

    fun gecmisRotayiGoster(kayitliKonumlar: List<RoutePoint>) {
        haritayiTemizle()
        if (kayitliKonumlar.isEmpty()) return

        // Room Entity listesini GeoPoint listesine çevir
        val geoPoints = kayitliKonumlar.map { GeoPoint(it.lat, it.lng) }

        // Noktalar arası her bir segmenti ayrı bir Polyline olarak çiz
        for (i in 0 until kayitliKonumlar.size - 1) {
            val baslangicNoktasi = kayitliKonumlar[i]
            val bitisNoktasi = kayitliKonumlar[i + 1]
            val speedRatio = (baslangicNoktasi .speedKmh / 90f).coerceIn(0f, 1f)
            val colorHue = 120f * (1f - speedRatio)
            val routeColor = Color.HSVToColor(floatArrayOf(colorHue, 1f, 1f))

            // Hıza göre rengi hesapla (0 km/h -> Yeşil, 90+ km/h -> Kırmızı)
            val segmentRengi = routeColor

            // Küçük segment çizgisi
            val segmentPolyline = Polyline(mapView).apply {
                setPoints(listOf(
                    GeoPoint(baslangicNoktasi.lat, baslangicNoktasi.lng),
                    GeoPoint(bitisNoktasi.lat, bitisNoktasi.lng)
                ))
                outlinePaint.color = segmentRengi
                outlinePaint.strokeWidth = 14f
                outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                outlinePaint.isAntiAlias = true
            }
            segmentPolyline.setOnClickListener { _, _, _ -> true }
            segmentPolyline.infoWindow = null
            // Harita katmanlarına ekle
            mapView.overlays.add(segmentPolyline)
            rotaCizgileriListesi.add(segmentPolyline)
        }
        var sayi: Int = 0
        for (point in kayitliKonumlar) {
            sayi = sayi + 1
            val geoPoint = GeoPoint(point.lat, point.lng)
            val speedRatio = (point.speedKmh / 90f).coerceIn(0f, 1f)
            val colorHue = 120f * (1f - speedRatio)
            val routeColor = Color.HSVToColor(floatArrayOf(colorHue, 1f, 1f))

            val marker = Marker(mapView).apply {
                position = geoPoint
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER) // Merkez hizalama


                if (sayi == 1) {
                    // Yorum varsa
                    title = "Başlangıç"
                    snippet = point.comment
                    icon = getOsmBigDotIcon(Color.CYAN)
                }
                else if (sayi == kayitliKonumlar.size) {
                    // Yorum varsa
                    title = "Bitiş"
                    snippet = point.comment
                    icon = getOsmBigDotIcon(Color.LTGRAY)
                } else {
                    if (!point.comment.isNullOrEmpty()) {
                        // Yorum varsa
                        title = "Yorum"
                        snippet = point.comment
                        icon = getOsmSmallDotIcon(Color.BLUE)
                    } else {
                        // Yorum yoksa, hıza göre renklendirilmiş nokta
                        title = "Hız Bilgisi"
                        snippet = "Hız: %.1f km/h".format(point.speedKmh)
                        icon = getOsmSmallDotIcon(routeColor)
                    }
                }
            }
            // Marker'a tıklandığında baloncuğun düzgün açılması için osmdroid otomatik yönetir
            // Harita katmanlarına ekle
            mapView.overlays.add(marker)
            markerlarListesi.add(marker)
        }

        // Rotanın tamamını ekrana sığdır
        if (geoPoints.size >= 2) {
            val sinirlar = BoundingBox.fromGeoPoints(geoPoints)
            mapView.post {
                mapView.zoomToBoundingBox(sinirlar, true, 100)
            }
        } else {
            mapView.controller.setCenter(geoPoints.first())
        }
        mapView.invalidate()
    }

    private fun getOsmSmallDotIcon(color: Int): android.graphics.drawable.Drawable {
        val size = 30 // Piksel cinsinden
        val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)

        val paint = android.graphics.Paint().apply {
            this.color = color
            isAntiAlias = true
            style = android.graphics.Paint.Style.FILL
        }
        // Ortaya küçük bir daire çiz
        canvas.drawCircle((size / 2).toFloat(), (size / 2).toFloat(), (size / 3).toFloat(), paint)

        return android.graphics.drawable.BitmapDrawable(resources, bitmap)
    }

    private fun getOsmBigDotIcon(icRenk: Int): android.graphics.drawable.Drawable {
        val boyut = 54 // İkonun piksel cinsinden genişliği ve yüksekliği

        // Şeffaf ve boş bir Bitmap oluştur
        val bitmap = Bitmap.createBitmap(boyut, boyut, Bitmap.Config.ARGB_8888)

        // Bu Bitmap üzerine çizim yapabilmek için Canvas (tuval) oluştur
        val canvas = Canvas(bitmap)

        // Fırçaları (Paint) ayarla
        val icDolguFircasi = Paint().apply {
            color = icRenk
            style = Paint.Style.FILL
            isAntiAlias = true
        }

        val disKenarlikFircasi = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.STROKE // Sadece dış çizgi
            strokeWidth = 8f           // Çizgi kalınlığı
            isAntiAlias = true
        }

        // Şekli Çiz (Tam ortaya bir daire)
        val merkez = boyut / 2f
        val yariCap = (boyut / 2f) - 8f // Çizgiler dışarı taşmaması için kenarlık payı

        // Önce renkli iç dolguyu, sonra üzerine beyaz kenarlığı çiz
        canvas.drawCircle(merkez, merkez, yariCap, icDolguFircasi)
        canvas.drawCircle(merkez, merkez, yariCap, disKenarlikFircasi)

        // Osmdroid'in kullanabilmesi için Bitmap'i Drawable nesnesine çevir
        return BitmapDrawable(Resources.getSystem(), bitmap)
    }

    private fun loadTripToMap(tripId: Long) {
        lifecycleScope.launch(Dispatchers.IO) {
            val points = db.tripDao().getRoutePoints(tripId)
            withContext(Dispatchers.Main) {
                if (points.isEmpty()) return@withContext
                gecmisRotayiGoster(points)
            }
            totaltriptime(tripId)//toplam sure gosterimi
            totaltripdistance(tripId)//toplam mesafe gosterimi
            tripodeme(tripId)// tutar ve odeme yontemi gosterimi
        }
    }

    private fun totaltriptime(tripId: Long) { //toplam gezinti suresi hesaplama fonksiyonu
        var tripStopTime = 0L
        var tripStartTime = 0L
        lifecycleScope.launch(Dispatchers.IO) {
            tripStopTime = db.tripDao().tripStoptime(tripId) ?: 0L
            tripStartTime = db.tripDao().tripStarttime(tripId) ?: 0L
            var totalTrip = (tripStopTime - tripStartTime) / 60000
            if (totalTrip < 0.1){
                totalTrip = 0
            }
            withContext(Dispatchers.Main) {
                tvTriptime.text = "${totalTrip.toInt()}\ndk"//(tripStopTime - tripStartTime)/60000
            }
        }
    }
    private fun totaltripdistance(tripId: Long) { //toplam gezinti mesafesi gosterme fonksiyonu
        lifecycleScope.launch(Dispatchers.IO) {
            var totaldistance = db.tripDao().tripdistance(tripId) ?: 0L
            totaldistance=totaldistance.toInt()
            if(totaldistance > 1000){
                totaldistance = totaldistance/1000.0
                withContext(Dispatchers.Main) {
                    tvDistance.text = "${totaldistance.toInt()}\nkm"
                }
            }else{
                withContext(Dispatchers.Main) {
                    tvDistance.text = "${totaldistance.toInt()}\nm"
                }
            }

        }
    }

    private fun tripodeme(id: Long) { //odeme tutar ve yontem goruntuleme fonksiyonu
        lifecycleScope.launch(Dispatchers.IO) {
            val tripodemety = db.tripDao().odemety(id)
            var tripodemet = tripodemety[0].odemetutar
            var tripodemey = tripodemety[0].odemeyontemi
            withContext(Dispatchers.Main) {
                odemebilgisi.text = "$tripodemet TL\n $tripodemey"
            }
        }
    }

    private fun velocityCheck(tripId: Long) { // hatalı hız verisi düzeltme fonksiyonu
        lifecycleScope.launch(Dispatchers.IO) {
            var velocitysl: List<Float> = db.tripDao().tripvelocity(tripId)
            val velocitys: FloatArray = velocitysl.toFloatArray()
            var pointTl: List<Long> = db.tripDao().tripvelocitytime(tripId)
            val pointT: LongArray = pointTl.toLongArray()
            var distmeterl: List<Double> = db.tripDao().tripvelocitydist(tripId)
            val distmeter: DoubleArray = distmeterl.toDoubleArray()
            var velocity1: Float = 0F
            var velocity2: Float = 0F
            var velocity3: Float = 0F
            var velocityn: Float = 0F
            var distanceMeters0: Double = 0.0
            var distanceMeters23c: Double = 0.0
            var distanceMeters12c: Double = 0.0
            var y: Int = 0
            for(x in velocitys) {
                velocity1 = velocity2
                velocity2 = velocity3
                velocity3 = x
                if ((y+1) < velocitys.size && y > 1) {
                    if(velocity2 == 0F){
                        if(velocity1 > 10.0 && velocity3 > 10.0 ){
                            distanceMeters0 = distmeter[y] + 2*distmeter[y - 1] - distmeter[y - 2] // v=0 noktasindan once ve sonra katedilen toplam mesafe
                            distanceMeters23c = ((velocity3/3.6)/2)*(((pointT[y]-pointT[y-1])/1000).toDouble())*0.8
                            distanceMeters12c = ((velocity1/3.6)/2)*(((pointT[y-1]-pointT[y-2])/1000).toDouble())*0.8
                            if (distanceMeters0 > distanceMeters23c + distanceMeters12c) {
                                velocityn = (velocity1 + velocity3) / 2
                                db.tripDao().tripvelocityc(tripId, velocityn, pointT[y])
                            }
                        }
                    }

                }
                y = y + 1
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_ACCELEROMETER) {
            currentGx = event.values[0]
            currentGy = event.values[1]
            currentGz = event.values[2]

            if (needsCalibration) {
                offsetX = currentGx
                offsetY = currentGy
                offsetZ = currentGz
                needsCalibration = false
            }

            val correctedX = currentGx - offsetX
            val correctedY = currentGy - offsetY
            val correctedZ = currentGz - offsetZ
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun loadTripsList() {
        lifecycleScope.launch(Dispatchers.IO) {
            tripsList = db.tripDao().getAllTrips()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        toneGenerator?.release()
    }

    private val PERMISSION_REQUEST_CODE = 1001

    private fun checkAndRequestPermissions() {
        val permissionsToRequest = mutableListOf<String>()

        // Konum izni kontrolü
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissionsToRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
            permissionsToRequest.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }

        // Android 13 (API 33) ve üzeri için Bildirim izni kontrolü (Arka plan servisi için)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        // Eğer eksik izin varsa kullanıcıya sor
        if (permissionsToRequest.isNotEmpty()) {
            ActivityCompat.requestPermissions(
                this,
                permissionsToRequest.toTypedArray(),
                PERMISSION_REQUEST_CODE
            )
        }
    }
    private fun exportDatabaseToCSV(uri: Uri, context: Context, tripId: Long) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(context)

                val tripRecords = db.tripDao().getRoutePoints(tripId)

                // Eğer seçilen gezintiye ait veri yoksa işlemi iptal et
                if (tripRecords.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Bu gezintiye ait veri bulunamadı!", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                    // Başlık satırı
                    writer.write("Trip ID,Enlem,Boylam,Hiz (km/h),Zaman(ms),gX,gY,gZ,Mesafe (m),Yorum\n")

                    // Sadece bu gezintiye ait olan tripRecords listesi
                    tripRecords.forEach { record ->
                        val line = "${record.tripId},${record.lat},${record.lng},${record.speedKmh},${record.pointTime},${record.gX},${record.gY},${record.gZ},${record.distanceMeters},\"${record.comment ?: ""}\"\n"
                        writer.write(line)
                    }
                }

                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Seçili gezinti başarıyla dışa aktarıldı!", Toast.LENGTH_LONG).show()
                }

            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Hata oluştu: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun importDatabaseFromCSV(uri: Uri, context: Context, fileName: String) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val contentResolver = context.contentResolver
                val db = AppDatabase.getDatabase(context)
                val importedPoints = mutableListOf<RoutePoint>()

                // Dosya ismiyle yeni bir gezinti kaydı oluştur
                val newTrip = Trip(
                    dateName = fileName, // Dosya ismini doğrudan Gezinti ismi
                    vehicleName = "(d.a.)",
                    odemetutar = 0,
                    odemeyontemi = ""
                )

                // Yeni gezintiyi ekle ve oluşan benzersiz yeni tripId'yi al
                val newTripId = db.tripDao().insertTrip(newTrip)

                if (newTripId <= 0L) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Gezinti oluşturulamadı!", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                // CSV'den oku ve yeni ID'yi kullan
                contentResolver.openInputStream(uri)?.use { inputStream ->
                    BufferedReader(InputStreamReader(inputStream)).useLines { lines ->
                        lines.drop(1).forEach { line ->
                            val tokens = line.split(",")
                            if (tokens.size >= 7) {
                                // tokens[0] içerisindeki eski ID'yi kullanma
                                val lat = tokens[1].toDoubleOrNull() ?: 0.0
                                val lng = tokens[2].toDoubleOrNull() ?: 0.0
                                val speedKmh = tokens[3].toFloatOrNull() ?: 0f
                                val pointTime = tokens[4].toLongOrNull() ?: 0L
                                val gX = tokens[5].toFloatOrNull() ?: 0f
                                val gY = tokens[6].toFloatOrNull() ?: 0f
                                val gZ = tokens[7].toFloatOrNull() ?: 0f
                                val distanceMeters = tokens[8].toDoubleOrNull() ?: 0.0

                                // Yorum kısmını temizle
                                val rawComment = tokens[6]
                                val comment = rawComment.removePrefix("\"").removeSuffix("\"").takeIf { it.isNotEmpty() }

                                // RoutePoint nesnesine yeni ID (newTripId) ver
                                val routePoint = RoutePoint(
                                    tripId = newTripId,
                                    lat = lat,
                                    lng = lng,
                                    speedKmh = speedKmh,
                                    pointTime = pointTime,
                                    gX = gX,
                                    gY = gY,
                                    gZ = gZ,
                                    distanceMeters = distanceMeters,
                                    comment = comment
                                )
                                importedPoints.add(routePoint)
                            }
                        }
                    }
                }

                // Tüm noktaları veritabanına tek seferde kaydet
                if (importedPoints.isNotEmpty()) {
                    db.tripDao().insertRoutePoints(importedPoints)
                }

                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "'$fileName' başarıyla içe aktarıldı!", Toast.LENGTH_LONG).show()
                    loadTripsList()
                }

            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Hata oluştu: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }


    private fun deleteTripAndPoints(tripId: Long) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Gezintiye ait tüm rota noktalarını sil
                db.tripDao().deleteRoutePointsByTripId(tripId)

                // Ana gezinti kaydını sil
                db.tripDao().deleteTripById(tripId)

                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Gezinti başarıyla silindi!", Toast.LENGTH_SHORT).show()
                }
                loadTripsList()
                selectedTripNameToExport = "gezinik_veriler"//son secilen trip ile baglantiyi kopar
                selectedTripIdToExport = -1L //son secilen trip ile baglantiyi kopar
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Hata oluştu: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    private fun haritaKatmanlariniHazirla() {
        // Rota çizgisi nesnesini bir kez oluşturup haritaya ekle
        rotaPolyline = Polyline(mapView).apply {
            outlinePaint.color = android.graphics.Color.parseColor("#1976D2")
            outlinePaint.strokeWidth = 14f
            outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
            outlinePaint.isAntiAlias = true
        }
        mapView.overlays.add(rotaPolyline)

        // Mevcut konumu gösterecek işaretçi (Marker)
        konumMarker = Marker(mapView).apply {
            title = "Mevcut Konum"
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        }
    }

    fun haritayiTemizle() {
        // Haritadaki tüm eski çizgi parçalarını kaldır
        mapView.overlays.removeAll(rotaCizgileriListesi)
        rotaCizgileriListesi.clear()

        // Haritadaki tüm eski marker'ları kaldır
        mapView.overlays.removeAll(markerlarListesi)
        markerlarListesi.clear()

        // Tüm markerlar üzerinde döngüye girip açık pencerelerini kapat
        for (marker in markerlarListesi) {
            marker.closeInfoWindow()
        }

        mapView.invalidate()
    }

    fun showDateRangePickerDialog() {
        val bugun = MaterialDatePicker.todayInUtcMilliseconds()
        val ayBasi = MaterialDatePicker.thisMonthInUtcMilliseconds()

        //Filtre icin arac secimi
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val savedVehicles = prefs.getStringSet(VEHICLE_LIST_KEY, setOf("Yaya"))?.toMutableList() ?: mutableListOf("Yaya")

        val displayList = savedVehicles.toMutableList()

        val builder = AlertDialog.Builder(this)
        builder.setTitle("Hangi Araç?")
        builder.setCancelable(true)

        // Arac sectikten sonra kisa tıklama
        builder.setItems(displayList.toTypedArray()) { _, which ->
            vehicleNameLS = displayList[which]
            //tarih secimine gec
            val dateRangePicker = MaterialDatePicker.Builder.dateRangePicker()
                .setTheme(com.google.android.material.R.style.ThemeOverlay_Material3_MaterialCalendar)
                .setTitleText("-- ${vehicleNameLS} -- Tarih Aralığını Seçin")
                .setSelection(androidx.core.util.Pair(ayBasi, bugun))
                .setPositiveButtonText("Sorgula")
                .setNegativeButtonText("İptal")
                .build()

            dateRangePicker.addOnPositiveButtonClickListener { selection ->
                val startDate0 = selection.first
                val endDate = selection.second
                val adjustedEndDate0 = endDate + (24 * 60 * 60 * 1000) - 1
                val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                val sdf2 = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
                val startDate1 = startDate0.toLong()
                startDate2  = sdf2.format(Date(startDate1))

                val adjustedEndDate1 = adjustedEndDate0.toLong()
                val adjustedEndDate  = sdf.format(Date(adjustedEndDate1))
                adjustedEndDate2  = sdf2.format(Date(adjustedEndDate1))

                fetchTripsByDateRange(startDate0, adjustedEndDate0, vehicleNameLS)
            }

            dateRangePicker.show(supportFragmentManager, "DATE_RANGE_PICKER")
        }
        val dialog = builder.create()
        dialog.show()


    }

    private fun fetchTripsByDateRange(startDate: Long, endDate: Long, vehicleNamef: String) {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val startDate2 = startDate
        val startDate1  = sdf.format(Date(startDate2))
        val adjustedEndDate2 = endDate
        val adjustedEndDate1  = sdf.format(Date(adjustedEndDate2))

        lifecycleScope.launch(Dispatchers.IO) {
            val filteredTrips = db.tripDao().tarihfiltre(startDate1, adjustedEndDate1, vehicleNamef)
            val filteredyakit = db.tripDao().tarihyakit(startDate1, adjustedEndDate1, vehicleNamef)

            withContext(Dispatchers.Main) {
                filteredTripsdflt = filteredTrips
                filteredyakitdflt = filteredyakit
                startDatedflt = startDate
                endDatedflt = endDate
                showResultsDialog(filteredTrips, filteredyakit, startDate, endDate, vehicleNamef)
            }
        }
    }

    private fun showResultsDialog(filteredTrips: List<odemeekrani>, filteredyakit: List<yakit>, startDate: Long, endDate: Long, vehicleNamef: String ) {
        if (filteredTrips.isEmpty() && filteredyakit.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Sorgu Sonuçları")
                .setMessage("Seçilen tarih aralığında kayıt bulunamadı.")
                .setPositiveButton("Tamam", null)
                .show()
            return
        }

        var toplamodemetutar = 0
        var toplamkarttutar = 0
        var toplamnakittutar = 0
        var toplamhavaleefttutar = 0
        for (trip in filteredTrips) {
            toplamodemetutar += trip.odemetutar
            if (trip.odemeyontemi == "Kart"){toplamkarttutar += trip.odemetutar}
            if (trip.odemeyontemi == "Nakit"){toplamnakittutar += trip.odemetutar}
            if (trip.odemeyontemi == "Havale/EFT"){toplamhavaleefttutar += trip.odemetutar}
        }
        var toplamyakitgider = 0.0
        for (yakit in filteredyakit) {
            toplamyakitgider += yakit.tutar
        }
        var toplamodemetutarz = toplamodemetutar.toDouble()
        toplamodemetutarz = toplamodemetutarz - toplamyakitgider

        val startDate0 = startDate
        val endDate = endDate
        val adjustedEndDate0 = endDate.toLong() + (24 * 60 * 60 * 1000) - 1
        val sdf2 = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
        val startDate1 = startDate0.toLong()
        startDate2  = sdf2.format(Date(startDate1))
        val adjustedEndDate1 = adjustedEndDate0
        adjustedEndDate2  = sdf2.format(Date(adjustedEndDate1))

        val ozetBaslik = TextView(this).apply {
            text = "${startDate2} - ${adjustedEndDate2} -- ${vehicleNamef} \n --> Net Toplam : ${toplamodemetutarz} TL <-- \n Nakit : ${toplamnakittutar} TL | Kart : ${toplamkarttutar} TL | Havale/EFT : ${toplamhavaleefttutar} TL \n Yakıt Gideri : ${toplamyakitgider} TL"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(48, 36, 48, 24)
        }

        val birlesikKayitlar: List<SorguKaydi> = (
                filteredTrips.map { SorguKaydi.Gezinti(it) } +
                        filteredyakit.map { SorguKaydi.Yakit(it) }
                ).sortedByDescending { it.dateName } // Yeniden eskiye sıralar

        val listeMetinleri = birlesikKayitlar.map { it.metin }.toTypedArray()

        AlertDialog.Builder(this)
            .setCustomTitle(ozetBaslik)
            .setItems(listeMetinleri) { _, which ->
                when (val secilen = birlesikKayitlar[which]) {
                    is SorguKaydi.Yakit -> {
                        // Tıklanan satır verisini veritabanından al, haritada göster
                        lifecycleScope.launch(Dispatchers.IO) {
                            val locationyakit: List<yakit> = db.tripDao().yakitkonum(secilen.dateName)
                            yakitKonumaGit(locationyakit)
                            aracbilgisi.text = "${secilen.dateName} - ${vehicleNameLS} (Yakıt)"
                            val button: Button = findViewById(R.id.btnStop)
                            button.text = "Geri"
                            listegeributonu = 1
                        }
                    }

                    is SorguKaydi.Gezinti -> {
                        // Tıklanan satır verisini veritabanından al, haritada göster
                        lifecycleScope.launch(Dispatchers.IO) {
                            val tripID = db.tripDao().odemetripid(secilen.dateName)
                            loadTripToMap(tripID)
                            aracbilgisi.text = "${secilen.dateName} - ${vehicleNameLS}"
                            val button: Button = findViewById(R.id.btnStop)
                            button.text = "Geri"
                            listegeributonu = 1
                        }
                    }

                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }
}

sealed class SorguKaydi(val dateName: String, val metin: String) {
    class Gezinti(val veri: odemeekrani) : SorguKaydi(
        dateName = veri.dateName,
        metin = "\uD83D\uDE95 ${veri.dateName} -> ${veri.odemetutar} - ${veri.odemeyontemi}"
    )

    class Yakit(val veri: yakit) : SorguKaydi(
        dateName = veri.dateName,
        metin = "⛽ ${veri.dateName} -> ${veri.tutar} - ${veri.litre}"
    )
}