package com.nexus.phantom

import android.content.Context
import android.view.Choreographer
import android.view.TextureView
import com.google.android.filament.View as FilamentView
import com.google.android.filament.android.UiHelper
import com.google.android.filament.utils.ModelViewer
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceLandmark
import java.nio.ByteBuffer
import kotlin.math.max

/** Máscara GLB 3D em camada translúcida, posicionada pelo detector facial. */
class Phantom3DMaskView(context: Context) : TextureView(context), Choreographer.FrameCallback {
    private var viewer: ModelViewer? = null
    private var modelBytes: ByteArray? = null
    private var frameScheduled = false
    private var hostActive = true
    private var morphInstance = 0
    private val targetMorphs = FloatArray(7)
    private val smoothMorphs = FloatArray(7)
    private val animationIndices = mutableMapOf<String, Int>()
    private var currentAnimation = ""
    private var lastBlink = false
    private var blinkUntilNanos = 0L
    private var lastKnownAnimation = "Serious"

    init { isOpaque = false; alpha = 0f; post { ensureViewer() } }

    fun hasModel(): Boolean = modelBytes != null

    fun loadGlb(bytes: ByteArray) {
        require(bytes.size > 20 && bytes[0] == 'g'.code.toByte() &&
            bytes[1] == 'l'.code.toByte() && bytes[2] == 'T'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()) { "O arquivo selecionado não é um GLB válido." }
        modelBytes = bytes.copyOf()
        alpha = 1f
        ensureViewer()
        viewer?.let { loadModelInto(it, modelBytes!!) }
    }

