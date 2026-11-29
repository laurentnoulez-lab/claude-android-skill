package io.quarantaine.gfx

import io.quarantaine.game.Enemies
import io.quarantaine.game.Projectile
import io.quarantaine.game.World
import io.quarantaine.math.Mat4
import io.quarantaine.platform.GL
import io.quarantaine.platform.Gl
import io.quarantaine.platform.Host
import io.quarantaine.world.Level
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Caméra libre (menus) ou caméra du joueur. */
class Camera {
    var x = 0f; var y = 0f; var z = 0f
    var yaw = 0f; var pitch = 0f
}

class Renderer(private val gl: Gl, private val host: Host? = null) {
    private lateinit var worldProg: Program
    private lateinit var fxProg: Program
    private lateinit var skyProg: Program
    lateinit var hudProg: Program
    lateinit var mats: Materials
    lateinit var stream: StreamBuffer
    private lateinit var post: PostFx
    private var skyVbo = 0
    private var whiteTex = 0

    private class GpuChunk(val tex: Int, val vbo: Int, val ibo: Int, val count: Int)
    private val gpuChunks = ArrayList<GpuChunk>()
    private var meshLevel: Level? = null
    private var cpuChunks: List<MeshChunk> = emptyList()
    private val shafts = ArrayList<FloatArray>()

    private val dyn = DynBatch()
    private val vm = DynBatch()
    private val fx = FxBatch()
    private val smokeFx = FxBatch()
    private val holeFx = FxBatch()
    private val stainFx = FxBatch()
    private val shaftFx = FxBatch()
    private val shadowFx = FxBatch()
    /** Multiplicateur de la lumière précalculée (coupure de courant : rouge de secours). */
    private val bake = floatArrayOf(1f, 1f, 1f)
    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val lp = FloatArray(16)
    private val lc = FloatArray(12)
    private var exposure = 1f

    var width = 1
    var height = 1
    /** Post-traitement actif (halo, courbe de tons). */
    var postEnabled = true

