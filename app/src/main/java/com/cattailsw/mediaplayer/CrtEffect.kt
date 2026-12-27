package com.cattailsw.mediaplayer

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.C
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.PassthroughShaderProgram
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * One effect per player. The main thread publishes immutable settings and the GL thread
 * consumes the latest snapshot at frame boundaries, without draining or replacing the graph.
 */
@UnstableApi
class CrtEffect(
    initial: Picture,
    private val onHdr: (Boolean) -> Unit,
    internal val onRaster: (Size) -> Unit
) : GlEffect {
    @Volatile var picture = initial
    @Volatile var viewport = Size.ZERO
    @Volatile internal var workingSize = Size.ZERO
    @Volatile internal var bloomActive = false
    @Volatile internal var meter: FrameWindow? = null

    @Throws(VideoFrameProcessingException::class)
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        onHdr(useHdr)
        if (useHdr) return PassthroughShaderProgram()
        return try {
            CrtProgram(context, this)
        } catch (e: Exception) {
            throw VideoFrameProcessingException.from(e)
        }
    }
}

// Active face and grille pitches in mm. Only the TV has a specified total slit count.
private data class Tube(
    val width: Float,
    val height: Float,
    val center: Float,
    val edge: Float,
    val slits: Int = 0,
)

private val fw900 = Tube(474f, 296f, .23f, .27f)

private data class Preset(
    val pattern: Int, // -1 flat, 0 RGB, 1 slot, 2 dot
    val scan: Float,
    val mask: Float,
    val bloom: Float,
    val curveOrWire: Float,
    val shift: Float,
    val tube: Tube? = null,
)

private fun preset(mode: CrtMode) = when (mode) {
    CrtMode.ARCADE -> Preset(0, .48f, .46f, .32f, .32f, .12f)
    CrtMode.LIVING_ROOM -> Preset(1, .31f, .55f, .44f, .62f, .35f)
    CrtMode.STUDIO -> Preset(2, .66f, .36f, .14f, .16f, .04f)
    CrtMode.AFTERGLOW -> Preset(0, .39f, .56f, .70f, .42f, .29f)
    CrtMode.FD -> Preset(-1, .50f, .65f, .18f, .35f, .04f, Tube(662.4f, 372.6f, .42f, .58f, 1331))
    CrtMode.FW900 -> Preset(-1, .40f, .58f, .09f, .31f, .02f, fw900)
    CrtMode.G200 -> Preset(-1, .43f, .62f, .13f, .29f, .03f, Tube(312f, 234f, .24f, .25f))
    CrtMode.T966 -> Preset(-1, .42f, .60f, .10f, .33f, .02f, Tube(388f, 291f, .25f, .25f))
    CrtMode.ORIGINAL -> Preset(0, 0f, 0f, 0f, 0f, 0f)
}

