package com.konocam.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.getcapacitor.JSObject;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Renders every packaged camera with print/frame artwork, in landscape and portrait, through the real
 * native pipeline. Checks orientation, opening fill and transparent PNG cut-out, and writes a contact
 * sheet (files/frame-audit.png) for visual review.
 */
@RunWith(AndroidJUnit4.class)
public class KonoFrameAuditInstrumentedTest {
    private static final int[] FRAMED = {42, 46, 48, 49, 50, 51};

    @Test
    public void everyFramedCameraFollowsOrientationAndCutsItsPngCleanly() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoImageProcessor processor = new KonoImageProcessor(context);
        JSONArray catalog;
        try (InputStream input = context.getAssets().open("public/nomo-cameras/cameras.json")) {
            catalog = new JSONArray(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        List<Bitmap> cells = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (int id : FRAMED) {
            JSONObject camera = null;
            for (int i = 0; i < catalog.length(); i++) if (catalog.getJSONObject(i).optInt("id") == id) camera = catalog.getJSONObject(i);
            assertNotNull("Camera " + id + " is packaged", camera);
            JSObject filter = new JSObject().put("id", id).put("name", camera.optString("name"))
                .put("overlayAssets", new JSObject(camera.getJSONObject("overlayAssets").toString()))
                .put("filters", new JSONArray(camera.getJSONArray("filters").toString()));
            int variants = id == 48 ? 4 : id == 51 ? 6 : 1;
            for (int variant = 0; variant < variants; variant++) {
                for (boolean landscape : new boolean[] {true, false}) {
                    int sw = landscape ? 900 : 600, sh = landscape ? 600 : 900;
                    int[] requested = requestedSize(id, sw, sh);
                    JSObject selections = new JSObject().put("stackTransform", variant).put("dust", 0).put("grain", 0);
                    KonoImageProcessor.Result result = processor.process(photo(sw, sh), identityLut(), 1,
                        requested[0], requested[1], 1, false, new JSObject(), filter, selections);
                    String label = id + " " + camera.optString("name") + (variants > 1 ? " v" + (variant + 1) : "") + (landscape ? " L" : " P");
                    boolean expectLandscape = id == 46 ? false : landscape;
                    if ((result.width > result.height) != expectLandscape)
                        problems.add(label + ": orientation " + result.width + "x" + result.height);
                    Bitmap developed = BitmapFactory.decodeByteArray(result.data, 0, result.data.length);
                    int center = developed.getPixel(developed.getWidth() / 2, developed.getHeight() / 2);
                    if (Color.green(center) < 90 && Color.blue(center) < 90) problems.add(label + ": opening center not photo " + Integer.toHexString(center));
                    String png = "none";
                    Bitmap shown = developed;
                    if (result.transparentData != null) {
                        Bitmap cut = BitmapFactory.decodeByteArray(result.transparentData, 0, result.transparentData.length);
                        int[] ring = ringStats(cut);
                        png = "ring transparent " + ring[0] + "% opaque-white " + ring[1] + "% corners " + Color.alpha(cut.getPixel(0, 0)) + "/" + Color.alpha(cut.getPixel(cut.getWidth() - 1, cut.getHeight() - 1))
                            + " center " + Color.alpha(cut.getPixel(cut.getWidth() / 2, cut.getHeight() / 2));
                        if (Color.alpha(cut.getPixel(0, 0)) != 0 || Color.alpha(cut.getPixel(cut.getWidth() - 1, cut.getHeight() - 1)) != 0)
                            problems.add(label + ": PNG corners not transparent");
                        if (Color.alpha(cut.getPixel(cut.getWidth() / 2, cut.getHeight() / 2)) != 255) problems.add(label + ": PNG photo not opaque");
                        if (ring[1] > 2) problems.add(label + ": white border left in PNG (" + ring[1] + "% of edge)");
                        developed.recycle();
                        shown = cut;
                    } else if (id == 42 || id == 46 || id == 48 || id == 51) {
                        problems.add(label + ": missing transparent PNG");
                    }
                    Log.i("KonoFrameAudit", label + " -> " + result.width + "x" + result.height + " png: " + png);
                    cells.add(shown);
                    labels.add(label + " " + result.width + "x" + result.height);
                }
            }
        }
        File sheet = new File(context.getExternalFilesDir(null), "frame-audit.png");
        writeSheet(cells, labels, sheet);
        for (Bitmap cell : cells) cell.recycle();
        for (String problem : problems) Log.w("KonoFrameAudit", problem);
        assertEquals("Frame audit problems: " + problems, 0, problems.size());
    }

    /** Full-resolution 135 P cut-outs: no white leftovers or blocky steps along the film border. */
    @Test
    public void p135FullSizePngBordersAreClean() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoImageProcessor processor = new KonoImageProcessor(context);
        JSONArray catalog;
        try (InputStream input = context.getAssets().open("public/nomo-cameras/cameras.json")) {
            catalog = new JSONArray(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        JSONObject camera = null;
        for (int i = 0; i < catalog.length(); i++) if (catalog.getJSONObject(i).optInt("id") == 48) camera = catalog.getJSONObject(i);
        JSObject filter = new JSObject().put("id", 48).put("name", camera.optString("name"))
            .put("overlayAssets", new JSObject(camera.getJSONObject("overlayAssets").toString()))
            .put("filters", new JSONArray(camera.getJSONArray("filters").toString()));
        List<String> problems = new ArrayList<>();
        for (int variant = 0; variant < 4; variant++) {
            for (boolean landscape : new boolean[] {true, false}) {
                int sw = landscape ? 3000 : 2000, sh = landscape ? 2000 : 3000;
                KonoImageProcessor.Result result = processor.process(photo(sw, sh), identityLut(), 1, sw, sh, 1, false,
                    new JSObject(), filter, new JSObject().put("stackTransform", variant).put("dust", variant).put("grain", variant));
                assertNotNull(result.transparentData);
                Bitmap png = BitmapFactory.decodeByteArray(result.transparentData, 0, result.transparentData.length);
                int w = png.getWidth(), h = png.getHeight(), band = Math.max(4, Math.round(Math.max(w, h) * 0.02f));
                long edge = 0, whiteOpaque = 0;
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                    if (x >= band && x < w - band && y >= band && y < h - band) continue;
                    int c = png.getPixel(x, y); edge++;
                    if (Color.alpha(c) > 96 && Math.min(Color.red(c), Math.min(Color.green(c), Color.blue(c))) > 200) whiteOpaque++;
                }
                double ratio = whiteOpaque * 100.0 / edge;
                Log.i("KonoFrameAudit", "135 P v" + (variant + 1) + (landscape ? " L" : " P") + " full " + w + "x" + h + " white in border band " + String.format(java.util.Locale.ROOT, "%.2f", ratio) + "%");
                if (ratio > 0.5) problems.add("135 P v" + (variant + 1) + (landscape ? " L" : " P") + " white border " + ratio + "%");
                if (variant == 0 || variant == 2) {
                    try (FileOutputStream out = new FileOutputStream(new File(context.getExternalFilesDir(null), "p135-v" + (variant + 1) + (landscape ? "L" : "P") + ".png"))) {
                        out.write(result.transparentData);
                    }
                }
                png.recycle();
            }
        }
        assertEquals("135 P border problems: " + problems, 0, problems.size());
    }

    /** Full-resolution print cut-outs for visual review (INS A, 620 B): written to files, orientation checked. */
    @Test
    public void printFullSizePngsForReview() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoImageProcessor processor = new KonoImageProcessor(context);
        JSONArray catalog;
        try (InputStream input = context.getAssets().open("public/nomo-cameras/cameras.json")) {
            catalog = new JSONArray(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        for (int id : new int[] {42, 51}) {
            JSONObject camera = null;
            for (int i = 0; i < catalog.length(); i++) if (catalog.getJSONObject(i).optInt("id") == id) camera = catalog.getJSONObject(i);
            JSObject filter = new JSObject().put("id", id).put("name", camera.optString("name"))
                .put("overlayAssets", new JSObject(camera.getJSONObject("overlayAssets").toString()))
                .put("filters", new JSONArray(camera.getJSONArray("filters").toString()));
            for (boolean landscape : new boolean[] {true, false}) {
                int[] size = id == 42 ? (landscape ? new int[] {3024, 2016} : new int[] {2016, 3024}) : (landscape ? new int[] {2956, 2000} : new int[] {2000, 2956});
                KonoImageProcessor.Result result = processor.process(photo(size[0], size[1]), identityLut(), 1, size[0], size[1], 1, false,
                    new JSObject(), filter, new JSObject().put("stackTransform", 1));
                assertNotNull(result.transparentData);
                assertEquals(landscape, result.width > result.height);
                try (FileOutputStream out = new FileOutputStream(new File(context.getExternalFilesDir(null), "print-" + id + (landscape ? "L" : "P") + ".png"))) {
                    out.write(result.transparentData);
                }
            }
        }
    }

    /** The photo reaches every edge of the artwork's real window: no gaps between photo and frame. */
    @Test
    public void photoFillsTheArtworkWindowWithoutGaps() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        KonoImageProcessor processor = new KonoImageProcessor(context);
        JSONArray catalog;
        try (InputStream input = context.getAssets().open("public/nomo-cameras/cameras.json")) {
            catalog = new JSONArray(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        List<String> problems = new ArrayList<>();
        for (int id : new int[] {42, 51, 49}) {
            JSONObject camera = null;
            for (int i = 0; i < catalog.length(); i++) if (catalog.getJSONObject(i).optInt("id") == id) camera = catalog.getJSONObject(i);
            JSObject filter = new JSObject().put("id", id).put("name", camera.optString("name"))
                .put("overlayAssets", new JSObject(camera.getJSONObject("overlayAssets").toString()))
                .put("filters", new JSONArray(camera.getJSONArray("filters").toString()));
            JSONObject frameEffect = null;
            JSONArray effects = camera.getJSONArray("filters");
            for (int i = 0; i < effects.length(); i++) if ("frame".equalsIgnoreCase(effects.getJSONObject(i).optString("type"))) frameEffect = effects.getJSONObject(i);
            float[] region = KonoImageProcessor.parseFrameRegion(frameEffect.getJSONObject("params"));
            JSONArray artPaths = camera.getJSONObject("overlayAssets").getJSONArray("frame");
            int variants = id == 51 ? 6 : 1;
            for (int variant = 0; variant < variants; variant++) {
                for (boolean landscape : new boolean[] {true, false}) {
                    int[] art = id == 42 ? new int[] {1344, 2016} : id == 51 ? new int[] {2000, 2956} : new int[] {4032, 3024};
                    int sw = landscape ? Math.max(art[0], art[1]) : Math.min(art[0], art[1]);
                    int sh = landscape ? Math.min(art[0], art[1]) : Math.max(art[0], art[1]);
                    KonoImageProcessor.Result result = processor.process(flat(sw, sh), identityLut(), 1, sw, sh, 1, false,
                        new JSObject(), filter, new JSObject().put("stackTransform", variant));
                    Bitmap out = BitmapFactory.decodeByteArray(result.data, 0, result.data.length);
                    String label = id + " v" + (variant + 1) + (landscape ? " L" : " P");
                    int w = out.getWidth(), h = out.getHeight();
                    int[][] probes;
                    if (id == 49) {
                        // Cropped to the window: the outermost pixels must already be photo.
                        probes = new int[][] {{2, h / 2}, {w - 3, h / 2}, {w / 2, 2}, {w / 2, h - 3}, {2, 2}, {w - 3, h - 3}};
                    } else {
                        String path = artPaths.getString(Math.floorMod(variant, artPaths.length()));
                        Bitmap artwork = loadArt(context, path);
                        float[] window = KonoImageProcessor.transparentWindow((x, y) -> Color.alpha(artwork.getPixel(x, y)), artwork.getWidth(), artwork.getHeight(), region);
                        boolean turned = (artwork.getWidth() > artwork.getHeight()) != (w > h);
                        artwork.recycle();
                        if (turned) window = KonoImageProcessor.quarterTurnRegion(window);
                        int l = (int) Math.ceil(window[0] * w) + 2, t = (int) Math.ceil(window[1] * h) + 2;
                        int r = (int) Math.floor((window[0] + window[2]) * w) - 3, b = (int) Math.floor((window[1] + window[3]) * h) - 3;
                        probes = new int[][] {{l, (t + b) / 2}, {r, (t + b) / 2}, {(l + r) / 2, t}, {(l + r) / 2, b}, {l, t + (b - t) / 4}, {r, b - (b - t) / 4}};
                    }
                    for (int[] p : probes) {
                        int c = out.getPixel(p[0], p[1]);
                        boolean photo = Color.green(c) > Color.red(c) + 50 && Color.green(c) > Color.blue(c) + 40;
                        if (!photo) problems.add(label + " gap/border at " + p[0] + "," + p[1] + " #" + Integer.toHexString(c));
                    }
                    Log.i("KonoFrameAudit", label + " window probes ok=" + problems.stream().noneMatch(x -> x.startsWith(label)));
                    out.recycle();
                }
            }
        }
        assertEquals("Window gaps: " + problems, 0, problems.size());
    }

    private static Bitmap loadArt(Context context, String path) throws Exception {
        String base = "public/nomo-cameras/" + path;
        for (String candidate : new String[] {base, base.replaceAll("\\.png$", ".webp")}) {
            try (InputStream input = context.getAssets().open(candidate)) { return BitmapFactory.decodeStream(input); }
            catch (java.io.IOException missing) { /* packaged as webp */ }
        }
        // Lunar's art is deduplicated to McDonald's; 620 B/INS A are packaged under their own path.
        throw new java.io.FileNotFoundException(path);
    }

    /** Uniform green photo so any non-green probe inside the window is a gap or frame border. */
    private static byte[] flat(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.rgb(40, 190, 70));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 96, output));
        bitmap.recycle();
        return output.toByteArray();
    }

