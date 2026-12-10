package com.konocam.app;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

import androidx.annotation.RequiresApi;

import com.getcapacitor.JSObject;

/**
 * Live viewfinder look: the colour part of the photo GPU pass (KonoGpuProcessor.FRAGMENT_SHADER + the tone part of
 * KonoFilmResponse) as an AGSL RenderEffect on the preview view. Runs on the GPU at screen size during normal view
 * drawing: no camera stream, no CPU work per frame. Grain, sharpening, softness and overlays are left out (they are
 * per-shot random or need neighbour taps). API 33+; older phones simply show the plain preview.
 */
final class KonoPreviewLook {
    private KonoPreviewLook() { }

    private static final String AGSL = """
        uniform shader content;
        uniform shader lut;
        uniform float intensity;
        uniform float exposure;
        uniform float contrast;
        uniform float saturation;
        uniform float temperature;
        uniform float tint;
        uniform float fade;
        uniform float highlight;
        uniform float shadow;
        uniform float knee;
        uniform float rainbow;
        uniform float3 filmTint;
        uniform float fisheyeEta;
        uniform float fisheyeZoom;
        uniform float2 viewSize;

        float3 cubeAt(float slice, float3 c) {
            float tileX = mod(slice, 8.0);
            float tileY = floor(slice / 8.0);
            return lut.eval(float2(tileX * 32.0 + c.r * 31.0 + 0.5, tileY * 32.0 + c.g * 31.0 + 0.5)).rgb;
        }

        half4 main(float2 p) {
            // FISHEYE: the photo pass's lens mapping (KonoNomoStages.fisheyeScale), circle on the shorter side.
            if (fisheyeEta > 0.0) {
                float side = min(viewSize.x, viewSize.y);
                float2 d = (p - viewSize * 0.5) / side;
                float r = length(d);
                if (r >= 0.5) return half4(0.0, 0.0, 0.0, 1.0);
                float depth = sqrt(max(0.0, 1.0 - 4.0 * r * r));
                float bend = sqrt(1.0 - fisheyeEta * fisheyeEta * (1.0 - depth * depth)) - fisheyeEta * depth;
                float scale = 1.1 * bend / (sqrt(1.0 - fisheyeEta * fisheyeEta) * fisheyeZoom);
                p = viewSize * 0.5 + d * scale * side;
            }
            half4 src = content.eval(p);
            float a = src.a;
            float3 s = a > 0.0 ? clamp(float3(src.rgb) / a, 0.0, 1.0) : float3(0.0);
            float blue = s.b * 31.0;
            float low = floor(blue);
            float high = min(31.0, low + 1.0);
            float3 graded = mix(cubeAt(low, s), cubeAt(high, s), fract(blue));
            float3 color = mix(s, graded, intensity);

            color *= exp2(exposure);
            color = (color - 0.5) * (1.0 + contrast) + 0.5;
            float luma = dot(color, float3(0.2126, 0.7152, 0.0722));
            color = mix(float3(luma), color, 1.0 + saturation);
            color += float3(temperature * 0.12 + tint * 0.05, temperature * 0.03 - tint * 0.08,
                -temperature * 0.12 + tint * 0.05);
            color += float3(shadow * (1.0 - smoothstep(0.12, 0.58, luma)) * 0.20);
            color -= float3(highlight * smoothstep(0.52, 0.98, luma) * 0.13);
            color = color * (1.0 - 0.12 * fade) + float3(0.12 * fade);

            if (rainbow < 0.5) {
                color = max(color, float3(0.0));
                float y = dot(color, float3(0.2126, 0.7152, 0.0722));
                float under = clamp(-exposure / 2.0, 0.0, 1.0);
                float over = clamp(exposure / 2.0, 0.0, 1.0);
                float shadows = 1.0 - smoothstep(0.05, 0.42, y);
                float skin = smoothstep(0.0, 0.10, color.r - color.b) * smoothstep(0.0, 0.06, color.r - color.g);
                color = mix(color, float3(y), under * shadows * 0.16);
                color *= 1.0 - under * shadows * 0.10;
                color += filmTint * shadows * smoothstep(0.0, 0.06, y) * (1.0 - skin * 0.75) * (1.0 + under * 0.5);
                color = mix(color, float3(y), over * 0.06);
                color += filmTint * over * 0.22 * smoothstep(0.25, 0.8, y);
                float peak = max(color.r, max(color.g, color.b));
                float k = knee - over * 0.05;
                if (peak > k) {
                    float span = 1.0 - k;
                    color *= (k + span * (1.0 - exp(-(peak - k) / span))) / peak;
                }
            }
            return half4(half3(clamp(color, 0.0, 1.0) * a), src.a);
        }
        """;

