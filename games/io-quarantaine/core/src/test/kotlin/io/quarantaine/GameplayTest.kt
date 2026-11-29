package io.quarantaine

import io.quarantaine.game.Input
import io.quarantaine.game.NoEvents
import io.quarantaine.game.World
import io.quarantaine.world.Levels
import kotlin.math.abs
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertTrue

/** Nouveautés de la 1.2 : saut, ascenseurs, embuscades, coupure de courant. */
class GameplayTest {
    private fun clearEnemies(w: World) { for (e in w.enemies) if (e.alive) w.hurtEnemy(e, 100000, e.x, e.y, true, 0f); w.enemies.clear() }

    @Test
    fun jumpReachesCrateTop() {
        val w = World(Levels.all[0], 1, NoEvents)
        clearEnemies(w)
        val lv = w.level
        // Double caisse avec deux cases libres à gauche
        val crate = lv.cells.indices.first { i ->
            val c = lv.cells[i]; val x = i % lv.w; val y = i / lv.w
            val r = lv.cell(x + 1, y); val l = lv.cell(x - 1, y); val l2 = lv.cell(x - 2, y)
            c.crate && r != null && r.crate && l != null && !l.solid && !l.crate && l.floor == 0f && l2 != null && !l2.solid && !l2.crate
        }
        val cx = crate % lv.w; val cy = crate / lv.w
        val p = w.player
        p.x = cx - 1.5f; p.y = cy + 0.5f; p.z = 0f; p.yaw = 0f
        val input = Input()
        var maxZ = 0f
        var jumped = false
        repeat(150) {
            input.moveY = if (p.x < cx + 0.3f) 1f else 0f
            input.jump = !jumped && p.x > cx - 0.45f
            if (input.jump) jumped = true
            w.update(1f / 60f, input)
            maxZ = maxOf(maxZ, p.z)
        }
        assertTrue(maxZ > 0.8f, "hauteur de saut $maxZ")
        assertTrue(abs(p.z - 0.75f) < 0.01f, "le joueur doit être sur la caisse (z=${p.z}, x=${p.x}, caisse en $cx)")
    }

    @Test
    fun withoutJumpCrateBlocks() {
        val w = World(Levels.all[0], 1, NoEvents)
        clearEnemies(w)
        val lv = w.level
        val crate = lv.cells.indices.first { i ->
            val c = lv.cells[i]; val x = i % lv.w; val y = i / lv.w
            val l = lv.cell(x - 1, y); val l2 = lv.cell(x - 2, y)
            c.crate && l != null && !l.solid && !l.crate && l.floor == 0f && l2 != null && !l2.solid && !l2.crate
        }
        val cx = crate % lv.w; val cy = crate / lv.w
        val p = w.player
        p.x = cx - 0.5f; p.y = cy + 0.5f; p.z = 0f; p.yaw = 0f
        val input = Input(); input.moveY = 1f
        repeat(90) { w.update(1f / 60f, input) }
        assertTrue(p.z < 0.01f && p.x < cx, "sans saut, la caisse bloque")
    }

    @Test
    fun liftCarriesPlayerUp() {
        for (li in 0..2) {
            val w = World(Levels.all[li], 1, NoEvents)
            clearEnemies(w)
            val lift = w.level.lifts.single()
            assertTrue(lift.high - lift.low >= 0.75f, "dénivelé de l'ascenseur ${lift.high - lift.low}")
            val p = w.player
            p.x = lift.cx + 0.5f; p.y = lift.cy + 0.5f; p.z = lift.low; p.vz = 0f
            val input = Input()
            repeat(240) { w.update(1f / 60f, input) }
            assertTrue(abs(p.z - lift.high) < 0.02f, "secteur ${li + 1} : joueur emporté en haut (z=${p.z})")
            assertTrue(floor(p.x).toInt() == lift.cx && floor(p.y).toInt() == lift.cy)
        }
    }

    @Test
    fun keyTriggersAmbushAndBlackout() {
        val w = World(Levels.all[2], 1, NoEvents)
        val before = w.enemies.size
        val totalBefore = w.killsTotal
        w.take('y')
        repeat(120) { w.update(1f / 30f, Input()) }
        assertTrue(w.blackout, "coupure de courant après la carte jaune")
        assertTrue(w.enemies.size >= before + 4, "monstres apparus : ${w.enemies.size - before}")
        assertTrue(w.killsTotal == totalBefore + 4)
        // Pas de seconde embuscade
        w.take('y')
        repeat(60) { w.update(1f / 30f, Input()) }
        assertTrue(w.enemies.size <= before + 4 + 6)
    }
}