@UnstableApi
private class CrtProgram(private val context: Context, private val effect: CrtEffect) :
    BaseGlShaderProgram(false, 1) {
    private var applied: Picture? = null
    private var viewport = Size.ZERO
    private var raster = Size.ZERO
    private var output = Size.ZERO
    private val display = GlProgram(context, "crt_vertex.glsl", "crt_display.glsl")
    private var history: Afterglow? = null
    private val tv = context.tvDevice
    private var tvFlat: TvFlatProgram? = null
    private var drawTvFlat = false
    private var tvClassic: TvClassicProgram? = null
    private var drawTvClassic = false

    private fun update(picture: Picture, view: Size) {
        val profile = preset(picture.mode)
        val strength = if (picture.filtered) picture.strength / 100f else 0f
        val aspect = picture.shape.ratio ?: (raster.width.toFloat() / raster.height)
        // Use the visible video area, excluding the player's black bars. Keep the
        // intermediate image full resolution even when the mask needs a coarser pitch.
        val width = if (view.width > 0) minOf(view.width.toFloat(), view.height * aspect) else output.width.toFloat()
        val gridWidth = minOf(width, output.width.toFloat()).coerceAtLeast(1f)
        val gridHeight = minOf(width / aspect, output.height.toFloat()).coerceAtLeast(1f)
        display.setFloatsUniform("uSize", floatArrayOf(gridWidth, gridHeight))
        display.setIntUniform("uPattern", profile.pattern)
        display.setFloatUniform("uStrength", strength)
        display.setFloatUniform("uFalloff", if (picture.mode.flat) picture.corners / 2000f else 0f)
        display.setFloatUniform("uShift", profile.shift)
        display.setFloatsUniform("uControls",
            floatArrayOf(profile.scan, profile.mask, profile.bloom, profile.curveOrWire))
        drawTvFlat = tv && profile.tube != null && picture.strength == 100 && picture.corners == 0
        drawTvClassic = tv && profile.tube == null && picture.filtered && picture.strength == 100
        if (drawTvClassic) {
            val program = tvClassic ?: TvClassicProgram(context).also { tvClassic = it }
            program.configure(raster, gridWidth, gridHeight, profile)
        }
        profile.tube?.let { configureTube(it, profile, aspect, gridWidth, gridHeight) }
        if (applied?.mode != picture.mode || applied?.strength != picture.strength) {
            val previous = history
            history = null
            previous?.release()
            if (picture.mode == CrtMode.AFTERGLOW && picture.filtered) {
                history = Afterglow(context, strength)
                // A UHD input can exceed the TV processing raster. Avoid writing two UHD histories.
                history!!.configure(if (tv) minOf(raster.width, output.width) else raster.width,
                    if (tv) minOf(raster.height, output.height) else raster.height)
            }
        }
        viewport = view
        applied = picture
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        try {
            require(inputWidth > 0 && inputHeight > 0)
            val screen = context.resources.displayMetrics
            val scale = workingScale(inputWidth, inputHeight, tv, screen.widthPixels, screen.heightPixels)
            output = Size((inputWidth * scale).roundToInt().coerceAtLeast(1),
                (inputHeight * scale).roundToInt().coerceAtLeast(1))
            effect.workingSize = output
            raster = Size(inputWidth, inputHeight)
            effect.onRaster(raster)
            display.setQuad()
            display.setFloatsUniform("uRaster", floatArrayOf(inputWidth.toFloat(), inputHeight.toFloat()))
            applied = null
            return output
        } catch (e: Exception) {
            throw VideoFrameProcessingException.from(e)
        }
    }

    private fun configureTube(tube: Tube, profile: Preset, aspect: Float, width: Float, height: Float) {
        val half = tube.width / (2f * tube.center)
        val taper = 1f - tube.center / tube.edge
        val power = if (tube.slits == 0) 3f else taper / (1f - tube.slits / (2f * half))
        val span = minOf(1f, aspect * tube.height / tube.width)
        // Magnify all pitches together when the finest grille (FW900) would alias.
        val density = minOf(1f, width / (2.5f * (fw900.width / fw900.center) * span))
        val geometry = floatArrayOf(half * density, taper, power, span)
        val wire = .1f * height / minOf(tube.height, tube.width / aspect)
        if (drawTvFlat) {
            val program = tvFlat ?: TvFlatProgram(context).also { tvFlat = it }
            program.configure(output, geometry, width, height, raster.height, profile, wire)
        } else {
            display.setFloatsUniform("uTube", geometry)
            display.setFloatUniform("uWirePixels", wire)
        }
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            val meter = effect.meter
            val picture = effect.picture
            val view = effect.viewport
            if (picture != applied || view != viewport) update(picture, view)
            val signal = history?.accumulate(inputTexId, presentationTimeUs, output) ?: inputTexId
            when {
                drawTvFlat -> tvFlat!!.draw(signal)
                drawTvClassic -> tvClassic!!.draw(signal)
                else -> display.drawQuad(signal)
            }
            effect.bloomActive = drawTvFlat && tvFlat?.hasBloom == true
            meter?.record(System.nanoTime())
        } catch (e: Exception) {
            history?.reset()
            throw VideoFrameProcessingException.from(e, presentationTimeUs)
        }
    }

    override fun flush() {
        history?.reset()
        super.flush()
    }

    override fun signalEndOfCurrentInputStream() {
        history?.reset()
        super.signalEndOfCurrentInputStream()
    }

    override fun release() {
        releaseAll({ history?.release() }, { tvFlat?.release() }, { tvClassic?.release() },
            { display.delete() }, { super.release() })
    }
}

/** TV-only approximation. The mask repeats every two RGB triplets on the unwarped face. */
@UnstableApi
private class TvClassicProgram(context: Context) {
    private val program = GlProgram(context, "crt_vertex.glsl", "crt_tv_classic.glsl")
    private val texture = IntArray(1)

