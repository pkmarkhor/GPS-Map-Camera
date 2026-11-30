import os
import zipfile
import shutil
from PIL import Image, ImageDraw

project_dir = "/tmp/GPS-Map-Camera-v19"
if os.path.exists(project_dir):
    shutil.rmtree(project_dir)
os.makedirs(project_dir, exist_ok=True)

logo_src = Image.new("RGBA", (512, 512), (36, 132, 245, 255))
d = ImageDraw.Draw(logo_src)
d.rounded_rectangle([96, 176, 416, 376], radius=36, fill=(255, 255, 255, 255))
d.rounded_rectangle([186, 136, 326, 186], radius=16, fill=(255, 255, 255, 255))
d.ellipse([186, 206, 326, 346], fill=(36, 132, 245, 255))
d.ellipse([212, 232, 300, 320], fill=(20, 80, 160, 255))
d.ellipse([320, 110, 420, 210], fill=(234, 67, 53, 255))
d.polygon([(370, 245), (330, 185), (410, 185)], fill=(234, 67, 53, 255))
d.ellipse([352, 142, 388, 178], fill=(255, 255, 255, 255))

mipmap_sizes = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}

for folder, size in mipmap_sizes.items():
    out_dir = os.path.join(project_dir, "app", "src", "main", "res", folder)
    os.makedirs(out_dir, exist_ok=True)
    resized_sq = logo_src.resize((size, size), Image.Resampling.LANCZOS)
    resized_sq.save(os.path.join(out_dir, "ic_launcher.png"), "PNG")

    mask = Image.new("L", (size, size), 0)
    draw = ImageDraw.Draw(mask)
    draw.ellipse((0, 0, size - 1, size - 1), fill=255)
    resized_round = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    resized_round.paste(resized_sq, (0, 0), mask)
    resized_round.save(os.path.join(out_dir, "ic_launcher_round.png"), "PNG")

drawable_dir = os.path.join(project_dir, "app", "src", "main", "res", "drawable")
os.makedirs(drawable_dir, exist_ok=True)
logo_src.resize((432, 432), Image.Resampling.LANCZOS).save(
    os.path.join(drawable_dir, "ic_launcher_foreground.png"), "PNG"
)

