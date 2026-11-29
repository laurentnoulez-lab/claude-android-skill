package io.quarantaine.gfx

import io.quarantaine.platform.GL
import io.quarantaine.platform.Gl
import io.quarantaine.platform.Host
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Matériaux : couleur, relief + brillance (normal map, B = intensité spéculaire) et émissif.
 * Les textures photo (Poly Haven, CC0) sont lues dans les ressources ; à défaut, version procédurale.
 */
class Materials(private val gl: Gl, private val host: Host?) {
    val diffuse = IntArray(Tex.COUNT)
    val normal = IntArray(Tex.COUNT)
    val emissive = IntArray(Tex.COUNT)
    val specPow = FloatArray(Tex.COUNT) { 20f }
    val specStr = FloatArray(Tex.COUNT) { 0.5f }
    /** Liseré lumineux en bord de silhouette (peaux, chairs). */
    val rim = FloatArray(Tex.COUNT)
    var black = 0
        private set
    var flatNormal = 0
        private set
    var photoCount = 0
        private set

    private fun solid(r: Int, g: Int, b: Int, a: Int): Int {
        val buf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        buf.put(r.toByte()); buf.put(g.toByte()); buf.put(b.toByte()); buf.put(a.toByte()); buf.flip()
        val id = gl.genTexture()
        gl.bindTexture(id)
        gl.texImage2D(0, 1, 1, buf)
        gl.texParameteri(GL.TEXTURE_MIN_FILTER, GL.NEAREST)
        gl.texParameteri(GL.TEXTURE_MAG_FILTER, GL.NEAREST)
        return id
    }

    private fun loadResource(name: String): Int {
        val h = host ?: return 0
        val bytes = Materials::class.java.getResourceAsStream("/tex/$name")?.use { it.readBytes() } ?: return 0
        val img = h.decodeImage(bytes) ?: return 0
        val id = gl.genTexture()
        gl.bindTexture(id)
        gl.texImage2D(0, img.w, img.h, img.rgba)
        gl.generateMipmap()
        gl.texParameteri(GL.TEXTURE_MAG_FILTER, GL.LINEAR)
        gl.texParameteri(GL.TEXTURE_MIN_FILTER, GL.LINEAR_MIPMAP_LINEAR)
        gl.texParameteri(GL.TEXTURE_WRAP_S, GL.REPEAT)
        gl.texParameteri(GL.TEXTURE_WRAP_T, GL.REPEAT)
        return id
    }

    fun init() {
        black = solid(0, 0, 0, 255)
        flatNormal = solid(128, 128, 90, 255)
        photoCount = 0
        for (t in 0 until Tex.COUNT) {
            val name = Tex.NAMES[t]
            var d = 0; var n = 0; var e = 0
            if (name != null) {
                d = loadResource("${name}_d.jpg")
                if (d != 0) {
                    photoCount++
                    n = loadResource("${name}_n.jpg")
                    e = loadResource("${name}_e.jpg")
                }
            }
            if (d == 0) d = GlUtil.upload(gl, Tex.generate(t), pixelated = false, repeat = t < Tex.GLOW)
            diffuse[t] = d
            normal[t] = if (n != 0) n else flatNormal
            emissive[t] = if (e != 0) e else black
        }
        setSpec(Tex.TECH, 48f, 0.9f); setSpec(Tex.ROCK, 10f, 0.35f); setSpec(Tex.COMPUTER, 60f, 1f)
        setSpec(Tex.PIPES, 40f, 1f); setSpec(Tex.HAZARD, 36f, 0.7f); setSpec(Tex.FLESH, 28f, 1.2f)
        setSpec(Tex.CRATE, 24f, 0.5f); setSpec(Tex.CRATE_TOP, 24f, 0.5f); setSpec(Tex.EXIT, 60f, 0.9f)
        for (t in Tex.DOOR..Tex.DOOR_YELLOW) setSpec(t, 36f, 0.8f)
        setSpec(Tex.FLOOR_TILE, 18f, 0.6f); setSpec(Tex.FLOOR_GRATE, 30f, 0.9f); setSpec(Tex.FLOOR_PLATE, 40f, 1f)
        setSpec(Tex.STEP, 36f, 0.7f); setSpec(Tex.CEIL, 10f, 0.3f); setSpec(Tex.CEIL_LIGHT, 10f, 0.3f)
        setSpec(Tex.LAVA, 12f, 0.5f); setSpec(Tex.GROUND, 8f, 0.3f); setSpec(Tex.FLOOR_FLESH, 24f, 1f)
        setSpec(Tex.WHITE, 24f, 0.5f); setSpec(Tex.SKIN, 32f, 1.3f); setSpec(Tex.METAL, 64f, 1.4f)
        rim[Tex.SKIN] = 0.9f; rim[Tex.FLESH] = 0.6f; rim[Tex.METAL] = 0.25f
        setSpec(Tex.ZSKIN, 26f, 1.1f); setSpec(Tex.CLOTH, 8f, 0.35f)
        rim[Tex.ZSKIN] = 0.75f; rim[Tex.CLOTH] = 0.2f
    }

    private fun setSpec(t: Int, p: Float, s: Float) { specPow[t] = p; specStr[t] = s }
}
