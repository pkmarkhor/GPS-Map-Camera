package com.example.gpsmapcamera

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
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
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
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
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

    private var cityHeader = "Rahim Yar Khan, Punjab, Pakistan 🇵🇰"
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
    private var currentZoomRatio: Float = 1.0f
    private var maxZoomRatio: Float = 8.0f
    private var minZoomRatio: Float = 1.0f

    private var selectedTemplateIndex: Int = 0
    private var lastCapturedUri: Uri? = null
    private var lastCapturedBitmap: Bitmap? = null

    data class SavedLocation(
        val id: String,
        val title: String,
        val address: String,
        val lat: String,
        val lng: String,
        val note: String,
        val offlineMapBase64: String?
    )

    data class StampTemplate(
        val name: String,
        val cardBgColor: Int,
        val cardBgEndColor: Int,
        val borderColor: Int,
        val headerColor: Int,
        val bodyColor: Int,
        val accentColor: Int,
        val mapOnRight: Boolean,
        val hideMap: Boolean,
        val showDivider: Boolean,
        val cornerRadiusDp: Float,
        val monospaceCoords: Boolean,
        val boldHeader: Boolean = true,
        val showBorder: Boolean = true
    )

    private val stampTemplates = listOf(
        StampTemplate("01. Classic Translucent GPS (Default)", Color.argb(145, 22, 22, 22), Color.argb(155, 28, 28, 28), Color.argb(35, 255, 255, 255), Color.WHITE, Color.WHITE, Color.WHITE, false, false, false, 8f, false, boldHeader = false, showBorder = false),
        StampTemplate("02. Classic Dark Right Map", Color.argb(165, 10, 14, 22), Color.argb(190, 20, 28, 42), Color.argb(120, 255, 255, 255), Color.WHITE, Color.parseColor("#F1F5F9"), Color.parseColor("#38BDF8"), true, false, false, 14f, false),
        StampTemplate("03. Pure White Clean Card", Color.argb(232, 255, 255, 255), Color.argb(242, 241, 245, 249), Color.parseColor("#CBD5E1"), Color.parseColor("#0F172A"), Color.parseColor("#334155"), Color.parseColor("#0284C7"), false, false, true, 14f, false),
        StampTemplate("04. Royal Navy & Gold", Color.argb(215, 15, 23, 42), Color.argb(230, 30, 41, 59), Color.parseColor("#FACC15"), Color.parseColor("#FDE047"), Color.parseColor("#F8FAFC"), Color.parseColor("#FACC15"), false, false, true, 16f, false),
        StampTemplate("05. Emerald Industrial", Color.argb(205, 6, 78, 59), Color.argb(225, 2, 44, 34), Color.parseColor("#34D399"), Color.parseColor("#ECFDF5"), Color.parseColor("#D1FAE5"), Color.parseColor("#6EE7B7"), false, false, true, 14f, false),
        StampTemplate("06. Crimson Safety Alert", Color.argb(205, 127, 29, 29), Color.argb(225, 69, 10, 10), Color.parseColor("#FCA5A5"), Color.WHITE, Color.parseColor("#FEE2E2"), Color.parseColor("#FDE047"), false, false, true, 12f, false),
        StampTemplate("07. Ocean Blue Gradient", Color.argb(205, 3, 105, 161), Color.argb(225, 12, 74, 110), Color.parseColor("#7DD3FC"), Color.WHITE, Color.parseColor("#E0F2FE"), Color.parseColor("#BAE6FD"), false, false, false, 16f, false),
        StampTemplate("08. Sunset Amber & Charcoal", Color.argb(210, 28, 25, 23), Color.argb(225, 68, 64, 60), Color.parseColor("#F59E0B"), Color.parseColor("#FBBF24"), Color.parseColor("#FAFAF9"), Color.parseColor("#F59E0B"), true, false, true, 14f, false),
        StampTemplate("09. Cyber Neon Cyan", Color.argb(215, 9, 9, 11), Color.argb(230, 24, 24, 27), Color.parseColor("#22D3EE"), Color.parseColor("#22D3EE"), Color.parseColor("#E4E4E7"), Color.parseColor("#A855F7"), false, false, true, 10f, true),
        StampTemplate("10. Transparent Glass Minimal", Color.argb(95, 0, 0, 0), Color.argb(120, 0, 0, 0), Color.argb(90, 255, 255, 255), Color.WHITE, Color.parseColor("#F8FAFC"), Color.parseColor("#38BDF8"), false, false, false, 18f, false),
        StampTemplate("11. Engineering Survey Mono", Color.argb(220, 17, 24, 39), Color.argb(235, 31, 41, 55), Color.parseColor("#10B981"), Color.parseColor("#34D399"), Color.parseColor("#E5E7EB"), Color.parseColor("#10B981"), false, false, true, 6f, true),
        StampTemplate("12. Purple Royal Velvet", Color.argb(210, 59, 7, 100), Color.argb(225, 30, 27, 75), Color.parseColor("#E879F9"), Color.parseColor("#F5D0FE"), Color.parseColor("#F3E8FF"), Color.parseColor("#FACC15"), false, false, true, 16f, false),
        StampTemplate("13. Desert Sand & Brown", Color.argb(230, 254, 243, 199), Color.argb(240, 253, 230, 138), Color.parseColor("#92400E"), Color.parseColor("#451A03"), Color.parseColor("#78350F"), Color.parseColor("#B45309"), false, false, true, 14f, false),
        StampTemplate("14. Slate Steel Pro", Color.argb(215, 51, 65, 85), Color.argb(230, 30, 41, 59), Color.parseColor("#94A3B8"), Color.WHITE, Color.parseColor("#E2E8F0"), Color.parseColor("#38BDF8"), true, false, true, 12f, false),
        StampTemplate("15. High-Contrast Black & Yellow", Color.argb(235, 0, 0, 0), Color.argb(245, 15, 15, 15), Color.parseColor("#FACC15"), Color.parseColor("#FACC15"), Color.WHITE, Color.parseColor("#FACC15"), false, false, true, 8f, true),
        StampTemplate("16. Mint Fresh Light", Color.argb(232, 236, 253, 245), Color.argb(242, 209, 250, 229), Color.parseColor("#059669"), Color.parseColor("#064E3B"), Color.parseColor("#065F46"), Color.parseColor("#059669"), false, false, true, 16f, false),
        StampTemplate("17. Rose Crimson Dark", Color.argb(215, 76, 5, 25), Color.argb(230, 136, 19, 55), Color.parseColor("#FDA4AF"), Color.parseColor("#FFE4E6"), Color.parseColor("#FECDD3"), Color.parseColor("#FDE047"), false, false, true, 16f, false),
        StampTemplate("18. Teal Modern Badge", Color.argb(210, 17, 94, 89), Color.argb(225, 19, 78, 74), Color.parseColor("#5EEAD4"), Color.WHITE, Color.parseColor("#CCFBF1"), Color.parseColor("#5EEAD4"), true, false, false, 20f, false),
        StampTemplate("19. Indigo Deep Space", Color.argb(220, 30, 27, 75), Color.argb(235, 49, 46, 129), Color.parseColor("#818CF8"), Color.parseColor("#E0E7FF"), Color.parseColor("#C7D2FE"), Color.parseColor("#38BDF8"), false, false, true, 14f, false),
        StampTemplate("20. Full-Width Banner (No Map)", Color.argb(195, 15, 23, 42), Color.argb(215, 30, 41, 59), Color.parseColor("#38BDF8"), Color.WHITE, Color.parseColor("#E2E8F0"), Color.parseColor("#38BDF8"), false, true, true, 12f, false)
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

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        val prefs = getSharedPreferences("gps_camera_prefs", Context.MODE_PRIVATE)
        currentFlashMode = prefs.getInt("flash_mode", ImageCapture.FLASH_MODE_AUTO)
        selectedTemplateIndex = prefs.getInt("stamp_template_idx", 0).coerceIn(0, stampTemplates.lastIndex)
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

        applyTemplateToLivePreview()
        setupCameraZoomControls()

        binding.btnCapture.setOnClickListener { takePhotoWithStamp() }
        binding.btnFlashToggle.setOnClickListener { cycleFlashMode() }
        binding.btnTemplates.setOnClickListener { showTemplatePickerDialog() }
        binding.btnSettings.setOnClickListener { showSettingsDialog() }
        binding.gpsStampContainer.setOnClickListener { showTemplatePickerDialog() }
        binding.btnTurnOnLocation.setOnClickListener { requestTurnOnDeviceLocation() }
        binding.gpsStatusBanner.setOnClickListener {
            if (!isDeviceLocationEnabled()) {
                requestTurnOnDeviceLocation()
            }
        }

        binding.cardLastPreview.setOnClickListener {
            openInAppPhotoPreview()
        }

        updateDeviceLocationStatusUI()
        checkPermissionsAndStart()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupCameraZoomControls() {
        val scaleGestureDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val cam = camera ?: return false
                    val newRatio = (currentZoomRatio * detector.scaleFactor).coerceIn(minZoomRatio, maxZoomRatio)
                    currentZoomRatio = newRatio
                    cam.cameraControl.setZoomRatio(newRatio)
                    updateZoomBadgeUI()
                    return true
                }
            }
        )

        binding.previewView.setOnTouchListener { _, event ->
            scaleGestureDetector.onTouchEvent(event)
            if (event.action == MotionEvent.ACTION_UP && !scaleGestureDetector.isInProgress) {
                binding.previewView.performClick()
            }
            true
        }

        binding.btnZoomOut.setOnClickListener {
            stepZoom(-0.5f)
        }
        binding.btnZoomIn.setOnClickListener {
            stepZoom(0.5f)
        }
        binding.tvZoomLevel.setOnClickListener {
            setZoomRatioSafe(1.0f)
        }
    }

    private fun stepZoom(delta: Float) {
        val target = (currentZoomRatio + delta).coerceIn(minZoomRatio, maxZoomRatio)
        setZoomRatioSafe(target)
    }

    private fun setZoomRatioSafe(ratio: Float) {
        val clamped = ratio.coerceIn(minZoomRatio, maxZoomRatio)
        currentZoomRatio = clamped
        camera?.cameraControl?.setZoomRatio(clamped)
        updateZoomBadgeUI()
    }

    private fun updateZoomBadgeUI() {
        binding.tvZoomLevel.text = String.format(Locale.US, "%.1fx", currentZoomRatio)
    }

    private fun applyTemplateToLivePreview() {
        val tpl = stampTemplates[selectedTemplateIndex.coerceIn(0, stampTemplates.lastIndex)]
        val density = resources.displayMetrics.density

        binding.mapThumbnailContainer.visibility = if (tpl.hideMap) View.GONE else View.VISIBLE

        if (!tpl.hideMap) {
            binding.gpsStampContainer.removeAllViews()
            val mapLp = LinearLayout.LayoutParams((96 * density).toInt(), (112 * density).toInt())
            val cardLp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (tpl.mapOnRight) {
                cardLp.marginStart = 0
                cardLp.marginEnd = (8 * density).toInt()
                binding.infoCard.layoutParams = cardLp
                binding.mapThumbnailContainer.layoutParams = mapLp
                binding.gpsStampContainer.addView(binding.infoCard)
                binding.gpsStampContainer.addView(binding.mapThumbnailContainer)
            } else {
                mapLp.marginEnd = 0
                cardLp.marginStart = (8 * density).toInt()
                cardLp.marginEnd = 0
                binding.mapThumbnailContainer.layoutParams = mapLp
                binding.infoCard.layoutParams = cardLp
                binding.gpsStampContainer.addView(binding.mapThumbnailContainer)
                binding.gpsStampContainer.addView(binding.infoCard)
            }
        } else {
            binding.gpsStampContainer.removeAllViews()
            val cardLp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = 0
                marginEnd = 0
            }
            binding.infoCard.layoutParams = cardLp
            binding.gpsStampContainer.addView(binding.infoCard)
        }

        val strokePx = if (tpl.showBorder) (1.2f * density).toInt().coerceAtLeast(1) else 0
        val cardBg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(tpl.cardBgColor, tpl.cardBgEndColor)
        ).apply {
            cornerRadius = tpl.cornerRadiusDp * density
            if (strokePx > 0) setStroke(strokePx, tpl.borderColor)
        }
        binding.infoCard.background = cardBg

        val mapBg = GradientDrawable().apply {
            cornerRadius = tpl.cornerRadiusDp * density
            setColor(Color.parseColor("#2E3B32"))
            if (strokePx > 0) setStroke(strokePx, tpl.borderColor)
        }
        binding.mapThumbnailContainer.background = mapBg

        binding.tvCityHeader.setTextColor(tpl.headerColor)
        binding.tvCityHeader.setTypeface(Typeface.SANS_SERIF, if (tpl.boldHeader) Typeface.BOLD else Typeface.NORMAL)
        binding.tvFullAddress.setTextColor(tpl.bodyColor)
        binding.tvLatLng.setTextColor(tpl.accentColor)
        binding.tvDateTime.setTextColor(tpl.bodyColor)
        binding.tvNote.setTextColor(tpl.bodyColor)

        val tf = if (tpl.monospaceCoords) Typeface.MONOSPACE else Typeface.SANS_SERIF
        binding.tvLatLng.typeface = tf
        binding.tvDateTime.typeface = tf
    }

    private fun showTemplatePickerDialog() {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(10))
        }

        val subtitle = TextView(this).apply {
            text = "Select any of the 20 Map Stamp Templates (Applied automatically):"
            textSize = 13f
            setTextColor(Color.LTGRAY)
            setPadding(0, 0, 0, dp(10))
        }
        root.addView(subtitle)

        var dialogRef: AlertDialog? = null

        for ((index, tpl) in stampTemplates.withIndex()) {
            val isSelected = (index == selectedTemplateIndex)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                layoutParams = lp

                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(tpl.cardBgColor, tpl.cardBgEndColor)
                ).apply {
                    cornerRadius = dp(10).toFloat()
                    setStroke(
                        if (isSelected) dp(2) else dp(1),
                        if (isSelected) Color.parseColor("#38BDF8") else tpl.borderColor
                    )
                }
            }

            val badge = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(tpl.accentColor)
                    setStroke(dp(1), tpl.headerColor)
                }
            }

            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvName = TextView(this).apply {
                text = if (isSelected) "✓ ${tpl.name}" else tpl.name
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(tpl.headerColor)
            }
            val tvDesc = TextView(this).apply {
                val layoutNote = when {
                    tpl.hideMap -> "Full-width text banner • No mini-map"
                    tpl.mapOnRight -> "Mini-map on right side"
                    else -> "Mini-map on left side"
                }
                text = layoutNote
                textSize = 11.5f
                setTextColor(tpl.bodyColor)
            }
            textCol.addView(tvName)
            textCol.addView(tvDesc)

            row.addView(badge)
            row.addView(textCol)

            row.setOnClickListener {
                selectedTemplateIndex = index
                getSharedPreferences("gps_camera_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putInt("stamp_template_idx", index)
                    .apply()
                applyTemplateToLivePreview()
                Toast.makeText(this, "Template applied: ${tpl.name}", Toast.LENGTH_SHORT).show()
                dialogRef?.dismiss()
            }

            root.addView(row)
        }

        val scroll = ScrollView(this).apply { addView(root) }
        dialogRef = AlertDialog.Builder(this)
            .setTitle("Map Stamp Templates (20 Styles)")
            .setView(scroll)
            .setNegativeButton("Close", null)
            .create()
        dialogRef.show()
    }

    private fun openInAppPhotoPreview() {
        val bmp = lastCapturedBitmap
        if (bmp == null) {
            Toast.makeText(this, "Capture a photo first to preview", Toast.LENGTH_SHORT).show()
            return
        }

        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B1220"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        val imageView = ImageView(this).apply {
            setImageBitmap(bmp)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(440)
            )
        }
        container.addView(imageView)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        }

        var previewDialog: AlertDialog? = null

        val btnShare = Button(this).apply {
            text = "Share Photo"
            setOnClickListener {
                val uri = lastCapturedUri
                if (uri != null) {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(shareIntent, "Share GPS Photo"))
                } else {
                    Toast.makeText(this@MainActivity, "Photo saved in Gallery", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val btnDelete = Button(this).apply {
            text = "Delete"
            setOnClickListener {
                val uri = lastCapturedUri
                if (uri != null) {
                    try {
                        contentResolver.delete(uri, null, null)
                    } catch (_: Exception) {
                    }
                }
                lastCapturedUri = null
                lastCapturedBitmap = null
                binding.cardLastPreview.visibility = View.GONE
                Toast.makeText(this@MainActivity, "Photo deleted", Toast.LENGTH_SHORT).show()
                previewDialog?.dismiss()
            }
        }

        val btnClose = Button(this).apply {
            text = "Back to Camera"
            setOnClickListener { previewDialog?.dismiss() }
        }

        btnRow.addView(btnShare)
        btnRow.addView(btnDelete)
        btnRow.addView(btnClose)
        container.addView(btnRow)

        previewDialog = AlertDialog.Builder(this)
            .setTitle("Captured Photo Preview")
            .setView(container)
            .create()
        previewDialog.show()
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
                    val flag = countryCodeToFlagEmoji(addr.countryCode, country)
                    val headerParts = listOf(city, state, country).filter { it.isNotBlank() }
                    val baseHeader = if (headerParts.isNotEmpty()) headerParts.joinToString(", ") else cityHeader
                    val newHeader = if (flag.isNotEmpty() && !baseHeader.contains(flag)) "$baseHeader $flag" else baseHeader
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
        binding.tvLatLng.text = "Lat ${latText}° Long ${lngText}°"
        binding.tvDateTime.text = getFormattedDateTime()
        binding.tvNote.text = "Note : $customNote"
    }

    private fun countryCodeToFlagEmoji(countryCode: String?, countryName: String): String {
        val code = when {
            !countryCode.isNullOrBlank() && countryCode.length == 2 -> countryCode.uppercase(Locale.US)
            countryName.equals("Pakistan", ignoreCase = true) -> "PK"
            countryName.equals("Saudi Arabia", ignoreCase = true) -> "SA"
            countryName.equals("United Arab Emirates", ignoreCase = true) || countryName.equals("UAE", ignoreCase = true) -> "AE"
            countryName.equals("Kuwait", ignoreCase = true) -> "KW"
            countryName.equals("Oman", ignoreCase = true) -> "OM"
            countryName.equals("Qatar", ignoreCase = true) -> "QA"
            countryName.equals("Bahrain", ignoreCase = true) -> "BH"
            countryName.equals("United Kingdom", ignoreCase = true) || countryName.equals("UK", ignoreCase = true) -> "GB"
            countryName.equals("United States", ignoreCase = true) || countryName.equals("USA", ignoreCase = true) -> "US"
            countryName.equals("India", ignoreCase = true) -> "IN"
            else -> ""
        }
        if (code.length != 2) return ""
        val first = Character.codePointAt(code, 0) - 0x41 + 0x1F1E6
        val second = Character.codePointAt(code, 1) - 0x41 + 0x1F1E6
        return String(Character.toChars(first)) + String(Character.toChars(second))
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
        cityHeader = if (item.title.contains("Pakistan", ignoreCase = true) && !item.title.contains("🇵🇰")) {
            "${item.title} 🇵🇰"
        } else {
            item.title
        }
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

        val tvTplHeader = TextView(this).apply {
            text = "Map Stamp Template (20 Styles)"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 12, 0, 6)
        }
        rootLayout.addView(tvTplHeader)

        val spTemplates = Spinner(this).apply {
            val names = stampTemplates.map { it.name }
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, names)
            setSelection(selectedTemplateIndex, false)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (selectedTemplateIndex != position) {
                        selectedTemplateIndex = position
                        getSharedPreferences("gps_camera_prefs", Context.MODE_PRIVATE)
                            .edit()
                            .putInt("stamp_template_idx", position)
                            .apply()
                        applyTemplateToLivePreview()
                        Toast.makeText(this@MainActivity, "Template applied: ${stampTemplates[position].name}", Toast.LENGTH_SHORT).show()
                    }
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        rootLayout.addView(spTemplates)

        val tvFlashHeader = TextView(this).apply {
            text = "Camera Flash Light"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 14, 0, 0)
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
            text = "Current: $cityHeader\n$fullAddress\nLat: $latText, Long: $lngText"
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
                val boundCamera = provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture
                )
                camera = boundCamera
                boundCamera.cameraInfo.zoomState.observe(this) { state ->
                    minZoomRatio = state.minZoomRatio
                    maxZoomRatio = state.maxZoomRatio
                    currentZoomRatio = state.zoomRatio
                    updateZoomBadgeUI()
                }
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
                    saveBitmapToGalleryAndShowPreview(stamped)
                }

                override fun onError(exception: ImageCaptureException) {
                    Toast.makeText(this@MainActivity, "Failed to save photo", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun renderGpsMapStamp(src: Bitmap): Bitmap {
        val tpl = stampTemplates[selectedTemplateIndex.coerceIn(0, stampTemplates.lastIndex)]
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val w = out.width.toFloat()
        val h = out.height.toFloat()

        val margin = (w * 0.022f).coerceAtLeast(16f)
        val mapSizeW = if (tpl.hideMap) 0f else (w * 0.23f).coerceAtLeast(180f)
        val cardGap = if (tpl.hideMap) 0f else (w * 0.015f).coerceAtLeast(12f)

        val cardLeft: Float
        val cardRight: Float
        val mapLeft: Float
        val mapRight: Float

        if (tpl.hideMap) {
            mapLeft = 0f
            mapRight = 0f
            cardLeft = margin
            cardRight = w - margin
        } else if (tpl.mapOnRight) {
            cardLeft = margin
            cardRight = w - margin - mapSizeW - cardGap
            mapLeft = cardRight + cardGap
            mapRight = w - margin
        } else {
            mapLeft = margin
            mapRight = margin + mapSizeW
            cardLeft = mapRight + cardGap
            cardRight = w - margin
        }

        val cardWidth = (cardRight - cardLeft).toInt().coerceAtLeast(200)
        val pad = (w * 0.022f).coerceAtLeast(16f)
        val textAvailW = (cardWidth - pad * 2).toInt().coerceAtLeast(120)
        val cornerPx = (w * (tpl.cornerRadiusDp / 400f)).coerceAtLeast(10f)

        val titleSize = (w * 0.036f).coerceAtLeast(28f)
        val bodySize = (w * 0.025f).coerceAtLeast(20f)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tpl.headerColor
            textSize = titleSize
            typeface = Typeface.create(Typeface.SANS_SERIF, if (tpl.boldHeader) Typeface.BOLD else Typeface.NORMAL)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tpl.bodyColor
            textSize = bodySize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val accentPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tpl.accentColor
            textSize = bodySize
            typeface = if (tpl.monospaceCoords) Typeface.MONOSPACE else Typeface.create(Typeface.SANS_SERIF, if (tpl.boldHeader) Typeface.BOLD else Typeface.NORMAL)
        }

        val headerLayout = StaticLayout.Builder.obtain(
            cityHeader, 0, cityHeader.length, titlePaint, textAvailW
        ).setMaxLines(1).build()

        val addrLayout = StaticLayout.Builder.obtain(
            fullAddress, 0, fullAddress.length, bodyPaint, textAvailW
        ).setMaxLines(2).build()

        val latLngLine = "Lat ${latText}° Long ${lngText}°"
        val dateLine = getFormattedDateTime()
        val noteLine = "Note : $customNote"

        val lineGap = bodySize * 0.28f
        val lineH = bodySize * 1.25f

        val contentHeight = headerLayout.height + lineGap +
                addrLayout.height + lineGap +
                lineH * 3 + lineGap * 2

        val minH = if (tpl.hideMap) (w * 0.18f) else (mapSizeW * 1.12f)
        val boxHeight = (contentHeight + pad * 2).coerceAtLeast(minH)
        val boxBottom = h - margin
        val boxTop = boxBottom - boxHeight

        if (!tpl.hideMap) {
            val mapRect = RectF(mapLeft, boxTop, mapRight, boxBottom)
            val mapBmp = miniMapBitmap ?: createFallbackMapBitmap()
            val clipPath = Path().apply {
                addRoundRect(mapRect, cornerPx, cornerPx, Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawBitmap(mapBmp, null, mapRect, null)
            canvas.restore()

            if (tpl.showBorder) {
                val mapBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = (w * 0.0025f).coerceAtLeast(2f)
                    color = tpl.borderColor
                }
                canvas.drawRoundRect(mapRect, cornerPx, cornerPx, mapBorderPaint)
            }

            val mapLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = bodySize * 1.35f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(5f, 1.5f, 1.5f, Color.BLACK)
            }
            canvas.drawText("Google", mapLeft + 12f, boxBottom - 12f, mapLabelPaint)
        }

        val cardRect = RectF(cardLeft, boxTop, cardRight, boxBottom)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cardLeft, boxTop, cardRight, boxBottom,
                tpl.cardBgColor, tpl.cardBgEndColor, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(cardRect, cornerPx, cornerPx, cardPaint)

        if (tpl.showBorder) {
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (w * 0.0025f).coerceAtLeast(2f)
                color = tpl.borderColor
            }
            canvas.drawRoundRect(cardRect, cornerPx, cornerPx, borderPaint)
        }

        var curY = boxTop + pad
        val textX = cardLeft + pad

        canvas.save()
        canvas.translate(textX, curY)
        headerLayout.draw(canvas)
        canvas.restore()
        curY += headerLayout.height + lineGap

        if (tpl.showDivider) {
            val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = tpl.accentColor
                strokeWidth = (w * 0.002f).coerceAtLeast(2f)
            }
            canvas.drawLine(textX, curY, cardRight - pad, curY, divPaint)
            curY += lineGap
        }

        canvas.save()
        canvas.translate(textX, curY)
        addrLayout.draw(canvas)
        canvas.restore()
        curY += addrLayout.height + lineGap + bodySize

        canvas.drawText(latLngLine, textX, curY, accentPaint)
        curY += lineH + lineGap
        canvas.drawText(dateLine, textX, curY, bodyPaint)
        curY += lineH + lineGap
        canvas.drawText(noteLine, textX, curY, bodyPaint)

        return out
    }

    private fun saveBitmapToGalleryAndShowPreview(bitmap: Bitmap) {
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
            lastCapturedUri = uri
            lastCapturedBitmap = bitmap
            binding.ivLastPreview.setImageBitmap(bitmap)
            binding.cardLastPreview.visibility = View.VISIBLE
            Toast.makeText(this, "Saved! Tap thumbnail to preview", Toast.LENGTH_SHORT).show()
        }
    }
}