    /** Mirrors web sizing: region frames size to their artwork (normalize turns it to the photo), INS 70 square, 135 P source. */
    private static int[] requestedSize(int id, int sw, int sh) {
        return switch (id) {
            case 46 -> new int[] {900, 900};
            case 48 -> new int[] {sw, sh};
            case 42 -> new int[] {600, 900};
            case 51 -> new int[] {609, 900};
            default -> new int[] {900, 675};
        };
    }

    /** {percent of edge pixels transparent, percent of edge pixels opaque near-white}. */
    private static int[] ringStats(Bitmap png) {
        int total = 0, clear = 0, white = 0, w = png.getWidth(), h = png.getHeight();
        for (int x = 0; x < w; x++) for (int y : new int[] {0, 1, h - 2, h - 1}) { int c = png.getPixel(x, y); total++; if (Color.alpha(c) < 16) clear++; else if (Color.alpha(c) > 240 && Math.min(Color.red(c), Math.min(Color.green(c), Color.blue(c))) > 238) white++; }
        for (int y = 0; y < h; y++) for (int x : new int[] {0, 1, w - 2, w - 1}) { int c = png.getPixel(x, y); total++; if (Color.alpha(c) < 16) clear++; else if (Color.alpha(c) > 240 && Math.min(Color.red(c), Math.min(Color.green(c), Color.blue(c))) > 238) white++; }
        return new int[] {clear * 100 / total, white * 100 / total};
    }

