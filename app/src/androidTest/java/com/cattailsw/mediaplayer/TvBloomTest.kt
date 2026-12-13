package com.cattailsw.mediaplayer

import android.opengl.GLES20
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class TvBloomTest {
    @Test fun highlightsSpreadWithoutStalePixelsOrLostViewport() {
        val display = GlUtil.getDefaultEglDisplay()
        val context = GlUtil.createEglContext(display)
        val surface = GlUtil.createFocusedPlaceholderEglSurface(context, display)
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val bloom = TvBloom()
        val pixels = ByteBuffer.allocateDirect(64 * 64 * 4)
        val source = GlUtil.createTexture(64, 64, false)
        val target = GlUtil.createTexture(64, 64, false)
        val fbo = GlUtil.createFboForTexture(target)
        val view = intArrayOf(2, 3, 56, 52)
        val checkView = IntArray(4)
        val read = GlUtil.createFboForTexture(target)
        val result = ByteBuffer.allocateDirect(16 * 16 * 4)
        fun draw() {
            GlUtil.bindTexture(GLES20.GL_TEXTURE_2D, source, GLES20.GL_LINEAR)
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, 64, 64,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
            val halo = bloom.draw(source)
            GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, checkView, 0)
            assertArrayEquals(view, checkView)
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, checkView, 0)
            assertEquals(fbo, checkView[0])
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, read)
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D, halo, 0)
            result.clear()
            GLES20.glReadPixels(0, 0, 16, 16, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, result)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GlUtil.checkGlError()
        }
        fun code(x: Int, y: Int, c: Int) = result[(y * 16 + x) * 4 + c].toInt() and 255
        try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glViewport(view[0], view[1], view[2], view[3])
            for (amount in listOf(.18f, .13f, .10f, .09f)) {
                bloom.configure(app, Size(35, 71), amount)
                bloom.configure(app, Size(64, 64), amount)
                for (phase in 0..15) {
                    val c = phase % 3
                    val p = ((32 + phase / 4) * 64 + 32 + phase % 4) * 4 + c
                    pixels.put(p, 255.toByte())
                    draw()
                    assertTrue(code(8, 8, c) > 0)
                    assertTrue(code(7, 8, c) > 0 && code(8, 7, c) > 0)
                    assertEquals(0, code(8, 8, (c + 1) % 3))
                    assertEquals(0, code(0, 0, c))
                    pixels.put(p, 0.toByte())
                }
                draw()
                assertTrue((0 until 16 * 16).all { i -> (0..2).all { code(i % 16, i / 16, it) == 0 } })
            }
        } finally {
            bloom.release()
            GlUtil.deleteFbo(read)
            GlUtil.deleteFbo(fbo)
            GlUtil.deleteTexture(target)
            GlUtil.deleteTexture(source)
            GlUtil.destroyEglSurface(display, surface)
            GlUtil.destroyEglContext(display, context)
        }
    }
}