main_kt = """package com.example.gpsmapcamera

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.example.gpsmapcamera.databinding.ActivityMainBinding
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var imageCapture: ImageCapture? = null
    private var camera: Camera? = null

    private var cityHeader = "Rahim Yar Khan, Punjab, Pakistan"
    private var fullAddress = "Fetching live location..."
    private var latText = "28.43194"
    private var lngText = "70.254076"
    private var customNote = "Captured by GPS Map Camera"
    private var miniMapBitmap: Bitmap? = null

    private var isManualSelected = false
    private var hasReceivedRealTimeFix = false
    private var lastLoadedTileKey = ""
    private var hasPromptedLocationDialogOnOpen = false

    private var currentFlashMode: Int = ImageCapture.FLASH_MODE_AUTO

    data class SavedLocation(
        val id: String,
        val title: String,
        val address: String,
        val lat: String,
        val lng: String,
        val note: String,
        val offlineMapBase64: String?
    )

    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockRunnable = object : Runnable {
        override fun run() {
            binding.tvDateTime.text = getFormattedDateTime()
            clockHandler.postDelayed(this, 1000L)
        }
    }

    private val locationProviderReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == LocationManager.PROVIDERS_CHANGED_ACTION) {
                updateDeviceLocationStatusUI()
                if (isDeviceLocationEnabled()) {
                    startLiveLocationUpdates()
                } else {
                    fallbackToSelectedOrDefaultLocationIfNeeded()
                }
            }
        }
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            if (!isManualSelected) {
                hasReceivedRealTimeFix = true
                updateFromLocation(loc)
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.CAMERA] == true) {
            startCamera()
        }
        updateDeviceLocationStatusUI()
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            promptEnableLocationIfOff(showDialog = !hasPromptedLocationDialogOnOpen)
            startLiveLocationUpdates()
        } else {
            fallbackToSelectedOrDefaultLocationIfNeeded()
        }
    }

    private val enableLocationSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) {
        updateDeviceLocationStatusUI()
        if (isDeviceLocationEnabled()) {
            startLiveLocationUpdates()
        } else {
            fallbackToSelectedOrDefaultLocationIfNeeded()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        val prefs = getSharedPreferences("gps_camera_prefs", Context.MODE_PRIVATE)
        currentFlashMode = prefs.getInt("flash_mode", ImageCapture.FLASH_MODE_AUTO)
        updateFlashButtonUI()

        isManualSelected = prefs.getBoolean("is_manual_selected", false)
        val activeSavedId = prefs.getString("active_saved_id", null)

        miniMapBitmap = createFallbackMapBitmap()
        binding.ivMiniMap.setImageBitmap(miniMapBitmap)

        val initLat = latText.toDoubleOrNull() ?: 28.43194
        val initLng = lngText.toDoubleOrNull() ?: 70.254076

        if (isManualSelected && activeSavedId != null) {
            val matched = getSavedLocations().find { it.id == activeSavedId }
            if (matched != null) {
                applySavedLocation(matched, persistSelection = false, showToast = false)
            } else {
                loadMapTileForCoords(initLat, initLng, forceReload = true)
                refreshOverlayTexts()
            }
        } else {
            refreshOverlayTexts()
            loadMapTileForCoords(initLat, initLng, forceReload = true)
        }

        binding.btnCapture.setOnClickListener { takePhotoWithStamp() }
        binding.btnFlashToggle.setOnClickListener { cycleFlashMode() }
        binding.btnSettings.setOnClickListener { showSettingsDialog() }
        binding.gpsStampContainer.setOnClickListener { showSettingsDialog() }
        binding.btnTurnOnLocation.setOnClickListener { requestTurnOnDeviceLocation() }
        binding.gpsStatusBanner.setOnClickListener {
            if (!isDeviceLocationEnabled()) {
                requestTurnOnDeviceLocation()
            }
        }

        updateDeviceLocationStatusUI()
        checkPermissionsAndStart()
    }

    override fun onResume() {
        super.onResume()
        clockHandler.post(clockRunnable)
        val filter = IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(locationProviderReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(locationProviderReceiver, filter)
        }
        updateDeviceLocationStatusUI()
        if (isDeviceLocationEnabled()) {
            startLiveLocationUpdates()
        } else {
            fallbackToSelectedOrDefaultLocationIfNeeded()
        }
    }

    override fun onPause() {
        super.onPause()
        clockHandler.removeCallbacks(clockRunnable)
        try {
            unregisterReceiver(locationProviderReceiver)
        } catch (_: Exception) {
        }
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    private fun isDeviceLocationEnabled(): Boolean {
        val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    private fun updateDeviceLocationStatusUI() {
        val isOn = isDeviceLocationEnabled()
        if (isOn) {
            binding.gpsStatusBanner.setBackgroundResource(R.drawable.bg_gps_active)
            binding.tvGpsStateBadge.text = "Mobile Location: ON"
            binding.btnTurnOnLocation.visibility = View.GONE
        } else {
            binding.gpsStatusBanner.setBackgroundResource(R.drawable.bg_gps_warning)
            binding.tvGpsStateBadge.text = "Mobile Location is OFF"
            binding.btnTurnOnLocation.visibility = View.VISIBLE
        }
    }

    private fun promptEnableLocationIfOff(showDialog: Boolean) {
        if (isDeviceLocationEnabled()) {
            updateDeviceLocationStatusUI()
            return
        }
        updateDeviceLocationStatusUI()
        if (!showDialog || hasPromptedLocationDialogOnOpen) return
        hasPromptedLocationDialogOnOpen = true

        AlertDialog.Builder(this)
            .setTitle("Location is OFF")
            .setMessage("Your mobile location is turned OFF. Please turn ON location for real-time GPS.")
            .setPositiveButton("Turn ON Location") { _, _ ->
                requestTurnOnDeviceLocation()
            }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun requestTurnOnDeviceLocation() {
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
            .setMinUpdateIntervalMillis(1500L)
            .build()

        val settingsRequest = LocationSettingsRequest.Builder()
            .addLocationRequest(locationRequest)
            .setAlwaysShow(true)
            .build()

        LocationServices.getSettingsClient(this)
            .checkLocationSettings(settingsRequest)
            .addOnSuccessListener {
                updateDeviceLocationStatusUI()
                startLiveLocationUpdates()
            }
            .addOnFailureListener { exception ->
                if (exception is ResolvableApiException) {
                    try {
                        enableLocationSettingsLauncher.launch(
                            IntentSenderRequest.Builder(exception.resolution).build()
                        )
                    } catch (_: Exception) {
                        openDeviceLocationSettingsFallback()
                    }
                } else {
                    openDeviceLocationSettingsFallback()
                }
            }
    }

    private fun openDeviceLocationSettingsFallback() {
        try {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        } catch (_: Exception) {
            Toast.makeText(this, "Please open Location Settings and turn it ON", Toast.LENGTH_SHORT).show()
        }
    }

    private fun cycleFlashMode() {
        currentFlashMode = when (currentFlashMode) {
            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
            ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
            else -> ImageCapture.FLASH_MODE_AUTO
        }
        applyFlashMode()
    }

    private fun applyFlashMode() {
        imageCapture?.flashMode = currentFlashMode
        getSharedPreferences("gps_camera_prefs", Context.MODE_PRIVATE)
            .edit()
            .putInt("flash_mode", currentFlashMode)
            .apply()
        updateFlashButtonUI()
    }

    private fun updateFlashButtonUI() {
        val label = when (currentFlashMode) {
            ImageCapture.FLASH_MODE_AUTO -> "Flash: Auto"
            ImageCapture.FLASH_MODE_ON -> "Flash: On"
            else -> "Flash: Off"
        }
        binding.tvFlashStatus.text = label
    }

    private fun checkPermissionsAndStart() {
        val needed = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            needed.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            startCamera()
            promptEnableLocationIfOff(showDialog = !hasPromptedLocationDialogOnOpen)
            startLiveLocationUpdates()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLiveLocationUpdates() {
        updateDeviceLocationStatusUI()
        if (!isDeviceLocationEnabled()) {
            fallbackToSelectedOrDefaultLocationIfNeeded()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            fallbackToSelectedOrDefaultLocationIfNeeded()
            return
        }

        fusedLocationClient.lastLocation.addOnSuccessListener { loc ->
            if (loc != null && !isManualSelected) {
                hasReceivedRealTimeFix = true
                updateFromLocation(loc)
            } else if (!hasReceivedRealTimeFix) {
                fallbackToSelectedOrDefaultLocationIfNeeded()
            }
        }.addOnFailureListener {
            if (!hasReceivedRealTimeFix) {
                fallbackToSelectedOrDefaultLocationIfNeeded()
            }
        }

        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
            .setMinUpdateIntervalMillis(1500L)
            .build()
        fusedLocationClient.requestLocationUpdates(req, locationCallback, Looper.getMainLooper())

        Handler(Looper.getMainLooper()).postDelayed({
            if (!hasReceivedRealTimeFix) {
                fallbackToSelectedOrDefaultLocationIfNeeded()
            }
        }, 4000L)
    }

    private fun fallbackToSelectedOrDefaultLocationIfNeeded() {
        if (hasReceivedRealTimeFix && isDeviceLocationEnabled() && !isManualSelected) return
        val saved = getSavedLocations()
        if (saved.isNotEmpty()) {
            val prefs = getSharedPreferences("gps_camera_prefs", Context.MODE_PRIVATE)
            val savedId = prefs.getString("active_saved_id", null)
            val target = saved.find { it.id == savedId } ?: saved.first()
            applySavedLocation(target, persistSelection = false, showToast = false)
        } else {
            refreshOverlayTexts()
        }
    }

    private fun updateFromLocation(loc: Location) {
        val lat = loc.latitude
        val lng = loc.longitude
        latText = String.format(Locale.US, "%.5f", lat)
        lngText = String.format(Locale.US, "%.6f", lng)

        loadMapTileForCoords(lat, lng)

        thread {
            try {
                @Suppress("DEPRECATION")
                val list = Geocoder(this, Locale.getDefault()).getFromLocation(lat, lng, 1)
                val addr = list?.firstOrNull()
                if (addr != null) {
                    val city = addr.locality ?: addr.subAdminArea ?: ""
                    val state = addr.adminArea ?: ""
                    val country = addr.countryName ?: ""
                    val headerParts = listOf(city, state, country).filter { it.isNotBlank() }
                    val newHeader = if (headerParts.isNotEmpty()) headerParts.joinToString(", ") else cityHeader
                    val line = addr.getAddressLine(0) ?: newHeader

                    runOnUiThread {
                        if (!isManualSelected) {
                            cityHeader = newHeader
                            fullAddress = line
                            refreshOverlayTexts()
                        }
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (!isManualSelected && fullAddress == "Fetching live location...") {
                        fullAddress = cityHeader
                        refreshOverlayTexts()
                    }
                }
            }
        }
        refreshOverlayTexts()
    }

    private fun resolveCoordinatesFromAddress(
        queryText: String,
        fallbackLat: Double,
        fallbackLng: Double,
        targetIdToUpdateMap: String? = null
    ) {
        thread {
            var resolvedLat = fallbackLat
            var resolvedLng = fallbackLng
            try {
                @Suppress("DEPRECATION")
                val matches = Geocoder(this, Locale.getDefault()).getFromLocationName(queryText, 1)
                val match = matches?.firstOrNull()
                if (match != null) {
                    resolvedLat = match.latitude
                    resolvedLng = match.longitude
                }
            } catch (_: Exception) {
            }

            runOnUiThread {
                latText = String.format(Locale.US, "%.5f", resolvedLat)
                lngText = String.format(Locale.US, "%.6f", resolvedLng)
                refreshOverlayTexts()
                loadMapTileForCoords(resolvedLat, resolvedLng, forceReload = true) { fetchedBitmap ->
                    if (targetIdToUpdateMap != null) {
                        cacheOfflineMapForLocationId(targetIdToUpdateMap, fetchedBitmap)
                    }
                }
            }
        }
    }

    private fun refreshOverlayTexts() {
        binding.tvCityHeader.text = cityHeader
        binding.tvFullAddress.text = fullAddress
        binding.tvLatLng.text = "Lat $latText Long $lngText"
        binding.tvDateTime.text = getFormattedDateTime()
        binding.tvNote.text = "Note : $customNote"
    }

    private fun getFormattedDateTime(): String {
        val sdf = SimpleDateFormat("EEEE, dd/MM/yyyy hh:mm a", Locale.US)
        val tz = TimeZone.getDefault()
        val offsetMs = tz.getOffset(System.currentTimeMillis())
        val sign = if (offsetMs >= 0) "+" else "-"
        val absMs = abs(offsetMs)
        val hrs = absMs / 3600000
        val mins = (absMs % 3600000) / 60000
        val gmtStr = String.format(Locale.US, "GMT %s%02d:%02d", sign, hrs, mins)
        return "${sdf.format(Date())} $gmtStr"
    }

    private fun loadMapTileForCoords(
        lat: Double,
        lng: Double,
        forceReload: Boolean = false,
        onMapReady: ((Bitmap) -> Unit)? = null
    ) {
        val zoom = 18
        val n = (1 shl zoom).toDouble()
        val xFloat = (lng + 180.0) / 360.0 * n
        val latRad = lat * Math.PI / 180.0
        val yFloat = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n

        val xTile = floor(xFloat).toInt()
        val yTile = floor(yFloat).toInt()
        val fracX = (xFloat - xTile).toFloat()
        val fracY = (yFloat - yTile).toFloat()

        val key = "$zoom/$xTile/$yTile/${String.format(Locale.US, "%.2f_%.2f", fracX, fracY)}"
        if (!forceReload && key == lastLoadedTileKey) {
            miniMapBitmap?.let { onMapReady?.invoke(it) }
            return
        }
        lastLoadedTileKey = key

        thread {
            try {
                val urlStr = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$zoom/$yTile/$xTile"
                val conn = URL(urlStr).openConnection() as HttpURLConnection
                conn.setRequestProperty("User-Agent", "GPSMapCameraAndroid/1.0")
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                conn.inputStream.use { stream ->
                    val raw = BitmapFactory.decodeStream(stream)
                    if (raw != null) {
                        val zoomedCentered = cropCenteredZoom(raw, fracX, fracY, zoomMultiplier = 1.65f)
                        val withPin = drawPinOnMap(zoomedCentered)
                        runOnUiThread {
                            miniMapBitmap = withPin
                            binding.ivMiniMap.setImageBitmap(withPin)
                            onMapReady?.invoke(withPin)
                        }
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    miniMapBitmap?.let {
                        binding.ivMiniMap.setImageBitmap(it)
                        onMapReady?.invoke(it)
                    }
                }
            }
        }
    }

    private fun cropCenteredZoom(tile: Bitmap, fracX: Float, fracY: Float, zoomMultiplier: Float): Bitmap {
        val w = tile.width
        val h = tile.height
        val cropW = (w / zoomMultiplier).toInt().coerceAtLeast(64)
        val cropH = (h / zoomMultiplier).toInt().coerceAtLeast(64)

        val targetCenterX = (fracX * w).toInt()
        val targetCenterY = (fracY * h).toInt()

        val left = (targetCenterX - cropW / 2).coerceIn(0, (w - cropW).coerceAtLeast(0))
        val top = (targetCenterY - cropH / 2).coerceIn(0, (h - cropH).coerceAtLeast(0))

        val cropped = Bitmap.createBitmap(tile, left, top, cropW, cropH)
        return Bitmap.createScaledBitmap(cropped, w, h, true)
    }

    private fun drawPinOnMap(tile: Bitmap): Bitmap {
        val out = tile.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val cx = out.width / 2f
        val cy = out.height / 2f
        val r = (out.width * 0.045f).coerceAtLeast(8f)

        val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EA4335")
            style = Paint.Style.FILL
        }
        val path = Path().apply {
            moveTo(cx, cy + r * 0.35f)
            lineTo(cx - r * 0.85f, cy - r * 0.9f)
            lineTo(cx + r * 0.85f, cy - r * 0.9f)
            close()
        }
        canvas.drawPath(path, pinPaint)
        canvas.drawCircle(cx, cy - r * 1.1f, r, pinPaint)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5C130D")
        }
        canvas.drawCircle(cx, cy - r * 1.1f, r * 0.38f, dotPaint)
        return out
    }

    private fun createFallbackMapBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(240, 280, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.parseColor("#3B4A3F"))
        val gridPaint = Paint().apply {
            color = Color.parseColor("#5C6E60")
            strokeWidth = 4f
        }
        c.drawLine(0f, 90f, 240f, 120f, gridPaint)
        c.drawLine(80f, 0f, 130f, 280f, gridPaint)
        c.drawLine(0f, 200f, 240f, 175f, gridPaint)
        return drawPinOnMap(bmp)
    }

    private fun bitmapToBase64(bitmap: Bitmap?): String? {
        if (bitmap == null) return null
        return try {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, baos)
            Base64.encodeToString(baos.toByteArray(), Base64.DEFAULT)
        } catch (_: Exception) {
            null
        }
    }

    private fun base64ToBitmap(b64: String?): Bitmap? {
        if (b64.isNullOrBlank()) return null
        return try {
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    private fun getSavedLocations(): MutableList<SavedLocation> {
        val prefs = getSharedPreferences("gps_camera_prefs", Context.MODE_PRIVATE)
        val jsonStr = prefs.getString("saved_locations", "[]") ?: "[]"
        val list = mutableListOf<SavedLocation>()
        try {
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    SavedLocation(
                        id = obj.optString("id", "loc_$i"),
                        title = obj.optString("title", ""),
                        address = obj.optString("address", ""),
                        lat = obj.optString("lat", "28.43194"),
                        lng = obj.optString("lng", "70.254076"),
                        note = obj.optString("note", "Captured by GPS Map Camera"),
                        offlineMapBase64 = obj.optString("offline_map", "").ifBlank { null }
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list
    }

    private fun writeSavedLocations(list: List<SavedLocation>) {
        val arr = JSONArray()
        for (loc in list) {
            val obj = JSONObject().apply {
                put("id", loc.id)
                put("title", loc.title)
                put("address", loc.address)
                put("lat", loc.lat)
                put("lng", loc.lng)
                put("note", loc.note)
                put("offline_map", loc.offlineMapBase64 ?: "")
            }
            arr.put(obj)
        }
        getSharedPreferences("gps_camera_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("saved_locations", arr.toString())
            .apply()
    }

    private fun saveLocationItem(item: SavedLocation) {
        val list = getSavedLocations()
        list.removeAll { it.id == item.id }
        list.add(0, item)
        writeSavedLocations(list)
    }

    private fun cacheOfflineMapForLocationId(locationId: String, mapBmp: Bitmap) {
        val encoded = bitmapToBase64(mapBmp) ?: return
        val list = getSavedLocations()
        val updated = list.map {
            if (it.id == locationId) it.copy(offlineMapBase64 = encoded) else it
        }
        writeSavedLocations(updated)
    }

    private fun applySavedLocation(
        item: SavedLocation,
        persistSelection: Boolean = true,
        showToast: Boolean = true
    ) {
        isManualSelected = true
        cityHeader = item.title
        fullAddress = item.address
        latText = item.lat
        lngText = item.lng
        customNote = item.note

        if (persistSelection) {
            getSharedPreferences("gps_camera_prefs", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("is_manual_selected", true)
                .putString("active_saved_id", item.id)
                .apply()
        }

        val cachedBmp = base64ToBitmap(item.offlineMapBase64)
        if (cachedBmp != null) {
            miniMapBitmap = cachedBmp
            binding.ivMiniMap.setImageBitmap(cachedBmp)
        }

        refreshOverlayTexts()

        val latD = item.lat.toDoubleOrNull()
        val lngD = item.lng.toDoubleOrNull()
        if (latD != null && lngD != null) {
            loadMapTileForCoords(latD, lngD, forceReload = true) { freshBmp ->
                cacheOfflineMapForLocationId(item.id, freshBmp)
            }
        }

        if (showToast) {
            Toast.makeText(this, "Saved location & offline map active", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showSettingsDialog() {
        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 24, 44, 16)
        }

        val tvDeviceLocState = TextView(this).apply {
            text = if (isDeviceLocationEnabled()) {
                "Mobile GPS Status: ON"
            } else {
                "Mobile GPS Status: OFF (Tap below to turn ON)"
            }
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (isDeviceLocationEnabled()) Color.parseColor("#80E27E") else Color.parseColor("#FF8A80"))
            setPadding(0, 0, 0, 10)
        }
        rootLayout.addView(tvDeviceLocState)

        if (!isDeviceLocationEnabled()) {
            val btnTurnOnInDialog = Button(this).apply {
                text = "Turn ON Mobile Location"
                setOnClickListener {
                    requestTurnOnDeviceLocation()
                }
            }
            rootLayout.addView(btnTurnOnInDialog)
        }

        val tvFlashHeader = TextView(this).apply {
            text = "Camera Flash Light"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 10, 0, 0)
        }
        rootLayout.addView(tvFlashHeader)

        val radioGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            setPadding(0, 8, 0, 20)
        }
        val rbAuto = RadioButton(this).apply {
            id = 1001
            text = "Auto"
            setTextColor(Color.WHITE)
        }
        val rbOn = RadioButton(this).apply {
            id = 1002
            text = "On"
            setTextColor(Color.WHITE)
        }
        val rbOff = RadioButton(this).apply {
            id = 1003
            text = "Off"
            setTextColor(Color.WHITE)
        }
        radioGroup.addView(rbAuto)
        radioGroup.addView(rbOn)
        radioGroup.addView(rbOff)

        when (currentFlashMode) {
            ImageCapture.FLASH_MODE_AUTO -> rbAuto.isChecked = true
            ImageCapture.FLASH_MODE_ON -> rbOn.isChecked = true
            else -> rbOff.isChecked = true
        }
        radioGroup.setOnCheckedChangeListener { _, checkedId ->
            currentFlashMode = when (checkedId) {
                1001 -> ImageCapture.FLASH_MODE_AUTO
                1002 -> ImageCapture.FLASH_MODE_ON
                else -> ImageCapture.FLASH_MODE_OFF
            }
            applyFlashMode()
        }
        rootLayout.addView(radioGroup)

        val locHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 8, 0, 12)
        }
        val tvLocHeader = TextView(this).apply {
            text = "Location Settings"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnPlusAdd = Button(this).apply {
            text = "+ Add Manual"
            textSize = 13f
            setOnClickListener {
                showAddManualLocationDialog()
            }
        }
        locHeaderRow.addView(tvLocHeader)
        locHeaderRow.addView(btnPlusAdd)
        rootLayout.addView(locHeaderRow)

        val btnAutoGps = Button(this).apply {
            text = if (!isManualSelected) "Live Auto GPS (Active)" else "Switch to Live Auto GPS"
            setOnClickListener {
                isManualSelected = false
                getSharedPreferences("gps_camera_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean("is_manual_selected", false)
                    .remove("active_saved_id")
                    .apply()
                lastLoadedTileKey = ""
                if (!isDeviceLocationEnabled()) {
                    requestTurnOnDeviceLocation()
                } else {
                    startLiveLocationUpdates()
                }
                Toast.makeText(this@MainActivity, "Live real-time GPS location enabled", Toast.LENGTH_SHORT).show()
            }
        }
        rootLayout.addView(btnAutoGps)

        val tvCurrentInfo = TextView(this).apply {
            text = "Current: $cityHeader\\n$fullAddress\\nLat: $latText, Long: $lngText"
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, 12, 0, 12)
        }
        rootLayout.addView(tvCurrentInfo)

        val savedList = getSavedLocations()
        if (savedList.isNotEmpty()) {
            val tvSavedTitle = TextView(this).apply {
                text = "Saved Locations (Offline Ready - Tap to use):"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding(0, 8, 0, 6)
            }
            rootLayout.addView(tvSavedTitle)

            for (item in savedList) {
                val btnSaved = Button(this).apply {
                    text = "${item.title} - ${item.address.take(32)}"
                    textSize = 12f
                    isAllCaps = false
                    setOnClickListener {
                        applySavedLocation(item, persistSelection = true, showToast = true)
                    }
                }
                rootLayout.addView(btnSaved)
            }
        }

        val scrollView = ScrollView(this).apply {
            addView(rootLayout)
        }

        AlertDialog.Builder(this)
            .setTitle("Camera & Location Settings")
            .setView(scrollView)
            .setPositiveButton("Done", null)
            .show()
    }

    private fun showAddManualLocationDialog() {
        val prevLatStr = latText
        val prevLngStr = lngText

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val etHeader = EditText(this).apply {
            hint = "City, Province, Country"
            setText(cityHeader)
        }
        val etAddress = EditText(this).apply {
            hint = "Full Street / Factory Address"
            setText(fullAddress)
        }
        val etLat = EditText(this).apply {
            hint = "Latitude (e.g. 28.43194)"
            setText(latText)
        }
        val etLng = EditText(this).apply {
            hint = "Longitude (e.g. 70.254076)"
            setText(lngText)
        }
        val etNote = EditText(this).apply {
            hint = "Note"
            setText(customNote)
        }
        layout.addView(etHeader)
        layout.addView(etAddress)
        layout.addView(etLat)
        layout.addView(etLng)
        layout.addView(etNote)

        AlertDialog.Builder(this)
            .setTitle("+ Add / Save Location (Offline Map)")
            .setView(layout)
            .setPositiveButton("Save & Apply") { _, _ ->
                isManualSelected = true
                val newHeader = etHeader.text.toString().trim().ifBlank { cityHeader }
                val newAddress = etAddress.text.toString().trim().ifBlank { fullAddress }
                val newLatInput = etLat.text.toString().trim()
                val newLngInput = etLng.text.toString().trim()
                val newNote = etNote.text.toString().trim().ifBlank { "Captured by GPS Map Camera" }

                val coordsChanged = (newLatInput != prevLatStr || newLngInput != prevLngStr)
                val parsedLat = newLatInput.toDoubleOrNull()
                val parsedLng = newLngInput.toDoubleOrNull()

                cityHeader = newHeader
                fullAddress = newAddress
                customNote = newNote

                val newId = "loc_${System.currentTimeMillis()}"
                val currentMapB64 = bitmapToBase64(miniMapBitmap)

                val saveRecord = SavedLocation(
                    id = newId,
                    title = cityHeader,
                    address = fullAddress,
                    lat = latText,
                    lng = lngText,
                    note = customNote,
                    offlineMapBase64 = currentMapB64
                )

                if (coordsChanged && parsedLat != null && parsedLng != null) {
                    latText = String.format(Locale.US, "%.5f", parsedLat)
                    lngText = String.format(Locale.US, "%.6f", parsedLng)
                    val updatedRecord = saveRecord.copy(lat = latText, lng = lngText)
                    saveLocationItem(updatedRecord)
                    getSharedPreferences("gps_camera_prefs", Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean("is_manual_selected", true)
                        .putString("active_saved_id", newId)
                        .apply()
                    refreshOverlayTexts()
                    loadMapTileForCoords(parsedLat, parsedLng, forceReload = true) { freshBmp ->
                        cacheOfflineMapForLocationId(newId, freshBmp)
                    }
                } else {
                    saveLocationItem(saveRecord)
                    getSharedPreferences("gps_camera_prefs", Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean("is_manual_selected", true)
                        .putString("active_saved_id", newId)
                        .apply()
                    refreshOverlayTexts()
                    val searchQuery = if (newAddress.isNotBlank() && newAddress != "Fetching live location...") {
                        newAddress
                    } else {
                        newHeader
                    }
                    val fallbackLat = parsedLat ?: latText.toDoubleOrNull() ?: 28.43194
                    val fallbackLng = parsedLng ?: lngText.toDoubleOrNull() ?: 70.254076
                    resolveCoordinatesFromAddress(searchQuery, fallbackLat, fallbackLng, targetIdToUpdateMap = newId)
                }

                Toast.makeText(this, "Location & offline map saved", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.previewView.surfaceProvider)
            }
            imageCapture = ImageCapture.Builder()
                .setFlashMode(currentFlashMode)
                .build()
            try {
                provider.unbindAll()
                camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
            } catch (_: Exception) {
                Toast.makeText(this, "Unable to start camera", Toast.LENGTH_SHORT).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takePhotoWithStamp() {
        val capture = imageCapture ?: return
        capture.flashMode = currentFlashMode
        capture.takePicture(
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val rotation = image.imageInfo.rotationDegrees
                    val rawBitmap = image.toBitmap()
                    image.close()

                    val rotated = if (rotation != 0) {
                        val m = Matrix().apply { postRotate(rotation.toFloat()) }
                        Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, m, true)
                    } else {
                        rawBitmap
                    }
                    val stamped = renderGpsMapStamp(rotated)
                    saveBitmapToGallery(stamped)
                }

                override fun onError(exception: ImageCaptureException) {
                    Toast.makeText(this@MainActivity, "Failed to save photo", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun renderGpsMapStamp(src: Bitmap): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val w = out.width.toFloat()
        val h = out.height.toFloat()

        val margin = (w * 0.022f).coerceAtLeast(16f)
        val mapSizeW = (w * 0.23f).coerceAtLeast(180f)
        val cardGap = (w * 0.015f).coerceAtLeast(12f)
        val cardLeft = margin + mapSizeW + cardGap
        val cardRight = w - margin
        val cardWidth = (cardRight - cardLeft).toInt().coerceAtLeast(200)
        val pad = (w * 0.022f).coerceAtLeast(16f)
        val textAvailW = (cardWidth - pad * 2).toInt().coerceAtLeast(120)

        val titleSize = (w * 0.036f).coerceAtLeast(28f)
        val bodySize = (w * 0.025f).coerceAtLeast(20f)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = titleSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F2F2F2")
            textSize = bodySize
        }

        val headerLayout = StaticLayout.Builder.obtain(
            cityHeader, 0, cityHeader.length, titlePaint, textAvailW
        ).setMaxLines(1).build()

        val addrLayout = StaticLayout.Builder.obtain(
            fullAddress, 0, fullAddress.length, bodyPaint, textAvailW
        ).setMaxLines(2).build()

        val latLngLine = "Lat $latText Long $lngText"
        val dateLine = getFormattedDateTime()
        val noteLine = "Note : $customNote"

        val lineGap = bodySize * 0.28f
        val lineH = bodySize * 1.25f

        val contentHeight = headerLayout.height + lineGap +
                addrLayout.height + lineGap +
                lineH * 3 + lineGap * 2

        val boxHeight = (contentHeight + pad * 2).coerceAtLeast(mapSizeW * 1.12f)
        val boxBottom = h - margin
        val boxTop = boxBottom - boxHeight

        val mapRect = RectF(margin, boxTop, margin + mapSizeW, boxBottom)
        val mapBmp = miniMapBitmap ?: createFallbackMapBitmap()
        val clipPath = Path().apply {
            addRoundRect(mapRect, 14f, 14f, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawBitmap(mapBmp, null, mapRect, null)
        canvas.restore()

        val mapLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = bodySize * 1.35f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(5f, 1.5f, 1.5f, Color.BLACK)
        }
        canvas.drawText("Google", margin + 12f, boxBottom - 12f, mapLabelPaint)

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(145, 0, 0, 0)
        }
        val cardRect = RectF(cardLeft, boxTop, cardRight, boxBottom)
        canvas.drawRoundRect(cardRect, 14f, 14f, cardPaint)

        var curY = boxTop + pad
        val textX = cardLeft + pad

        canvas.save()
        canvas.translate(textX, curY)
        headerLayout.draw(canvas)
        canvas.restore()
        curY += headerLayout.height + lineGap

        canvas.save()
        canvas.translate(textX, curY)
        addrLayout.draw(canvas)
        canvas.restore()
        curY += addrLayout.height + lineGap + bodySize

        canvas.drawText(latLngLine, textX, curY, bodyPaint)
        curY += lineH + lineGap
        canvas.drawText(dateLine, textX, curY, bodyPaint)
        curY += lineH + lineGap
        canvas.drawText(noteLine, textX, curY, bodyPaint)

        return out
    }

    private fun saveBitmapToGallery(bitmap: Bitmap) {
        val name = "GPSMap_${System.currentTimeMillis()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/GPSMapCamera")
            }
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
            }
            Toast.makeText(this, "Photo saved with GPS map stamp", Toast.LENGTH_SHORT).show()
        }
    }
}
"""

