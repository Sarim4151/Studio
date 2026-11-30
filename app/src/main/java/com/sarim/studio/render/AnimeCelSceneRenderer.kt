package com.sarim.studio.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class AnimeSceneEnvironment {
    STUDY_ROOM,
    SPACE_EARTH,
    OCEAN_STORM,
    CITY_SKYLINE,
    MYTHIC_TEMPLE,
}

enum class AnimeCharacterAction {
    WRITING_DESK,
    EXPLAINING,
    DRAMATIC_REACT,
}

/**
 * Layered 2D Anime Cel-Shaded Scene & Character Renderer.
 *
 * Draws multi-plane 2.5D parallax scenes with clean dark ink outlines, 2-tone cel shading,
 * blinking expressive eyes, rhythmic lip-sync, hair sway, breathing motion, articulated arms,
 * and topic-matched painterly anime backgrounds + foreground depth props.
 * Works 100% offline on low-RAM Android devices and renders identically in preview & MP4 export.
 */
object AnimeCelSceneRenderer {

    private const val INK_COLOR = 0xFF1A1412.toInt()
    private const val SKIN_BASE = 0xFFF5D8C1.toInt()
    private const val SKIN_SHADOW = 0xFFD9AE90.toInt()
    private const val HAIR_BASE = 0xFF231D1E.toInt()
    private const val HAIR_HIGHLIGHT = 0xFF3F3639.toInt()
    private const val SHIRT_BASE = 0xFFA4C3E0.toInt()
    private const val SHIRT_SHADOW = 0xFF7B9CC0.toInt()

    fun buildSpec(
        environment: AnimeSceneEnvironment,
        action: AnimeCharacterAction,
        seed: Int = 0,
    ): String = "${environment.name}|${action.name}|$seed"

    fun pickEnvironmentForTopic(text: String, sceneIndex: Int): AnimeSceneEnvironment {
        val q = text.lowercase()
        return when {
            listOf("space", "earth", "planet", "spin", "orbit", "star", "cosmos", "moon", "sun", "gravity", "universe").any { it in q } ->
                if (sceneIndex == 0) AnimeSceneEnvironment.SPACE_EARTH else when (sceneIndex % 3) {
                    0 -> AnimeSceneEnvironment.SPACE_EARTH
                    1 -> AnimeSceneEnvironment.OCEAN_STORM
                    else -> AnimeSceneEnvironment.CITY_SKYLINE
                }
            listOf("ocean", "sea", "wave", "tsunami", "water", "storm", "wind", "hurricane", "rain").any { it in q } ->
                AnimeSceneEnvironment.OCEAN_STORM
            listOf("myth", "god", "ancient", "temple", "volcano", "fire", "lava", "tartarus", "history", "empire").any { it in q } ->
                AnimeSceneEnvironment.MYTHIC_TEMPLE
            listOf("city", "building", "street", "cyber", "tech", "future", "world").any { it in q } ->
                AnimeSceneEnvironment.CITY_SKYLINE
            else -> when (sceneIndex % 3) {
                0 -> AnimeSceneEnvironment.STUDY_ROOM
                1 -> AnimeSceneEnvironment.CITY_SKYLINE
                else -> AnimeSceneEnvironment.STUDY_ROOM
            }
        }
    }

