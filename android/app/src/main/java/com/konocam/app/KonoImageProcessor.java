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
import android.graphics.Typeface;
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
        byte[] transparentData;
        /** Out of memory at full resolution: this result was developed again at FULL_RESOLUTION_FALLBACK_SIDE. */
        boolean reducedFromFullResolution;
        final int width;
        final int height;
        final String orientation;
        final long decodeMs;
        final long jpegDecodeMs;
        final long transformMs;
        final long lutMs;
        final long overlayMs;
        final String backend;

        Result(byte[] data, int width, int height, String orientation, long decodeMs, long jpegDecodeMs, long transformMs, long lutMs, long overlayMs, String backend) {
            this.data = data;
            this.width = width;
            this.height = height;
            this.orientation = orientation;
            this.decodeMs = decodeMs;
            this.jpegDecodeMs = jpegDecodeMs;
            this.transformMs = transformMs;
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
        /** {left, top, width, height}: crop to the frame opening after full development, or null. */
        int[] cropAfter;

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

    /** Preview-only geometry; capture payloads never pass through this helper. */
    JSObject framePreviewPayload(JSObject payload, JSObject frameFilter, int maxSide) throws Exception {
        if (payload == null || frameFilter == null || maxSide < 1 || maxSide > 16384)
            throw new IOException("Invalid frame preview payload");
        JSObject result = new JSObject(payload.toString());
        JSObject filter = new JSObject(frameFilter.toString());
        filter.put("previewFixedFrameCanvas", true);
        result.put("filter", filter);
        double ratio = 0;
        boolean followsSource = false;
        JSObject assets = filter.getJSObject("overlayAssets");
        JSONArray effects = filter.optJSONArray("filters");
        if (effects != null) {
            for (int i = 0; i < effects.length() && ratio <= 0; i++) {
                JSONObject effect = effects.optJSONObject(i);
                if (effect == null || effectAlpha(effect) <= 0) continue;
                String type = effect.optString("type");
                // Associated frame artwork may be implemented as a blend, not a Frame effect.
                boolean mixture = "mixture".equalsIgnoreCase(type);
                if (!mixture && !"frame".equalsIgnoreCase(type) && !"blend".equalsIgnoreCase(type)) continue;
                List<String> candidates = mixture ? mixturePaths(assets, effect)
                    : pathsForEffect(paths(assets, type.toLowerCase(Locale.ROOT)), effect);
                if ("blend".equalsIgnoreCase(type)) {
                    candidates.removeIf(path -> !path.substring(path.lastIndexOf('/') + 1)
                        .toLowerCase(Locale.ROOT).matches("frame(?:[-_.].*)?"));
                }
                for (String path : candidates) {
                    ratio = previewArtworkAspect(path);
                    if (ratio > 0) break;
                }
                // Autorotating blend artwork (135 P) turns with the photo; keep the source orientation.
                JSONObject blendParams = effect.optJSONObject("params");
                followsSource = ratio > 0 && (mixture || ("blend".equalsIgnoreCase(type) && blendParams != null && "1".equals(blendParams.optString("autorotate")))
                    || ("frame".equalsIgnoreCase(type) && candidates.stream().anyMatch(KonoImageProcessor::rotatesWithSource)));
                if (ratio <= 0 && "frame".equalsIgnoreCase(type)) {
                    JSONObject params = effect.optJSONObject("params");
                    if (params != null) {
                        String[] region = params.optString("region").split("\\|");
                        if (region.length == 6 && parseFrameRegion(params) != null) {
                            ratio = Double.parseDouble(region[0]) / Double.parseDouble(region[3]);
                        } else {
                            double w = params.optDouble("regionW", 0), h = params.optDouble("regionH", 0);
                            if (w > 0 && h > 0) ratio = w / h;
                        }
                    }
                }
            }
        }
        if (ratio <= 0 || !Double.isFinite(ratio)) {
            int w = payload.optInt("width", payload.optInt("targetWidth", 0));
            int h = payload.optInt("height", payload.optInt("targetHeight", 0));
            if (w <= 0 || h <= 0) throw new IOException("Missing preview dimensions");
            ratio = (double) w / h;
        }
        if (followsSource) {
            int w = payload.optInt("width", payload.optInt("targetWidth", 0));
            int h = payload.optInt("height", payload.optInt("targetHeight", 0));
            ratio = sourceOrientedRatio(ratio, w, h);
        }
        // INS 70 expands a square photo canvas internally; do not expand it here too.
        if (hasIns70Frame(filter)) ratio = 1;
        int width = ratio >= 1 ? maxSide : Math.max(1, (int) Math.round(maxSide * ratio));
        int height = ratio >= 1 ? Math.max(1, (int) Math.round(maxSide / ratio)) : maxSide;
        result.put("width", width).put("height", height).put("targetWidth", width).put("targetHeight", height);
        return result;
    }

    private double previewArtworkAspect(String path) {
        String cleaned = path == null ? "" : path.replace("capacitor://localhost/", "");
        if (cleaned.startsWith("./")) cleaned = cleaned.substring(2);
        while (cleaned.startsWith("/")) cleaned = cleaned.substring(1);
        if (cleaned.startsWith("web/")) cleaned = cleaned.substring(4);
        if (cleaned.contains("..") || cleaned.contains(":")) return 0;
        List<String> candidates = new ArrayList<>();
        candidates.add(cleaned.startsWith("public/") ? cleaned : "public/" + cleaned);
        if (cleaned.startsWith("assets/")) candidates.add("public/nomo-cameras/" + cleaned);
        for (String candidate : new ArrayList<>(candidates)) {
            if (candidate.endsWith(".png")) candidates.add(candidate.substring(0, candidate.length() - 4) + ".webp");
        }
        for (String candidate : candidates) {
            try (InputStream input = context.getAssets().open(candidate)) {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeStream(input, null, options);
                if (options.outWidth > 0 && options.outHeight > 0) return (double) options.outWidth / options.outHeight;
            } catch (IOException ignored) { /* Try the alternate packaged asset root. */ }
        }
        return 0;
    }

    private static final ThreadLocal<java.util.function.BooleanSupplier> SAMPLE_CANCELLATION=new ThreadLocal<>();
    static void setSampleCancellation(java.util.function.BooleanSupplier guard) {
        if(guard==null)SAMPLE_CANCELLATION.remove();else SAMPLE_CANCELLATION.set(guard);
    }
    private static void checkSampleCancellation(Bitmap owned) throws IOException {
        var guard=SAMPLE_CANCELLATION.get();
        if(guard!=null && guard.getAsBoolean()) {
            if(owned!=null && !owned.isRecycled())owned.recycle();
            throw new IOException("Camera sample paused");
        }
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

        JSObject setEffects = filter == null ? null : filter.getJSObject("overlaySetEffects");
        if (setEffects != null) {
            effects = new JSObject(effects == null ? "{}" : effects.toString());
            java.util.Iterator<String> keys = setEffects.keys();
            while (keys.hasNext()) { String key = keys.next(); effects.put(key, setEffects.opt(key)); }
        }

        long decodeStart = now();
        int exifOrientation = readExifOrientation(input);
        long date = hasNomoStage(filter, "Date") ? photoTimestamp(input) : 0;
        Bitmap decoded = decodeForTarget(input, requestedWidth, requestedHeight);
        if (decoded == null) throw new IOException("Unable to decode image");
        long decodeMs = now() - decodeStart;
        BitmapResult processed;
        try {
            checkSampleCancellation(decoded);
            processed = processBitmap(decoded, lut, intensity, requestedWidth, requestedHeight, cropFactor,
                mirrored, effects, filter, overlaySelections, exifOrientation, true, date);
        } catch (Exception | OutOfMemoryError error) {
            if (!decoded.isRecycled()) decoded.recycle();
            throw error;
        }
        Bitmap working = processed.bitmap;

        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream(Math.max(256 * 1024, input.length));
            if (!working.compress(filter != null && filter.optBoolean("exposureLossless", false) ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG,
                    filter != null && filter.optBoolean("highestQuality", false) ? 100 : 96, output)) {
                throw new IOException("Unable to encode processed image");
            }
            int width = working.getWidth();
            int height = working.getHeight();
            Result result = new Result(output.toByteArray(), width, height, width > height ? "landscape" : "portrait",
                decodeMs + processed.normalizeMs, decodeMs, processed.normalizeMs, processed.lutMs, processed.overlayMs, processed.backend);
            result.transparentData = encodeFramePng(working, filter, overlaySelections);
            return result;
        } finally { working.recycle(); }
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
        // The moving-photo bitmap path keeps its existing renderer and never stamps video frames.
        return processBitmap(input, lut, intensity, requestedWidth, requestedHeight, cropFactor, mirrored,
            effects, filter, overlaySelections, ExifInterface.ORIENTATION_NORMAL, false, -1);
    }

    Result finishDoubleExposure(Bitmap image, JSObject filter, JSObject selections) throws Exception {
        PreparedOverlays prepared = null;
        Bitmap working = image;
        try {
            prepared = prepareOverlays(image,KonoDoubleExposure.filter(filter,true),new JSObject(),selections,-1);
            working = prepared.bitmap;
            applyPreparedOverlays(working,prepared.layers);
            working = cropOwned(working, prepared.cropAfter);
            Result result = new Result(KonoDoubleExposure.encode(working,Bitmap.CompressFormat.JPEG),working.getWidth(),working.getHeight(),
                working.getWidth()>working.getHeight()?"landscape":"portrait",0,0,0,0,0,"nomo-screen-double-exposure");
            result.transparentData=encodeFramePng(working,filter,selections);
            return result;
        } finally {
            if(prepared!=null)prepared.recycleLayers();
            if(working!=null && !working.isRecycled())working.recycle();
            if(image!=working && !image.isRecycled())image.recycle();
        }
    }

    private BitmapResult processBitmap(
        Bitmap input, byte[] lut, double intensity, int requestedWidth, int requestedHeight,
        double cropFactor, boolean mirrored, JSObject effects, JSObject filter, JSObject overlaySelections,
        int exifOrientation, boolean ownsInput, long date
    ) throws Exception {
        if (input == null || input.isRecycled()) throw new IOException("Image is empty");
        if (lut == null || lut.length < LUT_BYTES) throw new IOException("LUT is invalid");

        if (filter != null && filter.optBoolean("lightroomEffects")) {
            if (filter.optInt("id") != 49) throw new IOException("Lightroom Effects requires the McDonald's LUT");
            return processLightroomEffects(input, lut, exifOrientation, ownsInput);
        }

        long normalizeStart = now();
        boolean singleUseLab = filter != null && filter.optBoolean("singleUseLab", false);
        // INS 70 square film and FISHEYE's circular lens print square.
        if (filter != null && (filter.optInt("id", -1) == 46 || filter.optInt("id", -1) == 5)) {
            requestedWidth = requestedHeight = Math.max(requestedWidth, requestedHeight);
        }
        if (date >= 0 && !singleUseLab && hasNomoName(filter, "XWIDE")) {
            int side = Math.max(requestedWidth, requestedHeight);
            int shortSide = Math.max(1, Math.round(side * 24f / 65f));
            boolean wide = requestedWidth > requestedHeight;
            requestedWidth = wide ? side : shortSide;
            requestedHeight = wide ? shortSide : side;
        }
        Bitmap working = KonoImageNormalizer.normalize(input, requestedWidth, requestedHeight,
            cropFactor, mirrored, exifOrientation, singleUseLab, filter != null && filter.optBoolean("previewFixedFrameCanvas", false));
        if (ownsInput && working != input) input.recycle();
        if (filter != null && filter.optBoolean("focusSoftness", false)) {
            // Old pending recipes have only the toggle and retain their original 0.06%.
            double softnessPercent = filter.optDouble("focusSoftnessPercent", .06);
            try { gpuProcessor.applyFocusSoftness(working, softnessPercent); }
            catch (RuntimeException gpuError) { KonoFocusSoftness.applyCpu(working, softnessPercent); }
        }
        long normalizeMs = now() - normalizeStart;
        checkSampleCancellation(working);
        float sceneMean = filter != null && filter.optBoolean("darkGrain",false) ? KonoDarkGrain.meanLuma(working) : 1;
        int rainbowColor = !singleUseLab && filter != null && filter.optInt("id",-1) == 26
            ? KonoRainbow.choose(working.getWidth(),working.getHeight(),working::getPixel,selection(overlaySelections,"rainbowFallback")) : -1;

        long overlayStart = now();
        NomoRecipe nomo = date < 0 || singleUseLab || rainbowColor >= 0 ? null
            : prepareNomoRecipe(working, filter, effects, overlaySelections, date);
        PreparedOverlays prepared = nomo == null
            ? prepareOverlays(working, filter, effects, overlaySelections, rainbowColor)
            : new PreparedOverlays(working, new ArrayList<>());
        if (prepared.bitmap != working && !working.isRecycled()) working.recycle();
        working = prepared.bitmap;
        long overlayPreparationMs = now() - overlayStart;

        long lutStart = now();
        JSObject renderingEffects = effects;
        JSObject setAssets = filter == null ? null : filter.getJSObject("overlayAssets");
        if (filter != null && (filter.optBoolean("randomizedOverlaySet", false) || filter.optInt("id", -1) == 25) && !paths(setAssets, "grain").isEmpty()) {
            // A selected artwork set uses its actual grain texture. Do not
            // double it with the normal procedural film-grain pass.
            renderingEffects = new JSObject(effects == null ? "{}" : effects.toString());
            renderingEffects.put("nomoGrain", new JSObject().put("enabled", false).put("value", 0));
        }
        if(sceneMean<.45f) {
            renderingEffects=new JSObject(renderingEffects.toString());
            renderingEffects.put("nomoGrain",new JSObject().put("enabled",true)
                .put("value",KonoDarkGrain.grain(effectValue(renderingEffects,"nomoGrain"),sceneMean)));
        }
        String backend = singleUseLab
            ? "opengles2-single-use-lab-pro400h"
            : rainbowColor >= 0 ? "opengles2-rainbow-color-v1" : "opengles2-film-beta-v2-darkroom";
        KonoFilmResponse film = KonoFilmResponse.forCamera(singleUseLab ? "SPK - PRO 400H" : filter == null ? "" : filter.optString("name", ""));
        int grainSeed = Math.floorMod(selection(overlaySelections, "grain"), 1024);
        long overlayDrawMs;
        int[] cropAfter = prepared.cropAfter;
        try {
            Bitmap gpuOutput = nomo == null
                ? gpuProcessor.process(working, lut, intensity, renderingEffects, film, grainSeed, prepared.layers, rainbowColor)
                : gpuProcessor.process(working, lut, intensity, renderingEffects, film, grainSeed, prepared.layers,
                    rainbowColor, nomo.before, nomo.after);
            if (gpuOutput != working) working.recycle();
            working = gpuOutput;
            overlayDrawMs = gpuProcessor.lastOverlayMs();
        } catch (Exception gpuError) {
            backend = "cpu-film-beta-v2-darkroom:" + gpuError.getClass().getSimpleName();
            if (nomo != null) applyNomoSteps(working, nomo.before);
            applyLutAndManualEffects(working, lut, clamp01(intensity), renderingEffects, film, grainSeed);
            if (!film.originalRainbow) applyDarkroom(working, renderingEffects, film, grainSeed);
            if (rainbowColor >= 0 && !film.originalRainbow) applyRainbowTint(working,rainbowColor);
            long cpuOverlayStart = now();
            if (nomo != null) applyNomoSteps(working, nomo.after);
            applyPreparedOverlays(working, prepared.layers);
            overlayDrawMs = now() - cpuOverlayStart;
        } finally {
            prepared.recycleLayers();
            if (nomo != null) nomo.recycle();
        }
        if (nomo != null && nomo.hasFrame) {
            long frameStart = now();
            PreparedOverlays frames = prepareOverlays(working, filter, effects, overlaySelections, -1, true);
            try {
                if (frames.bitmap != working) working.recycle();
                working = frames.bitmap;
                applyPreparedOverlays(working, frames.layers);
                cropAfter = frames.cropAfter;
            } finally {
                frames.recycleLayers();
            }
            overlayDrawMs += now() - frameStart;
        }
        // Overlay drawing is inside the processing interval; report it only once.
        long lutMs = now() - lutStart - overlayDrawMs;
        long overlayMs = overlayPreparationMs + overlayDrawMs;
        // Same development as before; only the finished image is trimmed to the photo opening.
        working = cropOwned(working, cropAfter);
        checkSampleCancellation(working);
        if (filter != null && filter.optBoolean("contactSheet", false)) {
            // KONO original "Contact Sheet": lay the finished photo out as bracketed film strips.
            Bitmap sheet = KonoContactSheet.compose(working, selection(overlaySelections, "stackTransform"));
            if (sheet != working) { working.recycle(); working = sheet; }
        }
        return new BitmapResult(working, normalizeMs, lutMs, overlayMs, backend);
    }

    private BitmapResult processLightroomEffects(Bitmap input, byte[] lut, int orientation, boolean ownsInput) throws Exception {
        long start = now();
        double scale = Math.min(1, KonoLightroomEffects.MAX_SIDE / (double)Math.max(input.getWidth(), input.getHeight()));
        Bitmap original = KonoImageNormalizer.normalize(input,
            Math.max(1, (int)Math.round(input.getWidth() * scale)),
            Math.max(1, (int)Math.round(input.getHeight() * scale)), 1, false, orientation, false);
        if (ownsInput && input != original) input.recycle();
        long normalizeMs = now() - start;
        Bitmap clean = null, full = null;
        List<KonoGpuProcessor.OverlayLayer> layers = new ArrayList<>();
        try {
            Bitmap texture = loadAssetBitmap(KonoLightroomEffects.WATER_TEXTURE);
            if (texture == null) throw new IOException("Lightroom Effects texture is missing");
            layers.add(stretchedLayer(original, texture, 1, "nomo-soft-light", false));
            clean = original.copy(Bitmap.Config.ARGB_8888, true);
            full = original.copy(Bitmap.Config.ARGB_8888, true);
            if (clean == null || full == null) throw new IOException("Not enough memory to develop this photo");
            KonoFilmResponse film = KonoFilmResponse.forCamera("McDonald’s");
            int seed = original.getPixel(original.getWidth()/2, original.getHeight()/2) ^ original.getWidth();
            int filmSeed = Math.floorMod(seed, 1024);
            JSObject cleanEffects = new JSObject();
            JSObject fullEffects = new JSObject().put("nomoGrain", new JSObject().put("enabled", true).put("value", 10));
            developLightroomBase(clean, lut, film, filmSeed, cleanEffects, layers);
            developLightroomBase(full, lut, film, filmSeed, fullEffects, layers);
            KonoLightroomEffects.mix(original, clean, full);
            clean.recycle();
            clean = null;
            if (original != input || ownsInput) original.recycle();
            KonoLightroomEffects.finish(full, seed);
            BitmapResult result = new BitmapResult(full, normalizeMs, now() - start - normalizeMs, 0, "android-lightroom-effects-v1");
            full = null;
            return result;
        } finally {
            for (KonoGpuProcessor.OverlayLayer layer : layers) layer.recycle();
            if ((original != input || ownsInput) && !original.isRecycled()) original.recycle();
            if (clean != null) clean.recycle();
            if (full != null) full.recycle();
        }
    }

    private void developLightroomBase(Bitmap bitmap, byte[] lut, KonoFilmResponse film, int seed, JSObject effects,
                                      List<KonoGpuProcessor.OverlayLayer> layers) throws Exception {
        try {
            gpuProcessor.process(bitmap, lut, 1, effects, film, seed, layers, -1);
        } catch (Exception gpuError) {
            applyLutAndManualEffects(bitmap, lut, 1, effects, film, seed);
            applyDarkroom(bitmap, effects, film, seed);
            applyPreparedOverlays(bitmap, layers);
        }
    }

    private static void applyRainbowTint(Bitmap image,int index) {
        float[] tint = KonoRainbow.tint(index);
        int[] row = new int[image.getWidth()];
        for (int y=0;y<image.getHeight();y++) {
            image.getPixels(row,0,row.length,0,y,row.length,1);
            for (int x=0;x<row.length;x++) {
                int color=row[x];
                row[x]=Color.rgb(
                    toByte(KonoRainbow.softLight(Color.red(color)/255f,tint[0])),
                    toByte(KonoRainbow.softLight(Color.green(color)/255f,tint[1])),
                    toByte(KonoRainbow.softLight(Color.blue(color)/255f,tint[2])));
            }
            image.setPixels(row,0,row.length,0,y,row.length,1);
        }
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

    byte[] exposureSensorLayer(byte[] input, JSObject payload, boolean guide) throws Exception {
        Bitmap layer=exposureSensorBitmap(input,payload,guide);
        try {return KonoDoubleExposure.encode(layer,Bitmap.CompressFormat.JPEG,86);}
        finally {layer.recycle();}
    }

    /** Same layer as exposureSensorLayer, kept in memory: a full-size PNG round trip cost ~6 s per layer. */
    Bitmap exposureSensorBitmap(byte[] input, JSObject payload, boolean guide) throws Exception {
        int width=payload.optInt("width",2688),height=payload.optInt("height",4032);
        Bitmap decoded;
        if(guide){
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(input,0,input.length,bounds);
            BitmapFactory.Options options=new BitmapFactory.Options();options.inPreferredConfig=Bitmap.Config.ARGB_8888;
            options.inSampleSize=1;
            while(Math.max(bounds.outWidth/options.inSampleSize,bounds.outHeight/options.inSampleSize)>1536)options.inSampleSize*=2;
            decoded=BitmapFactory.decodeByteArray(input,0,input.length,options);
            if(decoded==null)throw new IOException("Unable to decode exposure guide");
            // The guide must have the photo's shape (4:3, 3:2, 1:1, 2.39…), not the raw sensor frame's.
            if(payload.getJSObject("filter",new JSObject()).optInt("id",-1)==46)width=height=Math.max(width,height);
            float scale=Math.min(1,640f/Math.max(width,height));
            width=Math.max(1,Math.round(width*scale));height=Math.max(1,Math.round(height*scale));
        } else {
            if(payload.getJSObject("filter",new JSObject()).optInt("id",-1)==46)width=height=Math.max(width,height);
            decoded=decodeForTarget(input,width,height);
            if(decoded==null)throw new IOException("Unable to decode exposure");
        }
        Bitmap normalized=null;
        try {
            normalized=KonoImageNormalizer.normalize(decoded,width,height,
                payload.optBoolean("cropAlreadyApplied",false)?1:payload.optDouble("cropFactor",1),
                payload.optBoolean("mirrored",false),readExifOrientation(input),false);
            if(normalized==decoded){decoded=null;}
            Bitmap out=normalized;normalized=null;return out;
        } finally {if(normalized!=null && normalized!=decoded)normalized.recycle();if(decoded!=null)decoded.recycle();}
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
                film.apply(mapped, (float)exposure, 0, grainSeed, i % width, top+i/width, width, height);
                pixels[i] = Color.rgb(toByte(mapped[0]), toByte(mapped[1]), toByte(mapped[2]));
            }
            bitmap.setPixels(pixels, 0, width, 0, top, width, rowCount);
        }
    }

    private static void applyDarkroom(Bitmap bitmap, JSObject effects, KonoFilmResponse film, int seed) {
        int width=bitmap.getWidth(), height=bitmap.getHeight();
        int radius=KonoDarkroom.radius(width,height), size=2*radius+1;
        // Keep original neighboring rows while writing in place: no full-size copy.
        int[][] rows=new int[size][width];
        int[] output=new int[width];
        for(int i=0;i<size;i++) bitmap.getPixels(rows[i],0,width,0,Math.max(0,Math.min(height-1,i-radius)),width,1);
        float grain=(float)effectValue(effects,"nomoGrain")/10f*film.grainStrength;
        float exposure=(float)effectValue(effects,"exposure");
        float pitch=Math.max(.75f,Math.min(width,height)/1600f)*film.grainSize;
        float[] c=new float[3];
        for(int y=0;y<height;y++) {
            int[] center=rows[(y+radius)%size], north=rows[y%size], south=rows[(y+size-1)%size];
            for(int x=0;x<width;x++) {
                int p=center[x];
                c[0]=Color.red(p)/255f; c[1]=Color.green(p)/255f; c[2]=Color.blue(p)/255f;
                float near=(pixelLuma(north[x])+pixelLuma(south[x])
                    +pixelLuma(center[Math.max(0,x-radius)])+pixelLuma(center[Math.min(width-1,x+radius)]))*.25f;
                KonoDarkroom.apply(c,near,grain,pitch,seed,x,y,exposure,film.lith);
                if (film.singleUseLab) {
                    float nx=(x+.5f)/width*2f-1f, ny=(y+.5f)/height*2f-1f;
                    float edge=Math.min(1f,nx*nx+ny*ny);
                    float falloff=1f-.20f*edge*edge;
                    c[0]*=falloff; c[1]*=falloff; c[2]*=falloff;
                }
                output[x]=Color.rgb(toByte(c[0]),toByte(c[1]),toByte(c[2]));
            }
            bitmap.setPixels(output,0,width,0,y,width,1);
            if(y+1<height) bitmap.getPixels(rows[y%size],0,width,0,Math.min(height-1,y+radius+1),width,1);
        }
    }

    private static float pixelLuma(int color) {
        return (Color.red(color)*.2126f+Color.green(color)*.7152f+Color.blue(color)*.0722f)/255f;
    }

    static void sampleLut(byte[] lut, float r, float g, float b, float[] output) {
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

    List<KonoGpuProcessor.OverlayLayer> videoLayers(int width,int height,JSObject filter,JSObject effects,JSObject selections) throws Exception {
        filter=new JSObject(filter.toString());effects=new JSObject(effects.toString());
        JSONArray filters=filter.optJSONArray("filters"),photoEffects=new JSONArray();
        if(filters!=null)for(int i=0;i<filters.length();i++) {
            JSONObject effect=filters.optJSONObject(i);
            if(effect!=null && !"frame".equalsIgnoreCase(effect.optString("type")))photoEffects.put(effect);
        }
        filter.put("filters",photoEffects);
        // Video grain is temporal/procedural, never a stationary grain photograph.
        effects.put("nomoGrain",new JSObject().put("enabled",false).put("value",0));
        Bitmap geometry=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        try {return prepareOverlays(geometry,filter,effects,selections,-1).layers;}
        finally {geometry.recycle();}
    }

    private static final class NomoRecipe {
        final List<KonoNomoStages.Step> before = new ArrayList<>();
        final List<KonoNomoStages.Step> after = new ArrayList<>();
        final List<KonoGpuProcessor.OverlayLayer> layers = new ArrayList<>();
        boolean hasFrame;

        void recycle() {
            for (KonoGpuProcessor.OverlayLayer layer : layers) layer.recycle();
        }
    }

    private static boolean hasNomoStage(JSONObject filter, String type) {
        JSONArray filters = filter == null ? null : filter.optJSONArray("filters");
        if (filters == null) return false;
        for (int i = 0; i < filters.length(); i++) {
            JSONObject entry = filters.optJSONObject(i);
            if (!KonoNomoStages.ignored(entry) && type.equalsIgnoreCase(entry.optString("type"))) return true;
        }
        return false;
    }

    private static boolean hasNomoName(JSONObject filter, String name) {
        JSONArray filters = filter == null ? null : filter.optJSONArray("filters");
        if (filters == null) return false;
        for (int i = 0; i < filters.length(); i++) {
            JSONObject entry = filters.optJSONObject(i);
            if (KonoNomoStages.ignored(entry) || !"Name".equalsIgnoreCase(entry.optString("type"))) continue;
            JSONObject params = entry.optJSONObject("params");
            if (params != null && name.equalsIgnoreCase(params.optString("Mode"))) return true;
        }
        return false;
    }

    private NomoRecipe prepareNomoRecipe(Bitmap photo, JSObject filter, JSObject effects, JSObject selections, long date) {
        JSONArray entries = filter == null ? null : filter.optJSONArray("filters");
        if (entries == null) return null;
        int seed = selection(selections, "stackTransform");
        int colorKey = selection(selections, "insAColor");
        boolean landscape = photo.getWidth() > photo.getHeight();
        KonoNomoStages.Effect[] stages = new KonoNomoStages.Effect[entries.length()];
        boolean active = false;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (KonoNomoStages.ignored(entry) || !effectAppliesToOrientation(entry, landscape)) continue;
            stages[i] = KonoNomoStages.parse(entry, seed, colorKey);
            String type = entry.optString("type");
            active |= stages[i] != null || "Mixture".equalsIgnoreCase(type) || ("Date".equalsIgnoreCase(type) && date > 0)
                || ("Blend".equalsIgnoreCase(type) && randomMirror(entry.optJSONObject("params")));
        }
        if (!active) return null;

        NomoRecipe recipe = new NomoRecipe();
        JSObject assets = filter.getJSObject("overlayAssets");
        boolean rotatedSet = filter.optBoolean("randomizedOverlaySet", false);
        int artCamera = rotatedSet ? 48 : filter.optInt("id", -1);
        // Old JSON recipes leave the baked LUT implicit. Colon recipes put it at an explicit index.
        List<KonoNomoStages.Step> steps = hasNomoStage(filter, "Lut") ? recipe.before : recipe.after;
        java.util.Set<String> used = new java.util.HashSet<>();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (KonoNomoStages.ignored(entry) || !effectAppliesToOrientation(entry, landscape)) continue;
            String type = entry.optString("type").toLowerCase(Locale.ROOT);
            if ("lut".equals(type)) {
                steps = recipe.after;
                continue;
            }
            if ("frame".equals(type)) {
                recipe.hasFrame = true;
                continue;
            }
            if (stages[i] != null) {
                if (stages[i].kind() == KonoNomoStages.SKY) addNomoSky(recipe, steps, photo, stages[i].a());
                else steps.add(stages[i]);
                continue;
            }
            int previous = recipe.layers.size();
            switch (type) {
                case "vignette", "dust", "leak", "grains":
                    if (used.add(type)) addNomoTexture(recipe.layers, photo, assets, effects, selections, type, rotatedSet);
                    break;
                case "blend", "water":
                    if (!recipe.hasFrame) {
                        List<String> choices = pathsForEffect(paths(assets, type), entry);
                        addFilterLayer(recipe.layers, photo, choices, entry,
                            type.equals("water") ? "nomo-soft-light" : blendMode(entry, "normal"),
                            artworkSelection(artCamera, entry, choices.size(), selections), seed);
                    }
                    break;
                case "mixture":
                    addMixture(recipe.layers, steps, photo, assets, entry, seed);
                    break;
                case "justify":
                    if (artCamera == 48) addJustify(recipe.layers, photo, entry, seed);
                    break;
                case "date":
                    if (date > 0) addNomoDate(recipe.layers, photo, filter.optInt("id", -1), entry, date);
                    break;
                default:
                    break;
            }
            steps.addAll(recipe.layers.subList(previous, recipe.layers.size()));
        }
        // Manual texture controls can be enabled on cameras that have no corresponding stock stage.
        int previous = recipe.layers.size();
        for (String type : new String[] {"grains", "dust", "leak", "vignette"}) {
            if (!used.contains(type)) addNomoTexture(recipe.layers, photo, assets, effects, selections, type, rotatedSet);
        }
        recipe.after.addAll(recipe.layers.subList(previous, recipe.layers.size()));
        return recipe;
    }

    private void addNomoTexture(List<KonoGpuProcessor.OverlayLayer> layers, Bitmap photo, JSObject assets,
        JSObject effects, JSObject selections, String type, boolean texturedGrain) {
        switch (type) {
            case "vignette" -> addSelectedLayer(layers, photo, paths(assets, "vignette", "nomo/overlays/vignette_020_camera_jpg_70.jpg"),
                selection(selections, "vignette"), effectValue(effects, "vignette") / 10, "multiply", true);
            case "dust" -> addSelectedLayer(layers, photo, paths(assets, "dust", "nomo/overlays/dust01.jpg", "nomo/overlays/dust02.jpg", "nomo/overlays/dust03.jpg"),
                selection(selections, "dust"), effectValue(effects, "dust") / 10, "screen", true);
            case "leak" -> addSelectedLayer(layers, photo, paths(assets, "leak", "nomo/overlays/leak_020_g05_jpg_50_left.jpg",
                "nomo/overlays/leak_035_g69_jpg_50_left.jpg", "nomo/overlays/leak_040_g55_jpg_50_right.jpg", "nomo/overlays/leak_060_g09_jpg_50_bottom.jpg"),
                selection(selections, "lightLeak"), effectValue(effects, "lightLeak") / 10, "screen", false);
            case "grains" -> {
                if (texturedGrain) addSelectedLayer(layers, photo, paths(assets, "grain"), selection(selections, "grain"),
                    effectValue(effects, "nomoGrain") / 10, "overlay", false);
            }
            default -> { }
        }
    }

    private static void applyNomoSteps(Bitmap bitmap, List<KonoNomoStages.Step> steps) {
        for (KonoNomoStages.Step step : steps) {
            if (step instanceof KonoNomoStages.Effect effect) KonoNomoCpu.apply(bitmap, effect);
            else if (step instanceof KonoNomoStages.SkyLut sky) KonoNomoCpu.applySkyLut(bitmap, sky);
            else if (step instanceof KonoGpuProcessor.OverlayLayer layer) applyPreparedOverlays(bitmap, List.of(layer));
        }
    }

    private void addNomoSky(NomoRecipe recipe, List<KonoNomoStages.Step> steps, Bitmap photo, float strength) {
        byte[] rgb;
        try (InputStream input = context.getAssets().open("nomo-stages/sky.rgb")) {
            rgb = input.readNBytes(LUT_BYTES);
        } catch (IOException missing) {
            return;
        }
        if (rgb.length != LUT_BYTES) return;
        Bitmap gradient = loadAssetBitmap("nomo-stages/sky_gradient.jpg");
        if (gradient == null) return;
        KonoGpuProcessor.OverlayLayer layer = stretchedLayer(photo, gradient, strength, "multiply", false);
        recipe.layers.add(layer);
        steps.add(layer);
        steps.add(new KonoNomoStages.SkyLut(rgb, strength));
    }

    private static List<String> mixturePaths(JSObject assets, JSONObject entry) {
        JSONObject params = entry.optJSONObject("params");
        JSONArray names = params == null ? null : params.optJSONArray("ImageNames");
        List<String> choices = new ArrayList<>();
        if (names == null) return choices;
        List<String> candidates = paths(assets, "frame");
        for (int i = 0; i < names.length(); i++) {
            String name = names.optString(i);
            for (String candidate : candidates) {
                if (assetStem(candidate).equals(assetStem(name))) choices.add(candidate);
            }
        }
        return choices;
    }

    private void addMixture(List<KonoGpuProcessor.OverlayLayer> layers, List<KonoNomoStages.Step> steps,
        Bitmap photo, JSObject assets, JSONObject entry, int seed) {
        List<String> choices = mixturePaths(assets, entry);
        if (choices.isEmpty()) return;
        Bitmap frame = loadAssetBitmap(choices.get(Math.floorMod(seed, choices.size())));
        if (frame == null) return;
        boolean quarterTurn = needsQuarterTurn(true, frame.getWidth(), frame.getHeight(), photo.getWidth(), photo.getHeight());
        // Apply the 980–1020 gate variation to the image inside a fixed, full-bleed matte.
        float scale = Math.max(.01f, KonoNomoStages.value(entry, seed) / 1000f);
        if (scale != 1) steps.add(new KonoNomoStages.Effect(KonoNomoStages.MIXTURE_ZOOM, scale));
        layers.add(quarterTurn ? quarterTurnStretchedLayer(photo, frame, 1, "normal")
            : stretchedLayer(photo, frame, 1, "normal", false));
    }

    private void addJustify(List<KonoGpuProcessor.OverlayLayer> layers, Bitmap photo, JSONObject entry, int seed) {
        // Justify uses 135 P's reflection bitmap. A stock install currently lacks that asset.
        String path = "assets/48/res/Skin48/Common/reflection";
        Bitmap reflection = loadAssetBitmap(path + ".jpg");
        if (reflection == null) reflection = loadAssetBitmap(path + ".png");
        if (reflection == null) return;
        float alpha = KonoNomoStages.value(entry, seed) / 100;
        KonoGpuProcessor.OverlayLayer layer = needsQuarterTurn(true, reflection.getWidth(), reflection.getHeight(),
            photo.getWidth(), photo.getHeight())
            ? quarterTurnStretchedLayer(photo, reflection, alpha, "normal", -90)
            : stretchedLayer(photo, reflection, alpha, "normal", false);
        int positionSeed = seed * 0x9e3779b9;
        float x = Math.floorMod(positionSeed, 50) / 100f - .25f;
        float y = (positionSeed >>> 16) % 50 / 100f - .25f;
        layer.sourceToDestination.postTranslate(-x * photo.getWidth(), -y * photo.getHeight());
        layers.add(layer);
    }

    private static long photoTimestamp(byte[] input) {
        try (ByteArrayInputStream stream = new ByteArrayInputStream(input)) {
            long date = new ExifInterface(stream).getDateTimeOriginal();
            if (date > 0) return date;
        } catch (IOException ignored) { }
        return System.currentTimeMillis();
    }

    private void addNomoDate(List<KonoGpuProcessor.OverlayLayer> layers, Bitmap photo, int camera, JSONObject entry, long date) {
        JSONObject params = entry.optJSONObject("params");
        boolean modern = params != null && "screen".equalsIgnoreCase(params.optString("mode"));
        boolean monthFirst = modern || camera == 2 || camera == 30;
        if (!modern && KonoNomoStages.value(entry, 0) <= 0) return;
        String[] parts = new java.text.SimpleDateFormat("M/d/yy", Locale.US).format(new java.util.Date(date)).split("/");
        String text = monthFirst ? parts[0] + (modern ? "   " : "    ") + parts[1] + " '" + parts[2]
            : "'" + parts[2] + " " + parts[0] + " " + parts[1];
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        try {
            paint.setTypeface(Typeface.createFromAsset(context.getAssets(),
                "nomo-stages/" + (monthFirst ? "lcdattphonetimedate.ttf" : "lcddottr.ttf")));
        } catch (RuntimeException missingTypeface) {
            return;
        }
        paint.setColor(modern ? -2475262 : monthFirst ? -4848635 : -36352);
        paint.setTextSize(100);
        float glow = modern ? KonoNomoStages.number(params, "tilt", 20) / 2 : 5;
        paint.setShadowLayer(glow, 0, 0, modern ? 869939970 : monthFirst ? 867566597 : 1308586496);
        if (modern) paint.setAlpha(178);
        Paint.FontMetrics metrics = paint.getFontMetrics();
        int artWidth = (int)Math.ceil(paint.measureText(text)) + 16;
        int artHeight = (int)Math.ceil(metrics.bottom - metrics.top) + 16;
        Bitmap stamp = Bitmap.createBitmap(artWidth, artHeight, Bitmap.Config.ARGB_8888);
        new Canvas(stamp).drawText(text, 8, 8 - metrics.top, paint);

        float width = photo.getWidth(), height = photo.getHeight(), shorter = Math.min(width, height);
        float stampHeight = modern ? KonoNomoStages.number(params, "h", .052f) * height : .053f * shorter;
        float scale = stampHeight / artHeight;
        float right = modern ? KonoNomoStages.number(params, "r", .159f) * width
            : monthFirst ? Math.max(width, height) / 3 - artWidth * scale : .10425f * shorter;
        float bottom = modern ? KonoNomoStages.number(params, "b", .072f) * height : .0695f * shorter;
        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        matrix.postTranslate(width - right - artWidth * scale, height - bottom - stampHeight);
        layers.add(new KonoGpuProcessor.OverlayLayer(stamp, modern ? 1 : KonoNomoStages.value(entry, 0) / 10,
            KonoGpuProcessor.OverlayLayer.SCREEN, false, matrix));
    }

    private PreparedOverlays prepareOverlays(Bitmap source, JSObject filter, JSObject effects, JSObject selections, int rainbowColor) {
        return prepareOverlays(source, filter, effects, selections, rainbowColor, false);
    }

    private PreparedOverlays prepareOverlays(Bitmap source, JSObject filter, JSObject effects, JSObject selections,
        int rainbowColor, boolean framesOnly) {
        Bitmap working = source;
        List<KonoGpuProcessor.OverlayLayer> layers = new ArrayList<>();
        JSObject assets = filter == null ? null : filter.getJSObject("overlayAssets");
        // Film beta generates grain in the color pass, before dust and frame artwork.
        if (!framesOnly) {
            if (rainbowColor >= 0) {
                // Original RainbowHelper: vignette -> LUT -> front grain -> tint -> dust.
                drawSelectedOverlay(working, paths(assets, "vignette", "nomo/overlays/vignette_020_camera_jpg_70.jpg"),
                    selection(selections, "vignette"), effectValue(effects, "vignette") / 10.0, "multiply", true);
                addSelectedLayer(layers, working, paths(assets, "grain"), selection(selections, "grain"),
                    effectValue(effects, "nomoGrain") / 10.0, "overlay", false);
                float[] tint = KonoRainbow.tint(rainbowColor);
                Bitmap color = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
                color.eraseColor(Color.rgb(Math.round(tint[0] * 255), Math.round(tint[1] * 255), Math.round(tint[2] * 255)));
                Matrix transform = new Matrix();
                transform.setScale(working.getWidth(), working.getHeight());
                layers.add(new KonoGpuProcessor.OverlayLayer(color, .3, KonoGpuProcessor.OverlayLayer.NOMO_SOFT_LIGHT, false, transform));
            } else if (filter != null && filter.optInt("id", -1) == 25) {
                double grain = effectValue(effects, "nomoGrain") / 10.0;
                double alpha = grain == 0 ? 0 : Math.max(.1, grain - .08);
                addSelectedLayer(layers, working, paths(assets, "grain"), selection(selections, "grain"), alpha, "overlay", false);
            } else if (filter != null && filter.optBoolean("randomizedOverlaySet", false)) {
                addSelectedLayer(layers, working, paths(assets, "grain"), selection(selections, "grain"), effectValue(effects, "nomoGrain") / 10.0, "overlay", false);
            }
            addSelectedLayer(layers, working, paths(assets, "dust", "nomo/overlays/dust01.jpg", "nomo/overlays/dust02.jpg", "nomo/overlays/dust03.jpg"), selection(selections, "dust"), effectValue(effects, "dust") / 10.0, "screen", true);
            addSelectedLayer(layers, working, paths(assets, "leak", "nomo/overlays/leak_020_g05_jpg_50_left.jpg", "nomo/overlays/leak_035_g69_jpg_50_left.jpg", "nomo/overlays/leak_040_g55_jpg_50_right.jpg", "nomo/overlays/leak_060_g09_jpg_50_bottom.jpg"), selection(selections, "lightLeak"), effectValue(effects, "lightLeak") / 10.0, "screen", false);
            if (rainbowColor < 0) addSelectedLayer(layers, working, paths(assets, "vignette", "nomo/overlays/vignette_020_camera_jpg_70.jpg"), selection(selections, "vignette"), effectValue(effects, "vignette") / 10.0, "multiply", true);
        }

        JSONArray filters = filter == null ? null : filter.optJSONArray("filters");
        if (filters == null) return new PreparedOverlays(working, layers);
        int[] cropAfter = null;
        int filterId = filter.optInt("id", -1);
        int artworkCameraId = filter.optBoolean("randomizedOverlaySet", false) ? 48 : filterId;
        boolean reachedFrame = false;
        for (int i = 0; i < filters.length(); i++) {
            JSONObject effect = filters.optJSONObject(i);
            if (effect == null || !effectAppliesToOrientation(effect, working.getWidth() > working.getHeight())) continue;
            String type = effect.optString("type", "").toLowerCase(Locale.ROOT);
            if ("frame".equals(type) && (hasUniversalOverlay(filter) || !isFrameDisabledFilter(filterId))) {
                reachedFrame = true;
                List<String> framePaths = pathsForEffect(paths(assets, "frame"), effect);
                if (framePaths.isEmpty() || effectAlpha(effect) <= 0.0001) continue;
                // Rainbow's frame follows the color the photo was tinted with (index order = KonoRainbow.OUTPUT).
                int artIndex = filterId == 26 && rainbowColor >= 0 ? Math.floorMod(rainbowColor, framePaths.size())
                    : artworkSelection(artworkCameraId, effect, framePaths.size(), selections);
                Bitmap frame = loadAssetBitmap(framePaths.get(artIndex));
                if (frame == null) continue;
                float[] region = parseFrameRegion(effect.optJSONObject("params"));
                // The artwork's real transparent window can differ from the recipe numbers by a few pixels
                // (620 B is larger, McDonald's smaller); measure it so the photo leaves no gaps.
                final Bitmap art = frame;
                float[] window = region == null ? null
                    : transparentWindow((x, y) -> Color.alpha(art.getPixel(x, y)), frame.getWidth(), frame.getHeight(), region);
                // INS A's portrait print turns with a landscape photo (Nomo rotate-back), opening included.
                boolean turnFrame = region != null && rotatesWithSource(framePaths.get(0))
                    && needsQuarterTurn(true, frame.getWidth(), frame.getHeight(), working.getWidth(), working.getHeight());
                if (turnFrame) {region = quarterTurnRegion(region);window = quarterTurnRegion(window);}
                if (region != null) {
                    Bitmap framedPhoto = framePaths.get(0).contains("Skin46/Common/film-for-photo.")
                        ? placeIns70Photo(working, region)
                        : placePhotoInsideFrameRegion(working, photoPlacement(region, window),
                            turnFrame ? 0 : frame.getWidth(), turnFrame ? 0 : frame.getHeight());
                    if (framedPhoto != working) {
                        if (working != source && !working.isRecycled()) working.recycle();
                        working = framedPhoto;
                    }
                    layers.add(turnFrame ? quarterTurnStretchedLayer(working, frame, effectAlpha(effect), "normal")
                        : stretchedLayer(working, frame, effectAlpha(effect), "normal", false));
                    if (!hasUniversalOverlay(filter) && cropsToFrameOpening(framePaths.get(0)))
                        cropAfter = frameOpeningCrop(working.getWidth(), working.getHeight(), window != null ? window : region);
                } else if (region != null) {
                    layers.add(frameAroundPhotoLayer(working, frame, effectAlpha(effect), region, stackFrameTransform(effect, selections)));
                } else {
                    layers.add(stretchedLayer(working, frame, effectAlpha(effect), "normal", false));
                }
            } else if ("blend".equals(type) && (!framesOnly || reachedFrame)) {
                List<String> blendPaths = pathsForEffect(paths(assets, "blend"), effect);
                addFilterLayer(layers, working, blendPaths, effect, blendMode(effect, "normal"),
                    artworkSelection(artworkCameraId, effect, blendPaths.size(), selections));
            } else if ("water".equals(type) && (!framesOnly || reachedFrame)) {
                List<String> waterPaths = pathsForEffect(paths(assets, "water"), effect);
                addFilterLayer(layers, working, waterPaths, effect, "nomo-soft-light", artworkSelection(artworkCameraId, effect, waterPaths.size(), selections));
            }
        }
        PreparedOverlays prepared = new PreparedOverlays(working, layers);
        prepared.cropAfter = cropAfter;
        return prepared;
    }

    interface AlphaAt { int at(int x, int y); }

    /**
     * Normalized {left, top, width, height} of the artwork's transparent photo window, found by walking out from
     * the recipe opening's center along its middle row and column. Null when the center is not transparent.
     */
    static float[] transparentWindow(AlphaAt alpha, int width, int height, float[] region) {
        if (region == null || width < 3 || height < 3) return null;
        int cx = Math.min(width - 1, Math.max(0, Math.round((region[0] + region[2] / 2f) * width)));
        int cy = Math.min(height - 1, Math.max(0, Math.round((region[1] + region[3] / 2f) * height)));
        if (alpha.at(cx, cy) >= 128) return null;
        int left = cx, right = cx, top = cy, bottom = cy;
        while (left > 0 && alpha.at(left - 1, cy) < 128) left--;
        while (right < width - 1 && alpha.at(right + 1, cy) < 128) right++;
        while (top > 0 && alpha.at(cx, top - 1) < 128) top--;
        while (bottom < height - 1 && alpha.at(cx, bottom + 1) < 128) bottom++;
        // A window touching the canvas edge is not an enclosed photo opening.
        if (left == 0 || top == 0 || right == width - 1 || bottom == height - 1) return null;
        return new float[] {left / (float) width, top / (float) height, (right + 1 - left) / (float) width, (bottom + 1 - top) / (float) height};
    }

    /** Where the photo is drawn: covers both the recipe opening and the real window, with a small hidden bleed. */
    static float[] photoPlacement(float[] region, float[] window) {
        if (region == null) return null;
        float left = region[0], top = region[1], right = region[0] + region[2], bottom = region[1] + region[3];
        if (window != null) {
            left = Math.min(left, window[0]); top = Math.min(top, window[1]);
            right = Math.max(right, window[0] + window[2]); bottom = Math.max(bottom, window[1] + window[3]);
        }
        float bleed = 0.003f;
        left = Math.max(0, left - bleed); top = Math.max(0, top - bleed);
        right = Math.min(1, right + bleed); bottom = Math.min(1, bottom + bleed);
        return new float[] {left, top, right - left, bottom - top};
    }

    /** Portrait print artwork of Nomo rotate-back cameras follows the photo's orientation (INS A, 620 B). */
    static boolean rotatesWithSource(String framePath) {
        return framePath != null && (framePath.contains("Skin42/filters/blend.") || framePath.contains("Skin51/Common/frame-"));
    }

    /** Normalized {left, top, width, height} after turning the artwork 90 degrees clockwise. */
    static float[] quarterTurnRegion(float[] region) {
        if (region == null) return null;
        return new float[] {1f - region[1] - region[3], region[0], region[3], region[2]};
    }

    /** Stock McDonald's (49) and Lunar Rabbits (50) frames: keep only the photo opening. */
    static boolean cropsToFrameOpening(String framePath) {
        return framePath != null && framePath.matches(".*/Skin(49|50)/Common/mcdonald-photo\\.[a-z]+$");
    }

    /** Opening of a parsed region on the actual (orientation-specific) canvas: {left, top, width, height}. */
    static int[] frameOpeningCrop(int width, int height, float[] region) {
        if (region == null || width < 1 || height < 1) return null;
        int left = Math.max(0, (int) Math.ceil(region[0] * width - 1e-3f));
        int top = Math.max(0, (int) Math.ceil(region[1] * height - 1e-3f));
        int right = Math.min(width, (int) Math.floor((region[0] + region[2]) * width + 1e-3f));
        int bottom = Math.min(height, (int) Math.floor((region[1] + region[3]) * height + 1e-3f));
        if (right - left < 1 || bottom - top < 1) return null;
        return new int[] {left, top, right - left, bottom - top};
    }

    private static Bitmap cropOwned(Bitmap image, int[] crop) {
        if (crop == null || image == null) return image;
        if (crop[0] == 0 && crop[1] == 0 && crop[2] == image.getWidth() && crop[3] == image.getHeight()) return image;
        if (crop[0] + crop[2] > image.getWidth() || crop[1] + crop[3] > image.getHeight()) return image;
        Bitmap cropped = Bitmap.createBitmap(image, crop[0], crop[1], crop[2], crop[3]);
        if (cropped != image && !cropped.isMutable()) {
            Bitmap mutable = cropped.copy(Bitmap.Config.ARGB_8888, true);
            cropped.recycle();
            cropped = mutable;
        }
        if (cropped != image) image.recycle();
        return cropped;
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
        String mode,
        int selectedIndex
    ) {
        addFilterLayer(layers, base, paths, effect, mode, selectedIndex, null);
    }

    private void addFilterLayer(
        List<KonoGpuProcessor.OverlayLayer> layers, Bitmap base, List<String> paths, JSONObject effect,
        String mode, int selectedIndex, Integer mirrorSeed
    ) {
        double alpha = effectAlpha(effect);
        if (alpha <= 0.0001 || paths.isEmpty()) return;
        JSONObject params = effect.optJSONObject("params");
        if (params != null && "1".equals(params.optString("replace", ""))) return;
        Bitmap overlay = loadAssetBitmap(paths.get(Math.floorMod(selectedIndex, paths.size())));
        if (overlay == null) return;
        boolean tiled = params != null && "tiled".equalsIgnoreCase(params.optString("fillmode", ""));
        boolean autorotate = params != null && "1".equals(params.optString("autorotate", ""));
        boolean turned = !tiled && needsQuarterTurn(autorotate, overlay.getWidth(), overlay.getHeight(),
            base.getWidth(), base.getHeight());
        boolean mirror = mirrorSeed != null && !tiled && randomMirror(params);
        KonoGpuProcessor.OverlayLayer layer = turned ? quarterTurnStretchedLayer(base, overlay, alpha, mode, mirror ? -90 : 90)
            : tiled ? new KonoGpuProcessor.OverlayLayer(overlay, alpha, gpuBlendMode(mode), true, new Matrix(), !reusableAssetsActive)
            : stretchedLayer(base, overlay, alpha, mode, false);
        if (mirror) {
            float x = nomoMirrorScale(mirrorSeed, turned), y = nomoMirrorScale(mirrorSeed, !turned);
            layer.sourceToDestination.postScale(x, y, base.getWidth() * .5f, base.getHeight() * .5f);
        }
        layers.add(layer);
    }

    private static boolean randomMirror(JSONObject params) {
        return params != null && "1".equals(params.optString("mirrorrandom"));
    }

    static float nomoMirrorScale(int seed, boolean y) {
        // Separate bits let each artwork axis turn independently of the four variants.
        return (seed & (y ? 8 : 4)) == 0 ? 1 : -1;
    }

    /** Autorotating artwork turns a quarter when its orientation differs from the photo's (squares never turn). */
    static boolean needsQuarterTurn(boolean autorotate, int artWidth, int artHeight, int baseWidth, int baseHeight) {
        if (!autorotate || artWidth == artHeight || baseWidth == baseHeight) return false;
        return (artWidth > artHeight) != (baseWidth > baseHeight);
    }

    /** Preview canvas ratio from artwork, turned to the source orientation when known. */
    static double sourceOrientedRatio(double artworkRatio, int sourceWidth, int sourceHeight) {
        if (!(artworkRatio > 0) || sourceWidth <= 0 || sourceHeight <= 0 || sourceWidth == sourceHeight) return artworkRatio;
        return (artworkRatio >= 1) == (sourceWidth > sourceHeight) ? artworkRatio : 1 / artworkRatio;
    }

    private KonoGpuProcessor.OverlayLayer quarterTurnStretchedLayer(Bitmap base, Bitmap overlay, double alpha, String mode) {
        return quarterTurnStretchedLayer(base, overlay, alpha, mode, 90);
    }

    private KonoGpuProcessor.OverlayLayer quarterTurnStretchedLayer(Bitmap base, Bitmap overlay, double alpha, String mode, int angle) {
        Matrix matrix = new Matrix();
        matrix.setRotate(angle);
        if (angle > 0) matrix.postTranslate(overlay.getHeight(), 0);
        else matrix.postTranslate(0, overlay.getWidth());
        matrix.postScale(base.getWidth() / (float) overlay.getHeight(), base.getHeight() / (float) overlay.getWidth());
        return new KonoGpuProcessor.OverlayLayer(overlay, alpha, gpuBlendMode(mode), false, matrix, !reusableAssetsActive);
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

    // The print keeps the frame artwork's shape: a landscape shot in a portrait frame (Rainbow, INS 2...) is
    // cover-cropped into the opening instead of the frame being stretched to the photo. Turning frames pass 0.
    private static Bitmap placePhotoInsideFrameRegion(Bitmap source, float[] region, int frameWidth, int frameHeight) {
        int width = source.getWidth(), height = source.getHeight();
        if (frameWidth > 0 && frameHeight > 0 && (frameWidth > frameHeight) != (width > height) && frameWidth != frameHeight) {
            int longSide = Math.max(width, height);
            double aspect = frameWidth / (double)frameHeight;
            width = aspect >= 1 ? longSide : Math.max(1, (int)Math.round(longSide * aspect));
            height = aspect >= 1 ? Math.max(1, (int)Math.round(longSide / aspect)) : longSide;
        }
        Bitmap target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        RectF destination = new RectF(
            region[0] * target.getWidth(),
            region[1] * target.getHeight(),
            (region[0] + region[2]) * target.getWidth(),
            (region[1] + region[3]) * target.getHeight()
        );
        drawBitmapCover(new Canvas(target), source, destination);
        return target;
    }

    static boolean hasIns70Frame(JSObject filter) {
        if (filter == null) return false;
        JSObject assets = filter.getJSObject("overlayAssets");
        JSONArray filters = filter.optJSONArray("filters");
        if (filters == null) return false;
        for (int i = 0; i < filters.length(); i++) {
            JSONObject effect = filters.optJSONObject(i);
            if (effect == null || !"frame".equalsIgnoreCase(effect.optString("type")) || effectAlpha(effect) < .999) continue;
            for (String path : pathsForEffect(paths(assets, "frame"), effect)) {
                if (path.contains("Skin46/Common/film-for-photo.")) return true;
            }
        }
        return false;
    }

    static Bitmap placeIns70Photo(Bitmap source, float[] region) {
        int width = source.getWidth();
        int height = Math.round(width * 2585f / 2138f);
        Bitmap target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(target);
        canvas.drawColor(Color.WHITE);
        // The artwork's opening is slightly taller than square; cover it without stretching.
        drawBitmapCover(canvas, source, new RectF(region[0] * width, region[1] * height,
            (region[0] + region[2]) * width, (region[1] + region[3]) * height));
        return target;
    }

    /** The see-through companion stays at 12 MP: a 48 MP PNG takes ~10 s more and is huge. */
    static final int FRAME_PNG_MAX_SIDE = 4032;

    private byte[] encodeFramePng(Bitmap developed, JSObject filter, JSObject selections) throws IOException {
        int longest = Math.max(developed.getWidth(), developed.getHeight());
        if (filter == null || longest <= FRAME_PNG_MAX_SIDE) return encodeFramePngAtSize(developed, filter, selections);
        double factor = FRAME_PNG_MAX_SIDE / (double) longest;
        Bitmap smaller = Bitmap.createScaledBitmap(developed, Math.max(1, (int) Math.round(developed.getWidth() * factor)),
            Math.max(1, (int) Math.round(developed.getHeight() * factor)), true);
        try { return encodeFramePngAtSize(smaller, filter, selections); }
        finally { if (smaller != developed) smaller.recycle(); }
    }

    private byte[] encodeFramePngAtSize(Bitmap developed, JSObject filter, JSObject selections) throws IOException {
        if (filter == null) return null;
        Bitmap coverage = null;
        boolean owned = false;
        boolean darkEdges = false;
        if (hasIns70Frame(filter)) {
            coverage=loadAssetBitmap("assets/46/res/Skin46/Common/exterior-coverage.png");
            if (coverage == null) throw new IOException("INS 70 transparency mask is missing");
        } else {
            JSONArray filters=filter.optJSONArray("filters");
            JSObject assets=filter.getJSObject("overlayAssets");
            int camera=filter.optBoolean("randomizedOverlaySet",false)?48:filter.optInt("id",-1);
            if (filters == null) return null;
            for (int i=0;i<filters.length();i++) {
                JSONObject effect=filters.optJSONObject(i);
                if (effect == null || effectAlpha(effect)<.999 || !effectAppliesToOrientation(effect,developed.getWidth()>developed.getHeight())) continue;
                String type=effect.optString("type","").toLowerCase(Locale.ROOT);
                if (!"frame".equals(type) && !"blend".equals(type)) continue;
                List<String> choices=pathsForEffect(paths(assets,type),effect);
                if (choices.isEmpty()) continue;
                String path=choices.get(artworkSelection(camera,effect,choices.size(),selections));
                boolean insA=path.contains("Skin42/filters/blend.");
                if (!insA && !path.contains("Skin48/Common/frame-") && !path.contains("Skin51/Common/frame-")) continue;
                Bitmap artwork=loadAssetBitmap(path);
                if (artwork == null) throw new IOException("Frame artwork is missing");
                try {
                    // Match the output resolution (capped) so the cut-out is not upscaled into blocky steps.
                    boolean film=path.contains("Skin48/Common/frame-");
                    darkEdges=film;
                    double matteSide=Math.min(2048,Math.max(developed.getWidth(),developed.getHeight()));
                    double factor=Math.min(1,matteSide/Math.max(artwork.getWidth(),artwork.getHeight()));
                    Bitmap small=Bitmap.createScaledBitmap(artwork,Math.max(1,(int)Math.round(artwork.getWidth()*factor)),Math.max(1,(int)Math.round(artwork.getHeight()*factor)),true);
                    try {
                        int w=small.getWidth(),h=small.getHeight();int[] pixels=new int[w*h];
                        small.getPixels(pixels,0,w,0,0,w,h);
                        byte[] alpha=film?KonoFrameMatte.filmCoverage(pixels,w,h):KonoFrameMatte.coverage(pixels,w,h,insA);
                        for(int j=0;j<pixels.length;j++)pixels[j]=((alpha[j]&255)<<24)|0xffffff;
                        coverage=Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);owned=true;
                        JSONObject artParams=effect.optJSONObject("params");
                        boolean mirror = randomMirror(artParams);
                        boolean turn = needsQuarterTurn(rotatesWithSource(path)
                            || artParams != null && "1".equals(artParams.optString("autorotate")),
                            w, h, developed.getWidth(), developed.getHeight());
                        if (turn || mirror) {
                            Matrix artTransform = new Matrix();
                            if (mirror) {
                                int seed = selection(selections, "stackTransform");
                                artTransform.setScale(nomoMirrorScale(seed, false), nomoMirrorScale(seed, true));
                            }
                            if (turn) artTransform.postRotate(mirror ? -90 : 90);
                            Bitmap transformed = Bitmap.createBitmap(coverage, 0, 0, w, h, artTransform, true);
                            if (transformed != coverage) coverage.recycle();
                            coverage = transformed;
                        }
                    } finally {if(small!=artwork)small.recycle();}
                } finally {if(!reusableAssetsActive)artwork.recycle();}
                break;
            }
        }
        if (coverage == null) return null;
        Bitmap scaled = Bitmap.createScaledBitmap(coverage, developed.getWidth(), developed.getHeight(), true);
        // JPEG is already encoded; reuse its owned bitmap to avoid another
        // full-resolution allocation just for the companion PNG.
        Bitmap transparent = developed;
        // GPU/JPEG-derived bitmaps can be opaque; without this, cleared pixels are stored as opaque black.
        transparent.setHasAlpha(true);
        try {
            int width = developed.getWidth();
            int[] pixels = new int[width];
            int[] mask = new int[width];
            for (int y = 0; y < developed.getHeight(); y++) {
                developed.getPixels(pixels, 0, width, 0, y, width, 1);
                scaled.getPixels(mask, 0, width, 0, y, width, 1);
                for (int x = 0; x < width; x++) {
                    int a = Color.alpha(mask[x]);
                    if (a == 255) continue;
                    if (a == 0) { pixels[x] = Color.TRANSPARENT; continue; }
                    // A film edge fades to its own dark color; recovering it from the tinted photo makes a yellow fringe.
                    if (darkEdges) { pixels[x] = Color.argb(a, 0, 0, 0); continue; }
                    // Remove the original white matte, not merely its opacity.
                    int r = Math.max(0, Math.min(255, (Color.red(pixels[x]) - (255-a)) * 255 / a));
                    int g = Math.max(0, Math.min(255, (Color.green(pixels[x]) - (255-a)) * 255 / a));
                    int b = Math.max(0, Math.min(255, (Color.blue(pixels[x]) - (255-a)) * 255 / a));
                    pixels[x] = Color.argb(a, r, g, b);
                }
                transparent.setPixels(pixels, 0, width, 0, y, width, 1);
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!transparent.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IOException("Unable to encode transparent frame PNG");
            return output.toByteArray();
        } finally {
            if (scaled != coverage) scaled.recycle();
            if (owned || !reusableAssetsActive) coverage.recycle();
        }
    }

    private static int gpuBlendMode(String mode) {
        return switch (mode) {
            case "multiply" -> KonoGpuProcessor.OverlayLayer.MULTIPLY;
            case "screen" -> KonoGpuProcessor.OverlayLayer.SCREEN;
            case "overlay" -> KonoGpuProcessor.OverlayLayer.OVERLAY;
            case "nomo-soft-light" -> KonoGpuProcessor.OverlayLayer.NOMO_SOFT_LIGHT;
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
            if (layer.blendMode == KonoGpuProcessor.OverlayLayer.NOMO_SOFT_LIGHT) {
                applyNomoSoftLight(base, layer.bitmap, layer.sourceToDestination, layer.alpha);
                continue;
            }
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
            if ("frame".equals(type) && (hasUniversalOverlay(filter) || !isFrameDisabledFilter(filterId))) {
                List<String> framePaths = paths(assets, "frame");
                drawFrameOverlay(bitmap, framePaths, artworkSelection(filterId, effect, framePaths.size(), selections), effectAlpha(effect), effect,
                    hasUniversalOverlay(filter) ? -1 : filterId, selections);
            } else if ("blend".equals(type)) {
                List<String> blendPaths = paths(assets, "blend");
                drawBlendOverlay(bitmap, blendPaths, artworkSelection(filterId, effect, blendPaths.size(), selections), effectAlpha(effect), effect);
            } else if ("water".equals(type)) {
                List<String> waterPaths = paths(assets, "water");
                drawSelectedOverlay(bitmap, waterPaths, artworkSelection(filterId, effect, waterPaths.size(), selections), effectAlpha(effect), "nomo-soft-light", false);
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

    /**
     * The same capture payload without frame artwork: no photo overlay and no frame/blend layers (blends are how
     * layout cameras draw their frame). Null when the payload draws no frame, so there is nothing to strip.
     */
    static JSObject withoutFrames(JSObject payload) throws org.json.JSONException {
        JSObject copy = new JSObject(payload.toString());
        JSObject filter = copy.getJSObject("filter");
        if (filter == null) return null;
        boolean stripped = hasUniversalOverlay(filter);
        filter.remove("universalOverlay");
        JSONArray effects = filter.optJSONArray("filters");
        if (effects != null) {
            JSONArray kept = new JSONArray();
            for (int i = 0; i < effects.length(); i++) {
                JSONObject effect = effects.optJSONObject(i);
                String type = effect == null ? "" : effect.optString("type", "").toLowerCase(Locale.ROOT);
                if (("frame".equals(type) || "blend".equals(type) || "mixture".equals(type)) && effectAlpha(effect) > 0) { stripped = true; continue; }
                kept.put(effects.get(i));
            }
            filter.put("filters", kept);
        }
        if (!stripped) return null;
        copy.put("filter", filter);
        return copy;
    }

    static boolean hasUniversalOverlay(JSONObject filter) {
        Object choice = filter == null ? null : filter.opt("universalOverlay");
        return choice instanceof String && !((String) choice).isBlank();
    }

    private static boolean isFrameDisabledFilter(int filterId) {
        return false;
    }

    static float[] parseFrameRegion(JSONObject params) {
        if (params == null) return null;
        String[] values = params.optString("region", "").split("\\|");
        if (values.length != 6) return null;
        try {
            float sourceWidth = Float.parseFloat(values[0]);
            float left = Float.parseFloat(values[1]);
            float right = Float.parseFloat(values[2]);
            float sourceHeight = Float.parseFloat(values[3]);
            float top = Float.parseFloat(values[4]);
            float bottom = Float.parseFloat(values[5]);
            if (!Float.isFinite(sourceWidth) || !Float.isFinite(sourceHeight) || !Float.isFinite(left)
                || !Float.isFinite(right) || !Float.isFinite(top) || !Float.isFinite(bottom)) return null;
            if (sourceWidth <= 0 || sourceHeight <= 0 || left < 0 || right < 0 || top < 0 || bottom < 0
                || left + right >= sourceWidth || top + bottom >= sourceHeight) return null;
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
        if ("nomo-soft-light".equals(mode)) applyNomoSoftLight(base, overlay, matrix, alpha);
        else canvas.drawBitmap(overlay, matrix, paint);
        if (!reusableAssetsActive) overlay.recycle();
    }

    private static void applyNomoSoftLight(Bitmap base, Bitmap overlay, Matrix transform, double alpha) {
        Bitmap raster = Bitmap.createBitmap(base.getWidth(), base.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            new Canvas(raster).drawBitmap(overlay, transform, new Paint(Paint.FILTER_BITMAP_FLAG));
            int[] pixels = new int[base.getWidth()];
            int[] texture = new int[pixels.length];
            for (int y = 0; y < base.getHeight(); y++) {
                base.getPixels(pixels, 0, pixels.length, 0, y, pixels.length, 1);
                raster.getPixels(texture, 0, pixels.length, 0, y, pixels.length, 1);
                for (int x = 0; x < pixels.length; x++) {
                    double amount = clamp01(alpha) * Color.alpha(texture[x]) / 255.0;
                    int output = pixels[x] & 0xff000000;
                    for (int shift = 0; shift <= 16; shift += 8) {
                        double b = ((pixels[x] >>> shift) & 255) / 255.0;
                        double o = ((texture[x] >>> shift) & 255) / 255.0;
                        double blended = b * b + 2 * o * b * (1 - b);
                        output |= (int)Math.round(255 * (b + amount * (blended - b))) << shift;
                    }
                    pixels[x] = output;
                }
                base.setPixels(pixels, 0, pixels.length, 0, y, pixels.length, 1);
            }
        } finally {
            raster.recycle();
        }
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

    static List<String> pathsForEffect(List<String> candidates, JSONObject effect) {
        JSONObject params = effect.optJSONObject("params");
        String names = params == null ? "" : params.optString("name", "");
        if (names.isBlank()) return candidates;
        List<String> selected = new ArrayList<>();
        for (String name : names.split("\\|")) {
            String wanted = assetStem(name);
            for (String candidate : candidates) {
                if (assetStem(candidate).equals(wanted) && !selected.contains(candidate)) selected.add(candidate);
            }
        }
        // Missing artwork is skipped, never replaced by an unrelated layer.
        return selected;
    }

    private static String assetStem(String path) {
        String filename = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT).trim();
        int extension = filename.lastIndexOf('.');
        return extension > 0 ? filename.substring(0, extension) : filename;
    }

    private static int selection(JSObject selections, String key) {
        return selections == null ? 0 : selections.optInt(key, 0);
    }

    static double effectAlpha(JSONObject effect) {
        JSONObject params = effect.optJSONObject("params");
        String type = effect.optString("type", "").toLowerCase(Locale.ROOT);
        if ("frame".equals(type)) return 1;
        boolean blend = "blend".equals(type);
        String mode = params == null ? "normal" : params.optString("mode", "normal").toLowerCase(Locale.ROOT);
        if (blend && (mode.equals("screen") || mode.equals("srcover") || mode.equals("source-over"))) return 1;
        double fallback = blend ? 1 : 10;
        double value = effect.isNull("value") ? (params == null ? fallback : params.optDouble("v", fallback)) : effect.optDouble("value", fallback);
        return clamp01(blend ? value : value / 10.0);
    }

    private static int stableSelection(JSONObject effect, int length) {
        return positiveHashMod(effect.optString("raw", ""), length);
    }

    private static int artworkSelection(int cameraId, JSONObject effect, int length, JSObject selections) {
        if (length <= 0) return 0;
        return cameraId == -2 || cameraId == 22 || cameraId == 42 || cameraId == 48 || cameraId == 51
            ? Math.floorMod(selection(selections, "stackTransform"), length)
            : stableSelection(effect, length);
    }

    private static int positiveHashMod(String value, int length) {
        return length <= 0 ? 0 : (int)(Math.abs((long)value.hashCode()) % length);
    }

    private static String blendMode(JSONObject effect, String fallback) {
        JSONObject params = effect.optJSONObject("params");
        String mode = params == null ? fallback : params.optString("mode", fallback).toLowerCase(Locale.ROOT);
        if (mode.contains("multiply")) return "multiply";
        if (mode.contains("overlay")) return "overlay";
        if (mode.contains("normal") || mode.equals("srcover") || mode.equals("source-over")) return "normal";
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