    fun configure(raster: Size, width: Float, height: Float, profile: Preset) {
        if (texture[0] == 0) {
            program.setQuad()
            GLES20.glGenTextures(1, texture, 0)
            GlUtil.checkGlError()
        }
        val tile = TvClassicMask(profile.pattern, profile.mask)
        GlUtil.bindTexture(GLES20.GL_TEXTURE_2D, texture[0], GLES20.GL_LINEAR)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, tile.width, tile.height, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, tile.bytes)
        GlUtil.checkGlError()
        program.setSamplerTexIdUniform("uMask", texture[0], 1)
        val cell = maxOf(1f, floor(width / 1150f + .45f))
        program.setFloatsUniform("uCells", floatArrayOf(width / cell, height / cell))
        program.setFloatsUniform("uPeriod", floatArrayOf(tile.width.toFloat(), tile.height.toFloat()))
        program.setFloatsUniform("uSample", floatArrayOf(1f / raster.width, .35f / raster.height))
        val lines = maxOf(1f, minOf(raster.height.toFloat(), floor(height * .5f)))
        val samples = height / lines
        fun smooth(value: Float): Float {
            val t = value.coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
        val phase = .25f * (1f - smooth(abs(samples - 2f) / .4f))
        program.setFloatsUniform("uScan", floatArrayOf(lines, phase))
        program.setFloatsUniform("uProfile", floatArrayOf(profile.scan * smooth((samples - 1f) / 1.23f),
            profile.bloom, profile.curveOrWire, profile.shift))
    }

    fun draw(input: Int) = program.drawQuad(input)

    fun release() = releaseAll(
        {
            GLES20.glDeleteTextures(1, texture, 0)
            GlUtil.checkGlError()
        },
        { program.delete() },
    )
}

/** Regenerate the two narrow rows only on a profile, raster or viewport change. */
@UnstableApi
private class TvFlatProgram(private val context: Context) {
    private val program = GlProgram(context, "crt_vertex.glsl", "crt_tv_flat.glsl")
    private val texture = IntArray(1)
    private var grille: TvGrille? = null
    private var bloom: TvBloom? = null
    private var disabled = false
    val hasBloom get() = bloom != null

    private fun disableBloom() {
        // Keep the TV grille operational if a driver cannot allocate a blur target.
        disabled = true
        val failed = bloom
        bloom = null
        try {
            failed?.release()
        } catch (_: VideoFrameProcessingException) {
            // All cleanup actions have been attempted.
        }
        program.setFloatsUniform("uBloom", floatArrayOf(0f, 0f, 0f))
        program.setSamplerTexIdUniform("uHalo", texture[0], 2)
    }

    fun configure(output: Size, tube: FloatArray, width: Float, height: Float,
                  sourceHeight: Int, profile: Preset, wire: Float) {
        if (texture[0] == 0) {
            program.setQuad()
            GLES20.glGenTextures(1, texture, 0)
            GlUtil.checkGlError()
        }
        val table = grille?.takeIf { it.width == output.width && it.height == output.height }
            ?: TvGrille(output.width, output.height).also { grille = it }
        table.update(tube, width, height, sourceHeight, profile.mask, profile.scan, profile.curveOrWire, wire)
        GlUtil.bindTexture(GLES20.GL_TEXTURE_2D, texture[0], GLES20.GL_LINEAR)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, table.length, 2, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, table.bytes,
        )
        GlUtil.checkGlError()
        // Media3 binds linear samplers. The shader addresses texel centers in both rows.
        program.setSamplerTexIdUniform("uGrille", texture[0], 1)
        program.setFloatsUniform("uScale",
            floatArrayOf(output.width.toFloat() / table.length, output.height.toFloat() / table.length))
        if (!disabled) {
            try {
                val glow = bloom ?: TvBloom().also { bloom = it }
                glow.configure(context, output, profile.bloom)
                val amount = profile.bloom
                val tint = if (profile.tube?.slits != 0) floatArrayOf(amount, amount * .94f, amount * .86f)
                    else floatArrayOf(amount, amount, amount)
                program.setFloatsUniform("uBloom", tint)
            } catch (_: Exception) {
                disableBloom()
            }
        }
    }

    fun draw(input: Int) {
        bloom?.let {
            try {
                program.setSamplerTexIdUniform("uHalo", it.draw(input), 2)
            } catch (_: Exception) {
                disableBloom()
            }
        }
        program.drawQuad(input)
    }

    fun release() = releaseAll(
        {
            GLES20.glDeleteTextures(1, texture, 0)
            GlUtil.checkGlError()
        },
        { bloom?.release() },
        { program.delete() },
    )
}

