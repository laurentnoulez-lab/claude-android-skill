package io.quarantaine.gfx

import io.quarantaine.math.XfStack
import io.quarantaine.platform.GL
import io.quarantaine.platform.Gl
import java.nio.FloatBuffer
import io.quarantaine.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Tampon de sommets GL réutilisé à chaque image (flux). */
class StreamBuffer(private val gl: Gl) {
    private val vbo = gl.genBuffer()
    private var fb: FloatBuffer = GlUtil.floatBuffer(1 shl 16)

    fun upload(data: FloatArray, count: Int) {
        if (fb.capacity() < count) fb = GlUtil.floatBuffer(Integer.highestOneBit(count) shl 1)
        fb.clear(); fb.put(data, 0, count); fb.flip()
        gl.bindBuffer(GL.ARRAY_BUFFER, vbo)
        gl.bufferData(GL.ARRAY_BUFFER, fb, GL.STREAM_DRAW)
    }
}

/**
 * Géométrie dynamique (ennemis, objets, portes, arme) transformée sur le CPU puis envoyée en un
 * appel de dessin par texture. Format identique au décor (17 flottants) :
 * position, uv, lumière, normale, tangente, direction de lumière dominante.
 */
class DynBatch {
    private companion object {
        val OX = floatArrayOf(1f, 0f, -1f, 0f)
        val OY = floatArrayOf(0f, 1f, 0f, -1f)
        const val STRIDE = 17
    }

    val lists = Array(Tex.COUNT) { FloatList(4096) }
    val xf = XfStack()
    // Lumière courante (couleur et direction dominante de la cellule)
    var lr = 1f; var lg = 1f; var lb = 1f
    var ldx = 0.2f; var ldy = 0.1f; var ldz = 0.6f
    /** Sans ombrage directionnel (portes : même rendu que les murs statiques). */
    var flat = false
    /** Niveau de détail des formes lisses (segments). */
    var lod = 10

    fun clear() { for (l in lists) l.clear(); xf.reset() }

    /** Change la couleur de lumière en conservant la direction dominante. */
    fun setColor(r: Float, g: Float, b: Float) { lr = r; lg = g; lb = b }

    fun setLight(r: Float, g: Float, b: Float, dx: Float = 0.2f, dy: Float = 0.1f, dz: Float = 0.6f) {
        lr = r; lg = g; lb = b; ldx = dx; ldy = dy; ldz = dz
    }

    /** Ombrage de face selon la lumière dominante, mêlée d'une lumière zénithale douce. */
    private fun shade(nx: Float, ny: Float, nz: Float): Float {
        val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
        var lx = ldx * 0.8f + 0.12f; var ly = ldy * 0.8f + 0.08f; var lz = ldz * 0.8f + 0.3f
        val ll = sqrt(lx * lx + ly * ly + lz * lz).coerceAtLeast(1e-5f)
        lx /= ll; ly /= ll; lz /= ll
        val d = (nx * lx + ny * ly + nz * lz) / l
        return 0.55f + 0.5f * max(-0.35f, d)
    }

    private fun emit(list: FloatList, x: Float, y: Float, z: Float, u: Float, v: Float, r: Float, g: Float, b: Float,
                     nx: Float, ny: Float, nz: Float, tx: Float, ty: Float, tz: Float, emissive: Boolean) {
        list.ensure(STRIDE)
        val d = list.data; var s = list.size
        d[s++] = x; d[s++] = y; d[s++] = z; d[s++] = u; d[s++] = v; d[s++] = r; d[s++] = g; d[s++] = b
        d[s++] = nx; d[s++] = ny; d[s++] = nz; d[s++] = tx; d[s++] = ty; d[s++] = tz
        if (emissive) { d[s++] = 0f; d[s++] = 0f; d[s++] = 0f } else { d[s++] = ldx; d[s++] = ldy; d[s++] = ldz }
        list.size = s
    }