files = {
    "app/src/main/java/com/example/gpsmapcamera/MainActivity.kt": main_kt,
    "app/build.gradle.kts": """plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.gpsmapcamera"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.gpsmapcamera"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("com.google.android.gms:play-services-location:21.3.0")

    val cameraxVersion = "1.3.4"
    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")
    implementation("androidx.camera:camera-view:$cameraxVersion")
}
""",
    "app/src/main/res/layout/activity_main.xml": """<?xml version="1.0" encoding="utf-8"?>
<androidx.constraintlayout.widget.ConstraintLayout
    xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="#000000">

    <androidx.camera.view.PreviewView
        android:id="@+id/previewView"
        android:layout_width="0dp"
        android:layout_height="0dp"
        app:layout_constraintTop_toTopOf="parent"
        app:layout_constraintBottom_toBottomOf="parent"
        app:layout_constraintStart_toStartOf="parent"
        app:layout_constraintEnd_toEndOf="parent" />

    <LinearLayout
        android:id="@+id/topControlBar"
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_marginHorizontal="14dp"
        android:layout_marginTop="16dp"
        android:gravity="center_vertical"
        android:orientation="horizontal"
        app:layout_constraintTop_toTopOf="parent"
        app:layout_constraintStart_toStartOf="parent"
        app:layout_constraintEnd_toEndOf="parent">

        <LinearLayout
            android:id="@+id/btnFlashToggle"
            android:layout_width="wrap_content"
            android:layout_height="40dp"
            android:background="@drawable/bg_gps_card"
            android:gravity="center_vertical"
            android:orientation="horizontal"
            android:paddingHorizontal="14dp">

            <TextView
                android:id="@+id/tvFlashStatus"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:text="Flash: Auto"
                android:textColor="#FFFFFF"
                android:textSize="13sp"
                android:textStyle="bold" />
        </LinearLayout>

        <View
            android:layout_width="0dp"
            android:layout_height="1dp"
            android:layout_weight="1" />

        <LinearLayout
            android:id="@+id/btnSettings"
            android:layout_width="wrap_content"
            android:layout_height="40dp"
            android:background="@drawable/bg_gps_card"
            android:gravity="center_vertical"
            android:orientation="horizontal"
            android:paddingHorizontal="14dp">

            <TextView
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:text="Settings"
                android:textColor="#FFFFFF"
                android:textSize="13sp"
                android:textStyle="bold" />
        </LinearLayout>
    </LinearLayout>

    <LinearLayout
        android:id="@+id/gpsStatusBanner"
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_marginHorizontal="14dp"
        android:layout_marginTop="10dp"
        android:background="@drawable/bg_gps_active"
        android:gravity="center_vertical"
        android:orientation="horizontal"
        android:paddingHorizontal="12dp"
        android:paddingVertical="8dp"
        app:layout_constraintTop_toBottomOf="@id/topControlBar"
        app:layout_constraintStart_toStartOf="parent"
        app:layout_constraintEnd_toEndOf="parent">

        <TextView
            android:id="@+id/tvGpsStateBadge"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="Mobile Location: ON"
            android:textColor="#FFFFFF"
            android:textSize="12.5sp"
            android:textStyle="bold" />

        <TextView
            android:id="@+id/btnTurnOnLocation"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:background="@drawable/bg_gps_card"
            android:paddingHorizontal="10dp"
            android:paddingVertical="4dp"
            android:text="Turn ON Location"
            android:textColor="#FFE082"
            android:textSize="12sp"
            android:textStyle="bold"
            android:visibility="gone" />
    </LinearLayout>

    <LinearLayout
        android:id="@+id/gpsStampContainer"
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_marginHorizontal="10dp"
        android:layout_marginBottom="16dp"
        android:orientation="horizontal"
        android:gravity="center_vertical"
        app:layout_constraintBottom_toTopOf="@id/btnCapture"
        app:layout_constraintStart_toStartOf="parent"
        app:layout_constraintEnd_toEndOf="parent">

        <FrameLayout
            android:id="@+id/mapThumbnailContainer"
            android:layout_width="96dp"
            android:layout_height="112dp"
            android:background="@drawable/bg_map_box"
            android:clipToOutline="true">

            <ImageView
                android:id="@+id/ivMiniMap"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:scaleType="centerCrop"
                android:contentDescription="Map preview" />

            <TextView
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_gravity="bottom|start"
                android:layout_marginStart="5dp"
                android:layout_marginBottom="3dp"
                android:shadowColor="#000000"
                android:shadowDx="1"
                android:shadowDy="1"
                android:shadowRadius="4"
                android:text="Google"
                android:textColor="#FFFFFF"
                android:textSize="13sp"
                android:textStyle="bold" />
        </FrameLayout>

        <LinearLayout
            android:id="@+id/infoCard"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:layout_marginStart="8dp"
            android:background="@drawable/bg_gps_card"
            android:orientation="vertical"
            android:paddingHorizontal="12dp"
            android:paddingVertical="9dp">

            <TextView
                android:id="@+id/tvCityHeader"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:text="Fetching Location..."
                android:textColor="#FFFFFF"
                android:textSize="16sp"
                android:textStyle="bold"
                android:maxLines="1"
                android:ellipsize="end" />

            <TextView
                android:id="@+id/tvFullAddress"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="2dp"
                android:text="Waiting for GPS signal..."
                android:textColor="#F0F0F0"
                android:textSize="11.5sp"
                android:maxLines="2"
                android:ellipsize="end" />

            <TextView
                android:id="@+id/tvLatLng"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="2dp"
                android:text="Lat -- Long --"
                android:textColor="#F0F0F0"
                android:textSize="11.5sp" />

            <TextView
                android:id="@+id/tvDateTime"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="2dp"
                android:text="--"
                android:textColor="#F0F0F0"
                android:textSize="11.5sp" />

            <TextView
                android:id="@+id/tvNote"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="2dp"
                android:text="Note : Captured by GPS Map Camera"
                android:textColor="#E5E5E5"
                android:textSize="11.5sp"
                android:maxLines="1"
                android:ellipsize="end" />
        </LinearLayout>
    </LinearLayout>

    <Button
        android:id="@+id/btnCapture"
        android:layout_width="72dp"
        android:layout_height="72dp"
        android:layout_marginBottom="22dp"
        android:backgroundTint="#FFFFFF"
        android:text="Capture"
        android:textColor="#000000"
        android:textSize="12sp"
        app:layout_constraintBottom_toBottomOf="parent"
        app:layout_constraintStart_toStartOf="parent"
        app:layout_constraintEnd_toEndOf="parent" />

</androidx.constraintlayout.widget.ConstraintLayout>
""",
    "app/src/main/AndroidManifest.xml": """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-feature android:name="android.hardware.camera.any" />
    <uses-permission android:name="android.permission.CAMERA" />
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
    <uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
    <uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE"
        android:maxSdkVersion="28" />

    <application
        android:allowBackup="true"
        android:icon="@mipmap/ic_launcher"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:label="GPS Map Camera"
        android:theme="@style/Theme.Material3.Dark.NoActionBar">
        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
""",
    "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml": """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
""",
    "app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml": """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
""",
    "app/src/main/res/values/colors.xml": """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="ic_launcher_background">#2484F5</color>
</resources>
""",
    "app/src/main/res/drawable/bg_gps_card.xml": """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android"
    android:shape="rectangle">
    <solid android:color="#88000000" />
    <corners android:radius="10dp" />
</shape>
""",
    "app/src/main/res/drawable/bg_gps_warning.xml": """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android"
    android:shape="rectangle">
    <solid android:color="#CC8B1A1A" />
    <corners android:radius="8dp" />
    <stroke android:width="1dp" android:color="#FFFF7777" />
</shape>
""",
    "app/src/main/res/drawable/bg_gps_active.xml": """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android"
    android:shape="rectangle">
    <solid android:color="#99144A24" />
    <corners android:radius="8dp" />
    <stroke android:width="1dp" android:color="#6677FF99" />
</shape>
""",
    "app/src/main/res/drawable/bg_map_box.xml": """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android"
    android:shape="rectangle">
    <solid android:color="#2E3B32" />
    <corners android:radius="8dp" />
    <stroke android:width="1dp" android:color="#66FFFFFF" />
</shape>
""",
    "app/src/main/res/drawable/bg_circle_btn.xml": """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android"
    android:shape="oval">
    <solid android:color="#99000000" />
    <stroke android:width="1dp" android:color="#55FFFFFF" />
</shape>
""",
    "build.gradle.kts": """plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
}
""",
    "settings.gradle.kts": """pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "GPSMapCamera"
include(":app")
""",
    "gradle.properties": """org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
android.useAndroidX=true
kotlin.code.style=official
""",
    ".github/workflows/build-apk.yml": """name: Build Debug APK

on:
  push:
    branches: [ "main" ]
  workflow_dispatch:

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          java-version: '17'
          distribution: 'temurin'

      - name: Ensure Gradle wrapper and make executable
        run: |
          if [ ! -f ./gradlew ]; then
            gradle wrapper --gradle-version 8.7 --distribution-type bin
          fi
          chmod +x gradlew

      - name: Build Debug APK
        run: ./gradlew assembleDebug --no-daemon --stacktrace

      - name: Upload APK artifact
        uses: actions/upload-artifact@v4
        if: always()
        with:
          name: GPSMapCamera-debug-apk
          path: app/build/outputs/apk/debug/app-debug.apk
""",
    "README.md": """# GPS Map Camera

Android GPS camera application with live location, offline map caching, flash controls, location status banner, and GitHub Actions APK build workflow.
"""
}

for rel_path, content in files.items():
    full_path = os.path.join(project_dir, rel_path)
    os.makedirs(os.path.dirname(full_path), exist_ok=True)
    with open(full_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(content)

# Syntax & structural check on MainActivity.kt
kt_text = open(os.path.join(project_dir, "app/src/main/java/com/example/gpsmapcamera/MainActivity.kt"), encoding="utf-8").read()
assert kt_text.count("{") == kt_text.count("}"), f"Brace mismatch: {kt_text.count('{')} vs {kt_text.count('}')}"
assert kt_text.count("(") == kt_text.count(")"), f"Paren mismatch: {kt_text.count('(')} vs {kt_text.count(')')}"

zip_path = "GPS-Map-Camera-project-v19.zip"
with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as zf:
    for root, _, filenames in os.walk(project_dir):
        for fn in sorted(filenames):
            abs_p = os.path.join(root, fn)
            arc_p = os.path.relpath(abs_p, project_dir).replace("\\", "/")
            zf.write(abs_p, arc_p)

with zipfile.ZipFile(zip_path, "r") as zf:
    assert zf.testzip() is None
    print("OK - ZIP files:", len(zf.namelist()), "Size:", os.path.getsize(zip_path))