/** Two private, unwarped signal buffers. No borrowing input textures after drawFrame returns. */
@UnstableApi
private class Afterglow(context: Context, strength: Float) {
    private val textures = IntArray(2)
    private val framebuffers = IntArray(2)
    private val savedTarget = IntArray(1)
    private val decay = FloatArray(3)
    private val tauUs = 100.0 + 240_000.0 * .84 * .84 * strength * strength
    private var previousUs = C.TIME_UNSET
    private var next = 0
    private var raster = Size.ZERO
    private val program = GlProgram(context, "crt_vertex.glsl", "crt_afterglow.glsl")

    fun reset() {
        previousUs = C.TIME_UNSET
    }

    fun configure(width: Int, height: Int) {
        reset()
        raster = Size(width, height)
        if (textures[0] == 0) {
            program.setQuad()
            GLES20.glGenTextures(2, textures, 0)
            GLES20.glGenFramebuffers(2, framebuffers, 0)
            GlUtil.checkGlError()
        }
        withSavedTarget {
            for (i in textures.indices) {
                GlUtil.bindTexture(GLES20.GL_TEXTURE_2D, textures[i], GLES20.GL_LINEAR)
                GLES20.glTexImage2D(
                    GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
                )
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffers[i])
                GLES20.glFramebufferTexture2D(
                    GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, textures[i], 0,
                )
                GlUtil.checkGlError()
                val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
                check(status == GLES20.GL_FRAMEBUFFER_COMPLETE) { "Incomplete CRT history FBO: $status" }
            }
        }
    }

    fun accumulate(input: Int, timeUs: Long, output: Size): Int {
        val dt = if (previousUs == C.TIME_UNSET || timeUs == C.TIME_UNSET) 0L else timeUs - previousUs
        val continuous = dt in 1L..150_000L
        // Re-seed both samplers from this frame after a discontinuity. Never sample stale storage.
        val old = if (continuous) textures[1 - next] else input
        val elapsed = if (continuous) dt / tauUs else Double.POSITIVE_INFINITY
        decay[0] = exp(-1.05 * elapsed).toFloat()
        decay[1] = exp(-.92 * elapsed).toFloat()
        decay[2] = exp(-1.16 * elapsed).toFloat()
        program.setSamplerTexIdUniform("uPrevious", old, 1)
        program.setFloatsUniform("uDecay", decay)

        withSavedTarget(output) {
            GlUtil.focusFramebufferUsingCurrentContext(framebuffers[next], raster.width, raster.height)
            program.drawQuad(input)
        }
        previousUs = timeUs
        val result = textures[next]
        next = 1 - next
        return result
    }

    // BaseGlShaderProgram focuses a full output viewport before drawFrame. Allocation
    // changes only the FBO binding, while accumulation changes the viewport as well.
    private inline fun withSavedTarget(viewport: Size? = null, action: () -> Unit) {
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, savedTarget, 0)
        GlUtil.checkGlError()
        try {
            action()
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, savedTarget[0])
            if (viewport != null) GLES20.glViewport(0, 0, viewport.width, viewport.height)
            GlUtil.checkGlError()
        }
    }

    fun release() {
        releaseAll(
            {
                GLES20.glDeleteFramebuffers(2, framebuffers, 0)
                GLES20.glDeleteTextures(2, textures, 0)
                GlUtil.checkGlError()
            },
            { program.delete() },
        )
    }
}

@UnstableApi
internal fun GlProgram.setQuad() {
    setBufferAttribute("aPosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
}

@UnstableApi
internal fun GlProgram.drawQuad(texture: Int) {
    use()
    setSamplerTexIdUniform("uSignal", texture, 0)
    bindAttributesAndUniforms()
    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    GlUtil.checkGlError()
}

@UnstableApi
internal fun releaseAll(vararg actions: () -> Unit) {
    var failure: VideoFrameProcessingException? = null
    for (action in actions) {
        try {
            action()
        } catch (e: Exception) {
            if (failure == null) failure = VideoFrameProcessingException.from(e) else failure.addSuppressed(e)
        }
    }
    failure?.let { throw it }
}
