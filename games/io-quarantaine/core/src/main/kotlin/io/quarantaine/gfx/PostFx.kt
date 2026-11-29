package io.quarantaine.gfx

import io.quarantaine.platform.GL
import io.quarantaine.platform.Gl

/**
 * Post-traitement : la scène est rendue dans une texture (marge HDR x2), puis halo lumineux (bloom)
 * au quart de la résolution, courbe de tons cinéma, étalonnage, vignettage et grain.
 */
class PostFx(private val gl: Gl) {
    private lateinit var bright: Program
    private lateinit var blur: Program
    private lateinit var composite: Program
    private var quad = 0
    private var sceneTex = 0; private var sceneFbo = 0; private var depthRb = 0
    private var texA = 0; private var fboA = 0; private var texB = 0; private var fboB = 0
    private var w = 0; private var h = 0; private var bw = 0; private var bh = 0
    private var screenFbo = 0
    var ok = false
        private set

    fun init() {
        bright = Program(gl, Shaders.QUAD_VS, Shaders.BRIGHT_FS, arrayOf("a_pos"))
        blur = Program(gl, Shaders.QUAD_VS, Shaders.BLUR_FS, arrayOf("a_pos"))
        composite = Program(gl, Shaders.QUAD_VS, Shaders.COMPOSITE_FS, arrayOf("a_pos"))
        quad = gl.genBuffer()
        val fb = GlUtil.floatBuffer(12)
        fb.put(floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f)); fb.flip()
        gl.bindBuffer(GL.ARRAY_BUFFER, quad)
        gl.bufferData(GL.ARRAY_BUFFER, fb, GL.STATIC_DRAW)
        w = 0; h = 0; ok = false
    }

    private fun target(tw: Int, th: Int): Int {
        val t = gl.genTexture()
        gl.bindTexture(t)
        gl.texImage2DEmpty(tw, th)
        gl.texParameteri(GL.TEXTURE_MIN_FILTER, GL.LINEAR)
        gl.texParameteri(GL.TEXTURE_MAG_FILTER, GL.LINEAR)
        gl.texParameteri(GL.TEXTURE_WRAP_S, GL.CLAMP_TO_EDGE)
        gl.texParameteri(GL.TEXTURE_WRAP_T, GL.CLAMP_TO_EDGE)
        return t
    }

    private fun release() {
        if (sceneFbo != 0) {
            gl.deleteFramebuffer(sceneFbo); gl.deleteFramebuffer(fboA); gl.deleteFramebuffer(fboB)
            gl.deleteTexture(sceneTex); gl.deleteTexture(texA); gl.deleteTexture(texB); gl.deleteRenderbuffer(depthRb)
            sceneFbo = 0
        }
    }

    /** (Re)crée les cibles de rendu à la taille de l'écran. */
    fun ensure(width: Int, height: Int) {
        if (width == w && height == h && sceneFbo != 0) return
        release()
        w = width; h = height
        bw = maxOf(1, w / 4); bh = maxOf(1, h / 4)
        val prev = gl.currentFramebuffer()
        sceneTex = target(w, h)
        depthRb = gl.genRenderbuffer()
        gl.bindRenderbuffer(depthRb)
        gl.renderbufferStorageDepth16(w, h)
        sceneFbo = gl.genFramebuffer()
        gl.bindFramebuffer(sceneFbo)
        gl.framebufferTexture2D(sceneTex)
        gl.framebufferDepthRenderbuffer(depthRb)
        var complete = gl.framebufferComplete()
        texA = target(bw, bh); fboA = gl.genFramebuffer(); gl.bindFramebuffer(fboA); gl.framebufferTexture2D(texA)
        complete = complete && gl.framebufferComplete()
        texB = target(bw, bh); fboB = gl.genFramebuffer(); gl.bindFramebuffer(fboB); gl.framebufferTexture2D(texB)
        complete = complete && gl.framebufferComplete()
        gl.bindFramebuffer(prev)
        ok = complete
    }

    /** Redirige le rendu de la scène vers la texture HDR. */
    fun begin() {
        screenFbo = gl.currentFramebuffer()
        gl.bindFramebuffer(sceneFbo)
        gl.viewport(0, 0, w, h)
    }

    private fun pass(p: Program) {
        gl.bindBuffer(GL.ARRAY_BUFFER, quad)
        Attribs.enable(gl, 1)
        gl.vertexAttribPointer(0, 2, 8, 0)
        gl.drawArrays(GL.TRIANGLES, 0, 6)
    }

    /** Halo + composition vers l'écran. */
    fun end(time: Float, bloomStrength: Float) {
        gl.disable(GL.DEPTH_TEST); gl.disable(GL.BLEND); gl.disable(GL.CULL_FACE)
        gl.activeTexture(0)
        // 1. Extraction des zones lumineuses au quart de résolution
        gl.bindFramebuffer(fboA); gl.viewport(0, 0, bw, bh)
        bright.use()
        gl.uniform1i(bright.u("u_tex"), 0)
        gl.uniform2f(bright.u("u_texel"), 1f / w, 1f / h)
        gl.uniform1f(bright.u("u_threshold"), 0.85f)
        gl.bindTexture(sceneTex)
        pass(bright)
        // 2. Flou séparable, deux itérations
        blur.use()
        gl.uniform1i(blur.u("u_tex"), 0)
        for (it in 0 until 2) {
            val k = 1f + it
            gl.bindFramebuffer(fboB); gl.bindTexture(texA)
            gl.uniform2f(blur.u("u_dir"), k / bw, 0f); pass(blur)
            gl.bindFramebuffer(fboA); gl.bindTexture(texB)
            gl.uniform2f(blur.u("u_dir"), 0f, k / bh); pass(blur)
        }
        // 3. Composition finale
        gl.bindFramebuffer(screenFbo); gl.viewport(0, 0, w, h)
        composite.use()
        gl.uniform1i(composite.u("u_scene"), 0)
        gl.uniform1i(composite.u("u_bloom"), 1)
        gl.uniform1f(composite.u("u_bloomStr"), bloomStrength)
        gl.uniform1f(composite.u("u_time"), time % 100f)
        gl.uniform1f(composite.u("u_gain"), 1.25f)
        gl.activeTexture(1); gl.bindTexture(texA)
        gl.activeTexture(0); gl.bindTexture(sceneTex)
        pass(composite)
        gl.enable(GL.DEPTH_TEST)
    }
}
