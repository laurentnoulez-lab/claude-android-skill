package io.quarantaine.gfx

import io.quarantaine.game.Enemies
import io.quarantaine.game.Enemy
import io.quarantaine.game.Pickup
import io.quarantaine.game.Player
import io.quarantaine.game.Projectile
import io.quarantaine.game.Weapons
import io.quarantaine.world.Door
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Modèles low-poly construits par code (repère local : x = avant, y = gauche, z = haut). */
object Models {
    private val SIDES = intArrayOf(-1, 1)
    private val FLASH_GREEN = floatArrayOf(0.5f, 1f, 0.6f)
    private val FLASH_YELLOW = floatArrayOf(1f, 0.85f, 0.4f)

    // ------------------------------------------------------------------ ennemis

    fun enemy(b: DynBatch, e: Enemy, time: Float, lr: Float, lg: Float, lb: Float) {
        val flash = if (e.hitFlash > 0f) 1.6f else 1f
        b.setColor(lr * flash, lg * flash, lb * flash)
        val m = b.xf
        m.reset()
        m.translate(e.x, e.y, e.z)
        m.rotZ(e.yaw)
        if (!e.alive && e.type.id != Enemies.BARREL) {
            val f = min(1f, e.deathTime * 3.2f)
            if (e.type.id == Enemies.DRONE) {
                // Le drone tombe au sol puis reste en épave
                m.translate(0f, 0f, -min(e.z - floorOf(e), e.deathTime * e.deathTime * 6f))
                m.rotX(f * 0.9f)
            } else if (e.type.id == Enemies.BOSS) {
                m.translate(0f, 0f, -f * 0.9f)
                m.rotY(-f * 0.5f)
            }
        }
        // Recul à l'impact et respiration
        if (e.alive && e.hitFlash > 0f) m.rotY(-0.3f * (e.hitFlash / 0.12f))
        if (e.alive && e.type.id != Enemies.DRONE && e.type.id != Enemies.BARREL) {
            val br = 1f + 0.015f * sin(time * 2.2f + e.x * 3f)
            m.scale(1f, 1f, br)
        }
        val walk = sin(e.walkPhase)
        val attacking = e.state == Enemy.WINDUP
        when (e.type.id) {
            Enemies.MINER, Enemies.CRAWLER, Enemies.SPITTER, Enemies.BRUTE -> zombie(b, e, time)
            Enemies.DRONE -> drone(b, time + e.x, e.alive, attacking)
            Enemies.BOSS -> boss(b, walk, attacking, time, e)
            Enemies.BARREL -> barrel(b, e.alive)
        }
    }

    private fun floorOf(e: Enemy) = e.z - 0.9f

    // ------------------------------------------------------------------ zombies humanoïdes

    /** Pose articulée (angles en radians, distances en mètres avant mise à l'échelle). */
    private class ZPose {
        var lean = 0.15f; var sway = 0f; var headTilt = 0f; var headRoll = 0f; var jaw = 0.2f
        var hipL = 0f; var hipR = 0f; var kneeL = 0.1f; var kneeR = 0.1f
        var shL = -1.2f; var shR = -1.2f; var sideL = 0.15f; var sideR = 0.15f
        var elbowL = 0.3f; var elbowR = 0.3f
        var pelvisZ = 0.95f
        fun reset() {
            lean = 0.15f; sway = 0f; headTilt = 0f; headRoll = 0f; jaw = 0.2f
            hipL = 0f; hipR = 0f; kneeL = 0.1f; kneeR = 0.1f
            shL = -1.2f; shR = -1.2f; sideL = 0.15f; sideR = 0.15f; elbowL = -0.2f; elbowR = -0.15f; pelvisZ = 0.95f
        }
    }

    private val pose = ZPose()
    private val BONE = floatArrayOf(0.86f, 0.82f, 0.72f)
    private val GORE = floatArrayOf(0.42f, 0.03f, 0.03f)
    private val DARK = floatArrayOf(0.05f, 0.02f, 0.02f)
    private val ORANGE_SUIT = floatArrayOf(1.05f, 0.5f, 0.14f)
    private val GREY_PANTS = floatArrayOf(0.42f, 0.44f, 0.48f)
    private val HAT = floatArrayOf(0.95f, 0.78f, 0.12f)

    private fun part(b: DynBatch, x: Float, y: Float, z: Float, rx: Float, ry: Float, rz: Float, c: FloatArray, k: Float, tex: Int) =
        b.ellipsoid(x, y, z, rx, ry, rz, c[0] * k, c[1] * k, c[2] * k, tex)

    /**
     * Zombie humanoïde construit en mètres (1,80 m), mis à l'échelle de l'ennemi.
     * Variantes : mineur armé, rampant cul-de-jatte, gonflé (ventre acide), colosse mutant.
     */
    private fun zombie(b: DynBatch, e: Enemy, time: Float) {
        val m = b.xf
        val id = e.type.id
        val detail = if (b.lod >= 10) 2 else if (b.lod >= 8) 1 else 0
        val seed = e.x * 1.3f + e.y * 0.7f
        val ph = e.walkPhase
        val p = pose
        p.reset()
        val skin = when (id) {
            Enemies.BRUTE -> floatArrayOf(0.85f, 0.62f, 0.56f)
            Enemies.SPITTER -> floatArrayOf(0.8f, 0.92f, 0.66f)
            else -> floatArrayOf(0.95f, 0.95f, 0.88f)
        }
        // Démarche titubante et boiteuse, bras tendus, tête ballante
        p.sway = sin(ph) * 0.07f
        p.headTilt = 0.22f + sin(time * 0.9f + seed) * 0.12f
        p.headRoll = sin(time * 0.6f + seed) * 0.16f
        p.jaw = 0.12f + 0.1f * max(0f, sin(time * 3.1f + seed))
        p.hipL = -sin(ph) * 0.45f; p.hipR = sin(ph) * 0.3f
        p.kneeL = 0.15f + max(0f, sin(ph + 1.2f)) * 0.7f; p.kneeR = 0.15f + max(0f, -sin(ph + 1.2f)) * 0.45f
        p.shL = -1.25f + sin(ph) * 0.14f; p.shR = -1.1f - sin(ph) * 0.14f
        when (e.state) {
            Enemy.WINDUP -> {
                val k = (e.stateTime / e.type.windup).coerceIn(0f, 1f)
                p.shL = -2.4f + k * 1.6f; p.shR = -2.3f + k * 1.6f; p.lean = 0.35f; p.jaw = 0.55f; p.elbowL = 0.5f; p.elbowR = 0.5f
            }
            Enemy.PAIN -> { p.headTilt = -0.45f; p.lean = -0.1f; p.jaw = 0.5f }
            Enemy.CHARGE -> { p.lean = 0.55f; p.shL = -0.4f; p.shR = -0.4f; p.jaw = 0.6f }
        }
        if (id == Enemies.MINER && e.alive && e.state != Enemy.WINDUP) { p.shR = -0.9f; p.shL = -0.75f; p.elbowR = -0.7f; p.elbowL = -0.9f; p.sideL = -0.3f; p.sideR = 0.1f }
        // Mort : les genoux cèdent puis le corps bascule
        var fall = 0f
        if (!e.alive) {
            val f = min(1f, e.deathTime * 2.2f)
            p.kneeL = 0.2f + 1.3f * min(1f, f * 2f); p.kneeR = p.kneeL * 0.8f
            p.pelvisZ = 0.95f - 0.35f * min(1f, f * 2f)
            p.shL = -0.3f; p.shR = 0.2f; p.headTilt = 0.6f; p.jaw = 0.6f
            fall = smooth(((f - 0.35f) / 0.65f).coerceIn(0f, 1f))
        }
        val sc = e.type.height / 1.8f
        m.push()
        when (id) {
            Enemies.BRUTE -> { m.scale(sc * 1.25f, sc * 1.4f, sc); p.lean += 0.3f }
            Enemies.SPITTER -> m.scale(sc * 1.05f, sc * 1.1f, sc)
            Enemies.CRAWLER -> m.scale(0.36f, 0.36f, 0.36f)
            else -> m.scale(sc, sc, sc)
        }
        if (fall > 0f) { m.rotY(fall * 1.5f); m.translate(0f, 0f, -fall * 0.2f) }
        if (id == Enemies.CRAWLER) crawlerBody(b, e, p, skin, detail, time)
        else humanoid(b, e, p, skin, detail, time)
        m.pop()
    }

