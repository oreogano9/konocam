package com.konocam.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;

import androidx.exifinterface.media.ExifInterface;

import com.getcapacitor.JSObject;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class KonoImageProcessor {
    static final class Result {
        final byte[] data;
        final int width;
        final int height;
        final String orientation;
        final long decodeMs;
        final long lutMs;
        final long overlayMs;
        final String backend;

        Result(byte[] data, int width, int height, String orientation, long decodeMs, long lutMs, long overlayMs, String backend) {
            this.data = data;
            this.width = width;
            this.height = height;
            this.orientation = orientation;
            this.decodeMs = decodeMs;
            this.lutMs = lutMs;
            this.overlayMs = overlayMs;
            this.backend = backend;
        }
    }

    static final class BitmapResult {
        final Bitmap bitmap;
        final long normalizeMs;
        final long lutMs;
        final long overlayMs;
        final String backend;

        BitmapResult(Bitmap bitmap, long normalizeMs, long lutMs, long overlayMs, String backend) {
            this.bitmap = bitmap;
            this.normalizeMs = normalizeMs;
            this.lutMs = lutMs;
            this.overlayMs = overlayMs;
            this.backend = backend;
        }
    }

    private static final class PreparedOverlays {
        final Bitmap bitmap;
        final List<KonoGpuProcessor.OverlayLayer> layers;

        PreparedOverlays(Bitmap bitmap, List<KonoGpuProcessor.OverlayLayer> layers) {
            this.bitmap = bitmap;
            this.layers = layers;
        }

        void recycleLayers() {
            for (KonoGpuProcessor.OverlayLayer layer : layers) layer.recycle();
        }
    }

    private static final int LUT_DIMENSION = 32;
    private static final int LUT_BYTES = LUT_DIMENSION * LUT_DIMENSION * LUT_DIMENSION * 3;
    private final Context context;
    private final KonoGpuProcessor gpuProcessor = new KonoGpuProcessor();
    private final Map<String, Bitmap> reusableAssetBitmaps = new HashMap<>();
    private boolean reusableAssetsActive;

    KonoImageProcessor(Context context) {
        this.context = context.getApplicationContext();
    }

    void release() {
        endReusableAssets();
        gpuProcessor.release();
    }

    synchronized void beginReusableAssets() {
        endReusableAssets();
        reusableAssetsActive = true;
    }

    synchronized void endReusableAssets() {
        reusableAssetsActive = false;
        for (Bitmap bitmap : reusableAssetBitmaps.values()) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
        reusableAssetBitmaps.clear();
    }

    int gpuInitializationCountForTests() {
        return gpuProcessor.initializationCountForTests();
    }

    int gpuLutUploadCountForTests() {
        return gpuProcessor.lutUploadCountForTests();
    }

    Result process(
        byte[] input,
        byte[] lut,
        double intensity,
        int requestedWidth,
        int requestedHeight,
        double cropFactor,
        boolean mirrored,
        JSObject effects,
        JSObject filter,
        JSObject overlaySelections
    ) throws Exception {
        if (input == null || input.length == 0) throw new IOException("Image is empty");
        if (lut == null || lut.length < LUT_BYTES) throw new IOException("LUT is invalid");

        long decodeStart = now();
        int exifOrientation = readExifOrientation(input);
        Bitmap decoded = decodeForTarget(input, requestedWidth, requestedHeight);
        if (decoded == null) throw new IOException("Unable to decode image");
        Bitmap oriented = applyExifAndMirror(decoded, exifOrientation, mirrored);
        if (oriented != decoded) decoded.recycle();

        BitmapResult processed = processBitmap(oriented, lut, intensity, requestedWidth, requestedHeight, cropFactor, false, effects, filter, overlaySelections);
        Bitmap working = processed.bitmap;
        if (oriented != working && !oriented.isRecycled()) oriented.recycle();
        long decodeMs = now() - decodeStart;

        ByteArrayOutputStream output = new ByteArrayOutputStream(Math.max(256 * 1024, input.length));
        if (!working.compress(Bitmap.CompressFormat.JPEG, 96, output)) {
            working.recycle();
            throw new IOException("Unable to encode processed image");
        }
        int width = working.getWidth();
        int height = working.getHeight();
        working.recycle();
        return new Result(output.toByteArray(), width, height, width > height ? "landscape" : "portrait", decodeMs, processed.lutMs, processed.overlayMs, processed.backend);
    }

    BitmapResult processBitmap(
        Bitmap input,
        byte[] lut,
        double intensity,
        int requestedWidth,
        int requestedHeight,
        double cropFactor,
        boolean mirrored,
        JSObject effects,
        JSObject filter,
        JSObject overlaySelections
    ) throws Exception {
        if (input == null || input.isRecycled()) throw new IOException("Image is empty");
        if (lut == null || lut.length < LUT_BYTES) throw new IOException("LUT is invalid");

        long normalizeStart = now();
        Bitmap oriented = input;
        if (mirrored) {
            Matrix mirror = new Matrix();
            mirror.postScale(-1, 1);
            oriented = Bitmap.createBitmap(input, 0, 0, input.getWidth(), input.getHeight(), mirror, true);
        }
        boolean landscape = oriented.getWidth() > oriented.getHeight();
        int targetWidth = Math.max(1, requestedWidth);
        int targetHeight = Math.max(1, requestedHeight);
        if (landscape != (targetWidth > targetHeight)) {
            int swap = targetWidth;
            targetWidth = targetHeight;
            targetHeight = swap;
        }
        int sourceMax = Math.max(oriented.getWidth(), oriented.getHeight());
        double targetScale = Math.min(1.0, sourceMax / (double)Math.max(targetWidth, targetHeight));
        targetWidth = Math.max(1, (int)Math.round(targetWidth * targetScale));
        targetHeight = Math.max(1, (int)Math.round(targetHeight * targetScale));
        Bitmap working = centerCrop(oriented, targetWidth, targetHeight, Math.max(1.0, cropFactor));
        if (oriented != input) oriented.recycle();
        long normalizeMs = now() - normalizeStart;

        long overlayStart = now();
        PreparedOverlays prepared = prepareOverlays(working, filter, effects, overlaySelections);
        if (prepared.bitmap != working && !working.isRecycled()) working.recycle();
        working = prepared.bitmap;
        long overlayPreparationMs = now() - overlayStart;

        long lutStart = now();
        String backend = "opengles2-film-beta-v1";
        KonoFilmResponse film = KonoFilmResponse.forCamera(filter == null ? "" : filter.optString("name", ""));
        int grainSeed = Math.floorMod(selection(overlaySelections, "grain"), 1024);
        long overlayMs;
        try {
            Bitmap gpuOutput = gpuProcessor.process(working, lut, intensity, effects, film, grainSeed, prepared.layers);
            if (gpuOutput != working) working.recycle();
            working = gpuOutput;
            overlayMs = overlayPreparationMs + gpuProcessor.lastOverlayMs();
        } catch (Exception gpuError) {
            backend = "cpu-film-beta-v1:" + gpuError.getClass().getSimpleName();
            applyLutAndManualEffects(working, lut, clamp01(intensity), effects, film, grainSeed);
            long cpuOverlayStart = now();
            applyPreparedOverlays(working, prepared.layers);
            overlayMs = overlayPreparationMs + now() - cpuOverlayStart;
        } finally {
            prepared.recycleLayers();
        }
        long lutMs = now() - lutStart;
        return new BitmapResult(working, normalizeMs, lutMs, overlayMs, backend);
    }

    private Bitmap decodeForTarget(byte[] input, int requestedWidth, int requestedHeight) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(input, 0, input.length, bounds);
        int targetMax = Math.max(1600, Math.max(requestedWidth, requestedHeight));
        int sample = 1;
        while (Math.max(bounds.outWidth / sample, bounds.outHeight / sample) > targetMax * 1.6) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inMutable = true;
        return BitmapFactory.decodeByteArray(input, 0, input.length, options);
    }

    private int readExifOrientation(byte[] input) {
        try (ByteArrayInputStream stream = new ByteArrayInputStream(input)) {
            ExifInterface exif = new ExifInterface(stream);
            return exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception ignored) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static Bitmap applyExifAndMirror(Bitmap source, int orientation, boolean mirrored) {
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90);
            case ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180);
            case ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270);
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1, 1);
            case ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1, -1);
            case ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90); matrix.postScale(-1, 1); }
            case ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270); matrix.postScale(-1, 1); }
            default -> { }
        }
        if (mirrored) matrix.postScale(-1, 1);
        if (matrix.isIdentity()) return source;
        return Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), matrix, true);
    }

    private static Bitmap centerCrop(Bitmap source, int width, int height, double cropFactor) {
        if (source.getWidth() == width && source.getHeight() == height && Math.abs(cropFactor - 1.0) < 0.0001) {
            return source;
        }
        float baseScale = Math.max(width / (float)source.getWidth(), height / (float)source.getHeight());
        float scale = baseScale * (float)cropFactor;
        float scaledWidth = source.getWidth() * scale;
        float scaledHeight = source.getHeight() * scale;
        Matrix matrix = new Matrix();
        matrix.postScale(scale, scale);
        matrix.postTranslate((width - scaledWidth) * 0.5f, (height - scaledHeight) * 0.5f);
        Bitmap target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(target);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        canvas.drawColor(Color.BLACK);
        canvas.drawBitmap(source, matrix, paint);
        return target;
    }

    private static void applyLutAndManualEffects(Bitmap bitmap, byte[] lut, double intensity, JSObject effects, KonoFilmResponse film, int grainSeed) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int rowsPerChunk = Math.max(1, Math.min(128, (2 * 1024 * 1024) / Math.max(4, width * 4)));
        int[] pixels = new int[width * rowsPerChunk];

        double exposure = effectValue(effects, "exposure");
        double contrast = effectValue(effects, "contrast");
        double saturation = effectValue(effects, "saturation");
        double temperature = effectValue(effects, "temperature");
        double tint = effectValue(effects, "tint");
        double fade = effectValue(effects, "fade");
        double highlight = effectValue(effects, "highlight");
        double shadow = effectValue(effects, "shadow");
        double exposureScale = Math.pow(2.0, exposure);
        float[] mapped = new float[3];
        float grain = (float)effectValue(effects, "nomoGrain") / 10f;

        for (int top = 0; top < height; top += rowsPerChunk) {
            int rowCount = Math.min(rowsPerChunk, height - top);
            int pixelCount = width * rowCount;
            bitmap.getPixels(pixels, 0, width, 0, top, width, rowCount);
            for (int i = 0; i < pixelCount; i++) {
                int color = pixels[i];
                float r = Color.red(color) / 255f;
                float g = Color.green(color) / 255f;
                float b = Color.blue(color) / 255f;

                sampleLut(lut, r, g, b, mapped);
                r = mix(r, mapped[0], (float)intensity);
                g = mix(g, mapped[1], (float)intensity);
                b = mix(b, mapped[2], (float)intensity);

                r *= exposureScale;
                g *= exposureScale;
                b *= exposureScale;
                r = (float)((r - 0.5) * (1.0 + contrast) + 0.5);
                g = (float)((g - 0.5) * (1.0 + contrast) + 0.5);
                b = (float)((b - 0.5) * (1.0 + contrast) + 0.5);
                float luma = r * 0.2126f + g * 0.7152f + b * 0.0722f;
                r = mix(luma, r, (float)(1.0 + saturation));
                g = mix(luma, g, (float)(1.0 + saturation));
                b = mix(luma, b, (float)(1.0 + saturation));
                r += temperature * 0.12 + tint * 0.05;
                g += temperature * 0.03 - tint * 0.08;
                b += -temperature * 0.12 + tint * 0.05;

                if (shadow > 0 && luma < 0.55f) {
                    float lift = (float)(shadow * (1.0 - luma) * 0.22);
                    r += lift; g += lift; b += lift;
                }
                if (highlight > 0 && luma > 0.55f) {
                    float compression = (float)(highlight * (luma - 0.55f) * 0.28);
                    r -= compression; g -= compression; b -= compression;
                }
                if (fade > 0) {
                    float fadeScale = (float)(1.0 - 0.12 * fade);
                    float bias = (float)(0.12 * fade);
                    r = r * fadeScale + bias;
                    g = g * fadeScale + bias;
                    b = b * fadeScale + bias;
                }
                mapped[0]=r; mapped[1]=g; mapped[2]=b;
                film.apply(mapped, (float)exposure, grain, grainSeed, i % width, top+i/width, width, height);
                pixels[i] = Color.rgb(toByte(mapped[0]), toByte(mapped[1]), toByte(mapped[2]));
            }
            bitmap.setPixels(pixels, 0, width, 0, top, width, rowCount);
        }
    }

    private static void sampleLut(byte[] lut, float r, float g, float b, float[] output) {
        float rf = clamp01(r) * 31f;
        float gf = clamp01(g) * 31f;
        float bf = clamp01(b) * 31f;
        int r0 = (int)rf, g0 = (int)gf, b0 = (int)bf;
        int r1 = Math.min(31, r0 + 1), g1 = Math.min(31, g0 + 1), b1 = Math.min(31, b0 + 1);
        float rt = rf - r0, gt = gf - g0, bt = bf - b0;
        for (int channel = 0; channel < 3; channel++) {
            float c000 = lutValue(lut, r0, g0, b0, channel);
            float c100 = lutValue(lut, r1, g0, b0, channel);
            float c010 = lutValue(lut, r0, g1, b0, channel);
            float c110 = lutValue(lut, r1, g1, b0, channel);
            float c001 = lutValue(lut, r0, g0, b1, channel);
            float c101 = lutValue(lut, r1, g0, b1, channel);
            float c011 = lutValue(lut, r0, g1, b1, channel);
            float c111 = lutValue(lut, r1, g1, b1, channel);
            float c00 = mix(c000, c100, rt);
            float c10 = mix(c010, c110, rt);
            float c01 = mix(c001, c101, rt);
            float c11 = mix(c011, c111, rt);
            output[channel] = mix(mix(c00, c10, gt), mix(c01, c11, gt), bt);
        }
    }

    private static float lutValue(byte[] lut, int red, int green, int blue, int channel) {
        int index = ((green * 1024) + (blue * 32) + red) * 3 + channel;
        return (lut[index] & 0xff) / 255f;
    }

    private PreparedOverlays prepareOverlays(Bitmap source, JSObject filter, JSObject effects, JSObject selections) {
        Bitmap working = source;
        List<KonoGpuProcessor.OverlayLayer> layers = new ArrayList<>();
        JSObject assets = filter == null ? null : filter.getJSObject("overlayAssets");
        // Film beta generates grain in the color pass, before dust and frame artwork.
        addSelectedLayer(layers, working, paths(assets, "dust", "nomo/overlays/dust01.jpg", "nomo/overlays/dust02.jpg", "nomo/overlays/dust03.jpg"), selection(selections, "dust"), effectValue(effects, "dust") / 10.0, "screen", true);
        addSelectedLayer(layers, working, paths(assets, "leak", "nomo/overlays/leak_020_g05_jpg_50_left.jpg", "nomo/overlays/leak_035_g69_jpg_50_left.jpg", "nomo/overlays/leak_040_g55_jpg_50_right.jpg", "nomo/overlays/leak_060_g09_jpg_50_bottom.jpg"), selection(selections, "lightLeak"), effectValue(effects, "lightLeak") / 10.0, "screen", false);
        addSelectedLayer(layers, working, paths(assets, "vignette", "nomo/overlays/vignette_020_camera_jpg_70.jpg"), selection(selections, "vignette"), effectValue(effects, "vignette") / 10.0, "multiply", true);

        JSONArray filters = filter == null ? null : filter.optJSONArray("filters");
        if (filters == null) return new PreparedOverlays(working, layers);
        int filterId = filter.optInt("id", -1);
        for (int i = 0; i < filters.length(); i++) {
            JSONObject effect = filters.optJSONObject(i);
            if (effect == null || !effectAppliesToOrientation(effect, working.getWidth() > working.getHeight())) continue;
            String type = effect.optString("type", "").toLowerCase(Locale.ROOT);
            if ("frame".equals(type) && !isFrameDisabledFilter(filterId)) {
                List<String> framePaths = paths(assets, "frame");
                if (framePaths.isEmpty() || effectAlpha(effect) <= 0.0001) continue;
                Bitmap frame = loadAssetBitmap(framePaths.get(Math.floorMod(stableSelection(effect, framePaths.size()), framePaths.size())));
                if (frame == null) continue;
                float[] region = parseFrameRegion(effect.optJSONObject("params"));
                if (region != null && filterId != 49 && filterId != 50) {
                    Bitmap framedPhoto = placePhotoInsideFrameRegion(working, region);
                    if (framedPhoto != working) {
                        if (working != source && !working.isRecycled()) working.recycle();
                        working = framedPhoto;
                    }
                    layers.add(stretchedLayer(working, frame, effectAlpha(effect), "normal", false));
                } else if (region != null) {
                    layers.add(frameAroundPhotoLayer(working, frame, effectAlpha(effect), region, stackFrameTransform(effect, selections)));
                } else {
                    layers.add(stretchedLayer(working, frame, effectAlpha(effect), "normal", false));
                }
            } else if ("blend".equals(type)) {
                List<String> blendPaths = paths(assets, "blend");
                addFilterLayer(layers, working, blendPaths, effect, blendMode(effect, "screen"));
            } else if ("water".equals(type)) {
                List<String> waterPaths = paths(assets, "water");
                addFilterLayer(layers, working, waterPaths, effect, "screen");
            }
        }
        return new PreparedOverlays(working, layers);
    }

    private void addSelectedLayer(
        List<KonoGpuProcessor.OverlayLayer> layers,
        Bitmap base,
        List<String> paths,
        int selection,
        double alpha,
        String mode,
        boolean flipXY
    ) {
        if (alpha <= 0.0001 || paths.isEmpty()) return;
        Bitmap overlay = loadAssetBitmap(paths.get(Math.floorMod(selection, paths.size())));
        if (overlay != null) layers.add(stretchedLayer(base, overlay, alpha, mode, flipXY));
    }

    private void addFilterLayer(
        List<KonoGpuProcessor.OverlayLayer> layers,
        Bitmap base,
        List<String> paths,
        JSONObject effect,
        String mode
    ) {
        double alpha = effectAlpha(effect);
        if (alpha <= 0.0001 || paths.isEmpty()) return;
        JSONObject params = effect.optJSONObject("params");
        if (params != null && "1".equals(params.optString("replace", ""))) return;
        Bitmap overlay = loadAssetBitmap(paths.get(Math.floorMod(stableSelection(effect, paths.size()), paths.size())));
        if (overlay == null) return;
        boolean tiled = params != null && "tiled".equalsIgnoreCase(params.optString("fillmode", ""));
        layers.add(tiled
            ? new KonoGpuProcessor.OverlayLayer(overlay, alpha, gpuBlendMode(mode), true, new Matrix(), !reusableAssetsActive)
            : stretchedLayer(base, overlay, alpha, mode, false));
    }

    private KonoGpuProcessor.OverlayLayer stretchedLayer(
        Bitmap base,
        Bitmap overlay,
        double alpha,
        String mode,
        boolean flipXY
    ) {
        Matrix matrix = new Matrix();
        float scaleX = base.getWidth() / (float)overlay.getWidth();
        float scaleY = base.getHeight() / (float)overlay.getHeight();
        matrix.setValues(new float[] {
            flipXY ? -scaleX : scaleX, 0, flipXY ? base.getWidth() : 0,
            0, flipXY ? -scaleY : scaleY, flipXY ? base.getHeight() : 0,
            0, 0, 1,
        });
        return new KonoGpuProcessor.OverlayLayer(overlay, alpha, gpuBlendMode(mode), false, matrix, !reusableAssetsActive);
    }

    private KonoGpuProcessor.OverlayLayer frameAroundPhotoLayer(
        Bitmap base,
        Bitmap frame,
        double alpha,
        float[] region,
        FrameTransform transform
    ) {
        float regionWidth = region[2] * frame.getWidth();
        float regionHeight = region[3] * frame.getHeight();
        float scale = Math.max(base.getWidth() / regionWidth, base.getHeight() / regionHeight);
        float drawX = (base.getWidth() - regionWidth * scale) * 0.5f - region[0] * frame.getWidth() * scale;
        float drawY = (base.getHeight() - regionHeight * scale) * 0.5f - region[1] * frame.getHeight() * scale;
        float centerX = drawX + frame.getWidth() * scale * 0.5f;
        float centerY = drawY + frame.getHeight() * scale * 0.5f;
        float scaleX = transform.flipX ? -scale : scale;
        float scaleY = transform.flipY ? -scale : scale;
        double radians = Math.toRadians(transform.rotation);
        float cosine = (float)Math.cos(radians);
        float sine = (float)Math.sin(radians);
        float a = cosine * scaleX;
        float b = -sine * scaleY;
        float c = sine * scaleX;
        float d = cosine * scaleY;
        float translateX = centerX - a * frame.getWidth() * 0.5f - b * frame.getHeight() * 0.5f;
        float translateY = centerY - c * frame.getWidth() * 0.5f - d * frame.getHeight() * 0.5f;
        Matrix matrix = new Matrix();
        matrix.setValues(new float[] { a, b, translateX, c, d, translateY, 0, 0, 1 });
        return new KonoGpuProcessor.OverlayLayer(frame, alpha, KonoGpuProcessor.OverlayLayer.NORMAL, false, matrix, !reusableAssetsActive);
    }

    private static Bitmap placePhotoInsideFrameRegion(Bitmap source, float[] region) {
        Bitmap target = Bitmap.createBitmap(source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
        RectF destination = new RectF(
            region[0] * target.getWidth(),
            region[1] * target.getHeight(),
            (region[0] + region[2]) * target.getWidth(),
            (region[1] + region[3]) * target.getHeight()
        );
        drawBitmapCover(new Canvas(target), source, destination);
        return target;
    }

    private static int gpuBlendMode(String mode) {
        return switch (mode) {
            case "multiply" -> KonoGpuProcessor.OverlayLayer.MULTIPLY;
            case "screen" -> KonoGpuProcessor.OverlayLayer.SCREEN;
            case "overlay" -> KonoGpuProcessor.OverlayLayer.OVERLAY;
            default -> KonoGpuProcessor.OverlayLayer.NORMAL;
        };
    }

    private static String paintBlendMode(int mode) {
        return switch (mode) {
            case KonoGpuProcessor.OverlayLayer.MULTIPLY -> "multiply";
            case KonoGpuProcessor.OverlayLayer.SCREEN -> "screen";
            case KonoGpuProcessor.OverlayLayer.OVERLAY -> "overlay";
            default -> "normal";
        };
    }

    private static void applyPreparedOverlays(Bitmap base, List<KonoGpuProcessor.OverlayLayer> layers) {
        Canvas canvas = new Canvas(base);
        for (KonoGpuProcessor.OverlayLayer layer : layers) {
            Paint paint = overlayPaint(layer.alpha, paintBlendMode(layer.blendMode));
            if (layer.tiled) {
                paint.setShader(new BitmapShader(layer.bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
                canvas.drawRect(0, 0, base.getWidth(), base.getHeight(), paint);
            } else {
                canvas.drawBitmap(layer.bitmap, layer.sourceToDestination, paint);
            }
        }
    }

    private void applyOverlays(Bitmap bitmap, JSObject filter, JSObject effects, JSObject selections) {
        JSObject assets = filter == null ? null : filter.getJSObject("overlayAssets");
        drawSelectedOverlay(bitmap, paths(assets, "grain", "nomo/overlays/grains_iso_400_jpg_50.jpg"), selection(selections, "grain"), effectValue(effects, "nomoGrain") / 10.0, "overlay", false);
        drawSelectedOverlay(bitmap, paths(assets, "dust", "nomo/overlays/dust01.jpg", "nomo/overlays/dust02.jpg", "nomo/overlays/dust03.jpg"), selection(selections, "dust"), effectValue(effects, "dust") / 10.0, "screen", true);
        drawSelectedOverlay(bitmap, paths(assets, "leak", "nomo/overlays/leak_020_g05_jpg_50_left.jpg", "nomo/overlays/leak_035_g69_jpg_50_left.jpg", "nomo/overlays/leak_040_g55_jpg_50_right.jpg", "nomo/overlays/leak_060_g09_jpg_50_bottom.jpg"), selection(selections, "lightLeak"), effectValue(effects, "lightLeak") / 10.0, "screen", false);
        drawSelectedOverlay(bitmap, paths(assets, "vignette", "nomo/overlays/vignette_020_camera_jpg_70.jpg"), selection(selections, "vignette"), effectValue(effects, "vignette") / 10.0, "multiply", true);

        JSONArray filters = filter == null ? null : filter.optJSONArray("filters");
        if (filters == null) return;
        int filterId = filter.optInt("id", -1);
        for (int i = 0; i < filters.length(); i++) {
            JSONObject effect = filters.optJSONObject(i);
            if (effect == null) continue;
            if (!effectAppliesToOrientation(effect, bitmap.getWidth() > bitmap.getHeight())) continue;
            String type = effect.optString("type", "").toLowerCase(Locale.ROOT);
            if ("frame".equals(type) && !isFrameDisabledFilter(filterId)) {
                List<String> framePaths = paths(assets, "frame");
                drawFrameOverlay(bitmap, framePaths, stableSelection(effect, framePaths.size()), effectAlpha(effect), effect, filterId, selections);
            } else if ("blend".equals(type)) {
                List<String> blendPaths = paths(assets, "blend");
                drawBlendOverlay(bitmap, blendPaths, stableSelection(effect, blendPaths.size()), effectAlpha(effect), effect);
            } else if ("water".equals(type)) {
                List<String> waterPaths = paths(assets, "water");
                drawSelectedOverlay(bitmap, waterPaths, stableSelection(effect, waterPaths.size()), effectAlpha(effect), "screen", false);
            }
        }
    }

    private void drawFrameOverlay(
        Bitmap base,
        List<String> paths,
        int selection,
        double alpha,
        JSONObject effect,
        int filterId,
        JSObject selections
    ) {
        if (alpha <= 0.0001 || paths.isEmpty()) return;
        Bitmap frame = loadAssetBitmap(paths.get(Math.floorMod(selection, paths.size())));
        if (frame == null) return;
        try {
            float[] region = parseFrameRegion(effect.optJSONObject("params"));
            if (region == null) {
                drawBitmapStretched(base, frame, alpha, "normal");
            } else if (filterId == 49 || filterId == 50) {
                drawFrameCroppedToPhoto(base, frame, alpha, region, stackFrameTransform(effect, selections));
            } else {
                drawRegionFrameOverlay(base, frame, alpha, region);
            }
        } finally {
            frame.recycle();
        }
    }

    private void drawBlendOverlay(Bitmap base, List<String> paths, int selection, double alpha, JSONObject effect) {
        if (alpha <= 0.0001 || paths.isEmpty()) return;
        Bitmap overlay = loadAssetBitmap(paths.get(Math.floorMod(selection, paths.size())));
        if (overlay == null) return;
        try {
            JSONObject params = effect.optJSONObject("params");
            String mode = blendMode(effect, "screen");
            if (params != null && "tiled".equalsIgnoreCase(params.optString("fillmode", ""))) {
                drawBitmapTiled(base, overlay, alpha, mode);
            } else {
                drawBitmapStretched(base, overlay, alpha, params != null && "1".equals(params.optString("replace", ""))
                    ? "destination-over"
                    : mode);
            }
        } finally {
            overlay.recycle();
        }
    }

    private static boolean effectAppliesToOrientation(JSONObject effect, boolean landscape) {
        JSONObject params = effect.optJSONObject("params");
        if (params == null) return true;
        String only = params.optString("only", "").toUpperCase(Locale.ROOT);
        return only.isBlank() || (landscape && "H".equals(only)) || (!landscape && "V".equals(only));
    }

    private static boolean isFrameDisabledFilter(int filterId) {
        return filterId == 49 || filterId == 51;
    }

    private static float[] parseFrameRegion(JSONObject params) {
        if (params == null) return null;
        String[] values = params.optString("region", "").split("\\|");
        if (values.length != 6) return null;
        try {
            float sourceWidth = Float.parseFloat(values[0]);
            float left = Float.parseFloat(values[1]);
            float top = Float.parseFloat(values[2]);
            float sourceHeight = Float.parseFloat(values[3]);
            float right = Float.parseFloat(values[4]);
            float bottom = Float.parseFloat(values[5]);
            if (sourceWidth <= 0 || sourceHeight <= 0 || left + right >= sourceWidth || top + bottom >= sourceHeight) return null;
            return new float[] {
                left / sourceWidth,
                top / sourceHeight,
                (sourceWidth - left - right) / sourceWidth,
                (sourceHeight - top - bottom) / sourceHeight,
            };
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static void drawRegionFrameOverlay(Bitmap base, Bitmap frame, double alpha, float[] region) {
        Bitmap photo = base.copy(Bitmap.Config.ARGB_8888, false);
        if (photo == null) return;
        try {
            Canvas canvas = new Canvas(base);
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            RectF target = new RectF(
                region[0] * base.getWidth(),
                region[1] * base.getHeight(),
                (region[0] + region[2]) * base.getWidth(),
                (region[1] + region[3]) * base.getHeight()
            );
            drawBitmapCover(canvas, photo, target);
            drawBitmapStretched(base, frame, alpha, "normal");
        } finally {
            photo.recycle();
        }
    }

    private static void drawFrameCroppedToPhoto(Bitmap base, Bitmap frame, double alpha, float[] region, FrameTransform transform) {
        float regionWidth = region[2] * frame.getWidth();
        float regionHeight = region[3] * frame.getHeight();
        if (regionWidth <= 0 || regionHeight <= 0) return;
        float scale = Math.max(base.getWidth() / regionWidth, base.getHeight() / regionHeight);
        float drawX = (base.getWidth() - regionWidth * scale) * 0.5f - region[0] * frame.getWidth() * scale;
        float drawY = (base.getHeight() - regionHeight * scale) * 0.5f - region[1] * frame.getHeight() * scale;
        Paint paint = overlayPaint(alpha, "normal");
        Canvas canvas = new Canvas(base);
        canvas.save();
        canvas.translate(drawX + frame.getWidth() * scale * 0.5f, drawY + frame.getHeight() * scale * 0.5f);
        canvas.rotate(transform.rotation);
        canvas.scale(transform.flipX ? -scale : scale, transform.flipY ? -scale : scale);
        canvas.drawBitmap(frame, -frame.getWidth() * 0.5f, -frame.getHeight() * 0.5f, paint);
        canvas.restore();
    }

    private static FrameTransform stackFrameTransform(JSONObject effect, JSObject selections) {
        int stackSelection = selections == null ? 0 : selections.optInt("stackTransform", 0);
        String seedValue = stackSelection + "|" + effect.optString("raw", "") + "|" + effect.optString("type", "");
        int seed = positiveHashMod(seedValue, 1024);
        return new FrameTransform(
            new int[] { 90, 180, 270 }[seed % 3],
            (seed / 3) % 2 == 1,
            (seed / 6) % 2 == 1
        );
    }

    private static final class FrameTransform {
        final int rotation;
        final boolean flipX;
        final boolean flipY;

        FrameTransform(int rotation, boolean flipX, boolean flipY) {
            this.rotation = rotation;
            this.flipX = flipX;
            this.flipY = flipY;
        }
    }

    private static void drawBitmapCover(Canvas canvas, Bitmap image, RectF target) {
        float scale = Math.max(target.width() / image.getWidth(), target.height() / image.getHeight());
        float width = image.getWidth() * scale;
        float height = image.getHeight() * scale;
        RectF destination = new RectF(
            target.centerX() - width * 0.5f,
            target.centerY() - height * 0.5f,
            target.centerX() + width * 0.5f,
            target.centerY() + height * 0.5f
        );
        canvas.save();
        canvas.clipRect(target);
        canvas.drawBitmap(image, null, destination, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG));
        canvas.restore();
    }

    private static void drawBitmapStretched(Bitmap base, Bitmap overlay, double alpha, String mode) {
        new Canvas(base).drawBitmap(overlay, null, new RectF(0, 0, base.getWidth(), base.getHeight()), overlayPaint(alpha, mode));
    }

    private static void drawBitmapTiled(Bitmap base, Bitmap overlay, double alpha, String mode) {
        Paint paint = overlayPaint(alpha, mode);
        paint.setShader(new BitmapShader(overlay, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        new Canvas(base).drawRect(0, 0, base.getWidth(), base.getHeight(), paint);
    }

    private static Paint overlayPaint(double alpha, String mode) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        paint.setAlpha((int)Math.round(clamp01(alpha) * 255));
        configureBlend(paint, mode);
        return paint;
    }

    private void drawSelectedOverlay(Bitmap base, List<String> paths, int selection, double alpha, String mode, boolean flipXY) {
        if (alpha <= 0.0001 || paths.isEmpty()) return;
        String path = paths.get(Math.floorMod(selection, paths.size()));
        Bitmap overlay = loadAssetBitmap(path);
        if (overlay == null) return;
        Canvas canvas = new Canvas(base);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        paint.setAlpha((int)Math.round(clamp01(alpha) * 255));
        configureBlend(paint, mode);
        Matrix matrix = new Matrix();
        float scaleX = base.getWidth() / (float)overlay.getWidth();
        float scaleY = base.getHeight() / (float)overlay.getHeight();
        if (flipXY) {
            matrix.postScale(-scaleX, -scaleY);
            matrix.postTranslate(base.getWidth(), base.getHeight());
        } else {
            matrix.postScale(scaleX, scaleY);
        }
        canvas.drawBitmap(overlay, matrix, paint);
        overlay.recycle();
    }

    private synchronized Bitmap loadAssetBitmap(String path) {
        String cleaned = path == null ? "" : path.replace("capacitor://localhost/", "").replace("./", "");
        while (cleaned.startsWith("/")) cleaned = cleaned.substring(1);
        if (cleaned.startsWith("web/")) cleaned = cleaned.substring(4);
        List<String> candidates = new ArrayList<>();
        candidates.add(cleaned.startsWith("public/") ? cleaned : "public/" + cleaned);
        if (cleaned.startsWith("assets/")) candidates.add("public/nomo-cameras/" + cleaned);
        if (cleaned.startsWith("nomo-cameras/")) candidates.add("public/" + cleaned);
        List<String> packagedCandidates = new ArrayList<>(candidates);
        for (String candidate : candidates) {
            if (candidate.toLowerCase(Locale.ROOT).endsWith(".png")) {
                packagedCandidates.add(candidate.substring(0, candidate.length() - 4) + ".webp");
            }
        }
        for (String candidate : packagedCandidates) {
            Bitmap cached = reusableAssetsActive ? reusableAssetBitmaps.get(candidate) : null;
            if (cached != null && !cached.isRecycled()) return cached;
            try (InputStream stream = context.getAssets().open(candidate)) {
                Bitmap decoded = BitmapFactory.decodeStream(stream);
                if (decoded != null && reusableAssetsActive) reusableAssetBitmaps.put(candidate, decoded);
                return decoded;
            } catch (Exception ignored) {
                // Camera metadata stores paths relative to the NOMO package; try both packaged roots.
            }
        }
        return null;
    }

    private static void configureBlend(Paint paint, String mode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            paint.setBlendMode(switch (mode) {
                case "multiply" -> BlendMode.MULTIPLY;
                case "overlay" -> BlendMode.OVERLAY;
                case "normal" -> BlendMode.SRC_OVER;
                case "destination-over" -> BlendMode.DST_OVER;
                default -> BlendMode.SCREEN;
            });
            return;
        }
        paint.setXfermode(new PorterDuffXfermode(switch (mode) {
            case "multiply" -> PorterDuff.Mode.MULTIPLY;
            case "normal" -> PorterDuff.Mode.SRC_OVER;
            case "destination-over" -> PorterDuff.Mode.DST_OVER;
            default -> PorterDuff.Mode.SCREEN;
        }));
    }

    private static List<String> paths(JSObject assets, String key, String... fallback) {
        List<String> result = new ArrayList<>();
        JSONArray array = assets == null ? null : assets.optJSONArray(key);
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                String path = array.optString(i, "");
                if (!path.isBlank()) result.add(path);
            }
        }
        if (result.isEmpty()) {
            for (String path : fallback) result.add(path);
        }
        return result;
    }

    private static double effectValue(JSObject effects, String key) {
        JSObject effect = effects == null ? null : effects.getJSObject(key);
        return effect != null && effect.optBoolean("enabled", false) ? effect.optDouble("value", 0) : 0;
    }

    private static int selection(JSObject selections, String key) {
        return selections == null ? 0 : selections.optInt(key, 0);
    }

    private static double effectAlpha(JSONObject effect) {
        JSONObject params = effect.optJSONObject("params");
        double value = effect.has("value") ? effect.optDouble("value", 10) : params == null ? 10 : params.optDouble("v", 10);
        return clamp01(value / 10.0);
    }

    private static int stableSelection(JSONObject effect, int length) {
        return positiveHashMod(effect.optString("raw", ""), length);
    }

    private static int positiveHashMod(String value, int length) {
        return length <= 0 ? 0 : (int)(Math.abs((long)value.hashCode()) % length);
    }

    private static String blendMode(JSONObject effect, String fallback) {
        JSONObject params = effect.optJSONObject("params");
        String mode = params == null ? fallback : params.optString("mode", fallback).toLowerCase(Locale.ROOT);
        if (mode.contains("multiply")) return "multiply";
        if (mode.contains("overlay")) return "overlay";
        if (mode.contains("normal")) return "normal";
        return "screen";
    }

    private static float mix(float a, float b, float amount) {
        return a + (b - a) * amount;
    }

    private static int toByte(float value) {
        return Math.max(0, Math.min(255, Math.round(clamp01(value) * 255)));
    }

    private static float clamp01(float value) {
        return Math.max(0, Math.min(1, value));
    }

    private static double clamp01(double value) {
        return Math.max(0, Math.min(1, value));
    }

    private static long now() {
        return android.os.SystemClock.elapsedRealtime();
    }
}
