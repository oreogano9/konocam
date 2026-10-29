package com.konocam.app;

import android.content.Context;
import android.graphics.Bitmap;
import com.homesoft.photo.libraw.LibRaw;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Decode actual sensor data, never the embedded camera JPEG preview. */
final class KonoRawDecoder {
    static byte[] decode(Context context, byte[] input) throws Exception {
        if (input == null || input.length == 0 || input.length > 64 * 1024 * 1024) {
            throw new IOException("RAW import supports files up to 64 MB.");
        }
        File temporary=File.createTempFile("kono-raw-import-", ".raw", context.getCacheDir());
        Bitmap bitmap=null;
        try {
            try (FileOutputStream output=new FileOutputStream(temporary)) { output.write(input); }
            try (LibRaw raw=new LibRaw()) {
                int status=raw.open(temporary.getAbsolutePath());
                if (status != 0) throw new IOException("Unsupported or damaged RAW file (decoder " + status + ").");
                long pixels=(long)raw.getWidth()*raw.getHeight();
                if (pixels <= 0 || pixels > 32_000_000) throw new IOException("RAW import supports sensors up to 32 megapixels on this phone.");
                raw.setCameraWhiteBalance(true);
                raw.setAutoWhiteBalance(false);
                raw.setOutputColorSpace(LibRaw.COLORSPACE_SRGB);
                raw.setOutputBps(8);
                raw.setHalfSize(false);
                raw.setQuality(3);
                status=raw.dcrawProcess();
                if (status != 0) throw new IOException("RAW development failed (decoder " + status + ").");
                bitmap=raw.getMutableBitmap(Bitmap.Config.ARGB_8888);
                if (bitmap == null) throw new IOException("RAW decoder returned no image.");
                ByteArrayOutputStream output=new ByteArrayOutputStream();
                if (!bitmap.compress(Bitmap.CompressFormat.PNG,100,output)) throw new IOException("Unable to encode the lossless RAW editing source.");
                return output.toByteArray();
            }
        } finally {
            if (bitmap != null) bitmap.recycle();
            temporary.delete();
        }
    }
}