    private fun smooth(t: Float) = t * t * (3f - 2f * t)

    private fun humanoid(b: DynBatch, e: Enemy, p: ZPose, skin: FloatArray, detail: Int, time: Float) {
        val m = b.xf
        val id = e.type.id
        val miner = id == Enemies.MINER
        val brute = id == Enemies.BRUTE
        val bloat = id == Enemies.SPITTER
        val shirt: FloatArray? = if (miner) ORANGE_SUIT else null
        val pants: FloatArray? = when { miner -> ORANGE_SUIT; brute -> GREY_PANTS; bloat -> GREY_PANTS; else -> null }
        // Jambes
        for (side in SIDES) {
            m.push(); m.translate(0f, side * 0.1f, p.pelvisZ); m.rotY(if (side > 0) p.hipL else p.hipR); m.rotX(side * 0.05f)
            if (pants != null) part(b, 0f, 0f, -0.21f, 0.11f, 0.105f, 0.24f, pants, 0.8f, Tex.CLOTH)
            else part(b, 0f, 0f, -0.21f, 0.105f, 0.1f, 0.24f, skin, 0.9f, Tex.ZSKIN)
            m.translate(0f, 0f, -0.42f); m.rotY(if (side > 0) p.kneeL else p.kneeR)
            if (pants != null && !(brute && side < 0)) part(b, 0f, 0f, -0.2f, 0.085f, 0.08f, 0.23f, pants, 0.75f, Tex.CLOTH)
            else part(b, 0f, 0f, -0.2f, 0.075f, 0.07f, 0.23f, skin, 0.85f, Tex.ZSKIN)
            m.translate(0f, 0f, -0.42f)
            if (miner) b.box(0.05f, 0f, -0.04f, 0.26f, 0.1f, 0.1f, 0.12f, 0.11f, 0.1f, Tex.METAL)
            else part(b, 0.06f, 0f, -0.035f, 0.12f, 0.048f, 0.04f, skin, 0.8f, Tex.ZSKIN)
            m.pop()
        }
        // Tronc articulé depuis le bassin
        m.push(); m.translate(0f, 0f, p.pelvisZ); m.rotX(p.sway); m.rotY(p.lean)
        part(b, 0f, 0f, 0f, 0.12f, 0.17f, 0.11f, pants ?: skin, 0.8f, if (pants != null) Tex.CLOTH else Tex.ZSKIN)
        if (bloat) {
            // Ventre distendu, veines acides luminescentes
            part(b, 0.07f, 0f, 0.2f, 0.27f, 0.27f, 0.25f, skin, 1f, Tex.ZSKIN)
            val pulse = 0.45f + 0.25f * sin(time * 4f + e.x) + if (e.state == Enemy.WINDUP) 0.4f else 0f
            for (k in 0 until if (detail > 0) 7 else 3) {
                val a = k * 0.9f
                b.ellipsoid(0.07f + cos(a) * 0.24f, sin(a) * 0.22f, 0.12f + (k % 3) * 0.07f, 0.035f, 0.035f, 0.03f, 0.35f * pulse, 0.95f * pulse, 0.2f * pulse, emissive = true)
            }
        } else {
            part(b, 0.01f, 0f, 0.16f, 0.11f, 0.15f, 0.12f, shirt ?: skin, 0.9f, if (shirt != null) Tex.CLOTH else Tex.ZSKIN)
        }
        part(b, 0f, 0f, 0.36f, 0.14f, 0.2f, 0.16f, shirt ?: skin, 1f, if (shirt != null) Tex.CLOTH else Tex.ZSKIN)
        if (detail >= 1 && (brute || e.variant == 1 || e.variant == 3)) {
            // Plaie ouverte et côtes apparentes
            part(b, 0.1f, 0.09f, 0.33f, 0.035f, 0.07f, 0.09f, GORE, 1f, Tex.FLESH)
            if (detail == 2) for (k in 0 until 4) part(b, 0.125f, 0.09f, 0.27f + k * 0.04f, 0.012f, 0.06f, 0.01f, BONE, 1f, Tex.WHITE)
        }
        if (brute) {
            for (k in 0 until 4) b.octa(-0.12f, -0.12f + k * 0.08f, 0.42f + (k % 2) * 0.04f, 0.025f, 0.025f, 0.1f, BONE[0], BONE[1], BONE[2])
            part(b, -0.03f, 0f, 0.47f, 0.13f, 0.25f, 0.09f, skin, 0.95f, Tex.ZSKIN)
        }
        for (side in SIDES) part(b, 0f, side * 0.19f, 0.45f, 0.085f, 0.085f, 0.07f, shirt ?: skin, 0.95f, if (shirt != null) Tex.CLOTH else Tex.ZSKIN)
        // Cou et tête
        m.push(); m.translate(0f, 0f, 0.52f); m.rotY(p.headTilt * 0.5f)
        if (e.headless) {
            part(b, 0f, 0f, 0.02f, 0.05f, 0.05f, 0.035f, GORE, 1f, Tex.FLESH)
            part(b, 0f, 0f, 0.05f, 0.015f, 0.015f, 0.03f, BONE, 1f, Tex.WHITE)
        } else {
            part(b, 0f, 0f, 0.03f, 0.045f, 0.045f, 0.06f, skin, 0.9f, Tex.ZSKIN)
            m.translate(0f, 0f, 0.15f); m.rotY(p.headTilt); m.rotX(p.headRoll)
            val hs = if (brute) 0.85f else 1f
            part(b, 0f, 0f, 0f, 0.095f * hs, 0.08f * hs, 0.11f * hs, skin, 1f, Tex.ZSKIN)
            if (detail >= 1) {
                part(b, 0.03f, 0.04f, 0.06f, 0.05f, 0.04f, 0.045f, BONE, 0.95f, Tex.WHITE)
                part(b, 0.072f, 0f, 0.025f, 0.03f, 0.07f, 0.02f, skin, 0.8f, Tex.ZSKIN)
                part(b, 0.095f, 0f, -0.015f, 0.02f, 0.014f, 0.026f, skin, 0.9f, Tex.ZSKIN)
            }
            for (side in SIDES) {
                part(b, 0.078f, side * 0.032f, 0.008f, 0.016f, 0.02f, 0.014f, DARK, 1f, Tex.WHITE)
                b.ellipsoid(0.087f, side * 0.032f, 0.008f, 0.007f, 0.009f, 0.007f, 1f, 0.72f, 0.3f, emissive = true)
            }
            if (miner && e.variant != 2) part(b, 0f, 0f, 0.075f, 0.11f, 0.1f, 0.06f, HAT, 1f, Tex.METAL)
            // Mâchoire pendante et dents
            m.push(); m.translate(0.02f, 0f, -0.06f); m.rotY(p.jaw)
            part(b, 0.045f, 0f, -0.02f, 0.05f, 0.055f, 0.028f, skin, 0.85f, Tex.ZSKIN)
            part(b, 0.06f, 0f, 0.0f, 0.03f, 0.04f, 0.01f, GORE, 0.6f, Tex.FLESH)
            if (detail == 2) for (k in -2..2) b.box(0.085f, k * 0.011f, 0.004f, 0.006f, 0.007f, 0.012f, BONE[0], BONE[1], BONE[2])
            m.pop()
            if (detail == 2) for (k in -2..2) b.box(0.086f, k * 0.011f, -0.05f, 0.006f, 0.007f, 0.012f, BONE[0], BONE[1], BONE[2])
        }
        m.pop()
        // Bras (le droit du colosse est une énorme lame osseuse)
        for (side in SIDES) {
            if (e.armLost == side) {
                part(b, 0f, side * 0.2f, 0.42f, 0.05f, 0.05f, 0.05f, GORE, 1f, Tex.FLESH)
                part(b, 0f, side * 0.22f, 0.4f, 0.015f, 0.015f, 0.04f, BONE, 1f, Tex.WHITE)
                continue
            }
            val mutant = brute && side < 0
            m.push(); m.translate(0f, side * 0.21f, 0.42f)
            m.rotY(if (side > 0) p.shL else p.shR); m.rotX(side * (if (side > 0) p.sideL else p.sideR))
            val sleeve = if (shirt != null) shirt else skin
            val k = if (mutant) 1.7f else 1f
            part(b, 0f, 0f, -0.15f, 0.064f * k, 0.06f * k, 0.16f * k, sleeve, 0.95f, if (shirt != null) Tex.CLOTH else Tex.ZSKIN)
            m.translate(0f, 0f, -0.29f * k); m.rotY(-(if (side > 0) p.elbowL else p.elbowR))
            part(b, 0f, 0f, -0.13f * k, 0.052f * k, 0.048f * k, 0.14f * k, skin, 0.9f, Tex.ZSKIN)
            m.translate(0f, 0f, -0.26f * k)
            if (mutant) {
                b.octa(0f, 0f, -0.22f, 0.04f, 0.03f, 0.25f, BONE[0], BONE[1], BONE[2])
                b.octa(0.04f, 0f, -0.12f, 0.025f, 0.02f, 0.14f, BONE[0], BONE[1], BONE[2])
            } else {
                part(b, 0f, 0f, -0.05f, 0.022f, 0.045f, 0.055f, skin, 0.9f, Tex.ZSKIN)
                if (detail == 2) for (f in 0 until 4) {
                    m.push(); m.translate(0f, (f - 1.5f) * 0.022f, -0.1f); m.rotY(-0.5f)
                    part(b, 0f, 0f, -0.035f, 0.01f, 0.009f, 0.04f, skin, 0.85f, Tex.ZSKIN)
                    m.pop()
                }
            }
            m.pop()
        }
        // Fusil du mineur
        if (miner && e.alive && e.armLost == 0) {
            m.push(); m.translate(0.3f, -0.06f, 0.2f); m.rotY(-p.lean - 0.05f)
            b.box(0.15f, 0f, 0f, 0.55f, 0.05f, 0.09f, 0.3f, 0.31f, 0.33f, Tex.METAL)
            b.cylX(0.42f, 0.72f, 0f, 0.02f, 0.018f, 8, 0.2f, 0.2f, 0.22f)
            b.box(0.05f, 0f, -0.08f, 0.06f, 0.04f, 0.14f, 0.18f, 0.18f, 0.2f, Tex.METAL)
            m.pop()
        }
        m.pop()
    }