    private static void writeSheet(List<Bitmap> cells, List<String> labels, File file) throws Exception {
        int cell = 300, columns = 4, rows = (cells.size() + columns - 1) / columns;
        Bitmap sheet = Bitmap.createBitmap(columns * cell, rows * (cell + 24), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sheet);
        Paint checker = new Paint();
        for (int y = 0; y < sheet.getHeight(); y += 10) for (int x = 0; x < sheet.getWidth(); x += 10) {
            checker.setColor(((x + y) / 10) % 2 == 0 ? 0xffd8b0ff : 0xff9c60d0);
            canvas.drawRect(x, y, x + 10, y + 10, checker);
        }
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(Color.BLACK); text.setTextSize(15);
        Paint labelBg = new Paint(); labelBg.setColor(Color.WHITE);
        Paint image = new Paint(Paint.FILTER_BITMAP_FLAG);
        for (int i = 0; i < cells.size(); i++) {
            Bitmap bitmap = cells.get(i);
            float left = (i % columns) * cell, top = (i / columns) * (cell + 24);
            canvas.drawRect(left, top, left + cell, top + 22, labelBg);
            canvas.drawText(labels.get(i), left + 4, top + 16, text);
            float scale = Math.min((cell - 10f) / bitmap.getWidth(), (cell - 10f) / bitmap.getHeight());
            float w = bitmap.getWidth() * scale, h = bitmap.getHeight() * scale;
            canvas.drawBitmap(bitmap, null, new RectF(left + (cell - w) / 2, top + 24 + (cell - h) / 2, left + (cell + w) / 2, top + 24 + (cell + h) / 2), image);
        }
        try (FileOutputStream output = new FileOutputStream(file)) { sheet.compress(Bitmap.CompressFormat.PNG, 100, output); }
        sheet.recycle();
    }

    /** Green photo, blue right half, red top bar: placement and orientation are visible on the sheet. */
    private static byte[] photo(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.rgb(40, 190, 70));
        Paint paint = new Paint();
        paint.setColor(Color.rgb(40, 90, 210)); canvas.drawRect(width / 2f, 0, width, height, paint);
        paint.setColor(Color.rgb(220, 40, 40)); canvas.drawRect(0, 0, width, height * 0.12f, paint);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 96, output));
        bitmap.recycle();
        return output.toByteArray();
    }

    private static byte[] identityLut() {
        byte[] lut = new byte[32 * 32 * 32 * 3];
        for (int g = 0; g < 32; g++) for (int b = 0; b < 32; b++) for (int r = 0; r < 32; r++) {
            int i = ((g * 1024) + (b * 32) + r) * 3;
            lut[i] = (byte) (r * 255 / 31); lut[i + 1] = (byte) (g * 255 / 31); lut[i + 2] = (byte) (b * 255 / 31);
        }
        return lut;
    }
}
