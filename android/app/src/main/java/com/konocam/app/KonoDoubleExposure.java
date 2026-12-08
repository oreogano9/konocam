package com.konocam.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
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
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inMutable = true;
        Bitmap a = BitmapFactory.decodeByteArray(first, 0, first.length, options);
        Bitmap b = BitmapFactory.decodeByteArray(second, 0, second.length);
        if (a == null || b == null) {
            if (a != null) a.recycle(); if (b != null) b.recycle();
            throw new IOException("Double exposure image cannot be decoded");
        }
        return blend(a, b, rotation);
    }

    /** Screen-blends b over a. Takes ownership of both bitmaps and recycles them. */
    static Bitmap blend(Bitmap a, Bitmap b, int rotation) {
        Bitmap destination = null, strip = null;
        try {
            int w = a.getWidth(), h = a.getHeight();
            destination = a.isMutable() ? a : a.copy(Bitmap.Config.ARGB_8888,true);
            Matrix align = new Matrix();
            align.setRotate(rotation);
            RectF bounds = new RectF(0,0,b.getWidth(),b.getHeight());
            align.mapRect(bounds);
            float scale = Math.max(w / bounds.width(), h / bounds.height());
            align.postScale(scale,scale);
            align.postTranslate(w/2f-bounds.centerX()*scale,h/2f-bounds.centerY()*scale);
            int rows = Math.min(32,h);
            strip = Bitmap.createBitmap(w,rows,Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(strip);
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            int[] rowA = new int[w*rows], rowB = new int[w*rows];
            for (int y = 0; y < h; y+=rows) {
                int count = Math.min(rows,h-y);
                strip.eraseColor(0);
                canvas.save();canvas.translate(0,-y);canvas.drawBitmap(b,align,paint);canvas.restore();
                a.getPixels(rowA,0,w,0,y,w,count);strip.getPixels(rowB,0,w,0,0,w,count);
                for (int x = 0; x < w*count; x++) {
                    int p=rowA[x], q=rowB[x];
                    rowA[x]=0xff000000 | screen((p>>16)&255,(q>>16)&255)<<16 | screen((p>>8)&255,(q>>8)&255)<<8 | screen(p&255,q&255);
                }
                destination.setPixels(rowA,0,w,0,y,w,count);
            }
            Bitmap result=destination;
            if(result==a)a=null;
            destination=null;
            return result;
        } finally {
            if(a!=null)a.recycle();
            b.recycle();
            if(destination!=null && destination!=a)destination.recycle();
            if(strip!=null)strip.recycle();
        }
    }

    static byte[] encode(Bitmap image, Bitmap.CompressFormat format) throws IOException {
        return encode(image, format, 96);
    }

    static byte[] encode(Bitmap image, Bitmap.CompressFormat format, int quality) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!image.compress(format, quality, out)) throw new IOException("Unable to encode double exposure");
        return out.toByteArray();
    }
}
