package com.cattailsw.mediaplayer

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi

/** A quarter-sized highlight image, then two separable blur passes. GL thread only. */
@UnstableApi
internal class TvBloom {
    private val textures = IntArray(2)
    private val targets = IntArray(2)
    private val saved = IntArray(5)
    private var extract: GlProgram? = null
    private var blur: GlProgram? = null
    private var width = 0
    private var height = 0
    private val dx = FloatArray(2)
    private val dy = FloatArray(2)

    fun configure(context: Context, output: Size, amount: Float) {
        if (extract == null) {
            extract = GlProgram(context, "crt_vertex.glsl", "crt_highlights.glsl")
            extract!!.setQuad()
            blur = GlProgram(context, "crt_vertex.glsl", "crt_blur.glsl")
            blur!!.setQuad()
        }
        val w = (output.width + 3) / 4
        val h = (output.height + 3) / 4
        if (w != width || h != height) {
            withTargetRestored {
                if (textures[0] == 0) {
                    GLES20.glGenTextures(2, textures, 0)
                    GLES20.glGenFramebuffers(2, targets, 0)
                    GlUtil.checkGlError()
                }
                for (i in targets.indices) {
                    GlUtil.bindTexture(GLES20.GL_TEXTURE_2D, textures[i], GLES20.GL_LINEAR)
                    GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
                        GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, targets[i])
                    GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                        GLES20.GL_TEXTURE_2D, textures[i], 0)
                    GlUtil.checkGlError()
                    check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE)
                }
                width = w
                height = h
            }
            extract!!.setFloatsUniform("uStep", floatArrayOf(.25f / w, .25f / h))
        }
        // FD's stronger halo is wider. Monitor profiles use a tighter spot.
        val radius = .5f + 4f * amount
        dx[0] = radius / w
        dy[1] = radius / h
    }

    fun draw(input: Int): Int {
        withTargetRestored {
            GlUtil.focusFramebufferUsingCurrentContext(targets[0], width, height)
            extract!!.drawQuad(input)
            val filter = requireNotNull(blur)
            GlUtil.focusFramebufferUsingCurrentContext(targets[1], width, height)
            filter.setFloatsUniform("uStep", dx)
            filter.drawQuad(textures[0])
            GlUtil.focusFramebufferUsingCurrentContext(targets[0], width, height)
            filter.setFloatsUniform("uStep", dy)
            filter.drawQuad(textures[1])
        }
        return textures[0]
    }

    private inline fun withTargetRestored(action: () -> Unit) {
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, saved, 0)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, saved, 1)
        GlUtil.checkGlError()
        try {
            action()
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, saved[0])
            GLES20.glViewport(saved[1], saved[2], saved[3], saved[4])
            GlUtil.checkGlError()
        }
    }

    fun release() = releaseAll(
        {
            GLES20.glDeleteFramebuffers(2, targets, 0)
            GLES20.glDeleteTextures(2, textures, 0)
            GlUtil.checkGlError()
        },
        { extract?.delete() },
        { blur?.delete() },
    )
}