    /** Rampant : torse sans jambes qui se traîne sur les bras, entrailles traînantes. */
    private fun crawlerBody(b: DynBatch, e: Enemy, p: ZPose, skin: FloatArray, detail: Int, time: Float) {
        val m = b.xf
        val ph = e.walkPhase * 1.3f
        m.push(); m.translate(-0.2f, 0f, 0.26f); m.rotY(1.35f)
        part(b, 0f, 0f, 0f, 0.1f, 0.16f, 0.1f, GORE, 0.9f, Tex.FLESH)
        if (detail >= 1) for (k in 0 until 3) {
            part(b, -0.05f - k * 0.02f, (k - 1) * 0.06f, -0.12f - k * 0.07f, 0.04f, 0.035f, 0.07f, GORE, 0.8f - k * 0.1f, Tex.FLESH)
        }
        part(b, 0f, 0f, -0.08f, 0.02f, 0.02f, 0.1f, BONE, 1f, Tex.WHITE)
        part(b, 0.01f, 0f, 0.16f, 0.11f, 0.15f, 0.12f, skin, 0.9f, Tex.ZSKIN)
        part(b, 0f, 0f, 0.36f, 0.125f, 0.19f, 0.15f, skin, 1f, Tex.ZSKIN)
        if (detail == 2) for (k in 0 until 4) part(b, 0.125f, -0.09f, 0.27f + k * 0.04f, 0.012f, 0.06f, 0.01f, BONE, 1f, Tex.WHITE)
        // Tête relevée vers l'avant
        m.push(); m.translate(0f, 0f, 0.55f); m.rotY(-1.1f + sin(time * 1.3f + e.x) * 0.1f)
        if (!e.headless) {
            part(b, 0f, 0f, 0.1f, 0.095f, 0.08f, 0.11f, skin, 1f, Tex.ZSKIN)
            for (side in SIDES) b.ellipsoid(0.087f, side * 0.032f, 0.108f, 0.007f, 0.009f, 0.007f, 1f, 0.72f, 0.3f, emissive = true)
            part(b, 0.06f, 0f, 0.03f, 0.05f, 0.055f, 0.03f, skin, 0.85f, Tex.ZSKIN)
        } else part(b, 0f, 0f, 0.03f, 0.05f, 0.05f, 0.035f, GORE, 1f, Tex.FLESH)
        m.pop()
        // Bras qui tirent le corps en alternance
        for (side in SIDES) {
            if (e.armLost == side) continue
            val a = sin(ph + if (side > 0) 0f else 3.14f)
            m.push(); m.translate(0f, side * 0.21f, 0.42f); m.rotY(-2.6f + a * 0.6f); m.rotX(side * 0.35f)
            part(b, 0f, 0f, -0.15f, 0.05f, 0.048f, 0.16f, skin, 0.95f, Tex.ZSKIN)
            m.translate(0f, 0f, -0.29f); m.rotY(0.9f + a * 0.5f)
            part(b, 0f, 0f, -0.13f, 0.04f, 0.038f, 0.14f, skin, 0.9f, Tex.ZSKIN)
            m.translate(0f, 0f, -0.26f)
            part(b, 0f, 0f, -0.05f, 0.022f, 0.045f, 0.055f, skin, 0.9f, Tex.ZSKIN)
            m.pop()
        }
        m.pop()
    }

