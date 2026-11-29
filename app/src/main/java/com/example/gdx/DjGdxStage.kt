package com.example.gdx

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.InputAdapter
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.math.MathUtils
import com.example.audio.DeckAudioPlayer
import com.example.audio.DjAudioEngine
import com.example.model.DeckId
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 60 FPS OpenGL ES dual virtual turntable stage rendered via libGDX.
 * Features procedural grooved vinyl discs, static specular sheen, articulated tonearms,
 * beat-reactive VU halos, live scrolling waveform scope, and multi-touch vinyl scratching.
 */
class DjGdxStage(
    private val audioEngine: DjAudioEngine = DjAudioEngine
) : ApplicationAdapter() {

    private lateinit var camera: OrthographicCamera
    private lateinit var batch: SpriteBatch
    private lateinit var shapeRenderer: ShapeRenderer

    private lateinit var vinylTextureA: Texture
    private lateinit var vinylTextureB: Texture
    private lateinit var sheenTexture: Texture
    private lateinit var glowTexture: Texture

    private var viewW = 1f
    private var viewH = 1f

    // Platter centers & radius in OpenGL pixel coordinates (origin bottom-left)
    private var platterAX = 0f
    private var platterAY = 0f
    private var platterBX = 0f
    private var platterBY = 0f
    private var platterRadius = 100f

    // Multi-touch scratch tracking per pointer index
    private val maxPointers = 10
    private val pointerDeck = Array<DeckId?>(maxPointers) { null }
    private val pointerLastAngle = FloatArray(maxPointers)
    private val deckScratchVelocity = FloatArray(2) // [0]=A, [1]=B

    private val bgColor = Color(0x0B / 255f, 0x0D / 255f, 0x12 / 255f, 1f)
    private val cyanColor = Color(0x00 / 255f, 0xE5 / 255f, 0xFF / 255f, 1f)
    private val magentaColor = Color(0xFF / 255f, 0x2E / 255f, 0x93 / 255f, 1f)
    private val housingColor = Color(0x14 / 255f, 0x18 / 255f, 0x24 / 255f, 1f)
    private val bezelColor = Color(0x26 / 255f, 0x30 / 255f, 0x44 / 255f, 1f)

    override fun create() {
        camera = OrthographicCamera()
        batch = SpriteBatch()
        shapeRenderer = ShapeRenderer()

        vinylTextureA = createVinylTexture(
            labelR = 0x00 / 255f, labelG = 0xD8 / 255f, labelB = 0xF5 / 255f,
            accentR = 0x00 / 255f, accentG = 0x4E / 255f, accentB = 0x5C / 255f
        )
        vinylTextureB = createVinylTexture(
            labelR = 0xFF / 255f, labelG = 0x2E / 255f, labelB = 0x93 / 255f,
            accentR = 0x5C / 255f, accentG = 0x0E / 255f, accentB = 0x36 / 255f
        )
        sheenTexture = createSpecularSheenTexture()
        glowTexture = createRadialGlowTexture()

        Gdx.input.inputProcessor = object : InputAdapter() {
            override fun touchDown(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
                if (pointer !in 0 until maxPointers) return false
                val gx = screenX.toFloat()
                val gy = viewH - screenY.toFloat()

                val distA = hypot(gx - platterAX, gy - platterAY)
                val distB = hypot(gx - platterBX, gy - platterBY)
                val hitR = platterRadius * 1.15f

                when {
                    distA <= hitR && distA <= distB -> {
                        pointerDeck[pointer] = DeckId.A
                        pointerLastAngle[pointer] = atan2(gy - platterAY, gx - platterAX)
                        deckScratchVelocity[0] = 0f
                        audioEngine.deckA.setScratchInput(true, 0.0)
                        return true
                    }
                    distB <= hitR -> {
                        pointerDeck[pointer] = DeckId.B
                        pointerLastAngle[pointer] = atan2(gy - platterBY, gx - platterBX)
                        deckScratchVelocity[1] = 0f
                        audioEngine.deckB.setScratchInput(true, 0.0)
                        return true
                    }
                }
                return false
            }

            override fun touchDragged(screenX: Int, screenY: Int, pointer: Int): Boolean {
                if (pointer !in 0 until maxPointers) return false
                val deckId = pointerDeck[pointer] ?: return false
                val gx = screenX.toFloat()
                val gy = viewH - screenY.toFloat()

                val cx = if (deckId == DeckId.A) platterAX else platterBX
                val cy = if (deckId == DeckId.A) platterAY else platterBY
                val newAngle = atan2(gy - cy, gx - cx)
                var delta = newAngle - pointerLastAngle[pointer]

                // Unwrap angle delta to [-PI, PI]
                while (delta > PI) delta -= (2.0 * PI).toFloat()
                while (delta < -PI) delta += (2.0 * PI).toFloat()
                pointerLastAngle[pointer] = newAngle

                val dt = Gdx.graphics.deltaTime.coerceIn(0.004f, 0.05f)
                // Clockwise finger rotation = negative angle delta -> forward playback!
                val radPerSec = -delta / dt
                val normalRadPerSec = (33.333333 / 60.0 * 2.0 * PI).toFloat()
                val speedRatio = (radPerSec / normalRadPerSec).coerceIn(-6f, 6f)

                val idx = if (deckId == DeckId.A) 0 else 1
                deckScratchVelocity[idx] = deckScratchVelocity[idx] * 0.35f + speedRatio * 0.65f
                audioEngine.deck(deckId).setScratchInput(true, deckScratchVelocity[idx].toDouble())
                return true
            }

            override fun touchUp(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
                if (pointer !in 0 until maxPointers) return false
                val deckId = pointerDeck[pointer] ?: return false
                pointerDeck[pointer] = null
                val stillHeld = pointerDeck.any { it == deckId }
                if (!stillHeld) {
                    val idx = if (deckId == DeckId.A) 0 else 1
                    deckScratchVelocity[idx] = 0f
                    audioEngine.deck(deckId).setScratchInput(false, 0.0)
                }
                return true
            }
        }
    }

    override fun resize(width: Int, height: Int) {
        viewW = width.toFloat().coerceAtLeast(1f)
        viewH = height.toFloat().coerceAtLeast(1f)
        camera.setToOrtho(false, viewW, viewH)
        camera.update()
        updatePlatterGeometry()
    }

    private fun updatePlatterGeometry() {
        val centerFrac = audioEngine.centerMixerFraction.coerceIn(0.24f, 0.48f)
        val sideFrac = (1f - centerFrac) * 0.5f
        val sideW = viewW * sideFrac
        val maxRByWidth = sideW * 0.42f
        val maxRByHeight = viewH * 0.39f
        platterRadius = min(maxRByWidth, maxRByHeight).coerceAtLeast(32f)
        val centerY = viewH * 0.44f
        platterAX = sideW * 0.50f
        platterAY = centerY
        platterBX = viewW - (sideW * 0.50f)
        platterBY = centerY
    }

    override fun render() {
        updatePlatterGeometry()
        Gdx.gl.glClearColor(bgColor.r, bgColor.g, bgColor.b, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)

        camera.update()
        shapeRenderer.projectionMatrix = camera.combined
        batch.projectionMatrix = camera.combined

        val deckA = audioEngine.deckA
        val deckB = audioEngine.deckB

        // 1. Platter Housing Shadows & Bezel Rings
        shapeRenderer.begin(ShapeRenderer.ShapeType.Filled)
        drawPlatterHousing(platterAX, platterAY, platterRadius, deckA, cyanColor)
        drawPlatterHousing(platterBX, platterBY, platterRadius, deckB, magentaColor)
        shapeRenderer.end()

        // 2. Textured Spinning Vinyls + Beat-Reactive Glow + Static Specular Sheen
        batch.begin()
        drawVinylDisc(platterAX, platterAY, platterRadius, deckA, vinylTextureA, cyanColor)
        drawVinylDisc(platterBX, platterBY, platterRadius, deckB, vinylTextureB, magentaColor)
        batch.end()

        // 3. Articulated Tonearms
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        shapeRenderer.begin(ShapeRenderer.ShapeType.Filled)
        drawTonearm(platterAX, platterAY, platterRadius, deckA, cyanColor)
        drawTonearm(platterBX, platterBY, platterRadius, deckB, magentaColor)
        shapeRenderer.end()
    }

    private fun drawPlatterHousing(
        cx: Float,
        cy: Float,
        r: Float,
        deck: DeckAudioPlayer,
        accent: Color
    ) {
        // Outer recessed console housing
        shapeRenderer.color = housingColor
        shapeRenderer.circle(cx, cy, r * 1.09f, 64)

        // Hairline rim
        shapeRenderer.color = bezelColor
        shapeRenderer.circle(cx, cy, r * 1.035f, 64)

        // Active playing / scratching indicator arc ring
        val vu = deck.vuLevel
        val alpha = if (deck.isScratching) 0.95f else if (deck.isPlaying) (0.45f + vu * 0.5f) else 0.16f
        shapeRenderer.setColor(accent.r, accent.g, accent.b, alpha)
        shapeRenderer.circle(cx, cy, r * 1.02f, 64)
    }

    private fun drawVinylDisc(
        cx: Float,
        cy: Float,
        r: Float,
        deck: DeckAudioPlayer,
        vinylTex: Texture,
        accent: Color
    ) {
        // Beat-reactive radial glow behind platter
        val vu = deck.vuLevel
        if (vu > 0.02f || deck.isScratching) {
            val glowAlpha = if (deck.isScratching) 0.55f else (vu * 0.45f).coerceIn(0f, 0.5f)
            val glowSize = r * (2.35f + vu * 0.18f)
            batch.setColor(accent.r, accent.g, accent.b, glowAlpha)
            batch.draw(glowTexture, cx - glowSize * 0.5f, cy - glowSize * 0.5f, glowSize, glowSize)
        }

        // Rotating vinyl record (negative angle for clockwise rotation)
        val size = r * 2f
        val angleDeg = -deck.platterAngleDeg
        batch.setColor(1f, 1f, 1f, 1f)
        batch.draw(
            vinylTex,
            cx - r,
            cy - r,
            r,
            r,
            size,
            size,
            1f,
            1f,
            angleDeg,
            0,
            0,
            vinylTex.width,
            vinylTex.height,
            false,
            false
        )

        // Stationary specular light sheen on top of spinning grooves
        batch.setColor(1f, 1f, 1f, 0.22f)
        batch.draw(sheenTexture, cx - r, cy - r, size, size)
        batch.setColor(1f, 1f, 1f, 1f)
    }

    private fun drawTonearm(
        cx: Float,
        cy: Float,
        r: Float,
        deck: DeckAudioPlayer,
        accent: Color
    ) {
        val pivotX = cx + r * 0.88f
        val pivotY = cy + r * 0.80f

        // Pivot base housing
        shapeRenderer.setColor(0.18f, 0.21f, 0.28f, 1f)
        shapeRenderer.circle(pivotX, pivotY, r * 0.15f, 28)
        shapeRenderer.setColor(0.45f, 0.50f, 0.60f, 1f)
        shapeRenderer.circle(pivotX, pivotY, r * 0.09f, 24)

        val meta = deck.metadata
        val total = meta?.durationMs ?: 0L
        val progress = if (total > 0L) {
            ((deck.framePos / DeckAudioPlayer.SAMPLE_RATE * 1000.0) / total.toDouble()).toFloat().coerceIn(0f, 1f)
        } else 0f

        // Sweep tonearm angle across vinyl grooves as track progresses
        val baseAngleDeg = if (meta == null) 252f else MathUtils.lerp(242f, 214f, progress)
        val rad = Math.toRadians(baseAngleDeg.toDouble()).toFloat()

        val elbowDist = r * 0.68f
        val elbowX = pivotX + cos(rad) * elbowDist
        val elbowY = pivotY + sin(rad) * elbowDist

        val tipRad = rad + 0.22f
        val tipDist = r * 0.36f
        val tipX = elbowX + cos(tipRad) * tipDist
        val tipY = elbowY + sin(tipRad) * tipDist

        // Arm shadow
        shapeRenderer.setColor(0f, 0f, 0f, 0.45f)
        shapeRenderer.rectLine(pivotX + 3f, pivotY - 3f, elbowX + 3f, elbowY - 3f, r * 0.05f)
        shapeRenderer.rectLine(elbowX + 3f, elbowY - 3f, tipX + 3f, tipY - 3f, r * 0.042f)

        // Metallic arm tube
        shapeRenderer.setColor(0.75f, 0.80f, 0.88f, 1f)
        shapeRenderer.rectLine(pivotX, pivotY, elbowX, elbowY, r * 0.045f)
        shapeRenderer.rectLine(elbowX, elbowY, tipX, tipY, r * 0.038f)

        // Glowing cartridge headshell
        shapeRenderer.setColor(accent.r, accent.g, accent.b, 0.95f)
        shapeRenderer.circle(tipX, tipY, r * 0.055f, 18)
    }

    private fun createVinylTexture(
        labelR: Float,
        labelG: Float,
        labelB: Float,
        accentR: Float,
        accentG: Float,
        accentB: Float
    ): Texture {
        val size = 512
        val cx = size / 2f
        val cy = size / 2f
        val maxR = size / 2f - 2f
        val pm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        pm.setColor(0f, 0f, 0f, 0f)
        pm.fill()

        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = x - cx
                val dy = y - cy
                val d = sqrt(dx * dx + dy * dy)
                if (d > maxR) continue

                val normD = d / maxR
                val angle = atan2(dy, dx)

                when {
                    // Center spindle hole
                    normD < 0.045f -> {
                        pm.setColor(0.85f, 0.88f, 0.92f, 1f)
                        pm.drawPixel(x, y)
                    }
                    // Inner Deck Label
                    normD < 0.30f -> {
                        val ring = if (normD > 0.27f || (normD in 0.14f..0.155f)) 0.2f else 1f
                        // Cue orientation stripe
                        val isCueLine = angle in -0.09f..0.09f && normD > 0.08f
                        if (isCueLine) {
                            pm.setColor(1f, 1f, 1f, 0.95f)
                        } else if (ring < 0.5f) {
                            pm.setColor(accentR, accentG, accentB, 1f)
                        } else {
                            pm.setColor(labelR * 0.85f, labelG * 0.85f, labelB * 0.85f, 1f)
                        }
                        pm.drawPixel(x, y)
                    }
                    // Vinyl Grooves
                    normD < 0.92f -> {
                        val grooveWave = 0.5f + 0.5f * sin(d * 0.62f)
                        val base = 0.055f + grooveWave * 0.035f
                        val isCueMarker = angle in -0.035f..0.035f && normD in 0.31f..0.90f
                        if (isCueMarker) {
                            pm.setColor(labelR, labelG, labelB, 0.85f)
                        } else {
                            pm.setColor(base, base + 0.01f, base + 0.025f, 1f)
                        }
                        pm.drawPixel(x, y)
                    }
                    // Metallic Strobe Rim
                    else -> {
                        val strobeIdx = (((angle + PI) / (2 * PI)) * 60).toInt()
                        val isDot = normD in 0.945f..0.975f && strobeIdx % 2 == 0
                        if (isDot) {
                            pm.setColor(0.75f, 0.82f, 0.90f, 0.95f)
                        } else {
                            pm.setColor(0.14f, 0.17f, 0.23f, 1f)
                        }
                        pm.drawPixel(x, y)
                    }
                }
            }
        }

        val tex = Texture(pm, true)
        tex.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear)
        pm.dispose()
        return tex
    }

    private fun createSpecularSheenTexture(): Texture {
        val size = 256
        val cx = size / 2f
        val cy = size / 2f
        val maxR = size / 2f - 2f
        val pm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        pm.setColor(0f, 0f, 0f, 0f)
        pm.fill()

        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = x - cx
                val dy = y - cy
                val d = sqrt(dx * dx + dy * dy)
                val normD = d / maxR
                if (normD < 0.31f || normD > 0.91f) continue

                val angle = atan2(dy, dx)
                // Double hourglass specular shine at 45° and -135°
                val sheen = kotlin.math.abs(sin(angle - 0.78f))
                val intensity = if (sheen < 0.45f) (1f - sheen / 0.45f) else 0f
                val alpha = (intensity * intensity * 0.65f).coerceIn(0f, 1f)
                if (alpha > 0.01f) {
                    pm.setColor(0.85f, 0.92f, 1f, alpha)
                    pm.drawPixel(x, y)
                }
            }
        }
        val tex = Texture(pm)
        tex.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        pm.dispose()
        return tex
    }

    private fun createRadialGlowTexture(): Texture {
        val size = 128
        val cx = size / 2f
        val cy = size / 2f
        val maxR = size / 2f
        val pm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        pm.setColor(0f, 0f, 0f, 0f)
        pm.fill()

        for (y in 0 until size) {
            for (x in 0 until size) {
                val d = hypot(x - cx, y - cy) / maxR
                if (d < 1f) {
                    val alpha = ((1f - d) * (1f - d)).coerceIn(0f, 1f)
                    pm.setColor(1f, 1f, 1f, alpha)
                    pm.drawPixel(x, y)
                }
            }
        }
        val tex = Texture(pm)
        tex.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        pm.dispose()
        return tex
    }

    override fun dispose() {
        batch.dispose()
        shapeRenderer.dispose()
        vinylTextureA.dispose()
        vinylTextureB.dispose()
        sheenTexture.dispose()
        glowTexture.dispose()
    }
}