    /**
     * Triangle en coordonnées locales (transformé par la pile courante).
     * Normales par sommet optionnelles (repère local) pour un ombrage lisse.
     */
    fun tri(
        x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float,
        r: Float, g: Float, b: Float, tex: Int = Tex.WHITE, emissive: Boolean = false,
        u0: Float = 0f, v0: Float = 0f, u1: Float = 1f, v1: Float = 0f, u2: Float = 1f, v2: Float = 1f,
        n: FloatArray? = null,
    ) {
        val m = xf
        val ax = m.tx(x0, y0, z0); val ay = m.ty(x0, y0, z0); val az = m.tz(x0, y0, z0)
        val bx = m.tx(x1, y1, z1); val by = m.ty(x1, y1, z1); val bz = m.tz(x1, y1, z1)
        val cx = m.tx(x2, y2, z2); val cy = m.ty(x2, y2, z2); val cz = m.tz(x2, y2, z2)
        val ex = bx - ax; val ey = by - ay; val ez = bz - az
        val fx = cx - ax; val fy = cy - ay; val fz = cz - az
        var nx = ey * fz - ez * fy; var ny = ez * fx - ex * fz; var nz = ex * fy - ey * fx
        val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-9f)
        nx /= nl; ny /= nl; nz /= nl
        // Tangente à partir des dérivées d'UV
        val du1 = u1 - u0; val dv1 = v1 - v0; val du2 = u2 - u0; val dv2 = v2 - v0
        val det = du1 * dv2 - du2 * dv1
        var tx: Float; var ty: Float; var tz: Float
        if (abs(det) > 1e-8f) {
            val k = 1f / det
            tx = (ex * dv2 - fx * dv1) * k; ty = (ey * dv2 - fy * dv1) * k; tz = (ez * dv2 - fz * dv1) * k
        } else { tx = ex; ty = ey; tz = ez }
        val tl = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-9f)
        tx /= tl; ty /= tl; tz /= tl
        val l = lists[tex]
        val gain = if (emissive) 1.5f else 1f
        if (n == null) {
            val k = if (emissive || flat) 1f else shade(nx, ny, nz)
            val cr = if (emissive) r * gain else r * lr * k
            val cg = if (emissive) g * gain else g * lg * k
            val cb = if (emissive) b * gain else b * lb * k
            emit(l, ax, ay, az, u0, v0, cr, cg, cb, nx, ny, nz, tx, ty, tz, emissive)
            emit(l, bx, by, bz, u1, v1, cr, cg, cb, nx, ny, nz, tx, ty, tz, emissive)
            emit(l, cx, cy, cz, u2, v2, cr, cg, cb, nx, ny, nz, tx, ty, tz, emissive)
        } else {
            for (i in 0..2) {
                val lx = n[i * 3]; val ly = n[i * 3 + 1]; val lz = n[i * 3 + 2]
                var wx = m.m[0] * lx + m.m[3] * ly + m.m[6] * lz
                var wy = m.m[1] * lx + m.m[4] * ly + m.m[7] * lz
                var wz = m.m[2] * lx + m.m[5] * ly + m.m[8] * lz
                val wl = sqrt(wx * wx + wy * wy + wz * wz).coerceAtLeast(1e-9f)
                wx /= wl; wy /= wl; wz /= wl
                val k = if (emissive) 1f else shade(wx, wy, wz)
                val px = if (i == 0) ax else if (i == 1) bx else cx
                val py = if (i == 0) ay else if (i == 1) by else cy
                val pz = if (i == 0) az else if (i == 1) bz else cz
                val pu = if (i == 0) u0 else if (i == 1) u1 else u2
                val pv = if (i == 0) v0 else if (i == 1) v1 else v2
                emit(l, px, py, pz, pu, pv, if (emissive) r * gain else r * lr * k, if (emissive) g * gain else g * lg * k,
                    if (emissive) b * gain else b * lb * k, wx, wy, wz, tx, ty, tz, emissive)
            }
        }
    }

    fun quad(
        x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float, x3: Float, y3: Float, z3: Float,
        r: Float, g: Float, b: Float, tex: Int = Tex.WHITE, emissive: Boolean = false,
        us: Float = 1f, vs: Float = 1f, uo: Float = 0f, vo: Float = 0f,
    ) {
        tri(x0, y0, z0, x1, y1, z1, x2, y2, z2, r, g, b, tex, emissive, uo, vo + vs, uo + us, vo + vs, uo + us, vo)
        tri(x0, y0, z0, x2, y2, z2, x3, y3, z3, r, g, b, tex, emissive, uo, vo + vs, uo + us, vo, uo, vo)
    }

    /** Pavé centré en (cx,cy,cz) de dimensions (sx,sy,sz) dans le repère courant. */
    fun box(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, r: Float, g: Float, b: Float, tex: Int = Tex.WHITE, emissive: Boolean = false, texScale: Float = 1f) {
        val x0 = cx - sx / 2; val x1 = cx + sx / 2
        val y0 = cy - sy / 2; val y1 = cy + sy / 2
        val z0 = cz - sz / 2; val z1 = cz + sz / 2
        val us = if (tex == Tex.WHITE) 1f else texScale * 2f
        quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, b, tex, emissive, sx * us, sy * us)
        quad(x0, y1, z0, x1, y1, z0, x1, y0, z0, x0, y0, z0, r, g, b, tex, emissive, sx * us, sy * us)
        quad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r, g, b, tex, emissive, sx * us, sz * us)
        quad(x1, y1, z0, x0, y1, z0, x0, y1, z1, x1, y1, z1, r, g, b, tex, emissive, sx * us, sz * us)
        quad(x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1, r, g, b, tex, emissive, sy * us, sz * us)
        quad(x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, r, g, b, tex, emissive, sy * us, sz * us)
    }

    /** Octaèdre (cristaux, projectiles, yeux). */
    fun octa(cx: Float, cy: Float, cz: Float, rx: Float, ry: Float, rz: Float, r: Float, g: Float, b: Float, emissive: Boolean = false) {
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            val pxi = OX[i] * rx; val pyi = OY[i] * ry; val pxj = OX[j] * rx; val pyj = OY[j] * ry
            tri(cx + pxi, cy + pyi, cz, cx + pxj, cy + pyj, cz, cx, cy, cz + rz, r, g, b, Tex.WHITE, emissive)
            tri(cx + pxj, cy + pyj, cz, cx + pxi, cy + pyi, cz, cx, cy, cz - rz, r * 0.8f, g * 0.8f, b * 0.8f, Tex.WHITE, emissive)
        }
    }

    private val nbuf = FloatArray(9)

    /** Ellipsoïde lisse (formes organiques). [seg] segments en longitude, seg/2 en latitude. */
    fun ellipsoid(cx: Float, cy: Float, cz: Float, rx: Float, ry: Float, rz: Float, r: Float, g: Float, b: Float,
                  tex: Int = Tex.SKIN, emissive: Boolean = false, seg: Int = lod, uvScale: Float = 1f) {
        val rings = max(3, seg / 2)
        for (j in 0 until rings) {
            val t0 = PI * j / rings; val t1 = PI * (j + 1) / rings
            val st0 = sin(t0); val ct0 = cos(t0); val st1 = sin(t1); val ct1 = cos(t1)
            for (i in 0 until seg) {
                val p0 = 2f * PI * i / seg; val p1 = 2f * PI * (i + 1) / seg
                val cp0 = cos(p0); val sp0 = sin(p0); val cp1 = cos(p1); val sp1 = sin(p1)
                // Sommets (a,b sur l'anneau j ; c,d sur j+1)
                val ax = st0 * cp0; val ay = st0 * sp0; val az = ct0
                val bx = st0 * cp1; val by = st0 * sp1; val bz = ct0
                val qx = st1 * cp0; val qy = st1 * sp0; val qz = ct1
                val dx = st1 * cp1; val dy = st1 * sp1; val dz = ct1
                val ua = i.toFloat() / seg * uvScale * 2f; val ub = (i + 1f) / seg * uvScale * 2f
                val va = j.toFloat() / rings * uvScale; val vb = (j + 1f) / rings * uvScale
                if (j > 0) {
                    setN(ax / rx, ay / ry, az / rz, qx / rx, qy / ry, qz / rz, bx / rx, by / ry, bz / rz)
                    tri(cx + ax * rx, cy + ay * ry, cz + az * rz, cx + qx * rx, cy + qy * ry, cz + qz * rz, cx + bx * rx, cy + by * ry, cz + bz * rz,
                        r, g, b, tex, emissive, ua, va, ua, vb, ub, va, nbuf)
                }
                if (j < rings - 1) {
                    setN(bx / rx, by / ry, bz / rz, qx / rx, qy / ry, qz / rz, dx / rx, dy / ry, dz / rz)
                    tri(cx + bx * rx, cy + by * ry, cz + bz * rz, cx + qx * rx, cy + qy * ry, cz + qz * rz, cx + dx * rx, cy + dy * ry, cz + dz * rz,
                        r, g, b, tex, emissive, ub, va, ua, vb, ub, vb, nbuf)
                }
            }
        }
    }

    private fun setN(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float, g: Float, h: Float, i: Float) {
        nbuf[0] = a; nbuf[1] = b; nbuf[2] = c; nbuf[3] = d; nbuf[4] = e; nbuf[5] = f; nbuf[6] = g; nbuf[7] = h; nbuf[8] = i
    }

    /** Prisme à n côtés (cylindre lissé) d'axe Z. */
    fun cyl(cx: Float, cy: Float, z0: Float, z1: Float, rad: Float, n: Int, r: Float, g: Float, b: Float, tex: Int = Tex.WHITE, emissive: Boolean = false, rTop: Float = rad) {
        val seg = max(n, 8)
        for (i in 0 until seg) {
            val a0 = i * 6.2831855f / seg; val a1 = (i + 1) * 6.2831855f / seg
            val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
            val u0 = i * 2f / seg; val u1 = (i + 1) * 2f / seg
            setN(c0, s0, 0f, c1, s1, 0f, c1, s1, 0f)
            tri(cx + c0 * rad, cy + s0 * rad, z0, cx + c1 * rad, cy + s1 * rad, z0, cx + c1 * rTop, cy + s1 * rTop, z1, r, g, b, tex, emissive, u0, 1f, u1, 1f, u1, 0f, nbuf)
            setN(c0, s0, 0f, c1, s1, 0f, c0, s0, 0f)
            tri(cx + c0 * rad, cy + s0 * rad, z0, cx + c1 * rTop, cy + s1 * rTop, z1, cx + c0 * rTop, cy + s0 * rTop, z1, r, g, b, tex, emissive, u0, 1f, u1, 0f, u0, 0f, nbuf)
            tri(cx, cy, z1, cx + c0 * rTop, cy + s0 * rTop, z1, cx + c1 * rTop, cy + s1 * rTop, z1, r, g, b, tex, emissive, 0.5f, 0.5f, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f)
            tri(cx, cy, z0, cx + c1 * rad, cy + s1 * rad, z0, cx + c0 * rad, cy + s0 * rad, z0, r * 0.7f, g * 0.7f, b * 0.7f, tex, emissive, 0.5f, 0.5f, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f)
        }
    }

    /** Cylindre d'axe X (canons d'armes). */
    fun cylX(x0: Float, x1: Float, cy: Float, cz: Float, rad: Float, n: Int, r: Float, g: Float, b: Float, emissive: Boolean = false, rEnd: Float = rad, tex: Int = Tex.METAL) {
        xf.push()
        xf.translate(x0, cy, cz)
        xf.rotY(1.5707964f)
        cyl(0f, 0f, 0f, x1 - x0, rad, n, r, g, b, tex, emissive, rEnd)
        xf.pop()
    }

    /** Dessine chaque liste ; [material] lie les textures et paramètres du matériau. */
    fun draw(gl: Gl, stream: StreamBuffer, material: (Int) -> Unit) {
        for (t in lists.indices) {
            val l = lists[t]
            if (l.size == 0) continue
            stream.upload(l.data, l.size)
            material(t)
            Attribs.world(gl)
            gl.drawArrays(GL.TRIANGLES, 0, l.size / STRIDE)
        }
    }
}