    private fun drone(b: DynBatch, time: Float, alive: Boolean, attack: Boolean) {
        val m = b.xf
        val spin = if (alive) time * 3f else 0f
        b.ellipsoid(0f, 0f, 0.2f, 0.15f, 0.15f, 0.13f, 0.5f, 0.52f, 0.56f, Tex.METAL)
        b.box(0f, 0f, 0.2f, 0.22f, 0.22f, 0.05f, 0.3f, 0.32f, 0.35f, Tex.METAL)
        val eye = if (!alive) 0.1f else if (attack) 1.7f else 1f
        b.ellipsoid(0.13f, 0f, 0.2f, 0.025f, 0.05f, 0.04f, 0.05f, 0.05f, 0.06f, Tex.METAL)
        b.ellipsoid(0.145f, 0f, 0.2f, 0.012f, 0.03f, 0.025f, eye, 0.12f * eye, 0.1f * eye, emissive = true)
        m.push(); m.translate(0f, 0f, 0.2f); m.rotZ(spin)
        for (i in 0 until 4) {
            m.push(); m.rotZ(i * 1.5708f)
            b.box(0.21f, 0f, 0f, 0.1f, 0.035f, 0.025f, 0.55f, 0.57f, 0.6f, Tex.METAL)
            b.cyl(0.27f, 0f, -0.03f, 0.03f, 0.04f, 8, 0.35f, 0.37f, 0.4f, Tex.METAL)
            b.box(0.27f, 0f, -0.035f, 0.05f, 0.05f, 0.01f, 0.2f, 0.6f, 1f, emissive = alive)
            m.pop()
        }
        m.pop()
        b.cyl(0f, 0f, 0.02f, 0.08f, 0.05f, 8, 0.3f, 0.32f, 0.35f, Tex.METAL)
        b.box(0f, 0f, 0.015f, 0.07f, 0.07f, 0.01f, 0.3f, 0.7f, 1f, emissive = alive)
    }

    private fun boss(b: DynBatch, walk: Float, attack: Boolean, time: Float, e: Enemy) {
        val m = b.xf
        val r = 0.55f; val g = 0.16f; val bl = 0.18f
        val rage = if (e.hp < e.type.hp / 2) 1f else 0f
        for (side in SIDES) {
            m.push(); m.translate(0f, side * 0.38f, 0.98f); m.rotY(walk * 0.35f * side)
            b.ellipsoid(0f, 0f, -0.22f, 0.2f, 0.19f, 0.3f, 0.32f, 0.33f, 0.36f, Tex.METAL)
            m.translate(0f, 0f, -0.45f); m.rotY(max(0f, -walk * side) * 0.5f)
            b.ellipsoid(0f, 0f, -0.18f, 0.16f, 0.15f, 0.26f, 0.3f, 0.3f, 0.33f, Tex.METAL)
            b.box(0.1f, 0f, -0.42f, 0.55f, 0.42f, 0.14f, 0.2f, 0.2f, 0.22f, Tex.METAL)
            b.box(0.05f, 0f, -0.05f, 0.3f, 0.36f, 0.08f, 1f, 0.5f, 0.1f, emissive = true)
            m.pop()
        }
        b.ellipsoid(0f, 0f, 1.08f, 0.28f, 0.45f, 0.18f, r * 0.8f, g * 0.8f, bl * 0.8f, Tex.SKIN)
        b.ellipsoid(0f, 0f, 1.55f, 0.52f, 0.68f, 0.48f, r, g, bl, Tex.SKIN, uvScale = 2f)
        for (side in SIDES) b.ellipsoid(0.25f, side * 0.3f, 1.62f, 0.25f, 0.28f, 0.24f, r * 1.05f, g, bl, Tex.SKIN)
        // Cœur du réacteur incrusté
        val pulse = 0.65f + 0.3f * sin(time * (5f + rage * 5f))
        b.ellipsoid(0.48f, 0f, 1.5f, 0.1f, 0.2f, 0.2f, 0.5f * pulse, 1f * pulse, 0.3f * pulse, emissive = true)
        b.cyl(0.44f, 0f, 1.25f, 1.75f, 0.035f, 8, 0.25f, 0.25f, 0.28f, Tex.METAL)
        // Nacelles lance-roquettes
        for (side in SIDES) {
            b.box(0f, side * 0.8f, 2.02f, 0.5f, 0.38f, 0.38f, 0.34f, 0.36f, 0.38f, Tex.METAL)
            for (k in 0 until 3) b.cylX(0.2f, 0.34f, side * 0.8f + (k - 1) * 0.11f, 2.07f, 0.045f, 8, 0.12f, 0.12f, 0.13f)
            b.box(0.26f, side * 0.8f, 1.92f, 0.02f, 0.3f, 0.05f, 1f, 0.2f * (1f - rage), 0.1f, emissive = true)
        }
        // Tête
        b.ellipsoid(0.38f, 0f, 2.12f, 0.2f, 0.22f, 0.17f, r * 0.9f, g * 0.9f, bl, Tex.SKIN)
        for (k in -1..1) b.ellipsoid(0.56f, k * 0.1f, 2.15f, 0.02f, 0.035f, 0.03f, 1f, 0.9f, 0.2f, emissive = true)
        for (side in SIDES) b.octa(0.32f, side * 0.24f, 2.34f, 0.06f, 0.06f, 0.2f, 0.9f, 0.85f, 0.7f)
        for (i in 0 until 5) b.octa(-0.45f, -0.5f + i * 0.25f, 1.88f, 0.07f, 0.07f, 0.26f, 0.9f, 0.85f, 0.7f)
        // Bras-griffes
        val swing = if (attack) sin(time * 10f) * 0.7f else walk * 0.25f
        for (side in SIDES) {
            m.push(); m.translate(0.1f, side * 0.78f, 1.72f); m.rotY(0.5f + swing * side)
            b.ellipsoid(0f, 0f, -0.2f, 0.16f, 0.15f, 0.25f, r * 0.9f, g * 0.9f, bl, Tex.SKIN)
            b.ellipsoid(0.02f, 0f, -0.52f, 0.13f, 0.13f, 0.22f, r * 0.85f, g * 0.85f, bl, Tex.SKIN)
            for (k in -1..1) b.octa(0.1f, k * 0.08f, -0.8f, 0.04f, 0.04f, 0.16f, 0.95f, 0.9f, 0.8f)
            m.pop()
        }
    }

