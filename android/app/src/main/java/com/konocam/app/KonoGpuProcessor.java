package com.konocam.app;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import com.getcapacitor.JSObject;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.List;

final class KonoGpuProcessor {
    private static final int EGL_OPENGL_ES2_BIT = 4;
    private static final float[] VERTICES = {
        -1f, -1f, 0f, 1f,
         1f, -1f, 1f, 1f,
        -1f,  1f, 0f, 0f,
         1f,  1f, 1f, 0f,
    };

    static final String VERTEX_SHADER = """
        attribute vec2 aPosition;
        attribute vec2 aTexCoord;
        varying vec2 vTexCoord;
        void main() {
            gl_Position = vec4(aPosition, 0.0, 1.0);
            vTexCoord = aTexCoord;
        }
        """;

    static final String FRAGMENT_SHADER = """
        precision highp float;
        varying vec2 vTexCoord;
        uniform sampler2D uSource;
        uniform sampler2D uCameraLut;
        uniform float uSourceFbo;
        uniform vec2 uPixel;
        uniform float uIntensity;
        uniform float uExposure;
        uniform float uContrast;
        uniform float uSaturation;
        uniform float uTemperature;
        uniform float uTint;
        uniform float uFade;
        uniform float uHighlight;
        uniform float uShadow;
        uniform float uSharpen;
        uniform float uSoftness;
        """ + KonoFilmResponse.GLSL + """
        vec2 cubeUv(float slice, vec3 color) {
            float tileX = mod(slice, 8.0);
            float tileY = floor(slice / 8.0);
            return vec2(
                (tileX * 32.0 + color.r * 31.0 + 0.5) / 256.0,
                (tileY * 32.0 + color.g * 31.0 + 0.5) / 128.0
            );
        }

        vec3 sampleCube(sampler2D atlas, vec3 color) {
            float blue = clamp(color.b, 0.0, 1.0) * 31.0;
            float low = floor(blue);
            float high = min(31.0, low + 1.0);
            vec3 a = texture2D(atlas, cubeUv(low, clamp(color, 0.0, 1.0))).rgb;
            vec3 b = texture2D(atlas, cubeUv(high, clamp(color, 0.0, 1.0))).rgb;
            return mix(a, b, fract(blue));
        }

        vec3 sourceAt(vec2 uv) {
            if (uSourceFbo > 0.5) uv.y = 1.0 - uv.y;
            return texture2D(uSource, clamp(uv, vec2(0.0), vec2(1.0))).rgb;
        }

        void main() {
            vec3 source = sourceAt(vTexCoord);
            vec3 color = mix(source, sampleCube(uCameraLut, source), uIntensity);

            color *= exp2(uExposure);
            color = (color - 0.5) * (1.0 + uContrast) + 0.5;
            float luma = dot(color, vec3(0.2126, 0.7152, 0.0722));
            color = mix(vec3(luma), color, 1.0 + uSaturation);
            color += vec3(
                uTemperature * 0.12 + uTint * 0.05,
                uTemperature * 0.03 - uTint * 0.08,
                -uTemperature * 0.12 + uTint * 0.05
            );
            float shadowMask = 1.0 - smoothstep(0.12, 0.58, luma);
            color += vec3(uShadow * shadowMask * 0.20);
            float highlightMask = smoothstep(0.52, 0.98, luma);
            color -= vec3(uHighlight * highlightMask * 0.13);
            color = color * (1.0 - 0.12 * uFade) + vec3(0.12 * uFade);

            vec3 n = sourceAt(vTexCoord + vec2(0.0, -uPixel.y));
            vec3 s = sourceAt(vTexCoord + vec2(0.0, uPixel.y));
            vec3 e = sourceAt(vTexCoord + vec2(uPixel.x, 0.0));
            vec3 w = sourceAt(vTexCoord + vec2(-uPixel.x, 0.0));
            vec3 neighbor = (n + s + e + w) * 0.25;
            color += (source - neighbor) * uSharpen * 1.25;

            float softness = uFilmLab > 0.5 ? 0.15 : clamp(uSoftness / 3.0, 0.0, 1.0);
            float radius = uFilmLab > 0.5 ? 3.2 : 1.5 + softness * 2.5;
            vec3 soft = (
                sourceAt(vTexCoord + vec2(radius * uPixel.x, 0.0)) +
                sourceAt(vTexCoord - vec2(radius * uPixel.x, 0.0)) +
                sourceAt(vTexCoord + vec2(0.0, radius * uPixel.y)) +
                sourceAt(vTexCoord - vec2(0.0, radius * uPixel.y))
            ) * 0.25;
            vec2 centered = vTexCoord * 2.0 - 1.0;
            float edge = smoothstep(0.38, 1.12, length(centered));
            float softnessMix = uFilmLab > 0.5 ? (0.15 + edge * 0.18) : softness * (0.08 + edge * 0.28);
            color = mix(color, soft, softnessMix);

            if (uFilmLab > 0.5) {
                // Pro 400H disposable route: broad print glare, restrained red
                // halation, and one-element-lens falloff around the spectral LUT.
                float bloomRadius = 6.0;
                vec3 broad = (
                    sourceAt(vTexCoord + vec2(bloomRadius * uPixel.x, 0.0)) +
                    sourceAt(vTexCoord - vec2(bloomRadius * uPixel.x, 0.0)) +
                    sourceAt(vTexCoord + vec2(0.0, bloomRadius * uPixel.y)) +
                    sourceAt(vTexCoord - vec2(0.0, bloomRadius * uPixel.y))
                ) * 0.25;
                vec3 glare = max(broad - vec3(0.70), vec3(0.0)) / 0.30;
                color = 1.0 - (1.0 - color) * (1.0 - glare * 0.25);
                color.r += max(broad.r - source.r, 0.0) * 0.10;
                color *= 1.0 - 0.20 * edge * edge;
            }

            gl_FragColor = vec4(filmResponse(color, vTexCoord / uPixel), 1.0);
        }
        """;