/** Pointeurs d'attributs des différents formats de sommets. */
object Attribs {
    fun world(gl: Gl) {
        gl.vertexAttribPointer(0, 3, 68, 0)
        gl.vertexAttribPointer(1, 2, 68, 12)
        gl.vertexAttribPointer(2, 3, 68, 20)
        gl.vertexAttribPointer(3, 3, 68, 32)
        gl.vertexAttribPointer(4, 3, 68, 44)
        gl.vertexAttribPointer(5, 3, 68, 56)
    }

    /** Active exactement les [n] premiers attributs (les autres sont désactivés). */
    fun enable(gl: Gl, n: Int) {
        for (i in 0 until 6) if (i < n) gl.enableVertexAttribArray(i) else gl.disableVertexAttribArray(i)
    }
}

/** Particules lumineuses additives (étincelles, flammes) en panneaux face caméra. */
class FxBatch {
    val list = FloatList(8192)
    // Vecteurs droite/haut de la caméra
    var rx = 1f; var ry = 0f; var rz = 0f
    var ux = 0f; var uy = 0f; var uz = 1f

    fun clear() = list.clear()

    fun sprite(x: Float, y: Float, z: Float, size: Float, r: Float, g: Float, b: Float, a: Float) {
        val ax = (rx + ux) * size; val ay = (ry + uy) * size; val az = (rz + uz) * size
        val bx = (rx - ux) * size; val by = (ry - uy) * size; val bz = (rz - uz) * size
        v(x - ax, y - ay, z - az, 0f, 1f, r, g, b, a)
        v(x + bx, y + by, z + bz, 1f, 1f, r, g, b, a)
        v(x + ax, y + ay, z + az, 1f, 0f, r, g, b, a)
        v(x - ax, y - ay, z - az, 0f, 1f, r, g, b, a)
        v(x + ax, y + ay, z + az, 1f, 0f, r, g, b, a)
        v(x - bx, y - by, z - bz, 0f, 0f, r, g, b, a)
    }