    private fun barrel(b: DynBatch, alive: Boolean) {
        if (!alive) {
            b.cyl(0f, 0f, 0f, 0.08f, 0.21f, 8, 0.12f, 0.12f, 0.1f)
            return
        }
        b.cyl(0f, 0f, 0f, 0.55f, 0.2f, 8, 0.22f, 0.45f, 0.14f, Tex.METAL)
        b.cyl(0f, 0f, 0.12f, 0.17f, 0.205f, 8, 0.85f, 0.7f, 0.1f)
        b.cyl(0f, 0f, 0.38f, 0.43f, 0.205f, 8, 0.85f, 0.7f, 0.1f)
        b.cyl(0f, 0f, 0.55f, 0.565f, 0.15f, 8, 0.45f, 1f, 0.2f, emissive = true)
    }

    fun lightPillar(b: DynBatch, x: Float, y: Float, z: Float, time: Float, lr: Float, lg: Float, lb: Float) {
        b.setColor(lr, lg, lb)
        val m = b.xf
        m.reset(); m.translate(x, y, z)
        b.box(0f, 0f, 0.08f, 0.42f, 0.42f, 0.16f, 0.35f, 0.37f, 0.4f, Tex.METAL)
        b.box(0f, 0f, 0.9f, 0.24f, 0.24f, 1.5f, 0.25f, 0.27f, 0.3f, Tex.METAL, texScale = 2f)
        val p = 0.85f + 0.15f * sin(time * 2f + x)
        for (i in 0 until 4) {
            m.push(); m.rotZ(i * 1.5708f)
            b.box(0.125f, 0f, 0.9f, 0.02f, 0.08f, 1.3f, 0.3f * p, 0.9f * p, 1f * p, emissive = true)
            m.pop()
        }
        b.box(0f, 0f, 1.7f, 0.34f, 0.34f, 0.12f, 0.35f, 0.37f, 0.4f, Tex.METAL)
    }

    // ------------------------------------------------------------------ portes

    fun door(b: DynBatch, d: Door, tex: Int, lr: Float, lg: Float, lb: Float) {
        val bottom = d.bottom(); val top = d.top
        if (top - bottom < 0.01f) return
        b.flat = true
        try { doorFaces(b, d, tex, lr, lg, lb, bottom, top) } finally { b.flat = false }
    }

    private fun doorFaces(b: DynBatch, d: Door, tex: Int, lr: Float, lg: Float, lb: Float, bottom: Float, top: Float) {
        b.setColor(lr, lg, lb)
        val m = b.xf
        m.reset()
        val x0 = d.cx.toFloat(); val x1 = x0 + 1f; val y0 = d.cy.toFloat(); val y1 = y0 + 1f
        val full = top - d.floor
        val vs: Float; val vo: Float
        if (d.secret) { vs = top - bottom; vo = -(top - bottom) - (bottom - d.floor) }
        else { vs = (top - bottom) / full; vo = 1f - vs }
        b.quad(x0, y0, bottom, x1, y0, bottom, x1, y0, top, x0, y0, top, 1f, 1f, 1f, tex, false, 1f, vs, 0f, vo)
        b.quad(x1, y1, bottom, x0, y1, bottom, x0, y1, top, x1, y1, top, 1f, 1f, 1f, tex, false, 1f, vs, 0f, vo)
        b.quad(x0, y1, bottom, x0, y0, bottom, x0, y0, top, x0, y1, top, 1f, 1f, 1f, tex, false, 1f, vs, 0f, vo)
        b.quad(x1, y0, bottom, x1, y1, bottom, x1, y1, top, x1, y0, top, 1f, 1f, 1f, tex, false, 1f, vs, 0f, vo)
        b.quad(x0, y1, bottom, x1, y1, bottom, x1, y0, bottom, x0, y0, bottom, 0.6f, 0.6f, 0.6f, tex, false, 1f, 0.05f, 0f, 0.95f)
    }

    // ------------------------------------------------------------------ objets

