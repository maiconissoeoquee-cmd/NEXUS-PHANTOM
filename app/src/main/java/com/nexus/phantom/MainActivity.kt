package com.nexus.phantom

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.AdapterView
import android.widget.SeekBar
import android.widget.TextView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private lateinit var cameraPermissionLauncher: ActivityResultLauncher<String>
    private lateinit var audioPermissionLauncher: ActivityResultLauncher<String>
    private lateinit var modelPickerLauncher: ActivityResultLauncher<Array<String>>
    private val modelExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val voiceProcessor = PhantomVoiceProcessor()
    private val faceDetector: FaceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .enableTracking()
            .build()
        FaceDetection.getClient(options)
    }

    private lateinit var previewContainer: LinearLayout
    private lateinit var previewView: PreviewView
    private lateinit var maskOverlay: FaceMaskOverlay
    private lateinit var mask3DView: Phantom3DMaskView
    private lateinit var profileSpinner: Spinner
    private lateinit var cameraStatus: TextView
    private lateinit var faceStatus: TextView
    private lateinit var voiceStatus: TextView
    private lateinit var voiceButton: TextView
    private lateinit var previewButton: TextView
    private lateinit var hidePreviewButton: TextView
    private lateinit var intensityValue: TextView
    private lateinit var intensitySlider: SeekBar

    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraStarting = false
    private var previewMini = false
    private var previewHidden = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(8, 10, 13)
        window.navigationBarColor = Color.rgb(8, 10, 13)
        window.decorView.systemUiVisibility = 0

        cameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera() else {
                cameraStatus.text = "PERMISSÃO DE CÂMERA NEGADA"
                faceStatus.text = "ATIVE A CÂMERA NAS CONFIGURAÇÕES DO APP"
            }
        }
        audioPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startVoice() else {
                voiceStatus.text = "PERMISSÃO DE MICROFONE NEGADA"
            }
        }
        modelPickerLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: SecurityException) {}
                getSharedPreferences("nexus_phantom", MODE_PRIVATE)
                    .edit().putString("mask_uri", uri.toString()).apply()
                loadMaskFromUri(uri)
            }
        }

        buildInterface()
        getSharedPreferences("nexus_phantom", MODE_PRIVATE).getString("mask_uri", null)?.let {
            loadMaskFromUri(Uri.parse(it))
        }
    }

    override fun onResume() {
        super.onResume()
        if (::mask3DView.isInitialized) mask3DView.onHostResume()
        ensureCameraPermission()
    }

    override fun onPause() {
        super.onPause()
        cameraProvider?.unbindAll()
        cameraProvider = null
        cameraStarting = false
        if (::mask3DView.isInitialized) mask3DView.onHostPause()
        if (voiceProcessor.isRunning()) {
            voiceProcessor.stop()
            if (::voiceButton.isInitialized) voiceButton.text = "TESTAR VOZ"
        }
    }

    override fun onDestroy() {
        voiceProcessor.stop()
        cameraProvider?.unbindAll()
        if (::mask3DView.isInitialized) mask3DView.release()
        faceDetector.close()
        cameraExecutor.shutdown()
        modelExecutor.shutdown()
        super.onDestroy()
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(16))
            setBackgroundColor(Color.rgb(8, 10, 13))
        }

        val title = TextView(this).apply {
            text = "NEXUS PHANTOM"
            textSize = 24f
            setTextColor(Color.rgb(242, 244, 247))
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            letterSpacing = 0.08f
        }
        root.addView(title, matchWrap())

        val subtitle = TextView(this).apply {
            text = "REAL-TIME MASK  /  VOICE ENGINE"
            textSize = 10f
            setTextColor(Color.rgb(238, 48, 62))
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.12f
        }
        root.addView(subtitle, marginParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(22), 0, 0, 0, dp(8)))

        cameraStatus = TextView(this).apply {
            text = "INICIALIZANDO CÂMERA..."
            textSize = 11f
            setTextColor(Color.rgb(160, 170, 181))
            typeface = Typeface.MONOSPACE
        }
        root.addView(cameraStatus, marginParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(20), 0, 0, 0, dp(8)))

        previewContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.rgb(15, 18, 23), dp(18).toFloat(), Color.rgb(55, 25, 31))
            clipToOutline = true
        }
        previewView = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
        maskOverlay = FaceMaskOverlay(this)
        mask3DView = Phantom3DMaskView(this)
        val previewFrame = android.widget.FrameLayout(this).apply {
            clipChildren = true
            clipToPadding = true
            addView(previewView, android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ))
            addView(maskOverlay, android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ))
            addView(mask3DView, android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ))
        }
        previewContainer.addView(previewFrame, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        root.addView(previewContainer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(290)
        ))

        faceStatus = TextView(this).apply {
            text = "ROSTO: PROCURANDO"
            textSize = 10f
            setTextColor(Color.rgb(255, 70, 83))
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER_VERTICAL
        }
        root.addView(faceStatus, marginParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(22), 0, dp(3), 0, dp(8)))

        val previewActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        previewButton = makeButton("MODO MINI", false) { toggleMiniPreview() }
        hidePreviewButton = makeButton("OCULTAR PRÉVIA", false) { togglePreviewVisibility() }
        previewActions.addView(previewButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginEnd = dp(7)
        })
        previewActions.addView(hidePreviewButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginStart = dp(7)
        })
        root.addView(previewActions, marginParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44), 0, 0, 0, dp(8)))
        val importMaskButton = makeButton("IMPORTAR MÁSCARA 3D (.GLB)", false) {
            modelPickerLauncher.launch(arrayOf("model/gltf-binary", "application/octet-stream"))
        }
        root.addView(importMaskButton, marginParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42), 0, 0, 0, dp(12)))

        val voicePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(14))
            background = rounded(Color.rgb(17, 20, 25), dp(16).toFloat(), Color.rgb(49, 28, 33))
        }
        val voiceTitle = TextView(this).apply {
            text = "PHANTOM VOICE"
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        voicePanel.addView(voiceTitle, matchWrap())
        val profileLabel = TextView(this).apply {
            text = "PERFIL DE VOZ"
            textSize = 9f
            setTextColor(Color.rgb(160, 170, 181))
            typeface = Typeface.MONOSPACE
        }
        voicePanel.addView(profileLabel, marginParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(18), 0, dp(5), 0, 0))
        profileSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("PHANTOM", "CYBER", "OVERLORD")
            )
            setSelection(0)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    voiceProcessor.setProfile(listOf("PHANTOM", "CYBER", "OVERLORD")[position])
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        voicePanel.addView(profileSpinner, marginParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42), 0, 0, 0, dp(5)))

        voiceStatus = TextView(this).apply {
            text = "VOZ ORIGINAL • EFEITO DESLIGADO"
            textSize = 10f
            setTextColor(Color.rgb(160, 170, 181))
            typeface = Typeface.MONOSPACE
        }
        voicePanel.addView(voiceStatus, marginParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(20), 0, dp(3), 0, dp(5)))

        val sliderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val sliderLabel = TextView(this).apply {
            text = "INTENSIDADE"
            textSize = 9f
            setTextColor(Color.rgb(160, 170, 181))
            typeface = Typeface.MONOSPACE
        }
        intensityValue = TextView(this).apply {
            text = "72%"
            textSize = 10f
            setTextColor(Color.rgb(255, 68, 81))
            typeface = Typeface.MONOSPACE
            gravity = Gravity.END
        }
        sliderRow.addView(sliderLabel, LinearLayout.LayoutParams(0, dp(20), 1f))
        sliderRow.addView(intensityValue, LinearLayout.LayoutParams(dp(45), dp(20)))
        voicePanel.addView(sliderRow)

        intensitySlider = SeekBar(this).apply {
            max = 100
            progress = 72
            progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(238, 42, 57))
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.rgb(255, 74, 86))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    intensityValue.text = "$progress%"
                    voiceProcessor.setIntensity(progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        voicePanel.addView(intensitySlider, marginParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(34), 0, 0, 0, dp(4)))

        voiceButton = makeButton("TESTAR VOZ ROBÓTICA", true) { toggleVoice() }
        voicePanel.addView(voiceButton, marginParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48), 0, dp(3), 0, 0))

        root.addView(voicePanel, marginParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(7)))

        val note = TextView(this).apply {
            text = "O áudio é monitorado dentro do PHANTOM. Use fones para evitar microfonia."
            textSize = 9f
            setTextColor(Color.rgb(115, 125, 137))
            gravity = Gravity.CENTER
        }
        root.addView(note, marginParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(28), 0, dp(5), 0, 0))

        setContentView(root)
    }

    private fun ensureCameraPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else if (!cameraStarting) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        if (cameraProvider != null || cameraStarting) return
        cameraStarting = true
        cameraStatus.text = "ABRINDO CÂMERA FRONTAL..."
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(android.util.Size(640, 480))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                    val mediaImage = imageProxy.image
                    if (mediaImage == null) {
                        imageProxy.close()
                        return@setAnalyzer
                    }
                    val rotation = imageProxy.imageInfo.rotationDegrees
                    val sourceWidth = if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width
                    val sourceHeight = if (rotation == 90 || rotation == 270) imageProxy.width else imageProxy.height
                    val input = InputImage.fromMediaImage(mediaImage, rotation)
                    faceDetector.process(input)
                        .addOnSuccessListener(ContextCompat.getMainExecutor(this)) { faces ->
                            val bestFace = faces.maxByOrNull {
                                it.boundingBox.width().toLong() * it.boundingBox.height().toLong()
                            }
                            if (bestFace != null) {
                                maskOverlay.updateFace(bestFace.boundingBox, sourceWidth, sourceHeight, true)
                                mask3DView.updateFace(bestFace, sourceWidth, sourceHeight, true)
                                faceStatus.text = if (mask3DView.hasModel()) {
                                    "ROSTO DETECTADO • MÁSCARA 3D ATIVA"
                                } else {
                                    "ROSTO DETECTADO • RASTREAMENTO ATIVO"
                                }
                            } else {
                                maskOverlay.clearFace()
                                mask3DView.clearFace()
                                faceStatus.text = "ROSTO: PROCURANDO"
                            }
                        }
                        .addOnFailureListener(ContextCompat.getMainExecutor(this)) {
                            faceStatus.text = "FALHA NO RASTREAMENTO FACIAL"
                        }
                        .addOnCompleteListener {
                            imageProxy.close()
                        }
                }

                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)
                cameraProvider = provider
                cameraStatus.text = "CÂMERA FRONTAL CONECTADA • PROCESSAMENTO LOCAL"
            } catch (error: Throwable) {
                cameraStatus.text = "ERRO NA CÂMERA: ${error.message ?: "verifique a permissão"}"
                faceStatus.text = "RASTREAMENTO INDISPONÍVEL"
            } finally {
                cameraStarting = false
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun loadMaskFromUri(uri: Uri) {
        faceStatus.text = "CARREGANDO MODELO 3D..."
        modelExecutor.execute {
            try {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Não foi possível abrir o arquivo selecionado.")
                runOnUiThread {
                    try {
                        mask3DView.loadGlb(bytes)
                        maskOverlay.visibility = View.GONE
                        mask3DView.visibility = View.VISIBLE
                        faceStatus.text = "MÁSCARA 3D CARREGADA • EXPRESSÕES AUTOMÁTICAS"
                    } catch (error: Throwable) {
                        maskOverlay.visibility = View.VISIBLE
                        faceStatus.text = "MODELO INVÁLIDO: " + (error.message ?: "falha ao carregar GLB")
                    }
                }
            } catch (error: Throwable) {
                runOnUiThread {
                    faceStatus.text = "ERRO AO ABRIR MÁSCARA: " + (error.message ?: "arquivo indisponível")
                }
            }
        }
    }

    private fun toggleMiniPreview() {
        if (previewHidden) {
            previewHidden = false
            previewContainer.visibility = View.VISIBLE
            previewMini = true
            previewContainer.layoutParams = previewContainer.layoutParams.apply { height = dp(150) }
            previewButton.text = "AMPLIAR PRÉVIA"
            hidePreviewButton.text = "OCULTAR PRÉVIA"
            return
        }
        previewMini = !previewMini
        previewContainer.layoutParams = previewContainer.layoutParams.apply {
            height = if (previewMini) dp(150) else dp(290)
        }
        previewButton.text = if (previewMini) "AMPLIAR PRÉVIA" else "MODO MINI"
    }

    private fun togglePreviewVisibility() {
        previewHidden = !previewHidden
        previewContainer.visibility = if (previewHidden) View.GONE else View.VISIBLE
        if (previewHidden) {
            hidePreviewButton.text = "MOSTRAR PRÉVIA"
        } else {
            hidePreviewButton.text = "OCULTAR PRÉVIA"
            if (previewMini) {
                previewContainer.layoutParams = previewContainer.layoutParams.apply { height = dp(150) }
            } else {
                previewContainer.layoutParams = previewContainer.layoutParams.apply { height = dp(290) }
            }
        }
    }

    private fun toggleVoice() {
        if (voiceProcessor.isRunning()) {
            voiceProcessor.stop()
            voiceButton.text = "TESTAR VOZ ROBÓTICA"
            voiceStatus.text = "DESLIGANDO PROCESSAMENTO..."
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startVoice()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startVoice() {
        voiceProcessor.setIntensity(intensitySlider.progress)
        voiceButton.text = "DESLIGAR VOZ"
        voiceStatus.text = "INICIANDO PROCESSAMENTO..."
        voiceProcessor.start { active, message ->
            runOnUiThread {
                voiceStatus.text = message
                voiceButton.text = if (active) "DESLIGAR VOZ" else "TESTAR VOZ ROBÓTICA"
            }
        }
    }

    private fun makeButton(label: String, primary: Boolean, action: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 11f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.03f
            setTextColor(Color.WHITE)
            background = rounded(
                if (primary) Color.rgb(185, 24, 40) else Color.rgb(34, 37, 43),
                dp(12).toFloat(),
                if (primary) Color.rgb(235, 52, 68) else Color.rgb(61, 65, 73)
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
    }

    private fun rounded(fill: Int, radius: Float, stroke: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radius
            setStroke(dp(1), stroke)
        }
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun marginParams(width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int) =
        LinearLayout.LayoutParams(width, height).apply {
            setMargins(left, top, right, bottom)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
