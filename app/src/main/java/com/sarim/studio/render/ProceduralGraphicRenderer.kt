package com.sarim.studio.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.LruCache
import java.io.File
import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.LipSyncViseme
import com.sarim.studio.model.RigBoneRole
import com.sarim.studio.model.AnimatedProperty
import com.sarim.studio.render.TimelineSampler
import com.sarim.studio.model.CharacterMesh
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.TextAlignment
import com.sarim.studio.model.TextAnimationPreset
import com.sarim.studio.model.SceneImage
import com.sarim.studio.model.SceneImageFit
import com.sarim.studio.model.ParticleEmitter
import com.sarim.studio.model.FrameDrawingTrack
import com.sarim.studio.model.DrawingFrame
import com.sarim.studio.model.DrawingStroke
import com.sarim.studio.model.SceneCamera
import com.sarim.studio.model.SceneEffect
import com.sarim.studio.model.SceneEffectType
import com.sarim.studio.editor.FrameDrawingEditor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Deterministic Canvas renderer for graphics, image layers, particles and hierarchical 2D rigs. */
class ProceduralGraphicRenderer(private val assetRoot: File? = null) {
    private val textureCache = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.LEFT
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()

    fun render(
        canvas: Canvas, elements: List<GraphicElement>, width: Int, height: Int, timeSeconds: Float,
        particleEmitters: List<ParticleEmitter> = emptyList(),
        characterRigs: List<CharacterRig> = emptyList(),
        drawingTracks: List<FrameDrawingTrack> = emptyList(),
        camera: SceneCamera = SceneCamera(),
        cameraOverride: CameraPose? = null,
        effects: List<SceneEffect> = emptyList(),
        frame: Float = timeSeconds * 24f,
        ikTargetOverride: Pair<Float, Float>? = null,
        meshEditMeshId: String? = null,
        meshEditSelectedVertex: Int? = null,
        meshVertexOverride: Pair<Int, Pair<Float, Float>>? = null,
        images: List<SceneImage> = emptyList(),
        underlayAfterBackground: (() -> Unit)? = null,
    ) {
        if (width <= 0 || height <= 0) return
        val activeEffects = effects.filter { it.enabled && frame >= it.startFrame && frame < it.endFrame }
        val effectPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (activeEffects.isNotEmpty()) {
            val combined = ColorMatrix()
            activeEffects.forEach { combined.postConcat(effectMatrix(it)) }
            effectPaint.colorFilter = ColorMatrixColorFilter(combined)
        }
        val effectSaveCount = if (activeEffects.isNotEmpty())
            canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), effectPaint)
        else canvas.save()
        val cameraPose = cameraOverride ?: CameraSampler.sample(camera, frame)
        val cameraSaveCount = canvas.save()
        canvas.translate(width * 0.5f, height * 0.5f)
        canvas.rotate(cameraPose.rotationDegrees)
        canvas.scale(cameraPose.zoom, cameraPose.zoom)
        canvas.translate(-width * 0.5f + cameraPose.offsetX * width, -height * 0.5f + cameraPose.offsetY * height)
        val saveCount = canvas.save()
        canvas.scale(width.toFloat(), height.toFloat())
        elements.firstOrNull()?.let { drawElement(canvas, it, timeSeconds, frame, width, height) }
        underlayAfterBackground?.invoke()
        images.forEach { drawSceneImage(canvas, it, frame) }
        particleEmitters.forEach { drawParticles(canvas, it, timeSeconds) }
        elements.drop(1).forEach { drawElement(canvas, it, timeSeconds, frame, width, height) }
        canvas.restoreToCount(saveCount)
        drawingTracks.forEach { drawFrameDrawings(canvas, it, frame.toInt().coerceAtLeast(0), width, height) }
        characterRigs.forEach { drawRig(canvas, it, width, height, frame, ikTargetOverride, meshEditMeshId, meshEditSelectedVertex, meshVertexOverride) }
        canvas.restoreToCount(cameraSaveCount)
        canvas.restoreToCount(effectSaveCount)
    }

    private fun effectMatrix(effect: SceneEffect): ColorMatrix {
        val amount = effect.intensity
        return when (effect.type) {
            SceneEffectType.GRAYSCALE -> ColorMatrix().apply { setSaturation(1f - amount) }
            SceneEffectType.SEPIA -> {
                val identity = floatArrayOf(
                    1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f,
                    0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f,
                )
                val sepia = floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                )
                ColorMatrix(FloatArray(20) { i -> identity[i] + (sepia[i] - identity[i]) * amount })
            }
            SceneEffectType.INVERT -> {
                val scale = 1f - 2f * amount
                val offset = 255f * amount
                ColorMatrix(floatArrayOf(
                    scale, 0f, 0f, 0f, offset,
                    0f, scale, 0f, 0f, offset,
                    0f, 0f, scale, 0f, offset,
                    0f, 0f, 0f, 1f, 0f,
                ))
            }
            SceneEffectType.BRIGHTNESS -> {
                val offset = (amount - 0.5f) * 255f
                ColorMatrix(floatArrayOf(
                    1f, 0f, 0f, 0f, offset,
                    0f, 1f, 0f, 0f, offset,
                    0f, 0f, 1f, 0f, offset,
                    0f, 0f, 0f, 1f, 0f,
                ))
            }
            SceneEffectType.CONTRAST -> {
                val scale = 0.5f + amount
                val offset = 128f * (1f - scale)
                ColorMatrix(floatArrayOf(
                    scale, 0f, 0f, 0f, offset,
                    0f, scale, 0f, 0f, offset,
                    0f, 0f, scale, 0f, offset,
                    0f, 0f, 0f, 1f, 0f,
                ))
            }
        }
    }

    private fun drawFrameDrawings(
        canvas: Canvas,
        track: FrameDrawingTrack,
        frame: Int,
        width: Int,
        height: Int,
    ) {
        if (!track.visible || track.opacity <= 0f) return
        if (track.gridEnabled) {
            paint.color = android.graphics.Color.argb(44, 255, 255, 255)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            val step = track.gridSpacing.coerceIn(0.02f, 0.5f)
            var gx = step
            while (gx < 1f) {
                canvas.drawLine(gx * width, 0f, gx * width, height.toFloat(), paint)
                gx += step
            }
            var gy = step
            while (gy < 1f) {
                canvas.drawLine(0f, gy * height, width.toFloat(), gy * height, paint)
                gy += step
            }
        }
        if (track.rulersEnabled) {
            paint.color = android.graphics.Color.argb(90, 184, 166, 255)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f
            for (i in 0..10) {
                val rx = (i / 10f) * width
                canvas.drawLine(rx, 0f, rx, 10f, paint)
                val ry = (i / 10f) * height
                canvas.drawLine(0f, ry, 10f, ry, paint)
            }
        }
        val sample = FrameDrawingEditor.sample(track, frame)
        val baseWidth = minOf(width, height).toFloat()
        fun drawFrame(drawing: DrawingFrame?, alphaScale: Float) {
            drawing ?: return
            drawing.strokes.forEach { stroke ->
                drawDrawingStroke(canvas, stroke, baseWidth, width, height, track.opacity * alphaScale)
            }
        }
        if (track.onionSkinEnabled) {
            drawFrame(sample.previous, 0.16f)
            drawFrame(sample.next, 0.22f)
        }
        drawFrame(sample.current, 1f)
    }

    private fun drawDrawingStroke(canvas: Canvas, stroke: DrawingStroke, baseWidth: Float, width: Int, height: Int, trackOpacity: Float) {
        if (stroke.points.isEmpty() || trackOpacity <= 0f) return
        paint.color = stroke.colorArgb
        paint.alpha = (((stroke.colorArgb ushr 24) and 0xff) * stroke.opacity * trackOpacity).toInt().coerceIn(0, 255)
        paint.style = if (stroke.filled && stroke.points.size >= 3) Paint.Style.FILL else Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = ((stroke.width + stroke.blurRadius * 1.8f) * baseWidth).coerceAtLeast(1f)
        if (stroke.blurRadius > 0f) {
            paint.alpha = (paint.alpha * 0.72f).toInt().coerceIn(0, 255)
        }
        val first = stroke.points.first()
        if (stroke.points.size == 1) {
            canvas.drawCircle(first.x * width, first.y * height, paint.strokeWidth * 0.5f, paint)
        } else {
            val normalizedPath = Path().apply {
                moveTo(first.x * width, first.y * height)
                stroke.points.drop(1).forEach { lineTo(it.x * width, it.y * height) }
                if (stroke.filled && stroke.points.size >= 3) close()
            }
            canvas.drawPath(normalizedPath, paint)
        }
        paint.alpha = 255
    }

    /** Image layers sit above the scene background and below vector/text overlays. */
    private fun drawSceneImage(canvas: Canvas, image: SceneImage, frame: Float) {
        if (!image.visible || frame < image.startFrame || frame >= image.endFrameExclusive) return
        val bitmap = loadTexture(image.textureRelativePath) ?: return
        val segmentProgress = ((frame - image.startFrame) / (image.endFrameExclusive - image.startFrame).toFloat()).coerceIn(0f, 1f)
        val originalProgress = image.motionProgressStart +
            (image.motionProgressEnd - image.motionProgressStart) * segmentProgress
        val eased = AnimationMath.easeOut(originalProgress)
        val localFrame = (frame - image.startFrame).toInt().coerceAtLeast(0)
        val keyframeFrameOffset = image.timelineKeyframeOffsetFrames
        val x = AnimationMath.lerp(image.startX, image.endX, eased)
        val y = AnimationMath.lerp(image.startY, image.endY, eased)
        val scale = AnimationMath.lerp(image.startScale, image.endScale, eased)
        val scaleX = TimelineSampler.valueAt(image.keyframes, AnimatedProperty.SCALE_X, localFrame, 1f, keyframeFrameOffset).coerceIn(0.01f, 10f)
        val scaleY = TimelineSampler.valueAt(image.keyframes, AnimatedProperty.SCALE_Y, localFrame, 1f, keyframeFrameOffset).coerceIn(0.01f, 10f)
        val targetWidth = image.width * scale * scaleX
        val targetHeight = image.height * scale * scaleY
        val centerX = TimelineSampler.valueAt(image.keyframes, AnimatedProperty.POSITION_X, localFrame, x + targetWidth * 0.5f, keyframeFrameOffset)
        val centerY = TimelineSampler.valueAt(image.keyframes, AnimatedProperty.POSITION_Y, localFrame, y + targetHeight * 0.5f, keyframeFrameOffset)
        val rotationDegrees = TimelineSampler.valueAt(image.keyframes, AnimatedProperty.ROTATION_DEGREES, localFrame, image.rotationDegrees, keyframeFrameOffset)
        val opacity = TimelineSampler.valueAt(image.keyframes, AnimatedProperty.OPACITY, localFrame, image.opacity, keyframeFrameOffset).coerceIn(0f, 1f)
        if (opacity <= 0f) return
        val targetAspect = targetWidth / targetHeight
        val bitmapAspect = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
        val destination = RectF(-targetWidth * 0.5f, -targetHeight * 0.5f,
            targetWidth * 0.5f, targetHeight * 0.5f)
        val source = when (image.fit) {
            SceneImageFit.STRETCH -> null
            SceneImageFit.CONTAIN -> {
                if (bitmapAspect > targetAspect) {
                    destination.top = -targetWidth / bitmapAspect * 0.5f
                    destination.bottom = -destination.top
                } else {
                    destination.left = -targetHeight * bitmapAspect * 0.5f
                    destination.right = -destination.left
                }
                null
            }
            SceneImageFit.COVER -> {
                if (bitmapAspect > targetAspect) {
                    val cropWidth = (bitmap.height * targetAspect).toInt().coerceIn(1, bitmap.width)
                    val left = (bitmap.width - cropWidth) / 2
                    android.graphics.Rect(left, 0, left + cropWidth, bitmap.height)
                } else {
                    val cropHeight = (bitmap.width / targetAspect).toInt().coerceIn(1, bitmap.height)
                    val top = (bitmap.height - cropHeight) / 2
                    android.graphics.Rect(0, top, bitmap.width, top + cropHeight)
                }
            }
        }
        val save = canvas.save()
        canvas.translate(centerX, centerY)
        canvas.rotate(rotationDegrees)
        paint.color = android.graphics.Color.WHITE
        paint.alpha = (opacity * 255f).toInt().coerceIn(0, 255)
        paint.style = Paint.Style.FILL
        paint.isFilterBitmap = true
        canvas.drawBitmap(bitmap, source, destination, paint)
        paint.alpha = 255
        canvas.restoreToCount(save)
    }

    private fun drawElement(canvas: Canvas, element: GraphicElement, timeSeconds: Float, projectFrame: Float, canvasWidth: Int, canvasHeight: Int) {
        if (!element.visible) return
        val linked = element.timelineClipId != null
        val localFrame = projectFrame - element.timelineStartFrame
        if (linked && (localFrame < 0f || localFrame >= element.timelineDurationFrames.coerceAtLeast(1))) return
        val progress = AnimationMath.progress(timeSeconds, element.startSeconds, element.durationSeconds)
        val eased = when (element.easing) {
            "easeInOut" -> AnimationMath.easeInOut(progress)
            "easeOut" -> AnimationMath.easeOut(progress)
            else -> progress
        }
        var x = AnimationMath.lerp(element.startX, element.endX, eased)
        var y = AnimationMath.lerp(element.startY, element.endY, eased)
        var alpha = AnimationMath.lerp(element.startAlpha, element.endAlpha, eased).coerceIn(0f, 1f)
        val clipLocalFrame = localFrame.coerceIn(0f, Int.MAX_VALUE.toFloat()).toInt()
        val keyframeFrame = (clipLocalFrame.toLong() + element.timelineKeyframeOffsetFrames.toLong())
            .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        val sx = if (linked) TimelineSampler.valueAt(element.keyframes, AnimatedProperty.SCALE_X, keyframeFrame, 1f) else 1f
        val sy = if (linked) TimelineSampler.valueAt(element.keyframes, AnimatedProperty.SCALE_Y, keyframeFrame, 1f) else 1f
        val dx = if (linked) TimelineSampler.valueAt(element.keyframes, AnimatedProperty.POSITION_X, keyframeFrame, 0f) else 0f
        val dy = if (linked) TimelineSampler.valueAt(element.keyframes, AnimatedProperty.POSITION_Y, keyframeFrame, 0f) else 0f
        val rotation = if (linked) TimelineSampler.valueAt(element.keyframes, AnimatedProperty.ROTATION_DEGREES, keyframeFrame, 0f) else 0f
        val opacity = if (linked) TimelineSampler.valueAt(element.keyframes, AnimatedProperty.OPACITY, keyframeFrame, 1f) else 1f
        x += dx
        y += dy
        alpha = (alpha * opacity).coerceIn(0f, 1f)
        val save = canvas.save()
        val centerX = x + element.width * 0.5f
        val centerY = y + element.height * 0.5f
        canvas.translate(centerX, centerY)
        canvas.rotate(rotation)
        canvas.scale(sx, sy)
        canvas.translate(-centerX, -centerY)
        paint.color = element.colorArgb
        paint.alpha = (alpha * 255f).toInt()
        paint.strokeWidth = element.strokeWidth.coerceAtLeast(0.001f)
        paint.style = if (element.filled) Paint.Style.FILL else Paint.Style.STROKE
        when (element.kind) {
            GraphicElementKind.RECTANGLE -> { rect.set(x, y, x + element.width, y + element.height); canvas.drawRect(rect, paint) }
            GraphicElementKind.ROUNDED_RECTANGLE -> { rect.set(x, y, x + element.width, y + element.height); canvas.drawRoundRect(rect, element.cornerRadius, element.cornerRadius, paint) }
            GraphicElementKind.ELLIPSE -> canvas.drawOval(x, y, x + element.width, y + element.height, paint)
            GraphicElementKind.LINE -> canvas.drawLine(x, y, x + element.width, y + element.height, paint)
            GraphicElementKind.ANIME_CEL_SCENE -> {
                val safeW = canvasWidth.coerceAtLeast(1).toFloat()
                val safeH = canvasHeight.coerceAtLeast(1).toFloat()
                val animeSave = canvas.save()
                canvas.scale(1f / safeW, 1f / safeH)
                AnimeCelSceneRenderer.draw(
                    canvas = canvas,
                    width = safeW,
                    height = safeH,
                    timeSeconds = timeSeconds,
                    spec = element.text,
                    alpha = alpha,
                )
                canvas.restoreToCount(animeSave)
            }
            GraphicElementKind.LOTTIE -> {
                val jsonStr = element.lottieJson
                if (!jsonStr.isNullOrBlank()) {
                    val safeW = canvasWidth.coerceAtLeast(1).toFloat()
                    val safeH = canvasHeight.coerceAtLeast(1).toFloat()
                    val lottieSave = canvas.save()
                    canvas.scale(1f / safeW, 1f / safeH)
                    rect.set(x * safeW, y * safeH, (x + element.width) * safeW, (y + element.height) * safeH)
                    val loopProg = if (linked && element.timelineDurationFrames > 0) {
                        ((localFrame.coerceAtLeast(0f) / element.timelineDurationFrames.toFloat()) % 1f).coerceIn(0f, 1f)
                    } else (progress % 1f)
                    LottieFrameRenderer.drawLottie(canvas, element.id, jsonStr, rect, loopProg, alpha)
                    canvas.restoreToCount(lottieSave)
                }
            }
            GraphicElementKind.TEXT -> {
                val style = element.textStyle
                val safeW = canvasWidth.coerceAtLeast(1).toFloat()
                val safeH = canvasHeight.coerceAtLeast(1).toFloat()
                val animProgress = if (linked && element.timelineDurationFrames > 0) {
                    val localF = localFrame.coerceAtLeast(0f)
                    val animSpan = minOf(18f, element.timelineDurationFrames.toFloat().coerceAtLeast(1f))
                    (localF / animSpan).coerceIn(0f, 1f)
                } else 1f
                val displayText = if (style.animation == TextAnimationPreset.TYPEWRITER) {
                    val count = (element.text.length * animProgress).toInt().coerceIn(0, element.text.length)
                    element.text.take(count)
                } else element.text
                if (displayText.isNotBlank()) {
                    var drawYNorm = y + element.textSize.coerceAtLeast(0.01f)
                    var drawAlpha = alpha
                    var extraScale = 1f
                    when (style.animation) {
                        TextAnimationPreset.FADE_IN -> drawAlpha *= animProgress
                        TextAnimationPreset.SLIDE_UP -> { drawYNorm += (1f - animProgress) * 0.04f; drawAlpha *= animProgress }
                        TextAnimationPreset.POP_IN -> { extraScale = 0.7f + 0.3f * animProgress; drawAlpha *= animProgress }
                        else -> Unit
                    }
                    // Render in true pixel coordinates so Android Skia draws crisp HD typography instead of sub-pixel blobs
                    val textSave = canvas.save()
                    canvas.scale(1f / safeW, 1f / safeH)
                    val pxX = x * safeW
                    val pxY = drawYNorm * safeH
                    val pxTextSize = (element.textSize.coerceAtLeast(0.015f) * safeH).coerceIn(12f, 220f)
                    paint.textSize = pxTextSize
                    val baseFamily = when (style.fontFamily.uppercase()) {
                        "SERIF" -> Typeface.SERIF
                        "MONO" -> Typeface.MONOSPACE
                        else -> Typeface.SANS_SERIF
                    }
                    val tfStyle = when {
                        style.bold && style.italic -> Typeface.BOLD_ITALIC
                        style.bold -> Typeface.BOLD
                        style.italic -> Typeface.ITALIC
                        else -> Typeface.NORMAL
                    }
                    paint.typeface = Typeface.create(baseFamily, tfStyle)
                    paint.textAlign = when (style.alignment) {
                        TextAlignment.CENTER -> Paint.Align.CENTER
                        TextAlignment.RIGHT -> Paint.Align.RIGHT
                        TextAlignment.LEFT -> Paint.Align.LEFT
                    }
                    if (extraScale != 1f) {
                        canvas.scale(extraScale, extraScale, pxX, pxY)
                    }
                    if (android.graphics.Color.alpha(style.backgroundColorArgb) > 0) {
                        val measuredW = paint.measureText(displayText)
                        val pad = (style.backgroundPadding.coerceIn(0.004f, 0.08f) * safeH).coerceIn(4f, 48f)
                        val left = when (style.alignment) {
                            TextAlignment.CENTER -> pxX - measuredW * 0.5f - pad
                            TextAlignment.RIGHT -> pxX - measuredW - pad
                            TextAlignment.LEFT -> pxX - pad
                        }
                        rect.set(left, pxY - pxTextSize - pad * 0.5f, left + measuredW + pad * 2f, pxY + pad * 0.6f)
                        paint.style = Paint.Style.FILL
                        paint.color = style.backgroundColorArgb
                        paint.alpha = (android.graphics.Color.alpha(style.backgroundColorArgb) * drawAlpha).toInt().coerceIn(0, 255)
                        canvas.drawRoundRect(rect, 10f, 10f, paint)
                    }
                    if (style.shadowEnabled) {
                        paint.style = Paint.Style.FILL
                        paint.color = android.graphics.Color.BLACK
                        paint.alpha = (180 * drawAlpha).toInt().coerceIn(0, 255)
                        canvas.drawText(displayText, pxX + 2.5f, pxY + 2.5f, paint)
                    }
                    if (style.outlineWidth > 0f) {
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = (style.outlineWidth * safeH).coerceIn(1.5f, 12f)
                        paint.color = style.outlineColorArgb
                        paint.alpha = (255 * drawAlpha).toInt().coerceIn(0, 255)
                        canvas.drawText(displayText, pxX, pxY, paint)
                    }
                    val karaokeWords = if (style.animation == TextAnimationPreset.KARAOKE) {
                        displayText.split(Regex("\\s+")).filter { it.isNotBlank() }
                    } else emptyList()
                    if (karaokeWords.size >= 2) {
                        val wordProg = if (linked && element.timelineDurationFrames > 0) {
                            (localFrame.coerceAtLeast(0f) / element.timelineDurationFrames.toFloat()).coerceIn(0f, 0.999f)
                        } else (progress % 1f).coerceIn(0f, 0.999f)
                        val activeWordIdx = (wordProg * karaokeWords.size).toInt().coerceIn(0, karaokeWords.lastIndex)
                        val totalW = paint.measureText(displayText)
                        var cursorX = when (style.alignment) {
                            TextAlignment.CENTER -> pxX - totalW * 0.5f
                            TextAlignment.RIGHT -> pxX - totalW
                            TextAlignment.LEFT -> pxX
                        }
                        val spaceW = paint.measureText(" ")
                        paint.textAlign = Paint.Align.LEFT
                        paint.style = Paint.Style.FILL
                        karaokeWords.forEachIndexed { wIdx, word ->
                            val wWidth = paint.measureText(word)
                            if (wIdx == activeWordIdx) {
                                val wordSave = canvas.save()
                                canvas.scale(1.12f, 1.12f, cursorX + wWidth * 0.5f, pxY - pxTextSize * 0.35f)
                                paint.color = style.karaokeHighlightColorArgb
                                paint.alpha = (255 * drawAlpha).toInt().coerceIn(0, 255)
                                canvas.drawText(word, cursorX, pxY, paint)
                                canvas.restoreToCount(wordSave)
                            } else {
                                paint.color = element.colorArgb
                                paint.alpha = (230 * drawAlpha).toInt().coerceIn(0, 255)
                                canvas.drawText(word, cursorX, pxY, paint)
                            }
                            cursorX += wWidth + spaceW
                        }
                    } else {
                        paint.style = Paint.Style.FILL
                        paint.color = element.colorArgb
                        paint.alpha = (255 * drawAlpha).toInt().coerceIn(0, 255)
                        canvas.drawText(displayText, pxX, pxY, paint)
                    }
                    paint.textAlign = Paint.Align.LEFT
                    paint.typeface = Typeface.DEFAULT
                    canvas.restoreToCount(textSave)
                }
            }
        }
        canvas.restoreToCount(save)
    }

    private fun drawParticles(canvas: Canvas, emitter: ParticleEmitter, timeSeconds: Float) {
        if (!emitter.visible || timeSeconds < emitter.startSeconds) return
        val elapsed = timeSeconds - emitter.startSeconds
        val emissionDuration = minOf(elapsed, emitter.durationSeconds)
        val totalSpawned = (emissionDuration * emitter.emissionRate).toInt().coerceAtMost(MAX_PARTICLES)
        val firstAlive = maxOf(0, ((elapsed - emitter.lifetimeSeconds) * emitter.emissionRate).toInt())
        val lastAlive = minOf(totalSpawned, (elapsed * emitter.emissionRate).toInt() + 1)
        if (firstAlive >= lastAlive) return
        for (index in firstAlive until lastAlive) {
            val age = elapsed - index / emitter.emissionRate
            if (age < 0f || age > emitter.lifetimeSeconds) continue
            val angleRand = random01(emitter.seed, index, 0)
            val speedRand = random01(emitter.seed, index, 1)
            val sizeRand = random01(emitter.seed, index, 2)
            val angle = (emitter.angleDegrees + (angleRand - 0.5f) * emitter.spreadDegrees) * (PI / 180.0)
            val velocity = emitter.speed * (0.65f + speedRand * 0.7f)
            val seconds = age.toDouble()
            val px = emitter.x + (cos(angle) * velocity * seconds).toFloat()
            val py = emitter.y + (sin(angle) * velocity * seconds + 0.5f * emitter.gravity * age * age).toFloat()
            val alpha = (1f - age / emitter.lifetimeSeconds).coerceIn(0f, 1f) * 0.9f
            val size = emitter.particleSize * (1f + (sizeRand - 0.5f) * 2f * emitter.sizeVariation)
            paint.color = emitter.colorArgb
            paint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(px, py, size.coerceAtLeast(0.001f) * 0.5f, paint)
        }
    }

    private fun drawRig(canvas: Canvas, rig: CharacterRig, width: Int, height: Int, frame: Float, ikTargetOverride: Pair<Float, Float>?, meshEditMeshId: String?, meshEditSelectedVertex: Int?, meshVertexOverride: Pair<Int, Pair<Float, Float>>?) {
        if (!rig.visible) return
        rig.meshes.sortedBy { it.zOrder }.filter { it.visible && it.opacity > 0f }.forEach { mesh ->
            drawMesh(canvas, mesh, rig, frame, width, height, ikTargetOverride, mesh.id == meshEditMeshId, meshEditSelectedVertex, meshVertexOverride)
        }
        val children = rig.bones.groupBy { it.parentId }
        val sampledPose = com.sarim.studio.editor.KinetiFrameRigBridge.sampleCharacterPoseAt(rig, frame)
        val rootX = sampledPose.rootX * width
        val rootY = sampledPose.rootY * height
        val solved = mutableMapOf<String, TwoBonePose>()
        val markers = mutableListOf<Pair<Float, Float>>()
        fun drawChildren(parentId: String?, startX: Float, startY: Float, parentAngle: Float) {
            children[parentId].orEmpty().forEach { bone ->
                val rootIk = rig.ikConstraints.firstOrNull { it.enabled && it.rootBoneId == bone.id }
                val midIk = rig.ikConstraints.firstOrNull { it.enabled && it.midBoneId == bone.id }
                val pose = rootIk?.let { c ->
                    val mid = rig.bones.first { it.id == c.midBoneId }
                    val targetX = ikTargetOverride?.first ?: c.targetX
                    val targetY = ikTargetOverride?.second ?: c.targetY
                    markers.add(targetX * width to targetY * height)
                    TwoBoneIkSolver.solve(bone.length * rig.scale * height, mid.length * rig.scale * height,
                        targetX * width - startX, targetY * height - startY, parentAngle, c.bendDirection)
                        .also { solved[c.id] = it }
                }
                val local = pose?.rootLocalRotationDegrees
                    ?: midIk?.let { solved[it.id]?.midLocalRotationDegrees }
                    ?: CharacterRigSampler.rotationAt(bone, frame)
                val angle = parentAngle + local
                val radians = angle * (PI / 180.0)
                val lengthPx = bone.length * rig.scale * height
                val endX = startX + (sin(radians) * lengthPx).toFloat()
                val endY = startY - (cos(radians) * lengthPx).toFloat()
                paint.color = bone.colorArgb
                paint.alpha = 255
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = bone.thickness * rig.scale * height
                canvas.drawLine(startX, startY, endX, endY, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(endX, endY, bone.thickness * rig.scale * height * 0.55f, paint)
                if (bone.role == RigBoneRole.HEAD && rig.facialKeyframes.isNotEmpty()) {
                    val fKey = rig.facialKeyframes.lastOrNull { it.frame <= frame.toInt() } ?: rig.facialKeyframes.first()
                    val headR = (bone.thickness * rig.scale * height * 0.9f).coerceAtLeast(6f)
                    val eyeY = endY - headR * 0.25f
                    paint.color = android.graphics.Color.BLACK
                    if (fKey.eyeBlink > 0.5f) {
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 2f
                        canvas.drawLine(endX - headR * 0.45f, eyeY, endX - headR * 0.15f, eyeY, paint)
                        canvas.drawLine(endX + headR * 0.15f, eyeY, endX + headR * 0.45f, eyeY, paint)
                    } else {
                        paint.style = Paint.Style.FILL
                        canvas.drawCircle(endX - headR * 0.3f, eyeY, (headR * 0.14f).coerceAtLeast(2f), paint)
                        canvas.drawCircle(endX + headR * 0.3f, eyeY, (headR * 0.14f).coerceAtLeast(2f), paint)
                    }
                    paint.color = android.graphics.Color.rgb(210, 80, 90)
                    when (fKey.viseme) {
                        LipSyncViseme.X_REST, LipSyncViseme.M_CLOSED -> {
                            paint.style = Paint.Style.STROKE
                            paint.strokeWidth = 2.2f
                            canvas.drawLine(endX - headR * 0.28f, endY + headR * 0.25f, endX + headR * 0.28f, endY + headR * 0.25f, paint)
                        }
                        LipSyncViseme.O_ROUND -> {
                            paint.style = Paint.Style.FILL
                            val r = (headR * 0.22f * fKey.mouthOpen.coerceAtLeast(0.35f)).coerceAtLeast(3f)
                            canvas.drawCircle(endX, endY + headR * 0.28f, r, paint)
                        }
                        LipSyncViseme.E_WIDE, LipSyncViseme.F_TEETH -> {
                            paint.style = Paint.Style.FILL
                            rect.set(endX - headR * 0.36f, endY + headR * 0.18f, endX + headR * 0.36f, endY + headR * 0.32f)
                            canvas.drawRoundRect(rect, 4f, 4f, paint)
                        }
                        LipSyncViseme.A_OPEN -> {
                            paint.style = Paint.Style.FILL
                            val mh = (headR * 0.42f * fKey.mouthOpen.coerceAtLeast(0.45f)).coerceAtLeast(4f)
                            rect.set(endX - headR * 0.3f, endY + headR * 0.15f, endX + headR * 0.3f, endY + headR * 0.15f + mh)
                            canvas.drawOval(rect, paint)
                        }
                    }
                }
                drawChildren(bone.id, endX, endY, angle)
            }
        }
        paint.color = rig.bones.first().colorArgb
        paint.style = Paint.Style.FILL
        canvas.drawCircle(rootX, rootY, height * 0.018f * rig.scale, paint)
        drawChildren(null, rootX, rootY, 0f)
        markers.forEach { (x, y) ->
            paint.color = 0xFFFFC857.toInt(); paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f
            canvas.drawCircle(x, y, 9f, paint)
            canvas.drawLine(x-13f, y, x+13f, y, paint)
            canvas.drawLine(x, y-13f, x, y+13f, paint)
        }
    }

    private fun drawMesh(canvas: Canvas, mesh: CharacterMesh, rig: CharacterRig, frame: Float,
                         width: Int, height: Int, ikTargetOverride: Pair<Float, Float>?, editMode: Boolean,
                         selectedVertex: Int?, vertexOverride: Pair<Int, Pair<Float, Float>>?) {
        val previewMesh = vertexOverride?.takeIf { editMode }?.let { (index, position) ->
            if (index in mesh.vertices.indices) mesh.copy(vertices = mesh.vertices.mapIndexed { vertexIndex, vertex ->
                if (vertexIndex == index) vertex.copy(x = position.first, y = position.second) else vertex
            }) else mesh
        } ?: mesh
        val points = CharacterMeshSkinner.skin(previewMesh, rig, frame, width, height, ikTargetOverride)
        if (points.isEmpty()) return
        val texture = mesh.textureRelativePath?.let(::loadTexture)
        paint.style = Paint.Style.FILL
        paint.isFilterBitmap = true
        if (texture != null) {
            paint.color = android.graphics.Color.WHITE
            paint.alpha = (mesh.opacity * 255f).toInt().coerceIn(0, 255)
            mesh.triangleIndices.chunked(3).forEach { triangle ->
                val indices = triangle
                val vertices = indices.map(mesh.vertices::get)
                val a = points[indices[0]]
                val b = points[indices[1]]
                val c = points[indices[2]]
                val source = floatArrayOf(
                    vertices[0].textureU * texture.width, vertices[0].textureV * texture.height,
                    vertices[1].textureU * texture.width, vertices[1].textureV * texture.height,
                    vertices[2].textureU * texture.width, vertices[2].textureV * texture.height,
                )
                val destination = floatArrayOf(
                    a.x * width, a.y * height,
                    b.x * width, b.y * height,
                    c.x * width, c.y * height,
                )
                val matrix = Matrix()
                if (matrix.setPolyToPoly(source, 0, destination, 0, 3)) {
                    val clip = Path().apply {
                        moveTo(destination[0], destination[1])
                        lineTo(destination[2], destination[3])
                        lineTo(destination[4], destination[5])
                        close()
                    }
                    val save = canvas.save()
                    canvas.clipPath(clip)
                    canvas.drawBitmap(texture, matrix, paint)
                    canvas.restoreToCount(save)
                }
            }
        } else {
            val path = Path()
            mesh.triangleIndices.chunked(3).forEach { triangle ->
                val a = points[triangle[0]]
                val b = points[triangle[1]]
                val c = points[triangle[2]]
                path.moveTo(a.x * width, a.y * height)
                path.lineTo(b.x * width, b.y * height)
                path.lineTo(c.x * width, c.y * height)
                path.close()
            }
            paint.color = mesh.colorArgb
            paint.alpha = (mesh.opacity * 255f).toInt().coerceIn(0, 255)
            canvas.drawPath(path, paint)
        }
        if (editMode) {
            mesh.vertices.forEachIndexed { index, vertex ->
                val position = vertexOverride?.takeIf { it.first == index }?.second
                val vx = (position?.first ?: vertex.x) * width
                val vy = (position?.second ?: vertex.y) * height
                paint.style = Paint.Style.FILL
                paint.color = if (index == selectedVertex) 0xFFFFC857.toInt() else 0xFFE8E8F0.toInt()
                paint.alpha = 255
                canvas.drawCircle(vx, vy, if (index == selectedVertex) 9f else 6f, paint)
                paint.style = Paint.Style.STROKE
                paint.color = 0xFF101018.toInt()
                paint.strokeWidth = 2f
                canvas.drawCircle(vx, vy, if (index == selectedVertex) 9f else 6f, paint)
            }
        }
    }

    private fun loadTexture(relativePath: String): Bitmap? {
        textureCache.get(relativePath)?.let { return it }
        val root = assetRoot ?: return null
        return runCatching {
            val base = root.canonicalFile
            val file = File(base, relativePath).canonicalFile
            require(file.path.startsWith(base.path + File.separator) && file.isFile)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
            val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }) ?: return null
            textureCache.put(relativePath, bitmap)
            bitmap
        }.getOrNull()
    }

    private fun random01(seed: Int, index: Int, channel: Int): Float {
        var value = seed * 0x45d9f3b + index * 0x119de1f3 + channel * 0x3449
        value = (value xor (value ushr 16)) * 0x45d9f3b
        value = value xor (value ushr 16)
        return (value ushr 8) / 16777215f
    }

    private companion object { const val MAX_PARTICLES = 2_000 }
}