    static final String OVERLAY_FRAGMENT_SHADER = """
        precision highp float;
        varying vec2 vTexCoord;
        uniform sampler2D uBase;
        uniform sampler2D uOverlay;
        uniform mat3 uDestinationToOverlay;
        uniform float uAlpha;
        uniform float uTiled;
        uniform int uBlendMode;
        uniform float uBaseUploaded;

        vec3 blendColors(vec3 base, vec3 overlay) {
            // NOMO's Water stage uses its polynomial GPUImage soft-light shader.
            if (uBlendMode == 4) return base * base + 2.0 * overlay * base * (1.0 - base);
            if (uBlendMode == 1) return base * overlay;
            if (uBlendMode == 2) return 1.0 - (1.0 - base) * (1.0 - overlay);
            if (uBlendMode == 3) {
                vec3 low = 2.0 * base * overlay;
                vec3 high = 1.0 - 2.0 * (1.0 - base) * (1.0 - overlay);
                return mix(low, high, step(vec3(0.5), base));
            }
            return overlay;
        }

        void main() {
            vec2 baseUv = vec2(vTexCoord.x, 1.0 - vTexCoord.y);
            if (uBaseUploaded > 0.5) baseUv.y = vTexCoord.y;
            vec4 base = texture2D(uBase, baseUv);
            vec2 overlayUv = (uDestinationToOverlay * vec3(vTexCoord, 1.0)).xy;
            bool inside = overlayUv.x >= 0.0 && overlayUv.x <= 1.0 && overlayUv.y >= 0.0 && overlayUv.y <= 1.0;
            if (uTiled > 0.5) overlayUv = fract(overlayUv);
            if (!inside && uTiled < 0.5) {
                gl_FragColor = base;
                return;
            }
            vec4 overlay = texture2D(uOverlay, overlayUv);
            float amount = clamp(overlay.a * uAlpha, 0.0, 1.0);
            // Android uploads premultiplied PNGs; blending expects straight color.
            vec3 overlayColor = overlay.a > 0.0 ? overlay.rgb / overlay.a : vec3(0.0);
            gl_FragColor = vec4(mix(base.rgb, blendColors(base.rgb, overlayColor), amount), base.a);
        }
        """;

    static final class OverlayLayer implements KonoNomoStages.Step {
        static final int NORMAL = 0;
        static final int MULTIPLY = 1;
        static final int SCREEN = 2;
        static final int OVERLAY = 3;
        static final int NOMO_SOFT_LIGHT = 4;

        final Bitmap bitmap;
        final float alpha;
        final int blendMode;
        final boolean tiled;
        final Matrix sourceToDestination;
        final boolean ownsBitmap;

        OverlayLayer(Bitmap bitmap, double alpha, int blendMode, boolean tiled, Matrix sourceToDestination) {
            this(bitmap, alpha, blendMode, tiled, sourceToDestination, true);
        }

        OverlayLayer(Bitmap bitmap, double alpha, int blendMode, boolean tiled, Matrix sourceToDestination, boolean ownsBitmap) {
            this.bitmap = bitmap;
            this.alpha = (float)Math.max(0, Math.min(1, alpha));
            this.blendMode = blendMode;
            this.tiled = tiled;
            this.sourceToDestination = sourceToDestination == null ? new Matrix() : new Matrix(sourceToDestination);
            this.ownsBitmap = ownsBitmap;
        }

