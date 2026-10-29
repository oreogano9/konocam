package com.konocam.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import com.getcapacitor.JSObject;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

final class KonoDoubleExposure {
    private KonoDoubleExposure() {}

    static int screen(int a, int b) {
        return 255 - ((255 - a) * (255 - b) + 127) / 255;
    }

    static int stage(String firstCamera, String firstId, String camera, String id) {
        if(firstCamera==null || !firstCamera.equals(camera))return 0;
        return id.equals(firstId)?1:2;
    }

    static boolean structural(JSONObject effect) {
        String type = effect.optString("type", "");
        if ("frame".equalsIgnoreCase(type)) return true;
        if (!"blend".equalsIgnoreCase(type) && !"mixture".equalsIgnoreCase(type)) return false;
        JSONObject params = effect.optJSONObject("params");
        if (params == null) return false;
        JSONArray names = params.optJSONArray("ImageNames");
        String raw = params.optString("name", "");
        if (names == null) names = new JSONArray(java.util.Arrays.asList(raw.split("\\|")));
        for (int i = 0; i < names.length(); i++) if (names.optString(i).toLowerCase(java.util.Locale.ROOT).matches("frame(?:[-_.].*)?")) return true;
        return false;
    }

    static JSObject filter(JSObject source, boolean framesOnly) throws Exception {
        JSObject copy = new JSObject(source.toString());
        JSONArray effects = source.optJSONArray("filters"), selected = new JSONArray();
        if (effects != null) for (int i = 0; i < effects.length(); i++) {
            JSONObject effect = effects.optJSONObject(i);
            if (effect != null && structural(effect) == framesOnly) selected.put(effect);
        }
        copy.put("filters", selected);
        copy.put("singleUseLab", false);
        if(framesOnly)copy.remove("overlaySetEffects");
        return copy;
    }

    static Bitmap blend(byte[] first, byte[] second, int rotation) throws IOException {
        Bitmap a = BitmapFactory.decodeByteArray(first, 0, first.length);
        Bitmap b = BitmapFactory.decodeByteArray(second, 0, second.length);
        if (a == null || b == null) {
            if (a != null) a.recycle(); if (b != null) b.recycle();
            throw new IOException("Double exposure image cannot be decoded");
        }
        Bitmap aligned = null;
        try {
            if(rotation%360!=0){
                android.graphics.Matrix matrix=new android.graphics.Matrix();matrix.postRotate(rotation);
                Bitmap rotated=Bitmap.createBitmap(b,0,0,b.getWidth(),b.getHeight(),matrix,true);
                if(rotated!=b)b.recycle();b=rotated;
            }
            int w = a.getWidth(), h = a.getHeight();
            aligned = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            float scale = Math.max(w / (float)b.getWidth(), h / (float)b.getHeight());
            float bw = b.getWidth() * scale, bh = b.getHeight() * scale;
            new Canvas(aligned).drawBitmap(b, null, new RectF((w-bw)/2, (h-bh)/2, (w+bw)/2, (h+bh)/2), new Paint(Paint.FILTER_BITMAP_FLAG));
            int[] rowA = new int[w], rowB = new int[w];
            for (int y = 0; y < h; y++) {
                a.getPixels(rowA, 0, w, 0, y, w, 1); aligned.getPixels(rowB, 0, w, 0, y, w, 1);
                for (int x = 0; x < w; x++) {
                    int p = rowA[x], q = rowB[x];
                    rowA[x] = 0xff000000 | screen((p>>16)&255,(q>>16)&255)<<16 | screen((p>>8)&255,(q>>8)&255)<<8 | screen(p&255,q&255);
                }
                aligned.setPixels(rowA, 0, w, 0, y, w, 1);
            }
            Bitmap result = aligned; aligned = null; return result;
        } finally {a.recycle(); b.recycle(); if (aligned != null) aligned.recycle();}
    }

    static byte[] encode(Bitmap image, Bitmap.CompressFormat format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!image.compress(format, 96, out)) throw new IOException("Unable to encode double exposure");
        return out.toByteArray();
    }
}
