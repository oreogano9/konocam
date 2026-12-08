package com.konocam.app;

import android.graphics.Bitmap;
import android.util.Base64;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.EnumMap;
import java.util.Map;

/** QR share helpers: the QR image and the small download page used when several photos are shared. */
final class KonoQrShare {
    private KonoQrShare() {}

    /** PNG data URL of a QR for {@code text}, black on white with a quiet zone. */
    static String qrDataUrl(String text, int size) throws Exception {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.L); // long signed links: keep modules large
        hints.put(EncodeHintType.MARGIN, 2);
        BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints);
        int w = matrix.getWidth(), h = matrix.getHeight();
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) pixels[y * w + x] = matrix.get(x, y) ? 0xff000000 : 0xffffffff;
        Bitmap bitmap = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        bitmap.recycle();
        return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    static String page(JSONArray photos) throws Exception {
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < photos.length(); i++) {
            JSONObject photo = photos.getJSONObject(i);
            items.append("<figure><a href=\"").append(attr(photo.getString("download"))).append("\" download>")
                .append("<img loading=\"lazy\" src=\"").append(attr(photo.getString("view"))).append("\" alt=\"\"></a>")
                .append("<a class=\"dl\" href=\"").append(attr(photo.getString("download"))).append("\" download>Download</a></figure>\n");
        }
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>KONO CAM photos</title><style>"
            + "body{margin:0;background:#111;color:#eee;font:15px/1.4 system-ui,sans-serif}"
            + "header{padding:18px 16px 6px}h1{font-size:17px;margin:0}p{margin:4px 0 0;color:#aaa}"
            + "main{display:grid;gap:14px;padding:12px 12px 40px;grid-template-columns:repeat(auto-fill,minmax(240px,1fr))}"
            + "figure{margin:0}img{width:100%;display:block;border-radius:4px;background:#222}"
            + ".dl{display:block;text-align:center;margin-top:6px;padding:9px;border-radius:6px;background:#2a2a2a;color:#fff;text-decoration:none}"
            + "</style></head><body><header><h1>" + photos.length() + " photos from KONO CAM</h1>"
            + "<p>Tap Download under each photo. Links work for 7 days.</p></header><main>\n"
            + items + "</main></body></html>";
    }

    private static String attr(String value) {
        return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
    }
}