        void recycle() {
            if (ownsBitmap && bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
    }

    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface surface = EGL14.EGL_NO_SURFACE;
    private int program;
    private int overlayProgram;
    private int darkroomProgram;
    private int focusProgram;
    private int nomoProgram;
    private final int[] nomoTextureWidth = new int[6];
    private final int[] nomoTextureHeight = new int[6];
    private int framebuffer;
    private final int[] textures = new int[6];
    private FloatBuffer vertices;
    private int lutHash;
    private boolean lutLoaded;
    private int sourceWidth;
    private int sourceHeight;
    private int outputWidth;
    private int outputHeight;
    // Scratch storage is only used under the process/release monitor.
    private ByteBuffer readbackBuffer;
    private IntBuffer readbackInts;
    private int[] readbackPixels;
    private long lastOverlayMs;
    private int initializationCount;
    private int lutUploadCount;

    synchronized Bitmap process(
        Bitmap source,
        byte[] cameraLut,
        double intensity,
        JSObject effects,
        KonoFilmResponse film,
        int grainSeed,
        List<OverlayLayer> overlays
    ) throws Exception {
        return process(source,cameraLut,intensity,effects,film,grainSeed,overlays,-1);
    }

    synchronized Bitmap process(
        Bitmap source, byte[] cameraLut, double intensity, JSObject effects,
        KonoFilmResponse film, int grainSeed, List<OverlayLayer> overlays, int rainbowColor
    ) throws Exception {
        return process(source, cameraLut, intensity, effects, film, grainSeed, overlays, rainbowColor,
            java.util.Collections.emptyList(), java.util.Collections.emptyList());
    }

    synchronized Bitmap process(
        Bitmap source, byte[] cameraLut, double intensity, JSObject effects, KonoFilmResponse film,
        int grainSeed, List<OverlayLayer> overlays, int rainbowColor,
        List<KonoNomoStages.Step> before, List<KonoNomoStages.Step> after
    ) throws Exception {
        int width = source.getWidth();
        int height = source.getHeight();
        try {
            ensureInitialized();
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) throw new IllegalStateException("Unable to activate GPU processor");
            int[] maxTexture = new int[1];
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTexture, 0);
            if (width > maxTexture[0] || height > maxTexture[0]) throw new IllegalArgumentException("Image exceeds GPU texture size");

            uploadSourceTexture(textures[0], source, 0);
            int nextLutHash = Arrays.hashCode(cameraLut);
            if (!lutLoaded || nextLutHash != lutHash) {
                Bitmap lutBitmap = lutBitmap(cameraLut);
                try {
                    uploadBitmapTexture(textures[1], lutBitmap, 1);
                } finally {
                    lutBitmap.recycle();
                }
                lutUploadCount += 1;
                lutHash = nextLutHash;
                lutLoaded = true;
            }
            ensureOutputTextures(width, height);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer);
            GLES20.glViewport(0, 0, width, height);
            int nativeSource = drawNomoSteps(before, 0, true, width, height);
            int colorOutput = nativeSource == 2 ? 0 : 2;
            GLES20.glUseProgram(program);
            attachOutputTexture(textures[colorOutput]);
            bindTexture(nativeSource, 0);
            bindTexture(1, 1);
            bindVertices(program);

