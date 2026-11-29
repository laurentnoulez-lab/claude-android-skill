package io.quarantaine.gfx

/** Shaders GLSL ES 1.00 (compatibles OpenGL ES 2.0 sur tous les téléphones Android). */
object Shaders {
    private const val PREC = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
"""

    /** Attributs du décor et des objets : position, uv, lumière précalculée, normale, tangente, direction de lumière dominante. */
    val WORLD_ATTRIBS = arrayOf("a_pos", "a_uv", "a_col", "a_nrm", "a_tan", "a_ldir")

    const val WORLD_VS = """
uniform mat4 u_mvp;
attribute vec3 a_pos;
attribute vec2 a_uv;
attribute vec3 a_col;
attribute vec3 a_nrm;
attribute vec3 a_tan;
attribute vec3 a_ldir;
varying vec2 v_uv;
varying vec3 v_col;
varying vec3 v_wpos;
varying vec3 v_nrm;
varying vec3 v_tan;
varying vec3 v_ldir;
void main() {
    v_uv = a_uv;
    v_col = a_col;
    v_wpos = a_pos;
    v_nrm = a_nrm;
    v_tan = a_tan;
    v_ldir = a_ldir;
    gl_Position = u_mvp * vec4(a_pos, 1.0);
}
"""

    /**
     * Éclairage par pixel : relief (normal map), reflets spéculaires de la lumière dominante précalculée
     * et des 4 lumières dynamiques, émission, brouillard. [u_exposure] = 0,5 avec post-traitement (marge HDR).
     */
    const val WORLD_FS = PREC + """
uniform sampler2D u_tex;
uniform sampler2D u_nrmTex;
uniform sampler2D u_emiTex;
uniform vec3 u_cam;
uniform vec3 u_fog;
uniform float u_fogd;
uniform vec2 u_scroll;
uniform vec4 u_lp[4];
uniform vec3 u_lc[4];
uniform float u_specPow;
uniform float u_specStr;
uniform float u_emiGain;
uniform float u_exposure;
uniform vec3 u_bake;
uniform float u_rim;
varying vec2 v_uv;
varying vec3 v_col;
varying vec3 v_wpos;
varying vec3 v_nrm;
varying vec3 v_tan;
varying vec3 v_ldir;
void main() {
    vec2 uv = v_uv + u_scroll;
    vec4 t = texture2D(u_tex, uv);
    vec4 ns = texture2D(u_nrmTex, uv);
    vec3 ng = normalize(v_nrm);
    vec3 tg = normalize(v_tan - ng * dot(ng, v_tan));
    vec3 bt = cross(ng, tg);
    vec2 nxy = ns.rg * 2.0 - 1.0;
    vec3 n = normalize(tg * nxy.x + bt * nxy.y + ng * sqrt(max(0.05, 1.0 - dot(nxy, nxy))));
    vec3 v = normalize(u_cam - v_wpos);
    float s = length(v_ldir);
    vec3 l = s > 0.001 ? v_ldir / s : ng;
    float geo = max(dot(ng, l), 0.0) + 0.3;
    float det = max(dot(n, l), 0.0) + 0.3;
    vec3 baked = v_col * u_bake;
    vec3 light = baked * mix(1.0, det / geo, min(s * 1.3, 1.0));
    float gloss = ns.b;
    float shin = u_specPow * (0.35 + gloss);
    vec3 spec = baked * (min(s * 1.5, 1.0) * pow(max(dot(n, normalize(l + v)), 0.0), shin));
    float fres = 1.0 - max(dot(n, v), 0.0);
    light += baked * (fres * fres * fres * u_rim);
    for (int i = 0; i < 4; i++) {
        vec3 d = u_lp[i].xyz - v_wpos;
        float r = u_lp[i].w;
        float a = max(0.0, 1.0 - dot(d, d) / (r * r));
        a *= a;
        vec3 ld = normalize(d + vec3(0.0, 0.0, 0.0001));
        light += u_lc[i] * (a * (max(dot(n, ld), 0.0) * 0.85 + 0.15));
        spec += u_lc[i] * (a * pow(max(dot(n, normalize(ld + v)), 0.0), shin));
    }
    vec3 c = t.rgb * light + spec * (gloss * u_specStr) + texture2D(u_emiTex, uv).rgb * u_emiGain;
    float f = exp(-length(v_wpos - u_cam) * u_fogd);
    gl_FragColor = vec4(mix(u_fog, c, f) * u_exposure, 1.0);
}
"""

    const val FX_VS = """
uniform mat4 u_mvp;
uniform vec3 u_cam;
uniform float u_fogd;
uniform float u_alphaFog;
uniform float u_exposure;
attribute vec3 a_pos;
attribute vec2 a_uv;
attribute vec4 a_col;
varying vec2 v_uv;
varying vec4 v_col;
void main() {
    v_uv = a_uv;
    float f = exp(-length(a_pos - u_cam) * u_fogd);
    v_col = vec4(a_col.rgb * mix(f, 1.0, u_alphaFog) * u_exposure, a_col.a * mix(1.0, f, u_alphaFog));
    gl_Position = u_mvp * vec4(a_pos, 1.0);
}
"""

    const val FX_FS = PREC + """
uniform sampler2D u_tex;
varying vec2 v_uv;
varying vec4 v_col;
void main() {
    vec4 t = texture2D(u_tex, v_uv);
    gl_FragColor = vec4(t.rgb * v_col.rgb, t.a * v_col.a);
}
"""

    const val SKY_VS = """
attribute vec2 a_pos;
varying vec2 v_ndc;
void main() {
    v_ndc = a_pos;
    gl_Position = vec4(a_pos, 0.9999, 1.0);
}
"""

    /** Ciel d'Io : espace étoilé, lueur sulfureuse à l'horizon et Jupiter géante avec ses bandes. */
    const val SKY_FS = PREC + """
uniform vec3 u_fwd;
uniform vec3 u_right;
uniform vec3 u_up;
uniform vec2 u_tan;
uniform float u_time;
uniform float u_exposure;
varying vec2 v_ndc;
float hash(vec3 p) {
    p = fract(p * 0.3183099 + vec3(0.1, 0.2, 0.3));
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}
void main() {
    vec3 dir = normalize(u_fwd + v_ndc.x * u_tan.x * u_right + v_ndc.y * u_tan.y * u_up);
    float h = max(dir.z, 0.0);
    vec3 col = vec3(0.012, 0.010, 0.025);
    col += vec3(0.30, 0.16, 0.05) * pow(1.0 - h, 8.0);
    vec3 sp = floor(dir * 260.0);
    float s = hash(sp);
    if (s > 0.996) col += vec3(0.8, 0.85, 1.0) * (s - 0.996) * 260.0 * (0.6 + 0.4 * sin(u_time * 3.0 + s * 100.0));
    vec3 jd = normalize(vec3(0.55, 0.62, 0.45));
    float cr = 0.26;
    float ca = dot(dir, jd);
    col += vec3(0.25, 0.16, 0.10) * pow(max(ca, 0.0), 60.0) * 0.8;
    if (ca > cos(cr)) {
        vec3 jx = normalize(cross(jd, vec3(0.0, 0.0, 1.0)));
        vec3 jy = cross(jx, jd);
        vec2 q = vec2(dot(dir, jx), dot(dir, jy)) / sin(cr);
        float r2 = dot(q, q);
        if (r2 < 1.0) {
            float lat = q.y + 0.08 * sin(q.x * 4.0 + q.y * 9.0 + u_time * 0.05) + 0.02 * sin(q.x * 17.0 + q.y * 31.0);
            float band = sin(lat * 22.0) * 0.5 + 0.5;
            float band2 = sin(lat * 47.0 + 1.3) * 0.5 + 0.5;
            float band3 = sin(lat * 97.0 + q.x * 3.0) * 0.5 + 0.5;
            vec3 jc = mix(vec3(0.62, 0.43, 0.30), vec3(0.93, 0.85, 0.70), band);
            jc = mix(jc, vec3(0.55, 0.32, 0.22), band2 * 0.35);
            jc *= 0.92 + band3 * 0.08;
            vec2 spot = (q - vec2(0.32, -0.38)) * vec2(1.0, 2.2);
            jc = mix(jc, vec3(0.75, 0.30, 0.18), smoothstep(0.17, 0.10, length(spot)));
            float limb = sqrt(1.0 - r2);
            vec3 n = vec3(q, limb);
            float sun = clamp(dot(n, normalize(vec3(-0.6, 0.3, 0.75))) * 1.2 + 0.08, 0.0, 1.0);
            jc *= (0.25 + 0.75 * limb) * sun * 1.15;
            float edge = smoothstep(1.0, 0.96, r2);
            col = mix(col, jc, edge);
        }
    }
    gl_FragColor = vec4(col * u_exposure, 1.0);
}
"""

    const val HUD_VS = """
uniform vec2 u_screen;
attribute vec2 a_pos;
attribute vec2 a_uv;
attribute vec4 a_col;
varying vec2 v_uv;
varying vec4 v_col;
void main() {
    v_uv = a_uv;
    v_col = a_col;
    gl_Position = vec4(a_pos.x / u_screen.x * 2.0 - 1.0, 1.0 - a_pos.y / u_screen.y * 2.0, 0.0, 1.0);
}
"""

    const val HUD_FS = PREC + """
uniform sampler2D u_tex;
varying vec2 v_uv;
varying vec4 v_col;
void main() {
    gl_FragColor = texture2D(u_tex, v_uv) * v_col;
}
"""

    // ------------------------------------------------------------------ post-traitement

    const val QUAD_VS = """
attribute vec2 a_pos;
varying vec2 v_uv;
void main() {
    v_uv = a_pos * 0.5 + 0.5;
    gl_Position = vec4(a_pos, 0.0, 1.0);
}
"""

    /** Extraction des zones très lumineuses + réduction (4 échantillons). */
    const val BRIGHT_FS = PREC + """
uniform sampler2D u_tex;
uniform vec2 u_texel;
uniform float u_threshold;
varying vec2 v_uv;
void main() {
    vec3 c = texture2D(u_tex, v_uv + vec2(-u_texel.x, -u_texel.y)).rgb;
    c += texture2D(u_tex, v_uv + vec2(u_texel.x, -u_texel.y)).rgb;
    c += texture2D(u_tex, v_uv + vec2(-u_texel.x, u_texel.y)).rgb;
    c += texture2D(u_tex, v_uv + vec2(u_texel.x, u_texel.y)).rgb;
    c *= 0.5;
    vec3 b = max(c - vec3(u_threshold), vec3(0.0));
    gl_FragColor = vec4(b * 0.5, 1.0);
}
"""

    /** Flou gaussien séparable (9 points via 5 lectures filtrées). */
    const val BLUR_FS = PREC + """
uniform sampler2D u_tex;
uniform vec2 u_dir;
varying vec2 v_uv;
void main() {
    vec3 c = texture2D(u_tex, v_uv).rgb * 0.2270270;
    c += texture2D(u_tex, v_uv + u_dir * 1.3846154).rgb * 0.3162162;
    c += texture2D(u_tex, v_uv - u_dir * 1.3846154).rgb * 0.3162162;
    c += texture2D(u_tex, v_uv + u_dir * 3.2307692).rgb * 0.0702703;
    c += texture2D(u_tex, v_uv - u_dir * 3.2307692).rgb * 0.0702703;
    gl_FragColor = vec4(c, 1.0);
}
"""

    /** Composition finale : halo lumineux, courbe de tons cinéma, étalonnage, vignettage, grain. */
    const val COMPOSITE_FS = PREC + """
uniform sampler2D u_scene;
uniform sampler2D u_bloom;
uniform float u_bloomStr;
uniform float u_time;
uniform float u_gain;
varying vec2 v_uv;
void main() {
    vec3 c = texture2D(u_scene, v_uv).rgb * 2.0;
    c += texture2D(u_bloom, v_uv).rgb * 2.0 * u_bloomStr;
    c *= u_gain;
    c = (c * (2.51 * c + 0.03)) / (c * (2.43 * c + 0.59) + 0.14);
    float l = dot(c, vec3(0.299, 0.587, 0.114));
    c = mix(vec3(l), c, 1.1);
    c *= mix(vec3(0.93, 1.0, 1.07), vec3(1.05, 1.0, 0.94), smoothstep(0.05, 0.7, l));
    vec2 q = v_uv - 0.5;
    c *= 1.0 - dot(q, q) * 0.85;
    float g = fract(sin(dot(gl_FragCoord.xy + vec2(u_time * 61.0, u_time * 17.0), vec2(12.9898, 78.233))) * 43758.5453);
    c += (g - 0.5) * 0.03;
    gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""
}