    fun pickup(b: DynBatch, p: Pickup, time: Float, lr: Float, lg: Float, lb: Float) {
        b.setColor(lr * 1.2f + 0.15f, lg * 1.2f + 0.15f, lb * 1.2f + 0.15f)
        val m = b.xf
        m.reset()
        val bob = sin(time * 2.2f + p.phase) * 0.035f
        m.translate(p.x, p.y, p.z + 0.12f + bob)
        m.rotZ(time * 1.4f + p.phase)
        when (p.ch) {
            'h' -> medkit(b, 0.8f)
            'H' -> medkit(b, 1.25f)
            'a' -> armor(b, 0.2f, 0.65f, 0.25f, 1f, 0.85f, 0.2f)
            'A' -> armor(b, 0.2f, 0.35f, 0.9f, 1f, 0.8f, 0.2f)
            'm' -> ammoBox(b, 0.16f, 0.6f, 0.5f, 0.2f)
            'q' -> ammoBox(b, 0.11f, 0.6f, 0.5f, 0.2f)
            'n' -> { ammoBox(b, 0.2f, 0.7f, 0.15f, 0.1f); for (k in -1..1) b.cyl(k * 0.05f, 0f, 0.08f, 0.16f, 0.022f, 6, 0.85f, 0.2f, 0.1f) }
            'o' -> for (k in -1..1 step 2) {
                b.cylX(-0.14f, 0.12f, k * 0.05f, 0.05f, 0.04f, 6, 0.3f, 0.4f, 0.2f)
                b.cylX(0.12f, 0.2f, k * 0.05f, 0.05f, 0.04f, 6, 0.6f, 0.6f, 0.62f, rEnd = 0.005f)
            }
            'p' -> {
                b.box(0f, 0f, 0.07f, 0.16f, 0.12f, 0.14f, 0.25f, 0.3f, 0.4f, Tex.METAL)
                b.box(0f, 0f, 0.15f, 0.1f, 0.08f, 0.03f, 0.3f, 0.7f, 1f, emissive = true)
            }
            'S' -> { m.scale(0.7f, 0.7f, 0.7f); m.translate(-0.15f, 0f, 0.1f); weaponModel(b, Weapons.SHOTGUN, 0f, 0f, 0f, time) }
            'G' -> { m.scale(0.7f, 0.7f, 0.7f); m.translate(-0.15f, 0f, 0.1f); weaponModel(b, Weapons.CHAINGUN, 0f, 0f, 0f, time) }
            'K' -> { m.scale(0.7f, 0.7f, 0.7f); m.translate(-0.15f, 0f, 0.1f); weaponModel(b, Weapons.ROCKET, 0f, 0f, 0f, time) }
            'U' -> { m.scale(0.7f, 0.7f, 0.7f); m.translate(-0.15f, 0f, 0.1f); weaponModel(b, Weapons.ANNIHILATOR, 0f, 0f, 0f, time) }
            'r' -> keycard(b, 1f, 0.15f, 0.1f)
            'u' -> keycard(b, 0.2f, 0.45f, 1f)
            'y' -> keycard(b, 1f, 0.85f, 0.15f)
        }
    }

    private fun medkit(b: DynBatch, s: Float) {
        b.box(0f, 0f, 0.06f * s, 0.2f * s, 0.15f * s, 0.12f * s, 0.92f, 0.92f, 0.9f)
        b.box(0f, 0f, 0.121f * s, 0.12f * s, 0.035f * s, 0.01f, 1f, 0.1f, 0.1f, emissive = true)
        b.box(0f, 0f, 0.121f * s, 0.035f * s, 0.1f * s, 0.01f, 1f, 0.1f, 0.1f, emissive = true)
        b.box(0f, 0.076f * s, 0.06f * s, 0.1f * s, 0.01f, 0.04f * s, 1f, 0.1f, 0.1f, emissive = true)
    }

    private fun armor(b: DynBatch, r: Float, g: Float, bl: Float, er: Float, eg: Float, eb: Float) {
        b.box(0f, 0f, 0.15f, 0.12f, 0.3f, 0.28f, r, g, bl, Tex.METAL)
        b.box(0f, 0.16f, 0.24f, 0.11f, 0.06f, 0.1f, r * 0.8f, g * 0.8f, bl * 0.8f)
        b.box(0f, -0.16f, 0.24f, 0.11f, 0.06f, 0.1f, r * 0.8f, g * 0.8f, bl * 0.8f)
        b.box(0.065f, 0f, 0.15f, 0.01f, 0.2f, 0.03f, er, eg, eb, emissive = true)
    }

    private fun ammoBox(b: DynBatch, s: Float, r: Float, g: Float, bl: Float) {
        b.box(0f, 0f, s * 0.35f, s, s * 0.6f, s * 0.7f, r, g, bl, Tex.METAL)
        b.box(0f, 0f, s * 0.71f, s * 0.6f, s * 0.3f, 0.01f, 0.15f, 0.15f, 0.15f)
    }

    private fun keycard(b: DynBatch, r: Float, g: Float, bl: Float) {
        b.box(0f, 0f, 0.12f, 0.16f, 0.02f, 0.11f, r, g, bl, emissive = true)
        b.box(0.03f, 0.011f, 0.14f, 0.05f, 0.003f, 0.04f, 0.95f, 0.95f, 0.9f, emissive = true)
    }

    // ------------------------------------------------------------------ projectiles et débris

    fun projectile(b: DynBatch, p: Projectile, time: Float) {
        val m = b.xf
        m.reset()
        m.translate(p.x, p.y, p.z)
        m.rotZ(atan2(p.vy, p.vx))
        val h = sqrt(p.vx * p.vx + p.vy * p.vy)
        m.rotY(-atan2(p.vz, h))
        when (p.kind) {
            Projectile.ROCKET, Projectile.BOSS_ROCKET -> {
                b.setColor(0.8f, 0.8f, 0.8f)
                val red = p.kind == Projectile.BOSS_ROCKET
                b.cylX(-0.14f, 0.08f, 0f, 0f, 0.035f, 6, if (red) 0.6f else 0.3f, if (red) 0.15f else 0.4f, if (red) 0.1f else 0.2f)
                b.cylX(0.08f, 0.16f, 0f, 0f, 0.035f, 6, 0.6f, 0.6f, 0.62f, rEnd = 0.005f)
                b.octa(-0.17f, 0f, 0f, 0.06f, 0.035f, 0.035f, 1f, 0.7f, 0.2f, emissive = true)
            }
            Projectile.ANNIHIL -> {
                m.rotX(time * 6f)
                b.octa(0f, 0f, 0f, 0.2f, 0.2f, 0.2f, 0.6f, 1f, 0.6f, emissive = true)
                m.rotZ(0.785f)
                b.octa(0f, 0f, 0f, 0.14f, 0.14f, 0.26f, 0.9f, 1f, 0.9f, emissive = true)
            }
            Projectile.ACID -> b.octa(0f, 0f, 0f, 0.08f, 0.06f, 0.06f, 0.5f, 1f, 0.2f, emissive = true)
            Projectile.PLASMA -> b.octa(0f, 0f, 0f, 0.1f, 0.05f, 0.05f, 1f, 0.35f, 0.3f, emissive = true)
        }
    }

