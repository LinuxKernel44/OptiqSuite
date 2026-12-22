package io.github.linuxkernel44.optiq.editor.photo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.opengl.EGL14
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Offscreen OpenGL ES 3 renderer. The preview and the export run the same shader, so what is
 * exported is what was seen. Large images are rendered in tiles.
 *
 * Every method must be called on the same thread.
 */
class PhotoRenderer(private val tileSize: Int = 2048) {

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var source = 0
    private var target = 0
    private var framebuffer = 0
    private var maxTexture = 0

    var sourceWidth = 0
        private set
    var sourceHeight = 0
        private set

    fun setSource(bitmap: Bitmap) {
        ensureContext()
        makeCurrent()
        val scale = min(1f, maxTexture.toFloat() / maxOf(bitmap.width, bitmap.height))
        val usable = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
        } else {
            bitmap
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, source)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, usable, 0)
        sourceWidth = usable.width
        sourceHeight = usable.height
        check("upload")
    }

    /** Renders [adjustments] into a bitmap of the edited size, or into [reuse] if it matches. */
    fun render(adjustments: Adjustments, reuse: Bitmap? = null): Bitmap {
        ensureContext()
        val (width, height) = adjustments.outputSize(sourceWidth, sourceHeight)
        val output = reuse?.takeIf { it.width == width && it.height == height && it.isMutable }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        setUniforms(adjustments, width, height)
        if (width <= tileSize && height <= tileSize) {
            output.copyPixelsFromBuffer(renderTile(0, 0, width, height))
        } else {
            val canvas = Canvas(output)
            for (y in 0 until height step tileSize) {
                for (x in 0 until width step tileSize) {
                    val w = min(tileSize, width - x)
                    val h = min(tileSize, height - y)
                    val tile = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    tile.copyPixelsFromBuffer(renderTile(x, y, w, h))
                    canvas.drawBitmap(tile, x.toFloat(), y.toFloat(), null)
                    tile.recycle()
                }
            }
        }
        return output
    }

    /** Needed after another renderer has used this thread. */
    fun makeCurrent() {
        if (display != EGL14.EGL_NO_DISPLAY) EGL14.eglMakeCurrent(display, surface, surface, context)
    }

    fun release() {
        if (display == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
        // The display is shared with the UI toolkit, so it is left initialized.
        display = EGL14.EGL_NO_DISPLAY
    }

    private fun renderTile(x: Int, y: Int, width: Int, height: Int): ByteBuffer {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, target)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, target, 0)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, source)
        uniform2("uOrigin", x.toFloat(), y.toFloat())
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        val pixels = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
        GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
        check("render")
        pixels.rewind()
        return pixels
    }

    private fun setUniforms(a: Adjustments, width: Int, height: Int) {
        GLES30.glUseProgram(program)
        uniform2("uSize", width.toFloat(), height.toFloat())
        uniform1("uExposure", a.exposure / 100f)
        uniform1("uContrast", a.contrast / 100f)
        uniform1("uHighlights", a.highlights / 100f)
        uniform1("uShadows", a.shadows / 100f)
        uniform1("uTemperature", a.temperature / 100f)
        uniform1("uTint", a.tint / 100f)
        uniform1("uSaturation", a.saturation / 100f)
        uniform1("uVignette", a.vignette / 100f)
        GLES30.glUniform1i(location("uTurns"), a.quarterTurns)
        GLES30.glUniform1i(location("uMirrored"), if (a.mirrored) 1 else 0)
    }

    private fun location(name: String) = GLES30.glGetUniformLocation(program, name)
    private fun uniform1(name: String, value: Float) = GLES30.glUniform1f(location(name), value)
    private fun uniform2(name: String, x: Float, y: Float) = GLES30.glUniform2f(location(name), x, y)

    private fun ensureContext() {
        if (display != EGL14.EGL_NO_DISPLAY) return
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL is unavailable" }
        val attributes = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val count = IntArray(1)
        EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0)
        check(count[0] > 0) { "No OpenGL ES 3 configuration" }
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        surface = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "OpenGL could not start" }

        program = link(VERTEX, FRAGMENT)
        val names = IntArray(2)
        GLES30.glGenTextures(2, names, 0)
        source = names[0]
        target = names[1]
        for (texture in names) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        }
        val framebuffers = IntArray(1)
        GLES30.glGenFramebuffers(1, framebuffers, 0)
        framebuffer = framebuffers[0]
        val limit = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, limit, 0)
        maxTexture = limit[0]
    }

    private fun link(vertex: String, fragment: String): Int {
        fun compile(type: Int, code: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, code)
            GLES30.glCompileShader(shader)
            val status = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
            check(status[0] == GLES30.GL_TRUE) { "Shader error: ${GLES30.glGetShaderInfoLog(shader)}" }
            return shader
        }
        val id = GLES30.glCreateProgram()
        GLES30.glAttachShader(id, compile(GLES30.GL_VERTEX_SHADER, vertex))
        GLES30.glAttachShader(id, compile(GLES30.GL_FRAGMENT_SHADER, fragment))
        GLES30.glLinkProgram(id)
        val status = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, status, 0)
        check(status[0] == GLES30.GL_TRUE) { "Program error: ${GLES30.glGetProgramInfoLog(id)}" }
        return id
    }

    private fun check(step: String) {
        val error = GLES30.glGetError()
        check(error == GLES30.GL_NO_ERROR) { "OpenGL error $error during $step" }
    }

    private companion object {
        const val VERTEX = """#version 300 es
void main() {
    vec2 corner = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    gl_Position = vec4(corner * 2.0 - 1.0, 0.0, 1.0);
}"""

        // Row 0 of the framebuffer is read back as the top row of the bitmap, so no flip is needed.
        const val FRAGMENT = """#version 300 es
precision highp float;
uniform sampler2D uImage;
uniform vec2 uSize;
uniform vec2 uOrigin;
uniform float uExposure, uContrast, uHighlights, uShadows, uTemperature, uTint, uSaturation, uVignette;
uniform int uTurns;
uniform int uMirrored;
out vec4 outColor;

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

vec3 toLinear(vec3 c) {
    return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(0.04045, c));
}

vec3 toSrgb(vec3 c) {
    return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c));
}

void main() {
    vec2 uv = (uOrigin + gl_FragCoord.xy) / uSize;
    vec2 p = uv;
    if (uMirrored == 1) p.x = 1.0 - p.x;
    if (uTurns == 1) p = vec2(p.y, 1.0 - p.x);
    else if (uTurns == 2) p = 1.0 - p;
    else if (uTurns == 3) p = vec2(1.0 - p.y, p.x);

    vec3 c = toLinear(texture(uImage, p).rgb);

    // White balance and exposure act on light, so they are applied in linear space.
    c *= vec3(1.0 + 0.30 * uTemperature, 1.0, 1.0 - 0.30 * uTemperature);
    c *= vec3(1.0 + 0.12 * uTint, 1.0 - 0.22 * uTint, 1.0 + 0.12 * uTint);
    c *= pow(2.0, 2.0 * uExposure);
    vec3 g = toSrgb(clamp(c, 0.0, 1.0));

    // Both curves keep black and white in place and never reverse tones.
    float l = dot(g, LUMA);
    g += uShadows * l * (1.0 - l) * (1.0 - l) + uHighlights * l * l * (1.0 - l);
    g = clamp(g, 0.0, 1.0);

    if (uContrast > 0.0) g = mix(g, g * g * (3.0 - 2.0 * g), uContrast);
    else g = mix(g, 0.5 + (g - 0.5) * 0.5, -uContrast);

    g = mix(vec3(dot(g, LUMA)), g, 1.0 + uSaturation);

    float d = length(uv - 0.5) / 0.7071;
    g *= 1.0 - 0.7 * uVignette * smoothstep(0.35, 1.0, d);

    outColor = vec4(clamp(g, 0.0, 1.0), 1.0);
}"""
    }
}