    /** Décalcomanie plaquée sur une surface de normale (nx,ny,nz), légèrement décollée pour éviter le scintillement. */
    fun decal(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, size: Float, rot: Float, r: Float, g: Float, b: Float, a: Float) {
        // Base tangente
        var tx: Float; var ty: Float; var tz: Float
        if (kotlin.math.abs(nz) > 0.9f) { tx = 1f; ty = 0f; tz = 0f } else { tx = -ny; ty = nx; tz = 0f }
        val tl = sqrt(tx * tx + ty * ty + tz * tz); tx /= tl; ty /= tl; tz /= tl
        val bx = ny * tz - nz * ty; val by = nz * tx - nx * tz; val bz = nx * ty - ny * tx
        val c = cos(rot) * size; val s = sin(rot) * size
        val ax = tx * c + bx * s; val ay = ty * c + by * s; val az = tz * c + bz * s
        val qx = -tx * s + bx * c; val qy = -ty * s + by * c; val qz = -tz * s + bz * c
        val ox = x + nx * 0.006f; val oy = y + ny * 0.006f; val oz = z + nz * 0.006f
        v(ox - ax - qx, oy - ay - qy, oz - az - qz, 0f, 1f, r, g, b, a)
        v(ox + ax - qx, oy + ay - qy, oz + az - qz, 1f, 1f, r, g, b, a)
        v(ox + ax + qx, oy + ay + qy, oz + az + qz, 1f, 0f, r, g, b, a)
        v(ox - ax - qx, oy - ay - qy, oz - az - qz, 0f, 1f, r, g, b, a)
        v(ox + ax + qx, oy + ay + qy, oz + az + qz, 1f, 0f, r, g, b, a)
        v(ox - ax + qx, oy - ay + qy, oz - az + qz, 0f, 0f, r, g, b, a)
    }