    // ------------------------------------------------------------------ armes (vue subjective et objets)

    /**
     * Modèle d'arme dans le repère courant. [fire] 0..1 (animation de tir), [spin] rotation des canons,
     * [charge] 0..1 charge de l'annihilateur.
     */
    fun weaponModel(b: DynBatch, w: Int, fire: Float, spin: Float, charge: Float, time: Float) {
        val m = b.xf
        val dark = 0.26f
        when (w) {
            Weapons.FIST -> {
                val punch = sin(min(1f, fire) * 3.14159f)
                m.translate(punch * 0.16f, punch * 0.06f, punch * 0.03f)
                b.box(-0.08f, 0f, -0.01f, 0.24f, 0.09f, 0.09f, 0.35f, 0.37f, 0.42f, Tex.METAL)
                b.box(0.07f, 0f, 0f, 0.1f, 0.11f, 0.1f, 0.45f, 0.47f, 0.52f, Tex.METAL)
                for (k in -1..1) b.box(0.122f, k * 0.03f, 0.03f, 0.01f, 0.02f, 0.02f, 0.3f, 0.8f, 1f, emissive = true)
                b.box(-0.04f, 0f, 0.05f, 0.1f, 0.06f, 0.02f, 0.3f, 0.8f, 1f, emissive = true)
            }
            Weapons.PISTOL -> {
                m.translate(-fire * 0.04f, 0f, 0f)
                m.rotY(-fire * 0.4f)
                b.box(0.05f, 0f, 0.03f, 0.2f, 0.045f, 0.045f, 0.5f, 0.52f, 0.56f, Tex.METAL)
                b.box(0.05f, 0f, 0.0f, 0.18f, 0.04f, 0.025f, 0.28f, 0.29f, 0.31f, Tex.METAL)
                m.push(); m.translate(-0.02f, 0f, -0.02f); m.rotY(0.25f)
                b.box(0f, 0f, -0.04f, 0.05f, 0.04f, 0.1f, 0.24f, 0.2f, 0.17f, Tex.METAL)
                m.pop()
                b.box(0.152f, 0f, 0.03f, 0.008f, 0.02f, 0.02f, 0.05f, 0.05f, 0.05f, Tex.METAL)
                b.box(0.12f, 0f, 0.055f, 0.015f, 0.01f, 0.008f, 1f, 0.5f, 0.1f, emissive = true)
                hand(b, -0.04f, -0.06f)
            }
            Weapons.SHOTGUN -> {
                val pump = if (fire < 0.6f) sin(fire / 0.6f * 3.14159f) * 0.07f else 0f
                m.translate(-fire * 0.06f, 0f, fire * 0.02f)
                b.cylX(-0.05f, 0.42f, 0f, 0.03f, 0.022f, 6, 0.2f, 0.21f, 0.23f)
                b.cylX(-0.05f, 0.38f, 0f, -0.01f, 0.018f, 6, 0.15f, 0.15f, 0.16f)
                b.box(0.18f - pump, 0f, -0.012f, 0.12f, 0.05f, 0.04f, 0.42f, 0.26f, 0.12f, Tex.CRATE_TOP)
                b.box(-0.12f, 0f, 0.0f, 0.18f, 0.05f, 0.07f, 0.4f, 0.24f, 0.11f, Tex.CRATE_TOP)
                b.box(-0.23f, 0f, -0.03f, 0.1f, 0.05f, 0.1f, 0.35f, 0.21f, 0.1f, Tex.CRATE_TOP)
                hand(b, -0.08f, -0.1f)
            }
            Weapons.CHAINGUN -> {
                m.translate(-fire * 0.02f, 0f, 0f)
                b.box(-0.06f, 0f, 0.0f, 0.2f, 0.1f, 0.1f, 0.3f, 0.32f, 0.35f, Tex.METAL)
                m.push(); m.translate(0.04f, 0f, 0f); m.rotX(spin)
                val heat = min(1f, spin * 0.02f)
                for (k in 0 until 6) {
                    val a = k * 1.0472f
                    b.cylX(0f, 0.36f, sin(a) * 0.032f, kotlin.math.cos(a) * 0.032f, 0.012f, 5, 0.18f, 0.18f, 0.2f)
                }
                b.cylX(0.3f, 0.32f, 0f, 0f, 0.05f, 8, 0.3f, 0.3f, 0.32f)
                b.box(0.37f, 0f, 0f, 0.01f, 0.05f, 0.05f, 1f * heat + 0.05f, 0.4f * heat, 0.1f * heat, emissive = true)
                m.pop()
                b.box(-0.06f, 0f, 0.07f, 0.12f, 0.03f, 0.04f, dark, dark, dark, Tex.METAL)
                hand(b, -0.07f, -0.1f)
            }
            Weapons.ROCKET -> {
                m.translate(-fire * 0.08f, 0f, fire * 0.03f)
                b.cylX(-0.2f, 0.36f, 0f, 0.02f, 0.06f, 8, 0.3f, 0.36f, 0.2f)
                b.cylX(0.33f, 0.4f, 0f, 0.02f, 0.07f, 8, 0.2f, 0.2f, 0.22f)
                b.cylX(-0.24f, -0.2f, 0f, 0.02f, 0.07f, 8, 0.2f, 0.2f, 0.22f)
                b.box(0.06f, 0f, 0.1f, 0.1f, 0.03f, 0.04f, 0.15f, 0.15f, 0.16f, Tex.METAL)
                b.box(0.06f, 0f, 0.125f, 0.02f, 0.015f, 0.01f, 1f, 0.15f, 0.1f, emissive = true)
                b.box(0.0f, 0f, -0.07f, 0.05f, 0.04f, 0.08f, dark, dark, dark, Tex.METAL)
                hand(b, -0.02f, -0.12f)
            }
            Weapons.ANNIHILATOR -> {
                m.translate(-fire * 0.1f, 0f, 0f)
                b.box(-0.02f, 0f, 0f, 0.32f, 0.14f, 0.12f, 0.25f, 0.27f, 0.3f, Tex.METAL)
                val glow = 0.55f + 0.25f * sin(time * 6f) + charge * 0.8f
                b.octa(0.04f, 0f, 0.085f, 0.07f, 0.05f, 0.05f, 0.4f * glow, 1f * glow, 0.5f * glow, emissive = true)
                for (k in 0 until 4) b.box(-0.1f + k * 0.06f, 0f, 0f, 0.025f, 0.16f, 0.14f, 0.5f, 0.42f, 0.2f, Tex.METAL)
                for (k in -1..1 step 2) b.box(0.2f, k * 0.05f, 0f, 0.14f, 0.025f, 0.03f, 0.3f, 0.32f, 0.35f, Tex.METAL)
                b.box(0.2f, 0f, 0.05f, 0.14f, 0.025f, 0.025f, 0.3f, 0.32f, 0.35f, Tex.METAL)
                b.octa(0.27f, 0f, 0f, 0.03f + charge * 0.04f, 0.03f + charge * 0.04f, 0.03f + charge * 0.04f, 0.6f, 1f, 0.6f, emissive = true)
                hand(b, -0.08f, -0.12f)
            }
        }
    }