            uniform1i(program, "uSource", 0);
            uniform1f(program, "uSourceFbo", before.isEmpty() ? 0 : 1);
            uniform1i(program, "uCameraLut", 1);
            uniform2f(program, "uPixel", 1f / width, 1f / height);
            uniform1f(program, "uIntensity", (float)clamp01(intensity));
            uniform1f(program, "uExposure", effectValue(effects, "exposure"));
            uniform1f(program, "uContrast", effectValue(effects, "contrast"));
            uniform1f(program, "uSaturation", effectValue(effects, "saturation"));
            uniform1f(program, "uTemperature", effectValue(effects, "temperature"));
            uniform1f(program, "uTint", effectValue(effects, "tint"));
            uniform1f(program, "uFade", effectValue(effects, "fade"));
            uniform1f(program, "uHighlight", effectValue(effects, "highlight"));
            uniform1f(program, "uShadow", effectValue(effects, "shadow"));
            uniform1f(program, "uSharpen", effectValue(effects, "sharpen"));
            uniform1f(program, "uSoftness", effectValue(effects, "disposableSoftness"));
            GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "uFilmTint"), film.red, film.green, film.blue);
            uniform1f(program, "uFilmSize", film.grainSize);
            uniform1f(program, "uFilmKnee", film.knee);
            uniform1f(program, "uFilmGrain", 0f);
            uniform1f(program, "uFilmSeed", grainSeed);
            uniform1f(program, "uFilmLab", film.singleUseLab ? 1f : 0f);
            uniform1f(program, "uOriginalRainbow", film.originalRainbow ? 1f : 0f);

            GLES20.glViewport(0, 0, width, height);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            assertNoGlError("draw");

            // Reuse the consumed source texture for the developed scan, before frames/dust.
            GLES20.glUseProgram(darkroomProgram);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
            int developedOutput = colorOutput == 2 ? 0 : 2;
            attachOutputTexture(textures[developedOutput]);
            bindTexture(colorOutput, 2);
            bindVertices(darkroomProgram);
            uniform1i(darkroomProgram, "uBase", 2);
            uniform2f(darkroomProgram, "uPixel", 1f/width, 1f/height);
            uniform1f(darkroomProgram, "uRadius", KonoDarkroom.radius(width,height));
            uniform1f(darkroomProgram, "uLith", film.lith ? 1f : 0f);
            uniform1f(darkroomProgram, "uGrain", effectValue(effects,"nomoGrain")/10f*film.grainStrength);
            uniform1f(darkroomProgram, "uPitch", Math.max(.75f,Math.min(width,height)/1600f)*film.grainSize);
            uniform1f(darkroomProgram, "uSeed", grainSeed);
            uniform1f(darkroomProgram, "uExposure", effectValue(effects,"exposure"));
            uniform1f(darkroomProgram, "uRainbowEnabled", rainbowColor >= 0 ? 1f : 0f);
            uniform1f(darkroomProgram, "uOriginalRainbow", film.originalRainbow ? 1f : 0f);
            float[] rainbowTint = KonoRainbow.tint(Math.max(0,rainbowColor));
            GLES20.glUniform3f(GLES20.glGetUniformLocation(darkroomProgram,"uRainbowTint"),rainbowTint[0],rainbowTint[1],rainbowTint[2]);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
            assertNoGlError("darkroom draw");

            int currentOutput = drawNomoSteps(after, developedOutput, false, width, height);
            long overlayStart = android.os.SystemClock.elapsedRealtime();
            if (overlays != null) {
                for (OverlayLayer overlay : overlays) {
                    if (overlay == null || overlay.bitmap == null || overlay.bitmap.isRecycled() || overlay.alpha <= 0) continue;
                    // The source texture is no longer needed after the base pass, so reuse it
                    // as the ping-pong target instead of allocating a third full-size texture.
                    int nextOutput = currentOutput == 2 ? 0 : 2;
                    drawOverlay(overlay, currentOutput, nextOutput, width, height, false);
                    currentOutput = nextOutput;
                }
            }
            lastOverlayMs = android.os.SystemClock.elapsedRealtime() - overlayStart;
            attachOutputTexture(textures[currentOutput]);
            readFramebufferIntoBitmap(source, width, height);
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            return source;
        } catch (Exception error) {
            release();
            throw error;
        }
    }

    synchronized void applyFocusSoftness(Bitmap source) {
        applyFocusSoftness(source, .06);
    }

    synchronized void applyFocusSoftness(Bitmap source, double percent) {
        int width = source.getWidth(), height = source.getHeight();
        try {
            ensureInitialized();
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) throw new IllegalStateException("Unable to activate focus processor");
            int[] maxTexture = new int[1];
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTexture, 0);
            if (width > maxTexture[0] || height > maxTexture[0]) throw new IllegalArgumentException("Image exceeds GPU texture size");
            if (focusProgram == 0) focusProgram = linkProgram(VERTEX_SHADER, KonoFocusSoftness.GLSL);
            uploadSourceTexture(textures[0], source, 0);
            ensureOutputTextures(width, height);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer);
            GLES20.glUseProgram(focusProgram);
            bindVertices(focusProgram);
            float sigma = KonoFocusSoftness.sigma(width, height, percent);
            float[] weights = KonoFocusSoftness.kernel(sigma);
            GLES20.glUniform1fv(GLES20.glGetUniformLocation(focusProgram, "uWeights[0]"), weights.length, weights, 0);
            uniform1i(focusProgram, "uRadius", Math.min(KonoFocusSoftness.MAX_RADIUS, (int)Math.ceil(3 * sigma)));
            GLES20.glViewport(0, 0, width, height);
            for (int pass = 0; pass < 2; pass++) {
                int input = pass == 0 ? 0 : 2, output = pass == 0 ? 2 : 0;
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + output);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
                attachOutputTexture(textures[output]);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + input);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[input]);
                uniform1i(focusProgram, "uSource", input);
                uniform1f(focusProgram, "uFramebufferInput", pass);
                uniform2f(focusProgram, "uStep", pass == 0 ? 1f / width : 0, pass == 1 ? 1f / height : 0);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                assertNoGlError("focus softness");
            }
            readFramebufferIntoBitmap(source, width, height);
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        } catch (RuntimeException error) {
            release();
            throw error;
        }
    }

    private void ensureInitialized() {
        if (display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT && program != 0 && overlayProgram != 0) return;
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (display == EGL14.EGL_NO_DISPLAY) throw new IllegalStateException("No EGL display");
        int[] version = new int[2];
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) throw new IllegalStateException("EGL initialization failed");
        int[] configAttributes = {
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        if (!EGL14.eglChooseConfig(display, configAttributes, 0, configs, 0, 1, count, 0) || count[0] == 0) {
            throw new IllegalStateException("No EGL config");
        }
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, new int[] { EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE }, 0);
        surface = EGL14.eglCreatePbufferSurface(display, configs[0], new int[] { EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE }, 0);
        if (context == EGL14.EGL_NO_CONTEXT || surface == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display, surface, surface, context)) {
            throw new IllegalStateException("Unable to create offscreen GPU surface");
        }
        program = linkProgram(VERTEX_SHADER, FRAGMENT_SHADER);
        overlayProgram = linkProgram(VERTEX_SHADER, OVERLAY_FRAGMENT_SHADER);
        darkroomProgram = linkProgram(VERTEX_SHADER, KonoDarkroom.GLSL);
        initializationCount += 1;
        GLES20.glGenTextures(textures.length, textures, 0);
        int[] framebufferValue = new int[1];
        GLES20.glGenFramebuffers(1, framebufferValue, 0);
        framebuffer = framebufferValue[0];
        vertices = ByteBuffer.allocateDirect(VERTICES.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        vertices.put(VERTICES).position(0);
        lutLoaded = false;
    }

    synchronized void release() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            if (context != EGL14.EGL_NO_CONTEXT && surface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(display, surface, surface, context);
                if (framebuffer != 0) GLES20.glDeleteFramebuffers(1, new int[] { framebuffer }, 0);
                GLES20.glDeleteTextures(textures.length, textures, 0);
                if (program != 0) GLES20.glDeleteProgram(program);
                if (overlayProgram != 0) GLES20.glDeleteProgram(overlayProgram);
                if (darkroomProgram != 0) GLES20.glDeleteProgram(darkroomProgram);
                if (focusProgram != 0) GLES20.glDeleteProgram(focusProgram);
                if (nomoProgram != 0) GLES20.glDeleteProgram(nomoProgram);
            }
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
            EGL14.eglTerminate(display);
        }
        display = EGL14.EGL_NO_DISPLAY;
        context = EGL14.EGL_NO_CONTEXT;
        surface = EGL14.EGL_NO_SURFACE;
        program = 0;
        overlayProgram = 0;
        darkroomProgram = 0;
        focusProgram = 0;
        nomoProgram = 0;
        Arrays.fill(nomoTextureWidth, 0);
        Arrays.fill(nomoTextureHeight, 0);
        framebuffer = 0;
        Arrays.fill(textures, 0);
        vertices = null;
        lutLoaded = false;
        sourceWidth = 0;
        sourceHeight = 0;
        outputWidth = 0;
        outputHeight = 0;
        readbackBuffer = null;
        readbackInts = null;
        readbackPixels = null;
        lastOverlayMs = 0;
    }

    static Bitmap lutBitmap(byte[] lut) {
        if (lut == null || lut.length < 32 * 32 * 32 * 3) throw new IllegalArgumentException("Invalid LUT");
        int[] pixels = new int[256 * 128];
        for (int blue = 0; blue < 32; blue++) {
            int tileX = blue % 8;
            int tileY = blue / 8;
            for (int green = 0; green < 32; green++) {
                for (int red = 0; red < 32; red++) {
                    int source = ((green * 1024) + (blue * 32) + red) * 3;
                    int destination = (tileY * 32 + green) * 256 + tileX * 32 + red;
                    pixels[destination] = Color.rgb(lut[source] & 0xff, lut[source + 1] & 0xff, lut[source + 2] & 0xff);
                }
            }
        }
        return Bitmap.createBitmap(pixels, 256, 128, Bitmap.Config.ARGB_8888);
    }

    private static void uploadBitmapTexture(int texture, Bitmap bitmap, int unit) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        setTextureParameters();
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
    }

    private void uploadSourceTexture(int texture, Bitmap bitmap, int unit) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        setTextureParameters();
        if (bitmap.getWidth() == sourceWidth && bitmap.getHeight() == sourceHeight) {
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap);
        } else {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
            sourceWidth = bitmap.getWidth();
            sourceHeight = bitmap.getHeight();
        }
    }

    private void ensureOutputTextures(int width, int height) {
        if (width != outputWidth || height != outputHeight) {
            allocateOutputTexture(textures[2], 2, width, height);
            outputWidth = width;
            outputHeight = height;
        }
    }

    private static void allocateOutputTexture(int texture, int unit, int width, int height) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        setTextureParameters();
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
    }

    private int drawNomoSteps(List<KonoNomoStages.Step> steps, int input, boolean uploaded, int width, int height) {
        for (KonoNomoStages.Step step : steps) {
            if (step instanceof OverlayLayer layer) {
                int output = input == 0 ? 2 : 0;
                drawOverlay(layer, input, output, width, height, uploaded);
                input = output;
            } else if (step instanceof KonoNomoStages.SkyLut sky) {
                if (nomoProgram == 0) nomoProgram = linkProgram(VERTEX_SHADER, KonoNomoShader.FRAGMENT);
                Bitmap atlas = lutBitmap(sky.rgb());
                try { uploadBitmapTexture(textures[4], atlas, 4); }
                finally { atlas.recycle(); }
                int output = nomoTarget(width, height, input, -1, -1);
                drawNomo(new KonoNomoStages.Effect(KonoNomoStages.SKY, sky.strength()), input, uploaded,
                    4, output, width, height, null, 0, 0);
                input = output;
            } else if (step instanceof KonoNomoStages.Effect effect) {
                if (nomoProgram == 0) nomoProgram = linkProgram(VERTEX_SHADER, KonoNomoShader.FRAGMENT);
                input = drawNomoEffect(effect, input, uploaded, width, height);
            }
            uploaded = false;
        }
        return input;
    }

    private int drawNomoEffect(KonoNomoStages.Effect effect, int input, boolean uploaded, int width, int height) {
        switch (effect.kind()) {
            case KonoNomoStages.GAUSSIAN, KonoNomoStages.TILT:
                return blurNomo(input, uploaded, effect.a(), -1, width, height);
            case KonoNomoStages.MIX: {
                int first = blurNomo(input, uploaded, effect.a(), -1, width, height);
                int second = blurNomo(input, uploaded, effect.b(), first, width, height);
                if (effect.d() != .5f) {
                    int output = nomoTarget(width, height, first, second, -1);
                    drawNomo(new KonoNomoStages.Effect(KonoNomoStages.LIGHT, effect.d()), second, false,
                        -1, output, width, height, null, 0, 0);
                    second = output;
                }
                int output = nomoTarget(width, height, first, second, -1);
                drawNomo(new KonoNomoStages.Effect(KonoNomoStages.MIX, effect.c()), first, false,
                    second, output, width, height, null, 0, 0);
                return output;
            }
            default: {
                int other = switch (effect.kind()) {
                    case KonoNomoStages.HAZE -> blurNomo(input, uploaded, 2.5f * effect.a(), -1, width, height);
                    case KonoNomoStages.FISHEYE -> blurNomo(input, uploaded, 12 * effect.b() / 2, -1, width, height);
                    default -> -1;
                };
                int output = nomoTarget(width, height, input, other, -1);
                drawNomo(effect, input, uploaded, other, output, width, height, null, 0, 0);
                return output;
            }
        }
    }

    private int blurNomo(int input, boolean uploaded, float sigma, int keep, int width, int height) {
        int horizontal = nomoTarget(width, height, input, keep, -1);
        int vertical = nomoTarget(width, height, input, horizontal, keep);
        float[] kernel = KonoNomoStages.gaussian(sigma);
        float offset = Math.max(width, height) / 3000f;
        KonoNomoStages.Effect blur = new KonoNomoStages.Effect(KonoNomoStages.GAUSSIAN, sigma);
        drawNomo(blur, input, uploaded, -1, horizontal, width, height, kernel, offset / width, 0);
        drawNomo(blur, horizontal, false, -1, vertical, width, height, kernel, 0, offset / height);
        return vertical;
    }

    private int nomoTarget(int width, int height, int input, int second, int keep) {
        // Texture 1 holds the camera LUT and texture 4 is used for uploaded overlays and tone curves.
        for (int target : NOMO_TARGETS) {
            if (target == input || target == second || target == keep) continue;
            if (target > 2 && (nomoTextureWidth[target] != width || nomoTextureHeight[target] != height)) {
                allocateOutputTexture(textures[target], 0, width, height);
                nomoTextureWidth[target] = width;
                nomoTextureHeight[target] = height;
            }
            return target;
        }
        throw new IllegalStateException("No free NOMO stage texture");
    }

    private static final int[] NOMO_TARGETS = {0, 2, 3, 5};

    private void drawNomo(KonoNomoStages.Effect effect, int input, boolean uploaded, int other, int output,
        int width, int height, float[] kernel, float dx, float dy) {
        GLES20.glUseProgram(nomoProgram);
        attachOutputTexture(textures[output]);
        bindVertices(nomoProgram);
        bindTexture(input, 0);
        uniform1i(nomoProgram, "uImage", 0);
        float[] tone = switch (effect.kind()) {
            case KonoNomoStages.HIGHLIGHTS -> KonoNomoStages.highlights(effect.a());
            case KonoNomoStages.LIGHT -> KonoNomoStages.curve(0, effect.a(), 1);
            case KonoNomoStages.HAZE -> KonoNomoStages.hazeCurve(effect.a());
            default -> null;
        };
        if (tone != null) {
            ByteBuffer data = ByteBuffer.allocateDirect(tone.length);
            for (float value : tone) data.put((byte)Math.round(value * 255));
            data.flip();
            bindTexture(4, 4);
            setTextureParameters();
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, tone.length, 1, 0,
                GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, data);
        }
        bindTexture(tone != null ? 4 : input, 4);
        uniform1i(nomoProgram, "uTone", 4);
        // Bind a valid sampler even on drivers that evaluate both sides of shader branches.
        bindTexture(other >= 0 ? other : input, 2);
        uniform1i(nomoProgram, "uOther", 2);
        uniform1i(nomoProgram, "uKind", effect.kind());
        uniform1f(nomoProgram, "uUploaded", uploaded ? 1 : 0);
        uniform2f(nomoProgram, "uSize", width, height);
        GLES20.glUniform4f(GLES20.glGetUniformLocation(nomoProgram, "uParams"),
            effect.a(), effect.b(), effect.c(), effect.d());
        if (kernel != null) {
            uniform2f(nomoProgram, "uStep", dx, dy);
            // Six vec4s store 12 linear tap pairs, fitting the GLES2 fragment uniform budget.
            uniform1f(nomoProgram, "uCenterWeight", kernel[0]);
            GLES20.glUniform4fv(GLES20.glGetUniformLocation(nomoProgram, "uKernel[0]"),
                KonoNomoStages.MAX_GAUSSIAN_PAIRS / 2, kernel, 1);
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        assertNoGlError("NOMO stage");
    }

    private void bindTexture(int index, int unit) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[index]);
    }

    private void drawOverlay(OverlayLayer overlay, int currentOutput, int nextOutput, int width, int height, boolean uploaded) {
        GLES20.glUseProgram(overlayProgram);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + nextOutput);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        attachOutputTexture(textures[nextOutput]);
        bindVertices(overlayProgram);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + 2);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[currentOutput]);
        setTextureParameters();
        uploadBitmapTexture(textures[4], overlay.bitmap, 4);
        uniform1i(overlayProgram, "uBase", 2);
        uniform1f(overlayProgram, "uBaseUploaded", uploaded ? 1 : 0);
        uniform1i(overlayProgram, "uOverlay", 4);
        uniform1f(overlayProgram, "uAlpha", overlay.alpha);
        uniform1f(overlayProgram, "uTiled", overlay.tiled ? 1f : 0f);
        uniform1i(overlayProgram, "uBlendMode", overlay.blendMode);
        float[] transform = destinationToOverlayTransform(overlay, width, height);
        GLES20.glUniformMatrix3fv(GLES20.glGetUniformLocation(overlayProgram, "uDestinationToOverlay"), 1, false, transform, 0);
        GLES20.glViewport(0, 0, width, height);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        assertNoGlError("overlay draw");
    }

    private void attachOutputTexture(int texture) {
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0);
        if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("GPU framebuffer is incomplete");
        }
    }

    private void bindVertices(int targetProgram) {
        int position = GLES20.glGetAttribLocation(targetProgram, "aPosition");
        int texCoord = GLES20.glGetAttribLocation(targetProgram, "aTexCoord");
        vertices.position(0);
        GLES20.glEnableVertexAttribArray(position);
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 16, vertices);
        vertices.position(2);
        GLES20.glEnableVertexAttribArray(texCoord);
        GLES20.glVertexAttribPointer(texCoord, 2, GLES20.GL_FLOAT, false, 16, vertices);
    }

    static float[] destinationToOverlayTransform(OverlayLayer overlay, int outputWidth, int outputHeight) {
        if (overlay.tiled) {
            return new float[] {
                outputWidth / (float)overlay.bitmap.getWidth(), 0, 0,
                0, outputHeight / (float)overlay.bitmap.getHeight(), 0,
                0, 0, 1,
            };
        }
        Matrix inverse = new Matrix();
        if (!overlay.sourceToDestination.invert(inverse)) throw new IllegalArgumentException("Overlay transform is not invertible");
        float[] values = new float[9];
        inverse.getValues(values);
        float overlayWidth = overlay.bitmap.getWidth();
        float overlayHeight = overlay.bitmap.getHeight();
        float m00 = values[Matrix.MSCALE_X] * outputWidth / overlayWidth;
        float m01 = values[Matrix.MSKEW_X] * outputHeight / overlayWidth;
        float m02 = values[Matrix.MTRANS_X] / overlayWidth;
        float m10 = values[Matrix.MSKEW_Y] * outputWidth / overlayHeight;
        float m11 = values[Matrix.MSCALE_Y] * outputHeight / overlayHeight;
        float m12 = values[Matrix.MTRANS_Y] / overlayHeight;
        return new float[] {
            m00, m10, 0,
            m01, m11, 0,
            m02, m12, 1,
        };
    }

    synchronized long lastOverlayMs() {
        return lastOverlayMs;
    }

    synchronized int initializationCountForTests() {
        return initializationCount;
    }

    synchronized int lutUploadCountForTests() {
        return lutUploadCount;
    }

    private static void setTextureParameters() {
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    }

    private void readFramebufferIntoBitmap(Bitmap bitmap, int width, int height) {
        int rowsPerChunk = Math.max(1, Math.min(128, (2 * 1024 * 1024) / Math.max(4, width * 4)));
        int requiredPixels = width * rowsPerChunk;
        if (readbackBuffer == null || readbackPixels.length < requiredPixels) {
            ByteBuffer buffer = ByteBuffer.allocateDirect(requiredPixels * 4).order(ByteOrder.nativeOrder());
            int[] pixels = new int[requiredPixels];
            readbackBuffer = buffer;
            readbackInts = buffer.asIntBuffer();
            readbackPixels = pixels;
        }
        ByteBuffer buffer = readbackBuffer;
        IntBuffer ints = readbackInts;
        int[] pixels = readbackPixels;
        for (int outputY = 0; outputY < height; outputY += rowsPerChunk) {
            int rowCount = Math.min(rowsPerChunk, height - outputY);
            int glY = height - outputY - rowCount;
            buffer.clear();
            buffer.limit(width * rowCount * 4);
            GLES20.glReadPixels(0, glY, width, rowCount, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer);
            assertNoGlError("readPixels");
            ints.clear();
            ints.limit(width * rowCount);
            for (int destinationRow = 0; destinationRow < rowCount; destinationRow++) {
                int sourceRow = rowCount - 1 - destinationRow;
                int destinationOffset = destinationRow * width;
                ints.position(sourceRow * width);
                ints.get(pixels, destinationOffset, width);
                for (int x = 0; x < width; x++) {
                    int index = destinationOffset + x;
                    int rgba = pixels[index];
                    pixels[index] = Color.argb((rgba >>> 24) & 0xff, rgba & 0xff, (rgba >>> 8) & 0xff, (rgba >>> 16) & 0xff);
                }
            }
            bitmap.setPixels(pixels, 0, width, 0, outputY, width, rowCount);
        }
    }

    private static int linkProgram(String vertexSource, String fragmentSource) {
        int vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource);
        int fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource);
        int program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vertex);
        GLES20.glAttachShader(program, fragment);
        GLES20.glLinkProgram(program);
        int[] linked = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0);
        String log = GLES20.glGetProgramInfoLog(program);
        GLES20.glDeleteShader(vertex);
        GLES20.glDeleteShader(fragment);
        if (linked[0] == 0) {
            GLES20.glDeleteProgram(program);
            throw new IllegalStateException("GPU program link failed: " + log);
        }
        return program;
    }

    private static int compileShader(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new IllegalStateException("GPU shader compile failed: " + log);
        }
        return shader;
    }

    private static void uniform1f(int program, String name, float value) {
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, name), value);
    }

    private static void uniform1i(int program, String name, int value) {
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, name), value);
    }

    private static void uniform2f(int program, String name, float x, float y) {
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, name), x, y);
    }

    private static void assertNoGlError(String stage) {
        int error = GLES20.glGetError();
        if (error != GLES20.GL_NO_ERROR) throw new IllegalStateException("GPU " + stage + " failed: 0x" + Integer.toHexString(error));
    }

    private static float effectValue(JSObject effects, String key) {
        JSObject effect = effects == null ? null : effects.getJSObject(key);
        return effect != null && effect.optBoolean("enabled", false) ? (float)effect.optDouble("value", 0) : 0;
    }

    private static double clamp01(double value) {
        return Math.max(0, Math.min(1, value));
    }
}