    fun pickActionForScene(environment: AnimeSceneEnvironment, sceneIndex: Int): AnimeCharacterAction = when {
        environment == AnimeSceneEnvironment.STUDY_ROOM -> AnimeCharacterAction.WRITING_DESK
        sceneIndex % 2 == 0 -> AnimeCharacterAction.EXPLAINING
        else -> AnimeCharacterAction.DRAMATIC_REACT
    }

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        timeSeconds: Float,
        spec: String,
        alpha: Float = 1f,
    ) {
        if (width <= 1f || height <= 1f || alpha <= 0.01f) return
        val parts = spec.split("|")
        val env = parts.getOrNull(0)?.let { runCatching { AnimeSceneEnvironment.valueOf(it) }.getOrNull() }
            ?: AnimeSceneEnvironment.STUDY_ROOM
        val action = parts.getOrNull(1)?.let { runCatching { AnimeCharacterAction.valueOf(it) }.getOrNull() }
            ?: AnimeCharacterAction.WRITING_DESK
        val seed = parts.getOrNull(2)?.toIntOrNull() ?: 0

        val save = canvas.save()
        canvas.clipRect(0f, 0f, width, height)

        // Subtle 2.5D camera parallax drift
        val t = timeSeconds + seed * 1.37f
        val camDriftX = sin(t * 0.45f) * width * 0.012f
        val camDriftY = cos(t * 0.35f) * height * 0.008f

        // 1. Painterly Anime Background Layer (0.4x parallax)
        canvas.save()
        canvas.translate(camDriftX * 0.4f, camDriftY * 0.4f)
        when (env) {
            AnimeSceneEnvironment.STUDY_ROOM -> drawStudyRoomBackground(canvas, width, height, t)
            AnimeSceneEnvironment.SPACE_EARTH -> drawSpaceEarthBackground(canvas, width, height, t)
            AnimeSceneEnvironment.OCEAN_STORM -> drawOceanStormBackground(canvas, width, height, t)
            AnimeSceneEnvironment.CITY_SKYLINE -> drawCitySkylineBackground(canvas, width, height, t)
            AnimeSceneEnvironment.MYTHIC_TEMPLE -> drawMythicTempleBackground(canvas, width, height, t)
        }
        canvas.restore()

        // 2. Cel-Shaded Animated 2D Anime Character Layer (1.0x parallax)
        canvas.save()
        canvas.translate(camDriftX, camDriftY)
        drawAnimeCharacter(canvas, width, height, t, action, env)
        canvas.restore()

        // 3. Foreground Depth Props & Anime Atmosphere (1.4x parallax)
        canvas.save()
        canvas.translate(camDriftX * 1.4f, camDriftY * 1.4f)
        drawForegroundLayer(canvas, width, height, t, env)
        canvas.restore()

        canvas.restoreToCount(save)
    }

    private fun inkPaint(strokePx: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = INK_COLOR
        style = Paint.Style.STROKE
        strokeWidth = strokePx.coerceAtLeast(1.8f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun fillPaint(colorArgb: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorArgb
        style = Paint.Style.FILL
    }

    // -------------------------------------------------------------------------
    // ENVIRONMENTS
    // -------------------------------------------------------------------------

    private fun drawStudyRoomBackground(canvas: Canvas, w: Float, h: Float, t: Float) {
        // Warm shaded interior wall gradient
        val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w, h, 0xFF6B655D.toInt(), 0xFF3E3833.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(-w * 0.05f, -h * 0.05f, w * 1.05f, h * 1.05f, wallPaint)

        // Angled anime ceiling molding
        val trim = Path().apply {
            moveTo(-w * 0.05f, h * 0.30f)
            lineTo(w * 0.14f, h * 0.33f)
            lineTo(w * 0.60f, -h * 0.02f)
            lineTo(-w * 0.05f, -h * 0.05f)
            close()
        }
        canvas.drawPath(trim, fillPaint(0xFF47413B.toInt()))
        val woodBeam = Path().apply {
            moveTo(-w * 0.05f, h * 0.30f)
            lineTo(w * 0.14f, h * 0.33f)
            lineTo(w * 0.62f, -h * 0.02f)
        }
        canvas.drawPath(
            woodBeam,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF2B211A.toInt()
                style = Paint.Style.STROKE
                strokeWidth = minOf(w, h) * 0.028f
            },
        )

        // Bright sunlit window pane
        val winLeft = w * 0.36f
        val winRight = w * 0.88f
        val winTop = h * 0.02f
        val winBottom = h * 0.84f
        val skyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(winLeft, winTop, winRight, winBottom, 0xFF8FD3F4.toInt(), 0xFFE6F7FF.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(winLeft, winTop, winRight, winBottom, skyPaint)

        // Soft animated cloud drifting outside window
        val cloudX = winLeft + ((t * 14f) % (winRight - winLeft))
        canvas.drawOval(
            RectF(cloudX - w * 0.12f, h * 0.14f, cloudX + w * 0.14f, h * 0.24f),
            fillPaint(0xBBFFFFFF.toInt()),
        )

        // Window frame dividers
        val framePaint = fillPaint(0xFF3E505C.toInt())
        canvas.drawRect(winLeft, winTop, winLeft + w * 0.03f, winBottom, framePaint)
        canvas.drawRect(winLeft, h * 0.44f, winRight, h * 0.465f, framePaint)
        canvas.drawRect(w * 0.62f, winTop, w * 0.645f, winBottom, framePaint)

        // Teal-green anime curtains with gentle breeze sway
        val breeze = sin(t * 1.4f) * w * 0.012f
        drawCurtainDrape(canvas, w * 0.28f, h * 0.08f, w * 0.15f, h * 0.78f, breeze * 0.7f)
        drawCurtainDrape(canvas, w * 0.72f, -h * 0.02f, w * 0.22f, h * 0.88f, breeze)

        // Warm wooden desk surface at bottom
        val deskY = h * 0.82f
        val deskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, deskY, 0f, h * 1.05f, 0xFFD9C08C.toInt(), 0xFFB0935E.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(-w * 0.05f, deskY, w * 1.05f, h * 1.05f, deskPaint)
        canvas.drawLine(-w * 0.05f, deskY, w * 1.05f, deskY, inkPaint(minOf(w, h) * 0.005f))

        // Sketch paper on desk
        val paper = Path().apply {
            moveTo(w * 0.34f, deskY + h * 0.04f)
            lineTo(w * 0.76f, deskY + h * 0.02f)
            lineTo(w * 0.82f, h * 1.02f)
            lineTo(w * 0.28f, h * 1.02f)
            close()
        }
        canvas.drawPath(paper, fillPaint(0xFFF4F6FA.toInt()))
        canvas.drawPath(paper, inkPaint(minOf(w, h) * 0.0035f))

        // Pink chair back on far left (like reference)
        val chair = RectF(-w * 0.08f, h * 0.54f, w * 0.24f, h * 0.90f)
        canvas.drawRoundRect(chair, w * 0.08f, w * 0.08f, fillPaint(0xFF471B34.toInt()))
        val chairInner = RectF(-w * 0.04f, h * 0.56f, w * 0.22f, h * 0.88f)
        canvas.drawRoundRect(chairInner, w * 0.07f, w * 0.07f, fillPaint(0xFFE49AC0.toInt()))
        canvas.drawRoundRect(chair, w * 0.08f, w * 0.08f, inkPaint(minOf(w, h) * 0.0045f))
    }

    private fun drawCurtainDrape(canvas: Canvas, x: Float, y: Float, cw: Float, ch: Float, sway: Float) {
        val base = Path().apply {
            moveTo(x, y)
            lineTo(x + cw, y)
            quadTo(x + cw + sway, y + ch * 0.55f, x + cw * 1.06f + sway * 1.3f, y + ch)
            lineTo(x - cw * 0.04f + sway * 0.8f, y + ch)
            close()
        }
        canvas.drawPath(base, fillPaint(0xFF3E8E87.toInt()))
        // Vertical folds
        val foldPaint = fillPaint(0xFF28635E.toInt())
        val hiPaint = fillPaint(0xFF69B5AC.toInt())
        for (i in 0..3) {
            val fx = x + cw * (0.14f + i * 0.22f)
            val fold = Path().apply {
                moveTo(fx, y)
                quadTo(fx + sway * 0.9f, y + ch * 0.5f, fx + sway * 1.2f, y + ch)
                lineTo(fx + cw * 0.09f + sway * 1.2f, y + ch)
                quadTo(fx + cw * 0.09f + sway * 0.9f, y + ch * 0.5f, fx + cw * 0.09f, y)
                close()
            }
            canvas.drawPath(fold, if (i % 2 == 0) foldPaint else hiPaint)
        }
    }

    private fun drawSpaceEarthBackground(canvas: Canvas, w: Float, h: Float, t: Float) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w, h, 0xFF070B1E.toInt(), 0xFF13244A.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(-w * 0.05f, -h * 0.05f, w * 1.05f, h * 1.05f, bg)

        // Twinkling anime stars
        val starPaint = fillPaint(Color.WHITE)
        for (i in 0 until 42) {
            val sx = ((i * 73 % 97) / 97f) * w
            val sy = ((i * 41 % 89) / 89f) * h * 0.85f
            val twinkle = (0.35f + 0.65f * abs(sin(t * (1.2f + (i % 4) * 0.4f) + i))).coerceIn(0.2f, 1f)
            starPaint.alpha = (twinkle * 255).toInt()
            val r = minOf(w, h) * (0.0025f + (i % 3) * 0.0018f)
            canvas.drawCircle(sx, sy, r, starPaint)
        }

        // Cel-shaded Earth in upper-right with atmospheric halo
        val cx = w * 0.68f
        val cy = h * 0.30f
        val radius = minOf(w, h) * 0.28f
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, cy, radius * 1.45f, 0x994CC9F0.toInt(), 0x004CC9F0, Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(cx, cy, radius * 1.45f, halo)
        canvas.drawCircle(cx, cy, radius, fillPaint(0xFF1D6FD8.toInt()))

        // Rotating cel-shaded continents clipped to planet
        val save = canvas.save()
        val planetClip = Path().apply { addCircle(cx, cy, radius, Path.Direction.CW) }
        canvas.clipPath(planetClip)
        val rotOffset = ((t * 18f) % (radius * 2.4f)) - radius * 1.2f
        val landPaint = fillPaint(0xFF4BB56D.toInt())
        canvas.drawOval(RectF(cx - radius * 0.7f + rotOffset, cy - radius * 0.45f, cx + radius * 0.1f + rotOffset, cy + radius * 0.15f), landPaint)
        canvas.drawOval(RectF(cx + radius * 0.15f + rotOffset, cy - radius * 0.2f, cx + radius * 0.9f + rotOffset, cy + radius * 0.45f), landPaint)
        canvas.drawOval(RectF(cx - radius * 1.6f + rotOffset, cy - radius * 0.1f, cx - radius * 0.9f + rotOffset, cy + radius * 0.5f), landPaint)
        // Swirl cloud bands
        val cloudPaint = fillPaint(0xBBFFFFFF.toInt())
        canvas.drawRoundRect(RectF(cx - radius + rotOffset * 1.3f, cy - radius * 0.25f, cx + radius * 0.3f + rotOffset * 1.3f, cy - radius * 0.12f), radius * 0.1f, radius * 0.1f, cloudPaint)
        canvas.drawRoundRect(RectF(cx - radius * 0.4f + rotOffset * 1.2f, cy + radius * 0.22f, cx + radius * 0.9f + rotOffset * 1.2f, cy + radius * 0.33f), radius * 0.1f, radius * 0.1f, cloudPaint)
        // Hard anime crescent night shadow
        canvas.drawCircle(cx + radius * 0.42f, cy + radius * 0.18f, radius * 1.05f, fillPaint(0x88070B1E.toInt()))
        canvas.restoreToCount(save)
        canvas.drawCircle(cx, cy, radius, inkPaint(minOf(w, h) * 0.005f))
    }

    private fun drawOceanStormBackground(canvas: Canvas, w: Float, h: Float, t: Float) {
        val sky = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h, 0xFF0E1D34.toInt(), 0xFF28587B.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(-w * 0.05f, -h * 0.05f, w * 1.05f, h * 1.05f, sky)

        // Dramatic anime wind/rain streaks
        val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55BFE9FF.toInt()
            strokeWidth = minOf(w, h) * 0.004f
            strokeCap = Paint.Cap.ROUND
        }
        for (i in 0 until 18) {
            val sx = ((i * 89 + (t * 420f).toInt()) % (w.toInt().coerceAtLeast(1) + 200)) - 100f
            val sy = (i * 53 % 100) / 100f * h * 0.72f
            canvas.drawLine(sx, sy, sx + w * 0.16f, sy + h * 0.03f, streakPaint)
        }

        // Layered cel-shaded tsunami waves
        val colors = listOf(0xFF143C5E.toInt(), 0xFF1F5D8C.toInt(), 0xFF3387B8.toInt())
        colors.forEachIndexed { layer, col ->
            val baseY = h * (0.46f + layer * 0.14f)
            val amp = h * (0.045f + layer * 0.015f)
            val speed = 2.4f + layer * 0.9f
            val path = Path().apply {
                moveTo(-w * 0.05f, h * 1.05f)
                lineTo(-w * 0.05f, baseY)
                var x = -w * 0.05f
                while (x <= w * 1.08f) {
                    val wy = baseY + sin((x / w) * 2.5f * PI.toFloat() - t * speed + layer) * amp
                    lineTo(x, wy)
                    x += w * 0.06f
                }
                lineTo(w * 1.08f, h * 1.05f)
                close()
            }
            canvas.drawPath(path, fillPaint(col))
            canvas.drawPath(path, inkPaint(minOf(w, h) * 0.004f))
        }
    }

    private fun drawCitySkylineBackground(canvas: Canvas, w: Float, h: Float, t: Float) {
        val sky = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h * 0.78f, 0xFF1A1E46.toInt(), 0xFFEF7B6A.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(-w * 0.05f, -h * 0.05f, w * 1.05f, h * 1.05f, sky)

        // Glowing setting sun
        canvas.drawCircle(w * 0.72f, h * 0.42f, minOf(w, h) * 0.16f, fillPaint(0xFFFFD88A.toInt()))

        // Layered cel-shaded buildings
        val bColors = listOf(0xFF28274B.toInt(), 0xFF191934.toInt())
        bColors.forEachIndexed { layer, col ->
            val paint = fillPaint(col)
            val winPaint = fillPaint(0xFFFFE599.toInt())
            val count = 8
            val bw = w / count
            for (i in 0 until count) {
                val bh = h * (0.24f + ((i * 37 + layer * 19) % 28) / 100f)
                val bx = i * bw - layer * w * 0.03f
                val by = h * 0.86f - bh
                canvas.drawRect(bx, by, bx + bw * 0.92f, h * 1.05f, paint)
                if (layer == 1) {
                    var wy = by + h * 0.025f
                    while (wy < h * 0.80f) {
                        val pulse = if (((i + wy.toInt() + (t * 0.5f).toInt()) % 3) != 0) 210 else 60
                        winPaint.alpha = pulse
                        canvas.drawRect(bx + bw * 0.18f, wy, bx + bw * 0.38f, wy + h * 0.014f, winPaint)
                        canvas.drawRect(bx + bw * 0.52f, wy, bx + bw * 0.72f, wy + h * 0.014f, winPaint)
                        wy += h * 0.035f
                    }
                }
            }
        }
    }

    private fun drawMythicTempleBackground(canvas: Canvas, w: Float, h: Float, t: Float) {
        val sky = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h, 0xFF1B0F1A.toInt(), 0xFF8C2F1B.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(-w * 0.05f, -h * 0.05f, w * 1.05f, h * 1.05f, sky)

        // Golden light shafts
        val shaftPaint = fillPaint(0x28FFD166.toInt())
        for (i in 0..2) {
            val sx = w * (0.2f + i * 0.28f) + sin(t * 0.6f + i) * w * 0.02f
            val shaft = Path().apply {
                moveTo(sx, 0f)
                lineTo(sx + w * 0.14f, 0f)
                lineTo(sx - w * 0.04f, h)
                lineTo(sx - w * 0.18f, h)
                close()
            }
            canvas.drawPath(shaft, shaftPaint)
        }

        // Ancient stone columns
        val colPaint = fillPaint(0xFF2E2226.toInt())
        val ink = inkPaint(minOf(w, h) * 0.004f)
        listOf(0.08f, 0.26f, 0.74f, 0.90f).forEach { rx ->
            val cw = w * 0.09f
            canvas.drawRect(w * rx - cw / 2f, h * 0.14f, w * rx + cw / 2f, h * 1.02f, colPaint)
            canvas.drawRect(w * rx - cw / 2f, h * 0.14f, w * rx + cw / 2f, h * 1.02f, ink)
        }
    }

    // -------------------------------------------------------------------------
    // CEL-SHADED 2D ANIME CHARACTER (MODELED ON REFERENCE STYLE)
    // -------------------------------------------------------------------------

    private fun drawAnimeCharacter(
        canvas: Canvas,
        w: Float,
        h: Float,
        t: Float,
        action: AnimeCharacterAction,
        env: AnimeSceneEnvironment,
    ) {
        val unit = minOf(w, h)
        val ink = inkPaint(unit * 0.0065f)
        val thinInk = inkPaint(unit * 0.0042f)

        // Position character cleanly for both 9:16 portrait and 16:9 landscape
        val isPortrait = h > w
        val cx = if (env == AnimeSceneEnvironment.STUDY_ROOM) w * 0.44f else w * 0.42f
        val baseY = if (isPortrait) h * 0.68f else h * 0.74f
        val scale = if (isPortrait) unit * 0.52f else unit * 0.60f

        val breath = sin(t * 2.2f) * scale * 0.015f
        val headTilt = sin(t * 1.15f) * 4.5f + if (action == AnimeCharacterAction.WRITING_DESK) 6f else 0f
        val hairSway = sin(t * 2.6f) * scale * 0.018f

        // Natural blink every ~3.4 seconds
        val blinkPhase = t % 3.4f
        val eyeOpen = if (blinkPhase > 3.22f) {
            val p = (blinkPhase - 3.22f) / 0.18f
            abs(cos(p * PI.toFloat())).coerceIn(0.08f, 1f)
        } else 1f

        // Rhythmic anime lip-sync for narration
        val mouthOpen = (0.15f + 0.85f * abs(sin(t * 9.5f) * cos(t * 4.3f))).coerceIn(0f, 1f)

        val save = canvas.save()
        canvas.translate(cx, baseY + breath)

        // 1. Torso & Light-Blue Cel-Shaded Shirt
        val torsoPath = Path().apply {
            moveTo(-scale * 0.62f, scale * 0.44f)
            quadTo(-scale * 0.44f, -scale * 0.16f, -scale * 0.14f, -scale * 0.16f)
            lineTo(scale * 0.22f, -scale * 0.10f)
            quadTo(scale * 0.40f, scale * 0.12f, scale * 0.42f, scale * 0.44f)
            close()
        }
        canvas.drawPath(torsoPath, fillPaint(SHIRT_BASE))
        // Cel shadow on shirt underside
        val shirtShadow = Path().apply {
            moveTo(-scale * 0.22f, -scale * 0.06f)
            quadTo(scale * 0.08f, scale * 0.08f, scale * 0.18f, scale * 0.44f)
            lineTo(scale * 0.42f, scale * 0.44f)
            lineTo(scale * 0.22f, -scale * 0.10f)
            close()
        }
        canvas.drawPath(shirtShadow, fillPaint(SHIRT_SHADOW))
        canvas.drawPath(torsoPath, ink)

        // 2. Neck with crisp cel shadow
        val neckRect = RectF(-scale * 0.12f, -scale * 0.28f, scale * 0.08f, -scale * 0.06f)
        canvas.drawRoundRect(neckRect, scale * 0.04f, scale * 0.04f, fillPaint(SKIN_SHADOW))
        canvas.drawRoundRect(neckRect, scale * 0.04f, scale * 0.04f, ink)

        // 3. Head Group (rotates gently with headTilt)
        canvas.save()
        canvas.translate(scale * 0.04f, -scale * 0.34f)
        canvas.rotate(headTilt)

        // Back dark hair mass
        val backHair = Path().apply {
            moveTo(-scale * 0.34f, -scale * 0.05f)
            quadTo(-scale * 0.42f, -scale * 0.44f, 0f, -scale * 0.46f)
            quadTo(scale * 0.42f, -scale * 0.44f, scale * 0.36f, scale * 0.04f)
            lineTo(scale * 0.26f + hairSway, scale * 0.24f)
            lineTo(-scale * 0.38f - hairSway * 0.5f, scale * 0.10f)
            close()
        }
        canvas.drawPath(backHair, fillPaint(HAIR_BASE))
        canvas.drawPath(backHair, ink)

        // Anime Face Shape (clean jaw + chin)
        val face = Path().apply {
            moveTo(-scale * 0.26f, -scale * 0.18f)
            quadTo(-scale * 0.28f, scale * 0.12f, -scale * 0.06f, scale * 0.25f)
            quadTo(scale * 0.16f, scale * 0.27f, scale * 0.27f, scale * 0.08f)
            quadTo(scale * 0.30f, -scale * 0.16f, scale * 0.14f, -scale * 0.28f)
            lineTo(-scale * 0.20f, -scale * 0.26f)
            close()
        }
        canvas.drawPath(face, fillPaint(SKIN_BASE))
        // Subtle ear on left
        canvas.drawOval(RectF(-scale * 0.33f, -scale * 0.10f, -scale * 0.21f, scale * 0.07f), fillPaint(SKIN_BASE))
        canvas.drawOval(RectF(-scale * 0.33f, -scale * 0.10f, -scale * 0.21f, scale * 0.07f), ink)
        canvas.drawPath(face, ink)

        // Soft anime blush
        canvas.drawOval(RectF(-scale * 0.12f, scale * 0.04f, -scale * 0.01f, scale * 0.09f), fillPaint(0x44F29CA3.toInt()))
        canvas.drawOval(RectF(scale * 0.14f, scale * 0.06f, scale * 0.24f, scale * 0.11f), fillPaint(0x44F29CA3.toInt()))

        // Expressive Anime Eyes (with blinking + white specular shine)
        drawAnimeEye(canvas, -scale * 0.04f, -scale * 0.02f, scale * 0.095f, scale * 0.085f * eyeOpen, ink)
        drawAnimeEye(canvas, scale * 0.18f, scale * 0.005f, scale * 0.075f, scale * 0.075f * eyeOpen, ink)

        // Eyebrows
        val browOffset = if (action == AnimeCharacterAction.DRAMATIC_REACT) -scale * 0.025f else 0f
        canvas.drawLine(-scale * 0.11f, -scale * 0.14f + browOffset, scale * 0.03f, -scale * 0.16f + browOffset, ink)
        canvas.drawLine(scale * 0.12f, -scale * 0.13f + browOffset, scale * 0.24f, -scale * 0.11f + browOffset, ink)

        // Small anime nose mark
        canvas.drawLine(scale * 0.09f, scale * 0.04f, scale * 0.11f, scale * 0.075f, thinInk)

        // Animated lip-sync mouth
        if (action == AnimeCharacterAction.WRITING_DESK && mouthOpen < 0.35f) {
            val smile = Path().apply {
                moveTo(-scale * 0.08f, scale * 0.13f)
                quadTo(scale * 0.04f, scale * 0.19f, scale * 0.14f, scale * 0.15f)
            }
            canvas.drawPath(smile, thinInk)
        } else {
            val mh = scale * (0.018f + mouthOpen * 0.055f)
            val mouthRect = RectF(-scale * 0.03f, scale * 0.13f, scale * 0.12f, scale * 0.13f + mh)
            canvas.drawOval(mouthRect, fillPaint(0xFF9E3B47.toInt()))
            canvas.drawOval(mouthRect, thinInk)
        }

        // Front Anime Hair Bangs + Sweeping Side Lock (like reference 70789.jpg)
        val bangs = Path().apply {
            moveTo(-scale * 0.32f, -scale * 0.12f)
            quadTo(-scale * 0.34f, -scale * 0.44f, 0f, -scale * 0.45f)
            quadTo(scale * 0.38f, -scale * 0.42f, scale * 0.35f, -scale * 0.05f)
            // Long right cheek lock
            lineTo(scale * 0.22f + hairSway, scale * 0.26f)
            lineTo(scale * 0.24f + hairSway * 0.4f, -scale * 0.12f)
            // Center bangs notch
            lineTo(scale * 0.12f, -scale * 0.24f)
            lineTo(scale * 0.06f, -scale * 0.16f)
            lineTo(-scale * 0.08f, -scale * 0.22f)
            lineTo(-scale * 0.22f, -scale * 0.12f)
            close()
        }
        canvas.drawPath(bangs, fillPaint(HAIR_BASE))
        // Subtle anime hair highlight arc
        val hairArc = Path().apply {
            moveTo(-scale * 0.16f, -scale * 0.34f)
            quadTo(scale * 0.02f, -scale * 0.38f, scale * 0.18f, -scale * 0.30f)
        }
        canvas.drawPath(
            hairArc,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = HAIR_HIGHLIGHT
                style = Paint.Style.STROKE
                strokeWidth = scale * 0.045f
                strokeCap = Paint.Cap.ROUND
            },
        )
        canvas.drawPath(bangs, ink)
        canvas.restore() // end head

        // 4. Articulated Arms & Hands (Writing with pencil OR Expressive Gesture)
        when (action) {
            AnimeCharacterAction.WRITING_DESK -> {
                val writeX = sin(t * 7.5f) * scale * 0.04f
                val writeY = cos(t * 11f) * scale * 0.015f
                // Left arm resting forward on desk
                val armL = Path().apply {
                    moveTo(-scale * 0.42f, scale * 0.06f)
                    quadTo(-scale * 0.48f, scale * 0.34f, -scale * 0.16f + writeX, scale * 0.34f + writeY)
                    lineTo(-scale * 0.02f + writeX, scale * 0.24f + writeY)
                    quadTo(-scale * 0.26f, scale * 0.20f, -scale * 0.28f, scale * 0.02f)
                    close()
                }
                canvas.drawPath(armL, fillPaint(SKIN_BASE))
                canvas.drawPath(armL, ink)
                // Animated pencil held in hand
                val px = -scale * 0.04f + writeX
                val py = scale * 0.28f + writeY
                canvas.drawLine(px, py, px - scale * 0.10f, py - scale * 0.24f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF3E4A42.toInt()
                    strokeWidth = scale * 0.032f
                    strokeCap = Paint.Cap.ROUND
                })
                canvas.drawLine(px, py, px - scale * 0.10f, py - scale * 0.24f, thinInk)
                // Right hand steadying paper
                canvas.drawOval(RectF(scale * 0.16f, scale * 0.24f, scale * 0.42f, scale * 0.42f), fillPaint(SKIN_BASE))
                canvas.drawOval(RectF(scale * 0.16f, scale * 0.24f, scale * 0.42f, scale * 0.42f), ink)
            }
            AnimeCharacterAction.EXPLAINING, AnimeCharacterAction.DRAMATIC_REACT -> {
                val gestureY = sin(t * 3.8f) * scale * 0.07f
                val gestureX = cos(t * 2.5f) * scale * 0.04f
                // Expressive pointing/gesturing right arm
                val armR = Path().apply {
                    moveTo(scale * 0.20f, scale * 0.02f)
                    quadTo(scale * 0.38f, scale * 0.14f, scale * 0.48f + gestureX, -scale * 0.06f + gestureY)
                    lineTo(scale * 0.38f + gestureX, -scale * 0.12f + gestureY)
                    quadTo(scale * 0.28f, scale * 0.04f, scale * 0.14f, -scale * 0.06f)
                    close()
                }
                canvas.drawPath(armR, fillPaint(SKIN_BASE))
                canvas.drawPath(armR, ink)
                canvas.drawCircle(scale * 0.45f + gestureX, -scale * 0.09f + gestureY, scale * 0.065f, fillPaint(SKIN_BASE))
                canvas.drawCircle(scale * 0.45f + gestureX, -scale * 0.09f + gestureY, scale * 0.065f, ink)
            }
        }

        canvas.restoreToCount(save)
    }

    private fun drawAnimeEye(canvas: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, ink: Paint) {
        val eyeRect = RectF(cx - rx, cy - ry, cx + rx, cy + ry)
        canvas.drawOval(eyeRect, fillPaint(Color.WHITE))
        if (ry > rx * 0.25f) {
            val pupilR = minOf(rx, ry) * 0.65f
            canvas.drawCircle(cx + rx * 0.08f, cy + ry * 0.05f, pupilR, fillPaint(0xFF2B2220.toInt()))
            canvas.drawCircle(cx - rx * 0.18f, cy - ry * 0.22f, pupilR * 0.36f, fillPaint(Color.WHITE))
        }
        canvas.drawOval(eyeRect, ink)
    }

    // -------------------------------------------------------------------------
    // FOREGROUND PROPS & ANIME ATMOSPHERE
    // -------------------------------------------------------------------------

    private fun drawForegroundLayer(canvas: Canvas, w: Float, h: Float, t: Float, env: AnimeSceneEnvironment) {
        val unit = minOf(w, h)
        val ink = inkPaint(unit * 0.005f)

        if (env == AnimeSceneEnvironment.STUDY_ROOM) {
            // Foreground pencil cup with ruler, yellow scissors & pencils (matching reference 70789.jpg)
            val cupLeft = w * 0.70f
            val cupRight = w * 0.88f
            val cupTop = h * 0.64f
            val cupBottom = h * 1.02f

            // Yellow scissors sticking out
            val scissors = RectF(cupLeft + (cupRight - cupLeft) * 0.48f, cupTop - h * 0.22f, cupRight - (cupRight - cupLeft) * 0.06f, cupTop + h * 0.05f)
            canvas.drawRoundRect(scissors, unit * 0.04f, unit * 0.04f, fillPaint(0xFFE5B13A.toInt()))
            canvas.drawRoundRect(scissors, unit * 0.04f, unit * 0.04f, ink)

            // Clear ruler
            val ruler = RectF(cupLeft + (cupRight - cupLeft) * 0.24f, cupTop - h * 0.16f, cupLeft + (cupRight - cupLeft) * 0.56f, cupTop + h * 0.04f)
            canvas.drawRect(ruler, fillPaint(0xAAEDF5F7.toInt()))
            canvas.drawRect(ruler, ink)

            // Orange pencil
            canvas.drawLine(
                cupLeft + (cupRight - cupLeft) * 0.18f,
                cupTop + h * 0.02f,
                cupLeft + (cupRight - cupLeft) * 0.04f,
                cupTop - h * 0.15f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFD98A32.toInt()
                    strokeWidth = unit * 0.022f
                    strokeCap = Paint.Cap.ROUND
                },
            )

            // Cup body
            val cupRect = RectF(cupLeft, cupTop, cupRight, cupBottom)
            canvas.drawRoundRect(cupRect, unit * 0.03f, unit * 0.03f, fillPaint(0xFF8AA8AD.toInt()))
            canvas.drawRoundRect(RectF(cupLeft, cupTop, cupRight, cupTop + h * 0.06f), unit * 0.025f, unit * 0.025f, fillPaint(0xFF3E6F63.toInt()))
            canvas.drawRoundRect(cupRect, unit * 0.03f, unit * 0.03f, ink)

            // Dark monitor edge on far right
            val mon = Path().apply {
                moveTo(w * 0.90f, -h * 0.02f)
                lineTo(w * 1.04f, -h * 0.02f)
                lineTo(w * 1.04f, h * 0.84f)
                lineTo(w * 0.92f, h * 0.80f)
                close()
            }
            canvas.drawPath(mon, fillPaint(0xFF282B34.toInt()))
            canvas.drawPath(mon, ink)
        }

        // Subtle sunlit floating dust motes / anime atmosphere
        val motePaint = fillPaint(if (env == AnimeSceneEnvironment.MYTHIC_TEMPLE) 0xBBFFB703.toInt() else 0x77FFF8E7.toInt())
        for (i in 0 until 14) {
            val mx = ((i * 83) % 100) / 100f * w + sin(t * 0.8f + i) * w * 0.03f
            val my = ((((i * 61) % 100) / 100f * h) - (t * (12f + (i % 4) * 5f))) % h
            val safeMy = if (my < 0f) my + h else my
            canvas.drawCircle(mx, safeMy, unit * (0.003f + (i % 3) * 0.002f), motePaint)
        }
    }
}