    private fun hand(b: DynBatch, x: Float, z: Float) {
        b.box(x, 0f, z, 0.07f, 0.075f, 0.075f, 0.32f, 0.3f, 0.28f, Tex.SKIN)
        b.box(x - 0.13f, 0f, z - 0.03f, 0.2f, 0.09f, 0.09f, 0.85f, 0.45f, 0.12f, Tex.METAL)
        b.box(x - 0.05f, 0f, z - 0.01f, 0.03f, 0.1f, 0.1f, 0.3f, 0.32f, 0.35f, Tex.METAL)
    }

    /** Arme en vue subjective, attachée à la caméra. */
    fun viewWeapon(
        b: DynBatch, p: Player, time: Float,
        fx: Float, fy: Float, fz: Float, rx: Float, ry: Float, rz: Float, ux: Float, uy: Float, uz: Float,
        ex: Float, ey: Float, ez: Float, lr: Float, lg: Float, lb: Float,
    ) {
        b.setColor(lr, lg, lb)
        val m = b.xf
        // Repère caméra : x = avant, y = gauche, z = haut
        m.setBasis(fx, fy, fz, -rx, -ry, -rz, ux, uy, uz, ex, ey, ez)
        val bobX = sin(p.bobPhase) * 0.012f * p.bobAmount
        val bobZ = abs(sin(p.bobPhase)) * 0.012f * p.bobAmount
        val wd = Weapons.defs[p.weapon]
        val drop = p.switchAnim * 0.3f
        m.translate(0.34f - p.fireAnim * wd.recoil * 0.1f, -0.12f + bobX + clampSway(p.swayX) * 0.02f, -0.135f - bobZ - drop + p.fireAnim * wd.recoil * 0.03f + clampSway(p.swayY) * 0.015f - p.landDip * 0.3f)
        m.rotZ(clampSway(p.swayX) * 0.05f)
        m.rotY(-p.fireAnim * wd.recoil * 0.5f + 0.05f)
        m.rotZ(0.16f)
        m.scale(0.62f, 0.62f, 0.62f)
        val fireT = if (p.weapon == Weapons.FIST) 1f - p.fireAnim else p.fireAnim
        val charge = if (p.chargeTime > 0f) 1f - p.chargeTime / 0.35f else 0f
        weaponModel(b, p.weapon, if (p.weapon == Weapons.FIST && p.fireAnim <= 0f) 0f else fireT, p.spin * time * 25f, charge, time)
        if (p.flash > 0f && p.weapon != Weapons.FIST && p.weapon != Weapons.ANNIHILATOR) {
            val tip = when (p.weapon) { Weapons.PISTOL -> 0.19f; Weapons.SHOTGUN -> 0.45f; Weapons.CHAINGUN -> 0.41f; Weapons.ROCKET -> 0.43f; else -> 0.32f }
            val c = if (p.weapon == Weapons.ANNIHILATOR) FLASH_GREEN else FLASH_YELLOW
            m.rotX(time * 40f)
            val fs = if (p.weapon == Weapons.ANNIHILATOR) 0.5f else 1f
            b.octa(tip, 0f, 0.02f, 0.06f * fs, 0.05f * fs, 0.05f * fs, c[0], c[1], c[2], emissive = true)
            b.octa(tip + 0.03f, 0f, 0.02f, 0.03f * fs, 0.08f * fs, 0.02f * fs, c[0], c[1], c[2], emissive = true)
        }
    }

    fun debrisCube(b: DynBatch, x: Float, y: Float, z: Float, s: Float, rot: Float, r: Float, g: Float, bl: Float) {
        val m = b.xf
        m.reset(); m.translate(x, y, z); m.rotZ(rot); m.rotX(rot * 0.7f)
        val sat = max(r, max(g, bl)) - min(r, min(g, bl))
        if (sat > 0.15f) {
            // Morceau de chair (débris organique luisant)
            val lod = b.lod; b.lod = 6
            b.ellipsoid(0f, 0f, 0f, s * 1.3f, s, s * 0.8f, r, g, bl, Tex.FLESH)
            b.lod = lod
        } else b.box(0f, 0f, 0f, s * 2f, s * 2f, s * 2f, r, g, bl, Tex.METAL)
    }

    /** Plate-forme d'ascenseur : dessus en tôle, flancs à bandes de danger. */
    fun lift(b: DynBatch, l: io.quarantaine.world.Lift) {
        val m = b.xf
        m.reset()
        val i = 0.004f
        val x0 = l.cx + i; val x1 = l.cx + 1f - i; val y0 = l.cy + i; val y1 = l.cy + 1f - i
        val top = l.h; val bot = l.bottom
        val hgt = top - bot
        if (hgt > 0.01f) {
            b.quad(x0, y0, bot, x1, y0, bot, x1, y0, top, x0, y0, top, 1f, 1f, 1f, Tex.STEP, false, 1f, hgt)
            b.quad(x1, y1, bot, x0, y1, bot, x0, y1, top, x1, y1, top, 1f, 1f, 1f, Tex.STEP, false, 1f, hgt)
            b.quad(x0, y1, bot, x0, y0, bot, x0, y0, top, x0, y1, top, 1f, 1f, 1f, Tex.STEP, false, 1f, hgt)
            b.quad(x1, y0, bot, x1, y1, bot, x1, y1, top, x1, y0, top, 1f, 1f, 1f, Tex.STEP, false, 1f, hgt)
        }
        b.quad(x0, y0, top, x1, y0, top, x1, y1, top, x0, y1, top, 1f, 1f, 1f, Tex.FLOOR_PLATE)
        // Balises lumineuses aux coins
        for (cx in floatArrayOf(x0 + 0.06f, x1 - 0.06f)) for (cy in floatArrayOf(y0 + 0.06f, y1 - 0.06f)) b.box(cx, cy, top + 0.01f, 0.05f, 0.05f, 0.02f, 1f, 0.7f, 0.15f, emissive = true)
    }

    private fun clampSway(v: Float) = v.coerceIn(-1f, 1f)
}