    /** Trait lumineux orienté vers la caméra (traçantes). */
    fun beam(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, width: Float, cx: Float, cy: Float, cz: Float,
             r: Float, g: Float, b: Float, a: Float) {
        val dx = x1 - x0; val dy = y1 - y0; val dz = z1 - z0
        val tx = cx - x0; val ty = cy - y0; val tz = cz - z0
        var px = dy * tz - dz * ty; var py = dz * tx - dx * tz; var pz = dx * ty - dy * tx
        val pl = sqrt(px * px + py * py + pz * pz)
        if (pl < 1e-6f) return
        px = px / pl * width; py = py / pl * width; pz = pz / pl * width
        v(x0 - px, y0 - py, z0 - pz, 0.5f, 0f, r, g, b, a * 0.4f)
        v(x0 + px, y0 + py, z0 + pz, 0.5f, 1f, r, g, b, a * 0.4f)
        v(x1 + px, y1 + py, z1 + pz, 0.5f, 1f, r, g, b, a)
        v(x0 - px, y0 - py, z0 - pz, 0.5f, 0f, r, g, b, a * 0.4f)
        v(x1 + px, y1 + py, z1 + pz, 0.5f, 1f, r, g, b, a)
        v(x1 - px, y1 - py, z1 - pz, 0.5f, 0f, r, g, b, a)
    }