    static boolean supported() { return Build.VERSION.SDK_INT >= 33; }

    /** Builds the effect for a look (null to clear). Same inputs the photo pass gets. */
    @RequiresApi(33)
    static Object effect(byte[] lut, float intensity, JSObject effects, JSObject filter) {
        Bitmap atlas = KonoGpuProcessor.lutBitmap(lut); // 256x128, the photo shader's layout
        BitmapShader lutShader = new BitmapShader(atlas, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        lutShader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        KonoFilmResponse film = KonoFilmResponse.forCamera(filter == null ? "" : filter.optString("name", ""));
        RuntimeShader shader = new RuntimeShader(AGSL);
        shader.setInputShader("lut", lutShader);
        shader.setFloatUniform("intensity", Math.max(0f, Math.min(1f, intensity)));
        shader.setFloatUniform("exposure", value(effects, "exposure"));
        shader.setFloatUniform("contrast", value(effects, "contrast"));
        shader.setFloatUniform("saturation", value(effects, "saturation"));
        shader.setFloatUniform("temperature", value(effects, "temperature"));
        shader.setFloatUniform("tint", value(effects, "tint"));
        shader.setFloatUniform("fade", value(effects, "fade"));
        shader.setFloatUniform("highlight", value(effects, "highlight"));
        shader.setFloatUniform("shadow", value(effects, "shadow"));
        shader.setFloatUniform("knee", film.knee);
        shader.setFloatUniform("rainbow", film.originalRainbow ? 1f : 0f);
        shader.setFloatUniform("filmTint", film.red, film.green, film.blue);
        KonoNomoStages.Effect lens = fisheye(filter);
        shader.setFloatUniform("fisheyeEta", lens == null ? 0f : lens.a());
        shader.setFloatUniform("fisheyeZoom", lens == null ? 1f : lens.b());
        shader.setFloatUniform("viewSize", 1f, 1f);
        return new Look(shader, lens != null);
    }

    /** A look's shader; the RenderEffect is made per view, since the fisheye needs the view's size. */
    @RequiresApi(33)
    record Look(RuntimeShader shader, boolean needsSize) {}

    private static KonoNomoStages.Effect fisheye(JSObject filter) {
        org.json.JSONArray stages = filter == null ? null : filter.optJSONArray("filters");
        for (int i = 0; stages != null && i < stages.length(); i++) {
            org.json.JSONObject entry = stages.optJSONObject(i);
            if (entry == null || !entry.optString("type").toLowerCase(java.util.Locale.ROOT).contains("fisheye")) continue;
            KonoNomoStages.Effect effect = KonoNomoStages.parse(entry, 0, 0);
            if (effect != null && effect.kind() == KonoNomoStages.FISHEYE) return effect;
        }
        return null;
    }

    static void apply(View view, Object effect) {
        if (view == null || !supported()) return;
        if (!(effect instanceof Look look)) { view.setRenderEffect(null); view.setTag(R.id.kono_preview_look, null); return; }
        view.setTag(R.id.kono_preview_look, look);
        render(view, look);
        if (look.needsSize() && view.getTag(R.id.kono_preview_look_listener) == null) {
            // Re-centre the lens when the viewfinder changes size (aspect switch, rotation, expand).
            View.OnLayoutChangeListener listener = (v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l == or - ol && b - t == ob - ot) return;
                if (v.getTag(R.id.kono_preview_look) instanceof Look current && current.needsSize()) render(v, current);
            };
            view.addOnLayoutChangeListener(listener);
            view.setTag(R.id.kono_preview_look_listener, listener);
        }
    }

    @RequiresApi(33)
    private static void render(View view, Look look) {
        if (look.needsSize()) look.shader().setFloatUniform("viewSize", Math.max(1, view.getWidth()), Math.max(1, view.getHeight()));
        view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(look.shader(), "content"));
    }

    private static float value(JSObject effects, String key) {
        JSObject effect = effects == null ? null : effects.getJSObject(key);
        return effect != null && effect.optBoolean("enabled", false) ? (float) effect.optDouble("value", 0) : 0f;
    }
}