    /** (Re)création de toutes les ressources GL (au démarrage et après perte de contexte). */
    fun init() {
        worldProg = Program(gl, Shaders.WORLD_VS, Shaders.WORLD_FS, Shaders.WORLD_ATTRIBS)
        fxProg = Program(gl, Shaders.FX_VS, Shaders.FX_FS, arrayOf("a_pos", "a_uv", "a_col"))
        skyProg = Program(gl, Shaders.SKY_VS, Shaders.SKY_FS, arrayOf("a_pos"))
        hudProg = Program(gl, Shaders.HUD_VS, Shaders.HUD_FS, arrayOf("a_pos", "a_uv", "a_col"))
        gl.activeTexture(0)
        mats = Materials(gl, host).also { it.init() }
        whiteTex = GlUtil.upload(gl, Img(4, 4).apply { fill(1f, 1f, 1f) }, pixelated = true, repeat = false, mipmaps = false)
        stream = StreamBuffer(gl)
        post = PostFx(gl).also { it.init() }
        skyVbo = gl.genBuffer()
        val fb = GlUtil.floatBuffer(12)
        fb.put(floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f)); fb.flip()
        gl.bindBuffer(GL.ARRAY_BUFFER, skyVbo)
        gl.bufferData(GL.ARRAY_BUFFER, fb, GL.STATIC_DRAW)
        gpuChunks.clear()
        if (cpuChunks.isNotEmpty()) uploadChunks()
    }

    /** Construit (CPU) puis envoie (GPU) le maillage du niveau. */
    fun setLevel(level: Level) {
        if (meshLevel === level) return
        meshLevel = level
        cpuChunks = WorldMesh(level).build()
        uploadChunks()
        // Faisceaux lumineux sous les plafonniers
        shafts.clear()
        for (cy in 0 until level.h) for (cx in 0 until level.w) {
            val c = level.cell(cx, cy)!!
            if (c.ch == ';' && !c.sky) shafts.add(floatArrayOf(cx + 0.5f, cy + 0.5f, c.ceil - 0.02f, c.floor))
        }
    }

    private fun uploadChunks() {
        gpuChunks.clear()
        for (c in cpuChunks) {
            val vbo = gl.genBuffer()
            val fb = GlUtil.floatBuffer(c.verts.size)
            fb.put(c.verts); fb.flip()
            gl.bindBuffer(GL.ARRAY_BUFFER, vbo)
            gl.bufferData(GL.ARRAY_BUFFER, fb, GL.STATIC_DRAW)
            val ibo = gl.genBuffer()
            val sb = GlUtil.shortBuffer(c.indices.size)
            sb.put(c.indices); sb.flip()
            gl.bindBuffer(GL.ELEMENT_ARRAY_BUFFER, ibo)
            gl.bufferDataShort(GL.ELEMENT_ARRAY_BUFFER, sb, GL.STATIC_DRAW)
            gpuChunks.add(GpuChunk(c.tex, vbo, ibo, c.indices.size))
        }
        gl.bindBuffer(GL.ELEMENT_ARRAY_BUFFER, 0)
    }

    /** Lie les 3 textures et les paramètres spéculaires d'un matériau. */
    private fun material(t: Int, emissiveGain: Float = 1.8f) {
        gl.activeTexture(2); gl.bindTexture(mats.emissive[t])
        gl.activeTexture(1); gl.bindTexture(mats.normal[t])
        gl.activeTexture(0); gl.bindTexture(mats.diffuse[t])
        gl.uniform1f(worldProg.u("u_specPow"), mats.specPow[t])
        gl.uniform1f(worldProg.u("u_specStr"), mats.specStr[t])
        gl.uniform1f(worldProg.u("u_emiGain"), emissiveGain)
        gl.uniform1f(worldProg.u("u_rim"), mats.rim[t])
    }

    private val dynMaterial: (Int) -> Unit = { t -> material(t) }

    /** Dessine la scène 3D vue depuis [cam]. */
    fun render(world: World, cam: Camera, time: Float, drawWeapon: Boolean) {
        val level = world.level
        setLevel(level)
        val def = level.def
        val usePost = postEnabled
        if (usePost) post.ensure(width, height)
        val withPost = usePost && post.ok
        exposure = if (withPost) 0.5f else 1f
        if (world.blackout) {
            val t = world.blackoutTime
            val flicker = if (t < 1.2f) (if (sin(t * 47f) > 0.2f) 0.6f else 0.05f) else 1f
            val pulse = 0.5f + 0.5f * sin(t * 3.2f)
            bake[0] = (0.2f + 0.22f * pulse) * flicker; bake[1] = 0.05f * flicker; bake[2] = 0.05f * flicker
        } else { bake[0] = 1f; bake[1] = 1f; bake[2] = 1f }
        if (withPost) post.begin()
        gl.viewport(0, 0, width, height)
        gl.clearColor(def.fog[0] * exposure, def.fog[1] * exposure, def.fog[2] * exposure, 1f)
        gl.clear(GL.COLOR_BUFFER_BIT or GL.DEPTH_BUFFER_BIT)

        val aspect = width.toFloat() / height
        val vfov = (2f * atan(tan(Math.toRadians(50.0).toFloat()) / aspect)).coerceIn(0.96f, 1.4f)
        Mat4.perspective(proj, vfov, aspect, 0.04f, 90f)
        val cp = cos(cam.pitch)
        val fx0 = cos(cam.yaw) * cp; val fy0 = sin(cam.yaw) * cp; val fz0 = sin(cam.pitch)
        var rx = fy0; var ry = -fx0
        val rl = sqrt(rx * rx + ry * ry).coerceAtLeast(1e-4f); rx /= rl; ry /= rl
        val ux = ry * fz0; val uy = -rx * fz0; val uz = rx * fy0 - ry * fx0
        Mat4.lookDir(view, cam.x, cam.y, cam.z, fx0, fy0, fz0, 0f, 0f, 1f)
        Mat4.mul(vp, proj, view)

        // Ciel
        if (level.hasSky) {
            gl.disable(GL.DEPTH_TEST)
            gl.depthMask(false)
            skyProg.use()
            gl.uniform3f(skyProg.u("u_fwd"), fx0, fy0, fz0)
            gl.uniform3f(skyProg.u("u_right"), rx, ry, 0f)
            gl.uniform3f(skyProg.u("u_up"), ux, uy, uz)
            val ty = tan(vfov / 2f)
            gl.uniform2f(skyProg.u("u_tan"), ty * aspect, ty)
            gl.uniform1f(skyProg.u("u_time"), time)
            gl.uniform1f(skyProg.u("u_exposure"), exposure)
            gl.bindBuffer(GL.ARRAY_BUFFER, skyVbo)
            Attribs.enable(gl, 1)
            gl.vertexAttribPointer(0, 2, 8, 0)
            gl.drawArrays(GL.TRIANGLES, 0, 6)
            gl.depthMask(true)
        }

        // Décor statique
        Attribs.enable(gl, 6)
        pickLights(world, cam)
        worldProg.use()
        setWorldUniforms(vp, cam, def.fog, def.fogDensity)
        gl.enable(GL.DEPTH_TEST)
        gl.depthFunc(GL.LEQUAL)
        gl.enable(GL.CULL_FACE)
        gl.cullFace(GL.BACK)
        val uScroll = worldProg.u("u_scroll")
        for (c in gpuChunks) {
            if (c.tex == Tex.LAVA) gl.uniform2f(uScroll, time * 0.03f, sin(time * 0.4f) * 0.05f)
            material(c.tex, if (c.tex == Tex.LAVA) 1.6f + 0.25f * sin(time * 2.3f) else 1.8f)
            gl.bindBuffer(GL.ARRAY_BUFFER, c.vbo)
            gl.bindBuffer(GL.ELEMENT_ARRAY_BUFFER, c.ibo)
            Attribs.world(gl)
            gl.drawElementsShort(GL.TRIANGLES, c.count, 0)
            if (c.tex == Tex.LAVA) gl.uniform2f(uScroll, 0f, 0f)
        }
        gl.bindBuffer(GL.ELEMENT_ARRAY_BUFFER, 0)
        gl.disable(GL.CULL_FACE)

        // Objets dynamiques
        dyn.clear(); fx.clear(); smokeFx.clear(); holeFx.clear(); stainFx.clear(); shaftFx.clear(); shadowFx.clear()
        for (b in arrayOf(fx, smokeFx)) { b.rx = rx; b.ry = ry; b.rz = 0f; b.ux = ux; b.uy = uy; b.uz = uz }
        buildDynamic(world, cam, time, fx0, fy0)
        dyn.draw(gl, stream, dynMaterial)

        // Effets transparents : impacts, taches, fumée (mélange alpha), puis lumières (additif)
        Attribs.enable(gl, 3)
        gl.enable(GL.BLEND)
        gl.depthMask(false)
        fxProg.use()
        gl.uniformMatrix4fv(fxProg.u("u_mvp"), vp)
        gl.uniform3f(fxProg.u("u_cam"), cam.x, cam.y, cam.z)
        gl.uniform1f(fxProg.u("u_fogd"), def.fogDensity)
        gl.uniform1i(fxProg.u("u_tex"), 0)
        gl.uniform1f(fxProg.u("u_exposure"), exposure)
        gl.uniform1f(fxProg.u("u_alphaFog"), 1f)
        gl.activeTexture(0)
        gl.blendFunc(GL.SRC_ALPHA, GL.ONE_MINUS_SRC_ALPHA)
        gl.bindTexture(mats.diffuse[Tex.SHADOW]); shadowFx.draw(gl, stream)
        gl.bindTexture(mats.diffuse[Tex.DECAL_SCORCH]); stainFx.draw(gl, stream)
        gl.bindTexture(mats.diffuse[Tex.DECAL_HOLE]); holeFx.draw(gl, stream)
        gl.bindTexture(mats.diffuse[Tex.SMOKE]); smokeFx.draw(gl, stream)
        gl.uniform1f(fxProg.u("u_alphaFog"), 0f)
        gl.blendFunc(GL.SRC_ALPHA, GL.ONE)
        gl.bindTexture(whiteTex); shaftFx.draw(gl, stream)
        gl.bindTexture(mats.diffuse[Tex.GLOW]); fx.draw(gl, stream)
        gl.depthMask(true)
        gl.disable(GL.BLEND)

        // Arme en vue subjective
        if (drawWeapon) {
            gl.clear(GL.DEPTH_BUFFER_BIT)
            Attribs.enable(gl, 6)
            Mat4.perspective(proj, 1.15f, aspect, 0.01f, 4f)
            Mat4.mul(vp, proj, view)
            worldProg.use()
            // Lumières dynamiques atténuées sur l'arme (évite la surexposition par le flash du tir)
            for (i in lc.indices) lc[i] *= 0.35f
            setWorldUniforms(vp, cam, def.fog, def.fogDensity)
            vm.clear()
            val p = world.player
            val c = level.cellAt(p.x, p.y)
            vm.setLight(0f, 0f, 0f, c?.ldx ?: 0.2f, c?.ldy ?: 0.1f, c?.ldz ?: 0.6f)
            val amb = if (world.blackout) 0.06f else 0.22f
            val lr = (c?.lr ?: 0.5f) * 0.85f * bake[0] + amb; val lg = (c?.lg ?: 0.5f) * 0.85f * bake[1] + amb; val lb = (c?.lb ?: 0.5f) * 0.85f * bake[2] + amb
            Models.viewWeapon(vm, p, time, fx0, fy0, fz0, rx, ry, 0f, ux, uy, uz, cam.x, cam.y, cam.z, lr, lg, lb)
            vm.draw(gl, stream, dynMaterial)
        }

        if (withPost) post.end(time, 0.9f)
        gl.activeTexture(0)
    }

    private fun setWorldUniforms(m: FloatArray, cam: Camera, fog: FloatArray, fogd: Float) {
        gl.uniformMatrix4fv(worldProg.u("u_mvp"), m)
        gl.uniform3f(worldProg.u("u_cam"), cam.x, cam.y, cam.z)
        gl.uniform3f(worldProg.u("u_fog"), fog[0], fog[1], fog[2])
        gl.uniform1f(worldProg.u("u_fogd"), fogd)
        gl.uniform2f(worldProg.u("u_scroll"), 0f, 0f)
        gl.uniform1i(worldProg.u("u_tex"), 0)
        gl.uniform1i(worldProg.u("u_nrmTex"), 1)
        gl.uniform1i(worldProg.u("u_emiTex"), 2)
        gl.uniform1f(worldProg.u("u_exposure"), exposure)
        gl.uniform3f(worldProg.u("u_bake"), bake[0], bake[1], bake[2])
        gl.uniform1f(worldProg.u("u_rim"), 0f)
        gl.uniform4fv(worldProg.u("u_lp[0]"), 4, lp)
        gl.uniform3fv(worldProg.u("u_lc[0]"), 4, lc)
    }

    private val candX = FloatArray(64); private val candY = FloatArray(64); private val candZ = FloatArray(64)
    private val candR = FloatArray(64); private val candCr = FloatArray(64); private val candCg = FloatArray(64); private val candCb = FloatArray(64)
    private val candS = FloatArray(64)
    private var candN = 0

    private fun addLight(cam: Camera, x: Float, y: Float, z: Float, r: Float, cr: Float, cg: Float, cb: Float) {
        if (candN >= 64) return
        val n = candN
        val dx = x - cam.x; val dy = y - cam.y; val dz = z - cam.z
        candX[n] = x; candY[n] = y; candZ[n] = z; candR[n] = r; candCr[n] = cr; candCg[n] = cg; candCb[n] = cb
        candS[n] = (cr + cg + cb) * r / (1f + (dx * dx + dy * dy + dz * dz) / 16f)
        candN++
    }

    /** Sélection des 4 lumières dynamiques les plus influentes. */
    private fun pickLights(world: World, cam: Camera) {
        candN = 0
        for (l in world.lights) {
            val k = (l.life / l.maxLife).coerceIn(0f, 1f)
            addLight(cam, l.x, l.y, l.z, l.radius, l.r * k, l.g * k, l.b * k)
        }
        if (world.blackout && !world.player.dead) {
            val p = world.player
            val cp = cos(p.pitch)
            addLight(cam, p.x + cos(p.yaw) * cp * 1.6f, p.y + sin(p.yaw) * cp * 1.6f, p.eyeZ + sin(p.pitch) * 1.6f, 6.5f, 0.95f, 0.92f, 0.82f)
            candS[candN - 1] = 1e6f
        }
        for (p in world.projectiles) when (p.kind) {
            Projectile.ROCKET, Projectile.BOSS_ROCKET -> addLight(cam, p.x, p.y, p.z, 3.5f, 1.4f, 0.7f, 0.25f)
            Projectile.ANNIHIL -> addLight(cam, p.x, p.y, p.z, 6f, 0.5f, 1.6f, 0.6f)
            Projectile.ACID -> addLight(cam, p.x, p.y, p.z, 2.2f, 0.35f, 0.9f, 0.1f)
            Projectile.PLASMA -> addLight(cam, p.x, p.y, p.z, 2.8f, 1.2f, 0.3f, 0.25f)
        }
        for (i in 0 until 4) {
            var best = -1; var bs = 0f
            for (j in 0 until candN) if (candS[j] > bs) { bs = candS[j]; best = j }
            if (best >= 0) {
                lp[i * 4] = candX[best]; lp[i * 4 + 1] = candY[best]; lp[i * 4 + 2] = candZ[best]; lp[i * 4 + 3] = candR[best]
                lc[i * 3] = candCr[best]; lc[i * 3 + 1] = candCg[best]; lc[i * 3 + 2] = candCb[best]
                candS[best] = -1f
            } else {
                lp[i * 4] = 0f; lp[i * 4 + 1] = 0f; lp[i * 4 + 2] = -100f; lp[i * 4 + 3] = 1f
                lc[i * 3] = 0f; lc[i * 3 + 1] = 0f; lc[i * 3 + 2] = 0f
            }
        }
    }

    private fun visible(cam: Camera, x: Float, y: Float, fx: Float, fy: Float, maxD: Float): Boolean {
        val dx = x - cam.x; val dy = y - cam.y
        val d2 = dx * dx + dy * dy
        if (d2 > maxD * maxD) return false
        if (d2 < 4f) return true
        return (dx * fx + dy * fy) > -0.2f * sqrt(d2)
    }

    private fun light(b: DynBatch, level: Level, x: Float, y: Float, boost: Float = 1f, add: Float = 0f) {
        val c = level.cellAt(x, y)
        if (c == null) { b.setLight(0.5f, 0.5f, 0.5f); return }
        b.setLight(c.lr * bake[0] * boost + add, c.lg * bake[1] * boost + add, c.lb * bake[2] * boost + add, c.ldx, c.ldy, c.ldz)
    }

    private fun buildDynamic(world: World, cam: Camera, time: Float, fx0: Float, fy0: Float) {
        val level = world.level
        val fl = sqrt(fx0 * fx0 + fy0 * fy0).coerceAtLeast(1e-3f)
        val dirX = fx0 / fl; val dirY = fy0 / fl
        for (d in level.doors) {
            if (!visible(cam, d.cx + 0.5f, d.cy + 0.5f, dirX, dirY, 50f)) continue
            val c = level.cell(d.cx, d.cy)!!
            dyn.setLight(c.lr * bake[0], c.lg * bake[1], c.lb * bake[2], c.ldx, c.ldy, c.ldz)
            Models.door(dyn, d, d.tex, dyn.lr, dyn.lg, dyn.lb)
        }
        for (l in level.lifts) {
            if (!visible(cam, l.cx + 0.5f, l.cy + 0.5f, dirX, dirY, 50f)) continue
            light(dyn, level, l.cx + 0.5f, l.cy + 0.5f)
            Models.lift(dyn, l)
        }
        for (e in world.enemies) {
            if (!visible(cam, e.x, e.y, dirX, dirY, 45f)) continue
            light(dyn, level, e.x, e.y)
            val ed = (e.x - cam.x) * (e.x - cam.x) + (e.y - cam.y) * (e.y - cam.y)
            if (e.alive || e.type.id == Enemies.BARREL) {
                val fz = level.cellAt(e.x, e.y)?.floor ?: e.z
                val hAbove = (e.z - fz).coerceAtLeast(0f)
                val sa = (0.7f - hAbove * 0.35f).coerceIn(0.15f, 0.7f)
                shadowFx.decal(e.x, e.y, fz + 0.004f, 0f, 0f, 1f, e.type.radius * (1.5f + hAbove * 0.4f), 0f, 0f, 0f, 0f, sa)
            }
            dyn.lod = if (ed < 36f) 10 else if (ed < 196f) 8 else 6
            Models.enemy(dyn, e, time, dyn.lr, dyn.lg, dyn.lb)
            dyn.lod = 10
            if (e.alive) when (e.type.id) {
                Enemies.DRONE -> fx.sprite(e.x, e.y, e.z - 0.02f, 0.16f, 0.3f, 0.6f, 1f, 0.9f)
                Enemies.BOSS -> fx.sprite(e.x + cos(e.yaw) * 0.55f, e.y + sin(e.yaw) * 0.55f, e.z + 1.55f, 0.55f + 0.1f * sin(time * 6f), 0.5f, 1f, 0.3f, 0.7f)
                Enemies.SPITTER -> if (e.state == 2) fx.sprite(e.x + cos(e.yaw) * 0.2f, e.y + sin(e.yaw) * 0.2f, e.z + 0.54f, 0.14f, 0.4f, 1f, 0.2f, 0.9f)
            }
        }
        for (pr in world.props) {
            if (!visible(cam, pr.x, pr.y, dirX, dirY, 50f)) continue
            light(dyn, level, pr.x, pr.y)
            Models.lightPillar(dyn, pr.x, pr.y, pr.z, time, dyn.lr, dyn.lg, dyn.lb)
            shadowFx.decal(pr.x, pr.y, pr.z + 0.004f, 0f, 0f, 1f, 0.45f, 0f, 0f, 0f, 0f, 0.5f)
            fx.sprite(pr.x, pr.y, pr.z + 1.0f, 0.55f, 0.2f, 0.5f, 0.6f, 0.4f)
        }
        for (p in world.pickups) {
            if (p.taken || !visible(cam, p.x, p.y, dirX, dirY, 35f)) continue
            light(dyn, level, p.x, p.y, 1.15f, 0.12f)
            Models.pickup(dyn, p, time, dyn.lr, dyn.lg, dyn.lb)
            shadowFx.decal(p.x, p.y, p.z + 0.004f, 0f, 0f, 1f, 0.16f, 0f, 0f, 0f, 0f, 0.45f)
            when (p.ch) {
                'r' -> fx.sprite(p.x, p.y, p.z + 0.25f, 0.3f, 1f, 0.2f, 0.1f, 0.6f)
                'u' -> fx.sprite(p.x, p.y, p.z + 0.25f, 0.3f, 0.2f, 0.4f, 1f, 0.6f)
                'y' -> fx.sprite(p.x, p.y, p.z + 0.25f, 0.3f, 1f, 0.85f, 0.1f, 0.6f)
                'U' -> fx.sprite(p.x, p.y, p.z + 0.25f, 0.45f, 0.3f, 1f, 0.4f, 0.5f)
            }
        }
        dyn.setLight(1f, 1f, 1f)
        for (p in world.projectiles) {
            Models.projectile(dyn, p, time)
            when (p.kind) {
                Projectile.ROCKET, Projectile.BOSS_ROCKET -> fx.sprite(p.x - p.vx * 0.012f, p.y - p.vy * 0.012f, p.z - p.vz * 0.012f, 0.22f, 1f, 0.6f, 0.2f, 1f)
                Projectile.ANNIHIL -> fx.sprite(p.x, p.y, p.z, 0.8f, 0.4f, 1f, 0.5f, 0.9f)
                Projectile.ACID -> fx.sprite(p.x, p.y, p.z, 0.25f, 0.4f, 1f, 0.2f, 0.8f)
                Projectile.PLASMA -> fx.sprite(p.x, p.y, p.z, 0.28f, 1f, 0.3f, 0.25f, 0.9f)
            }
        }
        val d = world.debris
        for (i in 0 until d.count) {
            light(dyn, level, d.x[i], d.y[i])
            Models.debrisCube(dyn, d.x[i], d.y[i], d.z[i], d.size[i], d.rot[i], d.r[i], d.g[i], d.b[i])
        }
        val g = world.glows
        for (i in 0 until g.count) {
            val a = (g.life[i] / g.maxLife[i]).coerceIn(0f, 1f)
            fx.sprite(g.x[i], g.y[i], g.z[i], g.size[i], g.r[i], g.g[i], g.b[i], a)
        }
        // Fumée éclairée par la cellule
        val s = world.smoke
        for (i in 0 until s.count) {
            val c = level.cellAt(s.x[i], s.y[i])
            val k = (s.life[i] / s.maxLife[i]).coerceIn(0f, 1f)
            val a = (if (k > 0.85f) (1f - k) / 0.15f else k) * 0.55f
            val l = (c?.let { (it.lr + it.lg + it.lb) / 3f } ?: 0.5f) * 0.9f + 0.15f
            smokeFx.sprite(s.x[i], s.y[i], s.z[i], s.size[i], s.r[i] * l, s.g[i] * l, s.b[i] * l, a)
        }
        // Impacts persistants
        for (dc in world.decals) {
            if (!visible(cam, dc.x, dc.y, dirX, dirY, 30f)) continue
            val target = if (dc.kind == 0) holeFx else stainFx
            val c = level.cellAt(dc.x + dc.nx * 0.1f, dc.y + dc.ny * 0.1f)
            val l = if (dc.kind == 2) (c?.let { (it.lr + it.lg + it.lb) / 3f } ?: 0.5f) + 0.1f else 1f
            val fade = (dc.life / 2f).coerceIn(0f, 1f)
            target.decal(dc.x, dc.y, dc.z, dc.nx, dc.ny, dc.nz, dc.size, dc.rot, dc.r * l, dc.g * l, dc.b * l, fade)
        }
        for (t in world.tracers) {
            val a = (t.life / 0.07f).coerceIn(0f, 1f)
            fx.beam(t.x0, t.y0, t.z0, t.x1, t.y1, t.z1, 0.012f, cam.x, cam.y, cam.z, t.r, t.g, t.b, a)
        }
        // Faisceaux lumineux des plafonniers et poussière en suspension
        if (!world.blackout) for (sh in shafts) {
            if (!visible(cam, sh[0], sh[1], dirX, dirY, 22f)) continue
            shaftFx.shaft(sh[0], sh[1], sh[2], sh[3], 0.36f, 0.85f, 0.75f, 0.82f, 1f, 0.07f)
            val dx = sh[0] - cam.x; val dy = sh[1] - cam.y
            if (dx * dx + dy * dy < 100f) for (k in 0 until 7) {
                val ph = k * 1.7f + sh[0] * 3.1f + sh[1] * 1.3f
                val mx = sh[0] + sin(time * 0.21f + ph) * 0.45f
                val my = sh[1] + cos(time * 0.17f + ph * 1.3f) * 0.45f
                val mz = sh[3] + 0.3f + ((time * 0.05f + ph * 0.37f) % 1f) * (sh[2] - sh[3] - 0.4f)
                fx.sprite(mx, my, mz, 0.012f, 0.9f, 0.92f, 1f, 0.5f)
            }
        }
        val p = world.player
        if (p.flash > 0f) {
            val cp = cos(p.pitch)
            fx.sprite(cam.x + cos(p.yaw) * cp * 0.8f + sin(p.yaw) * 0.12f, cam.y + sin(p.yaw) * cp * 0.8f - cos(p.yaw) * 0.12f, cam.z + sin(p.pitch) * 0.8f - 0.12f, 0.18f, 1f, 0.8f, 0.4f, 1f)
        }
    }
}