    private fun ensureViewer() {
        if (viewer != null || width <= 0 || height <= 0 || !isAttachedToWindow) return
        try {
            val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK).apply { isOpaque = false }
            val mv = ModelViewer(this, uiHelper = uiHelper)
            mv.autoPlayAnimations = false
            mv.scene.skybox = null
            mv.view.blendMode = FilamentView.BlendMode.TRANSLUCENT
            mv.renderer.clearOptions = mv.renderer.clearOptions.apply {
                clear = true
                clearColor[0] = 0f; clearColor[1] = 0f; clearColor[2] = 0f; clearColor[3] = 0f
            }
            viewer = mv
            modelBytes?.let { loadModelInto(mv, it) }
            if (hostActive) scheduleFrame()
        } catch (_: Throwable) { alpha = 0f }
    }

    private fun loadModelInto(mv: ModelViewer, bytes: ByteArray) {
        mv.loadModelGlb(ByteBuffer.wrap(bytes))
        mv.transformToUnitCube()
        morphInstance = 0
        animationIndices.clear()
        currentAnimation = ""
        mv.animator?.let { animator ->
            for (i in 0 until animator.animationCount) {
                animationIndices[animator.getAnimationName(i).lowercase()] = i
            }
        }
        lastKnownAnimation = "Serious"
        alpha = 1f
    }

    fun updateFace(face: Face, sourceWidth: Int, sourceHeight: Int, mirrored: Boolean) {
        if (width <= 0 || height <= 0 || sourceWidth <= 0 || sourceHeight <= 0 || !hasModel()) return
        val box = face.boundingBox
        val fit = max(width.toFloat() / sourceWidth, height.toFloat() / sourceHeight)
        val offsetX = (width - sourceWidth * fit) / 2f
        val offsetY = (height - sourceHeight * fit) / 2f
        var left = box.left * fit + offsetX
        var right = box.right * fit + offsetX
        val top = box.top * fit + offsetY
        val bottom = box.bottom * fit + offsetY
        if (mirrored) {
            val newLeft = width - right
            val newRight = width - left
            left = newLeft
            right = newRight
        }
        val targetWidth = (right - left) * 1.12f
        val targetHeight = (bottom - top) * 1.10f
        val centerX = (left + right) / 2f
        val centerY = (top + bottom) / 2f
        pivotX = width / 2f; pivotY = height / 2f
        scaleX = (targetWidth / width).coerceIn(0.08f, 1.6f)
        scaleY = (targetHeight / height).coerceIn(0.08f, 1.6f)
        translationX = centerX - width / 2f
        translationY = centerY - height / 2f
        rotation = -face.headEulerAngleZ.coerceIn(-35f, 35f)
        rotationX = (-face.headEulerAngleX * 0.35f).coerceIn(-18f, 18f)
        rotationY = (-face.headEulerAngleY * 0.45f).coerceIn(-24f, 24f)
        alpha = 1f

        val leftOpen = (face.leftEyeOpenProbability ?: 1f).coerceIn(0f, 1f)
        val rightOpen = (face.rightEyeOpenProbability ?: 1f).coerceIn(0f, 1f)
        val smile = (face.smilingProbability ?: 0f).coerceIn(0f, 1f)
        val eyeAverage = (leftOpen + rightOpen) * 0.5f
        val blinkLeft = 1f - leftOpen
        val blinkRight = 1f - rightOpen
        val eyeWide = ((eyeAverage - 0.78f) / 0.22f).coerceIn(0f, 1f)
        val eyeSquint = ((0.70f - eyeAverage) / 0.70f).coerceIn(0f, 1f)
        val mouthBottom = face.getLandmark(FaceLandmark.MOUTH_BOTTOM)?.position?.y
        val mouthRatio = if (mouthBottom != null && box.height() > 0)
            (mouthBottom - box.top).toFloat() / box.height().toFloat() else 0.72f
        val jawOpen = ((mouthRatio - 0.72f) / 0.14f).coerceIn(0f, 1f)

        targetMorphs[0] = blinkLeft
        targetMorphs[1] = blinkRight
        targetMorphs[2] = eyeWide
        targetMorphs[3] = eyeSquint
        targetMorphs[4] = if (eyeSquint > 0.58f && smile < 0.16f) eyeSquint else 0f
        targetMorphs[5] = eyeWide
        targetMorphs[6] = smile

        val now = System.nanoTime()
        val blinking = max(blinkLeft, blinkRight) > 0.68f
        if (blinking && !lastBlink) blinkUntilNanos = now + 180_000_000L
        lastBlink = blinking
        lastKnownAnimation = when {
            now < blinkUntilNanos -> "Blink"
            jawOpen > 0.22f && smile > 0.62f -> "Laugh"
            eyeWide > 0.78f && jawOpen > 0.18f && smile < 0.32f -> "Surprise"
            eyeSquint > 0.62f && smile < 0.14f -> "Anger"
            smile > 0.48f -> "Smile"
            else -> "Serious"
        }
    }

    fun clearFace() {
        alpha = 0f; scaleX = 0.01f; scaleY = 0.01f
        translationX = 0f; translationY = 0f
        rotation = 0f; rotationX = 0f; rotationY = 0f
        targetMorphs.fill(0f); lastBlink = false
    }

    override fun doFrame(frameTimeNanos: Long) {
        frameScheduled = false
        val mv = viewer ?: return
        if (modelBytes != null && mv.progress >= 0.99f) applyFacialPose(mv)
        mv.render(frameTimeNanos)
        if (hostActive && isAttachedToWindow) scheduleFrame()
    }

    private fun applyFacialPose(mv: ModelViewer) {
        val animator = mv.animator
        if (animator != null) {
            val requested = animationIndices[lastKnownAnimation.lowercase()] ?: animationIndices["serious"]
            if (requested != null && currentAnimation != lastKnownAnimation) {
                val duration = animator.getAnimationDuration(requested)
                val normalizedTime = if (lastKnownAnimation == "Blink") 0.42f else 0.96f
                animator.applyAnimation(requested, duration * normalizedTime)
                animator.updateBoneMatrices()
                currentAnimation = lastKnownAnimation
            }
        }
        if (morphInstance == 0) {
            val entity = mv.asset?.getFirstEntityByName("PhantomMask") ?: 0
            if (entity != 0) morphInstance = mv.engine.renderableManager.getInstance(entity)
        }
        if (morphInstance != 0) {
            val renderables = mv.engine.renderableManager
            if (renderables.getMorphTargetCount(morphInstance) >= 7) {
                for (i in smoothMorphs.indices) {
                    val speed = if (i < 2 && targetMorphs[i] > smoothMorphs[i]) 0.70f else 0.35f
                    smoothMorphs[i] += (targetMorphs[i] - smoothMorphs[i]) * speed
                }
                renderables.setMorphWeights(morphInstance, smoothMorphs)
            }
        }
    }

    private fun scheduleFrame() {
        if (frameScheduled || !hostActive || !isAttachedToWindow) return
        frameScheduled = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun onHostResume() { hostActive = true; post { ensureViewer(); scheduleFrame() } }
    fun onHostPause() {
        hostActive = false
        if (frameScheduled) {
            Choreographer.getInstance().removeFrameCallback(this)
            frameScheduled = false
        }
    }
    fun release() { onHostPause(); viewer?.destroy(); viewer = null }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post { ensureViewer() } }
    override fun onDetachedFromWindow() {
        onHostPause()
        viewer?.destroy()
        viewer = null
        super.onDetachedFromWindow()
    }
}