    /** Faisceau lumineux conique (rendu additif) : intense en haut, nul en bas. */
    fun shaft(x: Float, y: Float, zTop: Float, zBot: Float, rTop: Float, rBot: Float, r: Float, g: Float, b: Float, a: Float) {
        val n = 8
        for (i in 0 until n) {
            val a0 = i * 6.2831855f / n; val a1 = (i + 1) * 6.2831855f / n
            val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
            v(x + c0 * rTop, y + s0 * rTop, zTop, 0.5f, 0.5f, r, g, b, a)
            v(x + c1 * rTop, y + s1 * rTop, zTop, 0.5f, 0.5f, r, g, b, a)
            v(x + c1 * rBot, y + s1 * rBot, zBot, 0.5f, 0.5f, r, g, b, 0f)
            v(x + c0 * rTop, y + s0 * rTop, zTop, 0.5f, 0.5f, r, g, b, a)
            v(x + c1 * rBot, y + s1 * rBot, zBot, 0.5f, 0.5f, r, g, b, 0f)
            v(x + c0 * rBot, y + s0 * rBot, zBot, 0.5f, 0.5f, r, g, b, 0f)
        }
    }

    private fun v(x: Float, y: Float, z: Float, u: Float, vv: Float, r: Float, g: Float, b: Float, a: Float) {
        list.ensure(9)
        val d = list.data; var s = list.size
        d[s++] = x; d[s++] = y; d[s++] = z; d[s++] = u; d[s++] = vv; d[s++] = r; d[s++] = g; d[s++] = b; d[s++] = a
        list.size = s
    }

    fun draw(gl: Gl, stream: StreamBuffer) {
        if (list.size == 0) return
        stream.upload(list.data, list.size)
        gl.vertexAttribPointer(0, 3, 36, 0)
        gl.vertexAttribPointer(1, 2, 36, 12)
        gl.vertexAttribPointer(2, 4, 36, 20)
        gl.drawArrays(GL.TRIANGLES, 0, list.size / 9)
    }
}

/** Interface 2D : rectangles texturés en pixels écran. */
class HudBatch(private val gl: Gl, private val stream: StreamBuffer) {
    private val list = FloatList(16384)
    private var tex = -1

    fun begin() { list.clear(); tex = -1 }

    fun texture(t: Int) {
        if (t != tex) { flush(); tex = t; gl.bindTexture(t) }
    }

    fun rect(x0: Float, y0: Float, x1: Float, y1: Float, u0: Float, v0: Float, u1: Float, v1: Float, r: Float, g: Float, b: Float, a: Float) {
        v(x0, y0, u0, v0, r, g, b, a); v(x1, y0, u1, v0, r, g, b, a); v(x1, y1, u1, v1, r, g, b, a)
        v(x0, y0, u0, v0, r, g, b, a); v(x1, y1, u1, v1, r, g, b, a); v(x0, y1, u0, v1, r, g, b, a)
    }

    /** Quadrilatère quelconque (rotation des flèches de l'automap). */
    fun quad(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, u0: Float, v0: Float, u1: Float, v1: Float, r: Float, g: Float, b: Float, a: Float) {
        v(x0, y0, u0, v0, r, g, b, a); v(x1, y1, u1, v0, r, g, b, a); v(x2, y2, u1, v1, r, g, b, a)
        v(x0, y0, u0, v0, r, g, b, a); v(x2, y2, u1, v1, r, g, b, a); v(x3, y3, u0, v1, r, g, b, a)
    }

    private fun v(x: Float, y: Float, u: Float, vv: Float, r: Float, g: Float, b: Float, a: Float) {
        list.ensure(8)
        val d = list.data; var s = list.size
        d[s++] = x; d[s++] = y; d[s++] = u; d[s++] = vv; d[s++] = r; d[s++] = g; d[s++] = b; d[s++] = a
        list.size = s
    }

    fun flush() {
        if (list.size == 0) return
        stream.upload(list.data, list.size)
        gl.vertexAttribPointer(0, 2, 32, 0)
        gl.vertexAttribPointer(1, 2, 32, 8)
        gl.vertexAttribPointer(2, 4, 32, 16)
        gl.drawArrays(GL.TRIANGLES, 0, list.size / 8)
        list.clear()
    }
}
