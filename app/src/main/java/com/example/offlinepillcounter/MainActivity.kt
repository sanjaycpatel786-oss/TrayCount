package com.example.offlinepillcounter

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Bundle
import android.os.SystemClock
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import android.hardware.camera2.CaptureRequest
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity(), SensorEventListener {
    private lateinit var previewView: PreviewView
    private lateinit var capturedImage: ImageView
    private lateinit var overlay: CountOverlayView
    private lateinit var trayBoundary: TrayBoundaryView
    private lateinit var countLabel: TextView
    private lateinit var countText: TextView
    private lateinit var statusText: TextView
    private lateinit var saveLearningExampleCheckBox: CheckBox
    private lateinit var liveControls: LinearLayout
    private lateinit var boundaryControls: LinearLayout
    private lateinit var reviewControls: LinearLayout
    private lateinit var captureButton: Button
    private lateinit var countInsideButton: Button
    private lateinit var boundaryRetakeButton: Button
    private lateinit var adjustTrayButton: Button
    private lateinit var flashButton: Button
    private lateinit var decreaseButton: Button
    private lateinit var increaseButton: Button
    private lateinit var confirmButton: Button
    private lateinit var newScanButton: Button
    private lateinit var manageLearningExamplesButton: ImageButton
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var localLearningExamples: LocalLearningExamples
    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var gravityX: Float? = null
    private var gravityY: Float? = null
    private var gravityZ: Float? = null
    private var lastGravityTimestamp = 0L
    private var cameraLockWarning = false

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var capturedBitmap: Bitmap? = null
    private var automaticCount = 0
    private var correctedCount: Int? = null
    private var latestResult = CountResult(0, emptyList(), false, false)
    private var captured = false
    private var counted = false
    private var confirmed = false
    private var trayAutoDetected = false
    private var usingSavedBoundary = false
    private var hasSavedTrayBoundary = false
    private var savedExampleThisScan = false
    private var flashEnabled = false

    private val cameraPermissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                previewView.post { startCamera() }
            } else {
                statusText.visibility = View.VISIBLE
                statusText.text = "Camera permission is needed to take a photo."
                captureButton.isEnabled = false
                flashButton.isEnabled = false
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)
        localLearningExamples =
            LocalLearningExamples(File(filesDir, LOCAL_EXAMPLES_DIRECTORY))
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        previewView = findViewById(R.id.cameraPreview)
        capturedImage = findViewById(R.id.capturedImage)
        overlay = findViewById(R.id.countOverlay)
        trayBoundary = findViewById(R.id.trayBoundary)
        countLabel = findViewById(R.id.countLabel)
        countText = findViewById(R.id.countText)
        statusText = findViewById(R.id.statusText)
        saveLearningExampleCheckBox = findViewById(R.id.saveLearningExampleCheckBox)
        configurePreviewBoundary()
        liveControls = findViewById(R.id.liveControls)
        boundaryControls = findViewById(R.id.boundaryControls)
        reviewControls = findViewById(R.id.reviewControls)
        captureButton = findViewById(R.id.captureButton)
        countInsideButton = findViewById(R.id.countInsideButton)
        boundaryRetakeButton = findViewById(R.id.boundaryRetakeButton)
        adjustTrayButton = findViewById(R.id.adjustTrayButton)
        flashButton = findViewById(R.id.flashButton)
        decreaseButton = findViewById(R.id.decreaseButton)
        increaseButton = findViewById(R.id.increaseButton)
        confirmButton = findViewById(R.id.confirmButton)
        newScanButton = findViewById(R.id.newScanButton)
        manageLearningExamplesButton = findViewById(R.id.manageLearningExamplesButton)
        cameraExecutor = Executors.newSingleThreadExecutor()

        captureButton.isEnabled = false
        flashButton.isEnabled = false
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootContainer)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        captureButton.setOnClickListener { capturePhoto() }
        flashButton.setOnClickListener { toggleFlash() }
        decreaseButton.setOnClickListener { adjustCount(-1) }
        increaseButton.setOnClickListener { adjustCount(1) }
        findViewById<Button>(R.id.retakeButton).setOnClickListener { resetForNewPhoto() }
        boundaryRetakeButton.setOnClickListener {
            resetForNewPhoto()
        }
        countInsideButton.setOnClickListener { countInsideTray() }
        adjustTrayButton.setOnClickListener { adjustTrayBoundary() }
        confirmButton.setOnClickListener { confirmCount() }
        saveLearningExampleCheckBox.setOnCheckedChangeListener { _, _ ->
            confirmButton.text = if (saveLearningExampleCheckBox.isChecked) {
                "Save locally & confirm"
            } else {
                "Confirm count"
            }
        }
        manageLearningExamplesButton.setOnClickListener { confirmClearLearningExamples() }
        newScanButton.setOnClickListener { resetForNewPhoto() }

        if (hasCameraPermission()) {
            previewView.post { startCamera() }
        } else {
            cameraPermissionRequest.launch(Manifest.permission.CAMERA)
        }
        updateVisibility()
    }

    override fun onDestroy() {
        provider?.unbindAll()
        cameraExecutor.shutdown()
        capturedBitmap?.recycle()
        capturedBitmap = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        sensorManager.unregisterListener(this)
        gravityX = null
        gravityY = null
        gravityZ = null
        lastGravityTimestamp = 0L
        super.onPause()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val previousX = gravityX
        val previousY = gravityY
        val previousZ = gravityZ
        val alpha = if (previousX == null) 1f else 0.2f
        gravityX = previousX?.let { it + alpha * (event.values[0] - it) } ?: event.values[0]
        gravityY = previousY?.let { it + alpha * (event.values[1] - it) } ?: event.values[1]
        gravityZ = previousZ?.let { it + alpha * (event.values[2] - it) } ?: event.values[2]
        lastGravityTimestamp = event.timestamp
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun startCamera() {
        if (!hasCameraPermission()) return
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val cameraProvider = try {
                providerFuture.get()
            } catch (exception: Exception) {
                statusText.visibility = View.VISIBLE
                statusText.text = "Could not prepare the camera: ${exception.localizedMessage}"
                return@addListener
            }
            provider = cameraProvider
            val targetRotation = previewView.display.rotation
            val preview = Preview.Builder()
                .setTargetRotation(targetRotation)
                .build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
            val resolutionSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(
                    AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                )
                .setResolutionFilter { sizes, _ ->
                    val fourByThree = sizes.filter {
                        it.width.toLong() * 3L == it.height.toLong() * 4L
                    }
                    (fourByThree.ifEmpty { sizes })
                        .maxByOrNull { it.width.toLong() * it.height }
                        ?.let(::listOf)
                        ?: sizes
                }
                .build()
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setResolutionSelector(resolutionSelector)
                .setTargetRotation(targetRotation)
                .build()

            try {
                cameraProvider.unbindAll()
                camera = cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    capture
                )
                imageCapture = capture
                captureButton.isEnabled = true
                flashButton.isEnabled = camera?.cameraInfo?.hasFlashUnit() == true
                flashButton.text = if (flashButton.isEnabled) "Flash off" else "No flash"
                statusText.text = ""
                statusText.visibility = View.GONE
            } catch (exception: Exception) {
                statusText.visibility = View.VISIBLE
                statusText.text = "Could not start the camera: ${exception.localizedMessage}"
                captureButton.isEnabled = false
                flashButton.isEnabled = false
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun toggleFlash() {
        val activeCamera = camera ?: return
        flashEnabled = !flashEnabled
        activeCamera.cameraControl.enableTorch(flashEnabled).addListener({
            runOnUiThread {
                flashButton.text = if (flashEnabled) "Flash on" else "Flash off"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun capturePhoto() {
        val x = gravityX
        val y = gravityY
        val z = gravityZ
        val gravityIsFresh = lastGravityTimestamp > 0L &&
            SystemClock.elapsedRealtimeNanos() - lastGravityTimestamp < 1_000_000_000L
        if (!gravityIsFresh || x == null || y == null || z == null ||
            !PhoneTilt.isLevel(x, y, z)
        ) {
            statusText.visibility = View.VISIBLE
            statusText.text = "Hold the phone flat over the tray (within 5°) before capturing."
            return
        }
        val capture = imageCapture ?: run {
            statusText.visibility = View.VISIBLE
            statusText.text = "Camera is not ready yet."
            return
        }
        captureButton.isEnabled = false
        statusText.visibility = View.VISIBLE
        val activeCamera = camera
        if (activeCamera == null) {
            statusText.text = "Camera is not ready yet."
            captureButton.isEnabled = true
            return
        }
        statusText.text = "Focusing and setting exposure…"
        val focusPoint = previewView.meteringPointFactory.createPoint(0.5f, 0.5f)
        val focusAction = FocusMeteringAction.Builder(focusPoint)
            .disableAutoCancel()
            .build()
        prepareCameraAndCapture(capture, activeCamera, focusAction)
    }

    private fun prepareCameraAndCapture(
        capture: ImageCapture,
        activeCamera: Camera,
        focusAction: FocusMeteringAction
    ) {
        val mainExecutor = ContextCompat.getMainExecutor(this)
        try {
            val focusFuture = activeCamera.cameraControl.startFocusAndMetering(focusAction)
            focusFuture.addListener({
                try {
                    val focusResult = focusFuture.get()
                    val focusControl = Camera2CameraControl.from(activeCamera.cameraControl)
                    val options = CaptureRequestOptions.Builder()
                        .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
                        .build()
                    val lockFuture = focusControl.setCaptureRequestOptions(options)
                    lockFuture.addListener({
                        try {
                            lockFuture.get()
                            cameraLockWarning = !focusResult.isFocusSuccessful
                        } catch (_: Exception) {
                            cameraLockWarning = true
                        }
                        takePicture(capture)
                    }, mainExecutor)
                } catch (_: Exception) {
                    cameraLockWarning = true
                    takePicture(capture)
                }
            }, mainExecutor)
        } catch (_: Exception) {
            cameraLockWarning = true
            takePicture(capture)
        }
    }

    private fun takePicture(capture: ImageCapture) {
        statusText.visibility = View.VISIBLE
        statusText.text = "Taking photo…"
        capture.takePicture(cameraExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                var pendingBitmap: Bitmap? = null
                try {
                    pendingBitmap = prepareForCounting(imageProxyToBitmap(image))
                    val resultBitmap = requireNotNull(pendingBitmap)
                    val pixels = bitmapPixels(resultBitmap)
                    val savedBoundary = loadSavedTrayBoundary()
                    val detection = if (savedBoundary == null) {
                        TrayDetector.detect(pixels, resultBitmap.width, resultBitmap.height)
                    } else {
                        null
                    }
                    val boundaryChoice = TrayBoundaryPolicy.choose(savedBoundary, detection)
                    val result = boundaryChoice?.let { choice ->
                        PillCounter.count(
                            pixels,
                            resultBitmap.width,
                            resultBitmap.height,
                            choice.region
                        )
                    }
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            capturedBitmap?.recycle()
                            capturedBitmap = resultBitmap
                            captured = true
                            counted = result != null
                            confirmed = false
                            trayAutoDetected = boundaryChoice?.source ==
                                TrayBoundarySource.DETECTED
                            usingSavedBoundary = boundaryChoice?.source ==
                                TrayBoundarySource.SAVED
                            correctedCount = null
                            capturedImage.setImageBitmap(resultBitmap)
                            capturedImage.visibility = View.VISIBLE
                            previewView.visibility = View.GONE
                            trayBoundary.setImageSize(
                                resultBitmap.width,
                                resultBitmap.height,
                                boundaryChoice?.region ?: DEFAULT_TRAY_REGION
                            )
                            trayBoundary.setShowOutsideShade(true)
                            trayBoundary.setAdjustable(result == null)
                            if (result != null) {
                                if (boundaryChoice?.source == TrayBoundarySource.DETECTED) {
                                    saveTrayBoundary(boundaryChoice.region)
                                }
                                automaticCount = result.count
                                latestResult = result
                                overlay.showMarks(
                                    result.marks,
                                    resultBitmap.width,
                                    resultBitmap.height
                                )
                                renderResult()
                            } else {
                                overlay.clearMarks()
                                renderBoundarySetup()
                            }
                        } else {
                            resultBitmap.recycle()
                        }
                    }
                    pendingBitmap = null
                } catch (exception: Exception) {
                    runOnUiThread {
                        statusText.visibility = View.VISIBLE
                        statusText.text = "Photo analysis failed: ${exception.localizedMessage}"
                        captureButton.isEnabled = true
                    }
                } finally {
                    image.close()
                    pendingBitmap?.recycle()
                }
            }

            override fun onError(exception: ImageCaptureException) {
                runOnUiThread {
                    statusText.visibility = View.VISIBLE
                    statusText.text = "Could not take photo: ${exception.localizedMessage}"
                    captureButton.isEnabled = true
                }
            }
        })
    }

    private fun imageProxyToBitmap(image: ImageProxy): Bitmap {
        if (image.format == android.graphics.ImageFormat.JPEG) {
            val buffer = image.planes.firstOrNull()?.buffer?.duplicate()
                ?: error("The camera JPEG is missing its image plane.")
            val encoded = ByteArray(buffer.remaining()).also(buffer::get)
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(encoded, 0, encoded.size, options)
            require(options.outWidth > 0 && options.outHeight > 0) {
                "The camera returned an invalid JPEG."
            }
            var sampleSize = 1
            while (maxOf(options.outWidth, options.outHeight) / sampleSize >
                MAX_IMAGE_DIMENSION
            ) {
                sampleSize *= 2
            }
            options.inJustDecodeBounds = false
            options.inSampleSize = sampleSize
            val decoded = BitmapFactory.decodeByteArray(encoded, 0, encoded.size, options)
                ?: error("Could not decode the camera JPEG.")
            return rotateBitmap(decoded, image.imageInfo.rotationDegrees)
        }
        require(image.format == android.graphics.ImageFormat.YUV_420_888) {
            "The camera returned an unsupported image format."
        }
        val crop = image.cropRect
        val width = crop.width()
        val height = crop.height()
        require(width > 0 && height > 0) { "The camera returned an empty image." }
        require(width.toLong() * height <= MAX_SOURCE_PIXELS) {
            "The camera image is too large to analyze safely."
        }
        val planes = image.planes
        require(planes.size >= 3) { "The camera image is missing color planes." }
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val yBuffer = yPlane.buffer.duplicate()
        val uBuffer = uPlane.buffer.duplicate()
        val vBuffer = vPlane.buffer.duplicate()
        val yBase = yBuffer.position()
        val uBase = uBuffer.position()
        val vBase = vBuffer.position()
        val pixels = IntArray(width * height)

        for (y in 0 until height) {
            val imageY = crop.top + y
            for (x in 0 until width) {
                val imageX = crop.left + x
                val luminance = (yBuffer.get(yBase + imageY * yPlane.rowStride +
                    imageX * yPlane.pixelStride).toInt() and 0xff) - 16
                val chromaX = imageX / 2
                val chromaY = imageY / 2
                val u = (uBuffer.get(uBase + chromaY * uPlane.rowStride +
                    chromaX * uPlane.pixelStride).toInt() and 0xff) - 128
                val v = (vBuffer.get(vBase + chromaY * vPlane.rowStride +
                    chromaX * vPlane.pixelStride).toInt() and 0xff) - 128
                val adjustedLuminance = (298 * luminance.coerceAtLeast(0) + 128) shr 8
                val red = (adjustedLuminance + 409 * v shr 8).coerceIn(0, 255)
                val green = (adjustedLuminance - 100 * u - 208 * v shr 8).coerceIn(0, 255)
                val blue = (adjustedLuminance + 516 * u shr 8).coerceIn(0, 255)
                pixels[y * width + x] =
                    (0xff shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }

        val unrotated = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        return rotateBitmap(unrotated, image.imageInfo.rotationDegrees)
    }

    private fun rotateBitmap(bitmap: Bitmap, rotation: Int): Bitmap {
        if (rotation == 0) return bitmap
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(
            bitmap,
            0,
            0,
            bitmap.width,
            bitmap.height,
            matrix,
            true
        )
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun prepareForCounting(source: Bitmap): Bitmap {
        val longestSide = maxOf(source.width, source.height)
        if (longestSide <= MAX_IMAGE_DIMENSION) return source
        val scale = MAX_IMAGE_DIMENSION.toFloat() / longestSide
        val resized = Bitmap.createScaledBitmap(
            source,
            (source.width * scale).toInt().coerceAtLeast(1),
            (source.height * scale).toInt().coerceAtLeast(1),
            true
        )
        if (resized !== source) source.recycle()
        return resized
    }

    private fun adjustCount(amount: Int) {
        if (!counted || confirmed) return
        saveLearningExampleCheckBox.isChecked = false
        correctedCount = (displayedCount() + amount).coerceAtLeast(0)
        renderResult()
    }

    private fun displayedCount(): Int = correctedCount ?: automaticCount

    private fun confirmCount() {
        if (saveLearningExampleCheckBox.isChecked) {
            val bitmap = capturedBitmap ?: run {
                statusText.text = "Could not save this example because its photo is unavailable."
                return
            }
            val jpeg = ByteArrayOutputStream().use { output ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)) {
                    statusText.text = "Could not encode the photo for local example storage."
                    return
                }
                output.toByteArray()
            }
            try {
                localLearningExamples.save(
                    jpeg = jpeg,
                    correctedCount = displayedCount()
                )
                savedExampleThisScan = true
            } catch (exception: Exception) {
                statusText.text =
                    "Could not save the local example: ${exception.localizedMessage}"
                return
            }
        }
        confirmed = true
        renderResult()
    }

    private fun confirmClearLearningExamples() {
        val exampleCount = localLearningExamples.count()
        if (exampleCount == 0) {
            updateVisibility()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Delete local examples?")
            .setMessage(
                "This permanently deletes $exampleCount saved photo${if (exampleCount == 1) "" else "s"} " +
                    "and corrected count${if (exampleCount == 1) "" else "s"} from this device."
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                try {
                    localLearningExamples.clear()
                    statusText.text = "Local learning examples deleted from this device."
                    updateVisibility()
                } catch (exception: Exception) {
                    statusText.text =
                        "Could not delete local examples: ${exception.localizedMessage}"
                }
            }
            .show()
    }

    private fun countInsideTray() {
        val bitmap = capturedBitmap ?: run {
            statusText.text = "Take a photo before counting."
            return
        }
        val region = trayBoundary.region
        countInsideButton.isEnabled = false
        boundaryRetakeButton.isEnabled = false
        statusText.text = "Counting tablets inside the boundary on this device…"
        cameraExecutor.execute {
            try {
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                val result = PillCounter.count(pixels, bitmap.width, bitmap.height, region)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    automaticCount = result.count
                    correctedCount = null
                    saveLearningExampleCheckBox.isChecked = false
                    confirmButton.text = "Confirm count"
                    latestResult = result
                    counted = true
                    trayBoundary.setAdjustable(false)
                    saveTrayBoundary(region)
                    overlay.showMarks(
                        result.marks,
                        bitmap.width,
                        bitmap.height
                    )
                    renderResult()
                }
            } catch (exception: Exception) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    countInsideButton.isEnabled = true
                    boundaryRetakeButton.isEnabled = true
                    statusText.text = "Photo analysis failed: ${exception.localizedMessage}"
                }
            }
        }
    }

    private fun renderBoundarySetup() {
        countLabel.visibility = View.GONE
        countText.textSize = 28f
        countText.text = "Set tray boundary"
        statusText.visibility = View.VISIBLE
        statusText.text = if (usingSavedBoundary) {
            "Tray not detected. The last saved boundary is shown; verify it fits this photo, adjust if needed, then count."
        } else {
            "Tray outline was unclear. Fit the green box to the inside of the tray, then count."
        }
        countInsideButton.isEnabled = true
        boundaryRetakeButton.isEnabled = true
        trayBoundary.setAdjustable(true)
        updateVisibility()
    }

    private fun adjustTrayBoundary() {
        counted = false
        confirmed = false
        trayAutoDetected = false
        usingSavedBoundary = false
        correctedCount = null
        renderBoundarySetup()
    }

    private fun bitmapPixels(bitmap: Bitmap): IntArray =
        IntArray(bitmap.width * bitmap.height).also { pixels ->
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }

    private fun updateVisibility() {
        countLabel.visibility = if (counted) View.VISIBLE else View.GONE
        liveControls.visibility = if (captured) View.GONE else View.VISIBLE
        val savedExamples = localLearningExamples.count()
        manageLearningExamplesButton.contentDescription =
            "Manage local examples ($savedExamples)"
        manageLearningExamplesButton.visibility =
            if (!captured && savedExamples > 0) View.VISIBLE else View.GONE
        boundaryControls.visibility = if (captured && !counted) View.VISIBLE else View.GONE
        reviewControls.visibility = if (counted && !confirmed) View.VISIBLE else View.GONE
        saveLearningExampleCheckBox.visibility =
            if (counted && !confirmed && correctedCount != null) View.VISIBLE else View.GONE
        newScanButton.visibility = if (confirmed) View.VISIBLE else View.GONE
        capturedImage.visibility = if (captured) View.VISIBLE else View.GONE
        previewView.visibility = if (captured) View.GONE else View.VISIBLE
        trayBoundary.visibility =
            if (captured || hasSavedTrayBoundary) View.VISIBLE else View.GONE
        overlay.visibility = if (counted) View.VISIBLE else View.GONE
    }

    private fun renderResult() {
        statusText.visibility = View.VISIBLE
        countLabel.text = when {
            confirmed -> "Confirmed pills"
            correctedCount != null -> "Your adjusted count"
            else -> "Estimated pills"
        }
        countText.text = displayedCount().toString()
        countText.textSize = 52f
        statusText.text = when {
            confirmed ->
                if (savedExampleThisScan) {
                    "Corrected photo and count saved privately on this device for future evaluation. No AI is trained yet."
                } else {
                    "Confirmed on screen only. The photo was not saved and will be discarded when you start a new scan."
                }
            correctedCount != null ->
                "${latestResult.message} Check the number, then confirm."
            trayAutoDetected ->
                "Tray boundary detected and saved. Only items inside it are counted. ${latestResult.message}"
            usingSavedBoundary ->
                "Using your saved tray boundary; only items inside it are counted. Check alignment if framing changed. ${latestResult.message}"
            else -> "Count is limited to the selected tray area. ${latestResult.message}"
        }.let { message ->
            if (cameraLockWarning) {
                "$message Camera focus/exposure lock was unavailable; inspect the photo carefully."
            } else {
                message
            }
        }
        updateVisibility()
    }

    private fun resetForNewPhoto() {
        capturedBitmap?.recycle()
        capturedBitmap = null
        capturedImage.setImageDrawable(null)
        overlay.clearMarks()
        trayBoundary.setImageSize(0, 0)
        configurePreviewBoundary()
        automaticCount = 0
        correctedCount = null
        latestResult = CountResult(0, emptyList(), false, false)
        captured = false
        counted = false
        confirmed = false
        savedExampleThisScan = false
        saveLearningExampleCheckBox.isChecked = false
        confirmButton.text = "Confirm count"
        trayAutoDetected = false
        usingSavedBoundary = false
        captureButton.isEnabled = imageCapture != null
        boundaryRetakeButton.isEnabled = true
        countLabel.visibility = View.GONE
        countText.text = "TrayCount"
        countText.textSize = 28f
        statusText.text = ""
        statusText.visibility = View.GONE
        updateVisibility()
    }

    private fun configurePreviewBoundary() {
        val savedBoundary = loadSavedTrayBoundary()
        hasSavedTrayBoundary = savedBoundary != null
        val isPortrait = resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_PORTRAIT
        val width = if (isPortrait) 3 else 4
        val height = if (isPortrait) 4 else 3
        trayBoundary.setImageSize(
            width,
            height,
            savedBoundary ?: DEFAULT_TRAY_REGION
        )
        trayBoundary.setShowOutsideShade(false)
        trayBoundary.setAdjustable(false)
    }

    private fun saveTrayBoundary(region: ImageRegion) {
        getSharedPreferences(TRAY_PREFERENCES, MODE_PRIVATE)
            .edit()
            .putFloat(KEY_LEFT, region.left)
            .putFloat(KEY_TOP, region.top)
            .putFloat(KEY_RIGHT, region.right)
            .putFloat(KEY_BOTTOM, region.bottom)
            .apply()
        hasSavedTrayBoundary = true
    }

    private fun loadSavedTrayBoundary(): ImageRegion? {
        val preferences = getSharedPreferences(TRAY_PREFERENCES, MODE_PRIVATE)
        if (!preferences.contains(KEY_LEFT) ||
            !preferences.contains(KEY_TOP) ||
            !preferences.contains(KEY_RIGHT) ||
            !preferences.contains(KEY_BOTTOM)
        ) {
            return null
        }
        return ImageRegion(
            left = preferences.getFloat(KEY_LEFT, 0f),
            top = preferences.getFloat(KEY_TOP, 0f),
            right = preferences.getFloat(KEY_RIGHT, 0f),
            bottom = preferences.getFloat(KEY_BOTTOM, 0f)
        )
    }

    companion object {
        private const val MAX_IMAGE_DIMENSION = 2048
        private const val MAX_SOURCE_PIXELS = 4_000_000L
        private const val TRAY_PREFERENCES = "tray_boundary"
        private const val LOCAL_EXAMPLES_DIRECTORY = "learning_examples"
        private const val KEY_LEFT = "left"
        private const val KEY_TOP = "top"
        private const val KEY_RIGHT = "right"
        private const val KEY_BOTTOM = "bottom"
        private val DEFAULT_TRAY_REGION = ImageRegion(0.05f, 0.05f, 0.95f, 0.95f)
    }
}
