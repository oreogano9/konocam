package com.konocam.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import androidx.exifinterface.media.ExifInterface;

/** Orthogonal EXIF transforms do not need an intermediate rotated full-size image. */
final class KonoImageNormalizer {
    static Bitmap normalize(Bitmap source, int requestedWidth, int requestedHeight,
                            double cropFactor, boolean mirrored, int orientation, boolean singleUseLab) {
        return normalize(source, requestedWidth, requestedHeight, cropFactor, mirrored, orientation, singleUseLab, false);
    }

    static Bitmap normalize(Bitmap source, int requestedWidth, int requestedHeight,
                            double cropFactor, boolean mirrored, int orientation, boolean singleUseLab, boolean fixedCanvas) {
        Matrix transform = orientationMatrix(orientation, mirrored);
        RectF orientedBounds = new RectF(0, 0, source.getWidth(), source.getHeight());
        transform.mapRect(orientedBounds);
        int orientedWidth = Math.round(orientedBounds.width());
        int orientedHeight = Math.round(orientedBounds.height());
        transform.postTranslate(-orientedBounds.left, -orientedBounds.top);

        int width = Math.max(1, requestedWidth);
        int height = Math.max(1, requestedHeight);
        if (!fixedCanvas && (orientedWidth > orientedHeight) != (width > height)) {
            int swap = width; width = height; height = swap;
        }
        double targetScale = Math.min(1.0, Math.max(orientedWidth, orientedHeight) / (double)Math.max(width, height));
        width = Math.max(1, (int)Math.round(width * targetScale));
        height = Math.max(1, (int)Math.round(height * targetScale));
        int drawWidth = singleUseLab ? Math.max(2, Math.round(width * 0.51f)) : width;
        int drawHeight = singleUseLab ? Math.max(2, Math.round(height * 0.51f)) : height;
        double zoom = Math.max(1.0, cropFactor);
        Bitmap target;
        if (transform.isIdentity() && source.getWidth() == drawWidth && source.getHeight() == drawHeight
            && Math.abs(zoom - 1.0) < 0.0001) {
            target = source;
        } else {
            float scale = Math.max(drawWidth / (float)orientedWidth, drawHeight / (float)orientedHeight) * (float)zoom;
            transform.postScale(scale, scale);
            transform.postTranslate((drawWidth - orientedWidth * scale) * 0.5f,
                (drawHeight - orientedHeight * scale) * 0.5f);
            target = Bitmap.createBitmap(drawWidth, drawHeight, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(target);
            canvas.drawColor(Color.BLACK);
            canvas.drawBitmap(source, transform,
                new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG));
        }
        // The lab's deliberate low-fi reduction/enlargement is part of its look, not redundant work.
        if (singleUseLab && (target.getWidth() != width || target.getHeight() != height)) {
            Bitmap enlarged = Bitmap.createScaledBitmap(target, width, height, true);
            if (target != source && enlarged != target) target.recycle();
            target = enlarged;
        }
        return target;
    }

    static Matrix orientationMatrix(int orientation, boolean mirrored) {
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
        return matrix;
    }
}
