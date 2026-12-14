package com.example.cekdelai

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "CEKDELAI"
        private const val CAMERA_INTERVAL = 300L
    }

    private lateinit var detector: YoloDetector

    private lateinit var previewView: PreviewView
    private lateinit var imageGallery: ImageView
    private lateinit var overlay: DetectionOverlay

    private lateinit var txtTotal: TextView
    private lateinit var txtHealthy: TextView
    private lateinit var txtDamaged: TextView
    private lateinit var txtStatus: TextView
    private lateinit var txtAnalysis: TextView

    private lateinit var btnStart: Button
    private lateinit var btnGallery: Button
    private lateinit var btnReset: Button
    private lateinit var btnFlash: Button
    private lateinit var btnSave: Button

    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val analyzing = AtomicBoolean(false)
    private val generation = AtomicInteger(0)

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null

    @Volatile
    private var cameraActive = false

    @Volatile
    private var latestSaveBitmap: Bitmap? = null

    private var lastAnalysisTime = 0L
    private var galleryBitmap: Bitmap? = null
    private var flashEnabled = false

    // =====================================================
    // ACTIVITY RESULT LAUNCHER
    // =====================================================

    private val galleryLauncher =
        registerForActivityResult(
            ActivityResultContracts.GetContent()
        ) { uri: Uri? ->

            if (uri != null) {
                stopCamera()
                processGalleryImage(uri)
            }
        }

    private val cameraPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->

            if (granted) {
                startCamera()
            } else {
                Toast.makeText(
                    this,
                    "Izin kamera diperlukan",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

    private val storagePermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->

            if (granted) {
                saveCurrentResult()
            } else {
                Toast.makeText(
                    this,
                    "Izin penyimpanan diperlukan untuk menyimpan gambar",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    // =====================================================
    // ON CREATE
    // =====================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        initializeViews()

        detector = YoloDetector(this)

        previewView.visibility = View.GONE
        imageGallery.visibility = View.GONE

        btnFlash.isEnabled = false
        btnSave.isEnabled = false

        txtStatus.text = "Kamera belum dimulai"
        txtAnalysis.text =
            "Tekan Mulai Kamera atau pilih foto dari galeri."

        btnStart.setOnClickListener {
            requestCameraPermission()
        }

        btnGallery.setOnClickListener {
            galleryLauncher.launch("image/*")
        }

        btnFlash.setOnClickListener {
            toggleFlash()
        }

        btnSave.setOnClickListener {
            requestSavePermission()
        }

        btnReset.setOnClickListener {
            resetDetection()
        }
    }

    // =====================================================
    // INITIALIZE VIEWS
    // =====================================================

    private fun initializeViews() {

        previewView = findViewById(R.id.previewView)
        imageGallery = findViewById(R.id.imageGallery)
        overlay = findViewById(R.id.detectionOverlay)

        txtTotal = findViewById(R.id.txtTotal)
        txtHealthy = findViewById(R.id.txtHealthy)
        txtDamaged = findViewById(R.id.txtDamaged)
        txtStatus = findViewById(R.id.txtStatus)
        txtAnalysis = findViewById(R.id.txtAnalysis)

        btnStart = findViewById(R.id.btnStart)
        btnGallery = findViewById(R.id.btnGallery)
        btnReset = findViewById(R.id.btnReset)
        btnFlash = findViewById(R.id.btnFlash)
        btnSave = findViewById(R.id.btnSave)
    }

    // =====================================================
    // CAMERA PERMISSION
    // =====================================================

    private fun requestCameraPermission() {

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            cameraPermissionLauncher.launch(
                Manifest.permission.CAMERA
            )
        }
    }

    // =====================================================
    // START CAMERA
    // =====================================================

    private fun startCamera() {

        stopCamera()

        releaseGalleryBitmap()
        releaseLatestSaveBitmap()

        imageGallery.setImageDrawable(null)
        imageGallery.visibility = View.GONE

        previewView.visibility = View.VISIBLE

        overlay.clear()
        btnSave.isEnabled = false

        txtStatus.text = "Menyiapkan kamera..."
        txtAnalysis.text = "Kamera sedang diinisialisasi."

        val sessionId = generation.get()

        val future = ProcessCameraProvider.getInstance(this)

        future.addListener({

            if (isFinishing || isDestroyed) {
                return@addListener
            }

            if (generation.get() != sessionId) {
                return@addListener
            }

            try {

                val provider = future.get()
                cameraProvider = provider

                // =========================================
                // CAMERA PREVIEW
                // =========================================

                val preview = Preview.Builder()
                    .build()
                    .also {
                        it.surfaceProvider =
                            previewView.surfaceProvider
                    }

                // =========================================
                // IMAGE ANALYSIS
                // =========================================

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(
                        ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
                    )
                    .setOutputImageFormat(
                        ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888
                    )
                    .build()

                analysis.setAnalyzer(cameraExecutor) { image ->

                    val currentTime = System.currentTimeMillis()

                    if (
                        currentTime - lastAnalysisTime < CAMERA_INTERVAL ||
                        !analyzing.compareAndSet(false, true)
                    ) {
                        image.close()
                        return@setAnalyzer
                    }

                    lastAnalysisTime = currentTime

                    try {

                        if (
                            !cameraActive ||
                            generation.get() != sessionId
                        ) {
                            return@setAnalyzer
                        }

                        val bitmap =
                            YuvToRgbConverter.convert(image)

                        val bitmapWidth = bitmap.width
                        val bitmapHeight = bitmap.height

                        try {

                            // Jalankan deteksi YOLO.
                            val results = detector.detect(bitmap)

                            // Buat gambar hasil deteksi untuk disimpan.
                            val annotatedBitmap =
                                DetectionOverlay.createAnnotatedBitmap(
                                    bitmap,
                                    results
                                )

                            runOnUiThread {

                                if (
                                    !isFinishing &&
                                    !isDestroyed &&
                                    cameraActive &&
                                    generation.get() == sessionId
                                ) {

                                    replaceLatestSaveBitmap(
                                        annotatedBitmap
                                    )

                                    overlay.setResults(
                                        results,
                                        bitmapWidth,
                                        bitmapHeight,
                                        true
                                    )

                                    updateResults(results)

                                    btnSave.isEnabled = true

                                } else {

                                    if (!annotatedBitmap.isRecycled) {
                                        annotatedBitmap.recycle()
                                    }
                                }
                            }

                        } finally {

                            // Bitmap kamera dilepas setelah inferensi.
                            bitmap.recycle()
                        }

                    } catch (e: Exception) {

                        Log.e(
                            TAG,
                            "Camera detection error",
                            e
                        )

                    } finally {

                        analyzing.set(false)
                        image.close()
                    }
                }

                // =========================================
                // BIND CAMERA
                // =========================================

                provider.unbindAll()

                camera = provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )

                cameraActive = true
                flashEnabled = false

                val hasFlash =
                    camera?.cameraInfo?.hasFlashUnit() == true

                btnFlash.isEnabled = hasFlash
                btnFlash.text = "Flash: OFF"

                txtStatus.text = "Kamera aktif"
                txtAnalysis.text =
                    "Arahkan kamera ke biji kedelai."

                Toast.makeText(
                    this,
                    "Kamera aktif",
                    Toast.LENGTH_SHORT
                ).show()

            } catch (e: Exception) {

                cameraActive = false
                camera = null

                btnFlash.isEnabled = false

                Log.e(
                    TAG,
                    "Camera initialization error",
                    e
                )

                txtStatus.text = "Kamera gagal dijalankan"

                txtAnalysis.text =
                    e.message ?: "Terjadi kesalahan kamera."

                Toast.makeText(
                    this,
                    "Gagal menjalankan kamera: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            }

        }, ContextCompat.getMainExecutor(this))
    }

    // =====================================================
    // FLASH CONTROL
    // =====================================================

    private fun toggleFlash() {

        val activeCamera = camera

        if (!cameraActive || activeCamera == null) {

            Toast.makeText(
                this,
                "Kamera belum aktif",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        if (!activeCamera.cameraInfo.hasFlashUnit()) {

            Toast.makeText(
                this,
                "Flash tidak tersedia pada kamera ini",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val newState = !flashEnabled

        activeCamera.cameraControl.enableTorch(newState)
            .addListener({

                runOnUiThread {

                    flashEnabled = newState

                    btnFlash.text = if (flashEnabled) {
                        "Flash: ON"
                    } else {
                        "Flash: OFF"
                    }
                }

            }, ContextCompat.getMainExecutor(this))
    }

    // =====================================================
    // GALLERY
    // =====================================================

    private fun processGalleryImage(uri: Uri) {

        val sessionId = generation.incrementAndGet()

        releaseLatestSaveBitmap()

        btnSave.isEnabled = false
        btnFlash.isEnabled = false
        btnFlash.text = "Flash: OFF"

        // Bersihkan tampilan lama.
        releaseGalleryBitmap()

        previewView.visibility = View.GONE
        imageGallery.visibility = View.VISIBLE

        overlay.clear()

        txtStatus.text = "Memproses gambar..."
        txtAnalysis.text =
            "Sedang menjalankan deteksi kedelai."

        cameraExecutor.execute {

            var originalBitmap: Bitmap? = null
            var displayBitmap: Bitmap? = null
            var inferenceBitmap: Bitmap? = null
            var annotatedBitmap: Bitmap? = null

            try {

                // =========================================
                // 1. DECODE GAMBAR GALERI
                // =========================================

                val decodedBitmap = contentResolver
                    .openInputStream(uri)
                    ?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                    ?: throw IllegalStateException(
                        "Gagal membaca gambar dari galeri."
                    )

                originalBitmap = decodedBitmap

                Log.d(
                    TAG,
                    "GAMBAR ASLI: ${decodedBitmap.width} x ${decodedBitmap.height}"
                )

                // =========================================
                // 2. BATASI UKURAN GAMBAR
                // =========================================

                val maxDimension = 1600

                val scale = minOf(
                    1f,
                    maxDimension.toFloat() /
                            maxOf(
                                decodedBitmap.width,
                                decodedBitmap.height
                            )
                )

                displayBitmap = if (scale < 1f) {

                    Bitmap.createScaledBitmap(
                        decodedBitmap,
                        (decodedBitmap.width * scale)
                            .toInt()
                            .coerceAtLeast(1),
                        (decodedBitmap.height * scale)
                            .toInt()
                            .coerceAtLeast(1),
                        true
                    ).also { scaled ->

                        if (
                            scaled !== decodedBitmap &&
                            !decodedBitmap.isRecycled
                        ) {
                            decodedBitmap.recycle()
                        }
                    }

                } else {

                    decodedBitmap
                }

                // Kepemilikan bitmap asli sudah dipindahkan.
                originalBitmap = null

                val display = displayBitmap
                    ?: throw IllegalStateException(
                        "Bitmap tampilan tidak tersedia."
                    )

                val imageWidth = display.width
                val imageHeight = display.height

                // =========================================
                // 3. BUAT SALINAN UNTUK INFERENSI
                // =========================================

                inferenceBitmap = display.copy(
                    Bitmap.Config.ARGB_8888,
                    false
                ) ?: throw IllegalStateException(
                    "Gagal menyalin gambar untuk inferensi."
                )

                Log.d(
                    TAG,
                    "BITMAP DISPLAY: ${display.width} x ${display.height}"
                )

                Log.d(
                    TAG,
                    "BITMAP INFERENCE: ${inferenceBitmap.width} x ${inferenceBitmap.height}"
                )

                // =========================================
                // 4. JALANKAN DETEKSI YOLO
                // =========================================

                val results = detector.detect(inferenceBitmap)

                Log.d(
                    TAG,
                    "JUMLAH OBJEK GALERI: ${results.size}"
                )

                // =========================================
                // 5. BUAT GAMBAR HASIL DETEKSI
                // =========================================

                annotatedBitmap =
                    DetectionOverlay.createAnnotatedBitmap(
                        display,
                        results
                    )

                // =========================================
                // 6. PINDAHKAN KEPEMILIKAN BITMAP
                // =========================================

                // Bitmap dipindahkan sebelum runOnUiThread.
                // Dengan demikian finally tidak akan mendaur
                // ulang bitmap yang akan digunakan ImageView.

                val bitmapForDisplay = displayBitmap
                    ?: throw IllegalStateException(
                        "Bitmap galeri tidak tersedia."
                    )

                val bitmapForSave = annotatedBitmap
                    ?: throw IllegalStateException(
                        "Snapshot hasil deteksi tidak tersedia."
                    )

                displayBitmap = null
                annotatedBitmap = null

                // =========================================
                // 7. UPDATE UI
                // =========================================

                runOnUiThread {

                    if (
                        isFinishing ||
                        isDestroyed ||
                        generation.get() != sessionId
                    ) {

                        if (!bitmapForDisplay.isRecycled) {
                            bitmapForDisplay.recycle()
                        }

                        if (!bitmapForSave.isRecycled) {
                            bitmapForSave.recycle()
                        }

                        return@runOnUiThread
                    }

                    try {

                        releaseGalleryBitmap()

                        galleryBitmap = bitmapForDisplay

                        imageGallery.scaleType =
                            ImageView.ScaleType.FIT_CENTER

                        imageGallery.setImageBitmap(
                            bitmapForDisplay
                        )

                        imageGallery.visibility = View.VISIBLE

                        overlay.setResults(
                            results,
                            imageWidth,
                            imageHeight,
                            false
                        )

                        updateResults(results)

                        replaceLatestSaveBitmap(
                            bitmapForSave
                        )

                        btnSave.isEnabled = true

                        Log.d(
                            TAG,
                            "GAMBAR GALERI BERHASIL DITAMPILKAN"
                        )

                    } catch (e: Exception) {

                        Log.e(
                            TAG,
                            "Gallery UI update error",
                            e
                        )

                        imageGallery.setImageDrawable(null)

                        if (galleryBitmap === bitmapForDisplay) {
                            galleryBitmap = null
                        }

                        if (!bitmapForDisplay.isRecycled) {
                            bitmapForDisplay.recycle()
                        }

                        if (!bitmapForSave.isRecycled) {
                            bitmapForSave.recycle()
                        }

                        btnSave.isEnabled = false

                        txtStatus.text =
                            "Gagal menampilkan gambar"

                        txtAnalysis.text =
                            e.message ?: "Terjadi kesalahan tampilan."
                    }
                }

            } catch (e: Exception) {

                Log.e(
                    TAG,
                    "Gallery detection error",
                    e
                )

                runOnUiThread {

                    if (
                        !isFinishing &&
                        !isDestroyed &&
                        generation.get() == sessionId
                    ) {

                        txtStatus.text = "Deteksi gagal"

                        txtAnalysis.text =
                            e.message
                                ?: "Terjadi kesalahan saat membaca gambar."

                        btnSave.isEnabled = false

                        Toast.makeText(
                            this,
                            "Deteksi gagal: ${e.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }

            } finally {

                // Hanya bitmap yang masih dimiliki worker
                // yang boleh direcycle.

                originalBitmap?.let {
                    if (!it.isRecycled) {
                        it.recycle()
                    }
                }

                inferenceBitmap?.let {
                    if (!it.isRecycled) {
                        it.recycle()
                    }
                }

                displayBitmap?.let {
                    if (!it.isRecycled) {
                        it.recycle()
                    }
                }

                annotatedBitmap?.let {
                    if (!it.isRecycled) {
                        it.recycle()
                    }
                }
            }
        }
    }

    // =====================================================
    // UPDATE DETECTION RESULT
    // =====================================================

    private fun updateResults(
        results: List<DetectionResult>
    ) {

        val total = results.size

        val damaged = results.count {
            it.labelId == 0
        }

        val healthy = results.count {
            it.labelId == 1
        }

        txtTotal.text = total.toString()
        txtHealthy.text = healthy.toString()
        txtDamaged.text = damaged.toString()

        when {

            total == 0 -> {

                txtStatus.text =
                    "Tidak ada objek terdeteksi"

                txtAnalysis.text =
                    "Pastikan biji kedelai terlihat jelas dan pencahayaan cukup."
            }

            damaged > 0 -> {

                txtStatus.text =
                    "PERINGATAN! Biji kedelai rusak terdeteksi"

                txtAnalysis.text =
                    "Ditemukan $damaged biji kedelai rusak dari $total objek. " +
                            "Silakan pisahkan biji yang rusak."
            }

            else -> {

                txtStatus.text =
                    "Kondisi kedelai baik"

                txtAnalysis.text =
                    "Tidak ditemukan biji kedelai rusak. " +
                            "Seluruh $healthy objek terdeteksi sebagai biji sehat."
            }
        }
    }

    // =====================================================
    // SAVE RESULT
    // =====================================================

    private fun requestSavePermission() {

        if (latestSaveBitmap == null) {

            Toast.makeText(
                this,
                "Belum ada hasil deteksi untuk disimpan",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        // Android 10 ke atas tidak membutuhkan izin storage
        // untuk menyimpan gambar menggunakan MediaStore.

        if (
            Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {

            storagePermissionLauncher.launch(
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )

            return
        }

        saveCurrentResult()
    }

    private fun saveCurrentResult() {

        val source = latestSaveBitmap

        if (source == null || source.isRecycled) {

            Toast.makeText(
                this,
                "Hasil deteksi belum tersedia",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        // Salin bitmap agar aman jika frame kamera diperbarui
        // ketika proses penyimpanan sedang berjalan.

        val bitmapToSave = try {

            source.copy(
                Bitmap.Config.ARGB_8888,
                false
            )

        } catch (e: Exception) {

            null
        }

        if (bitmapToSave == null) {

            Toast.makeText(
                this,
                "Gagal menyiapkan gambar",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        btnSave.isEnabled = false

        cameraExecutor.execute {

            try {

                val fileName = "CekDelai_" +
                        SimpleDateFormat(
                            "yyyyMMdd_HHmmss",
                            Locale.getDefault()
                        ).format(Date()) +
                        ".jpg"

                val savedUri = if (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ) {

                    saveUsingMediaStore(
                        bitmapToSave,
                        fileName
                    )

                } else {

                    saveLegacyImage(
                        bitmapToSave,
                        fileName
                    )
                }

                runOnUiThread {

                    Toast.makeText(
                        this,
                        "Gambar berhasil disimpan di Pictures/CekDelai",
                        Toast.LENGTH_LONG
                    ).show()
                }

                Log.d(
                    TAG,
                    "Image saved: $savedUri"
                )

            } catch (e: Exception) {

                Log.e(
                    TAG,
                    "Save image error",
                    e
                )

                runOnUiThread {

                    Toast.makeText(
                        this,
                        "Gagal menyimpan gambar: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }

            } finally {

                bitmapToSave.recycle()

                runOnUiThread {
                    btnSave.isEnabled =
                        latestSaveBitmap != null
                }
            }
        }
    }

    // =====================================================
    // SAVE USING MEDIA STORE
    // =====================================================

    private fun saveUsingMediaStore(
        bitmap: Bitmap,
        fileName: String
    ): Uri {

        val values = ContentValues().apply {

            put(
                MediaStore.Images.Media.DISPLAY_NAME,
                fileName
            )

            put(
                MediaStore.Images.Media.MIME_TYPE,
                "image/jpeg"
            )

            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}/CekDelai"
            )

            put(
                MediaStore.Images.Media.IS_PENDING,
                1
            )
        }

        val uri = contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values
        ) ?: throw IllegalStateException(
            "MediaStore gagal membuat file gambar"
        )

        try {

            val outputStream =
                contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException(
                        "Tidak dapat membuka file penyimpanan"
                    )

            outputStream.use { stream ->

                if (
                    !bitmap.compress(
                        Bitmap.CompressFormat.JPEG,
                        95,
                        stream
                    )
                ) {

                    throw IllegalStateException(
                        "Gagal mengompresi gambar"
                    )
                }
            }

            val completedValues = ContentValues().apply {
                put(
                    MediaStore.Images.Media.IS_PENDING,
                    0
                )
            }

            contentResolver.update(
                uri,
                completedValues,
                null,
                null
            )

            return uri

        } catch (e: Exception) {

            contentResolver.delete(uri, null, null)

            throw e
        }
    }

    // =====================================================
    // SAVE LEGACY IMAGE
    // =====================================================

    @Suppress("DEPRECATION")
    private fun saveLegacyImage(
        bitmap: Bitmap,
        fileName: String
    ): Uri {

        val directory = File(
            Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES
            ),
            "CekDelai"
        )

        if (
            !directory.exists() &&
            !directory.mkdirs()
        ) {

            throw IllegalStateException(
                "Gagal membuat folder Pictures/CekDelai"
            )
        }

        val file = File(
            directory,
            fileName
        )

        FileOutputStream(file).use { stream ->

            if (
                !bitmap.compress(
                    Bitmap.CompressFormat.JPEG,
                    95,
                    stream
                )
            ) {

                throw IllegalStateException(
                    "Gagal menyimpan gambar"
                )
            }
        }

        val values = ContentValues().apply {

            put(
                MediaStore.Images.Media.DATA,
                file.absolutePath
            )

            put(
                MediaStore.Images.Media.MIME_TYPE,
                "image/jpeg"
            )
        }

        val uri = contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values
        )

        return uri ?: Uri.fromFile(file)
    }

    // =====================================================
    // BITMAP MANAGEMENT
    // =====================================================

    private fun replaceLatestSaveBitmap(
        newBitmap: Bitmap
    ) {

        val oldBitmap = latestSaveBitmap

        latestSaveBitmap = newBitmap

        if (
            oldBitmap != null &&
            !oldBitmap.isRecycled
        ) {
            oldBitmap.recycle()
        }
    }

    private fun releaseLatestSaveBitmap() {

        val oldBitmap = latestSaveBitmap

        latestSaveBitmap = null

        if (
            oldBitmap != null &&
            !oldBitmap.isRecycled
        ) {
            oldBitmap.recycle()
        }
    }

    private fun releaseGalleryBitmap() {

        imageGallery.setImageDrawable(null)

        galleryBitmap?.let { bitmap ->

            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }

        galleryBitmap = null
    }

    // =====================================================
    // STOP CAMERA
    // =====================================================

    private fun stopCamera() {

        // Batalkan hasil analisis dari sesi sebelumnya.
        generation.incrementAndGet()

        cameraActive = false

        camera?.let {

            try {
                it.cameraControl.enableTorch(false)
            } catch (_: Exception) {
                // Kamera mungkin sudah dilepas oleh lifecycle.
            }
        }

        camera = null
        flashEnabled = false

        cameraProvider?.unbindAll()

        btnFlash.isEnabled = false
        btnFlash.text = "Flash: OFF"

        previewView.visibility = View.GONE
    }

    // =====================================================
    // RESET
    // =====================================================

    private fun resetDetection() {

        stopCamera()

        releaseGalleryBitmap()
        releaseLatestSaveBitmap()

        imageGallery.visibility = View.GONE
        previewView.visibility = View.GONE

        overlay.clear()

        txtTotal.text = "0"
        txtHealthy.text = "0"
        txtDamaged.text = "0"

        txtStatus.text = "Kamera belum dimulai"

        txtAnalysis.text =
            "Tekan Mulai Kamera atau pilih foto dari galeri."

        btnSave.isEnabled = false
    }

    // =====================================================
    // DESTROY
    // =====================================================

    override fun onDestroy() {

        stopCamera()

        releaseGalleryBitmap()
        releaseLatestSaveBitmap()

        // Tutup interpreter setelah pekerjaan dalam antrean selesai.
        cameraExecutor.execute {
            detector.close()
        }

        cameraExecutor.shutdown()

        super.onDestroy()
    }
}
