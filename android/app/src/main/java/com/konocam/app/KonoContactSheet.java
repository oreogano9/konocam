package com.konocam.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.Random;

/**
 * "Contact Sheet" (KONO original style): one finished photo laid out as two film strips of three frames on
 * paper. Each frame is a slightly reframed, bracketed copy; the keeper gets a grease-pencil mark.
 * Output has the input's size and orientation. Portrait photos are composed sideways and turned back,
 * so the strips run vertically and the picture stays upright.
 */
final class KonoContactSheet {
    private KonoContactSheet() { }

    /** Bracket per frame, in stops. Frame 3 (index 2) is the metered one. */
    static final float[] BRACKET = {-1f, -.5f, 0f, .5f, 1f, -.25f};

    static Bitmap compose(Bitmap photo, long seed) {
        int width = photo.getWidth(), height = photo.getHeight();
        if (width < 8 || height < 8) return photo;
        boolean portrait = height > width;
        Bitmap source = portrait ? rotate(photo, -90) : photo;
        Bitmap sheet = layout(source, portrait ? height : width, portrait ? width : height, new Random(seed));
        if (source != photo) source.recycle();
        if (!portrait) return sheet;
        Bitmap upright = rotate(sheet, 90);
        sheet.recycle();
        return upright;
    }

    /** Landscape sheet of size w x h from a landscape photo. */
    private static Bitmap layout(Bitmap photo, int w, int h, Random random) {
        Bitmap sheet = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sheet);
        canvas.drawColor(Color.rgb(244, 241, 234)); // fibre paper

        // Two strips of three 3:2 frames, centred with paper margins.
        float margin = w * .045f;
        float frameW = (w - margin * 2) / 3f * .965f;
        float frameH = frameW * 2f / 3f;
        float rebate = frameH * .21f;
        float stripH = frameH + rebate * 2;
        float gap = Math.max(h * .035f, (h - stripH * 2 - margin * 2) / 3f);
        if (stripH * 2 + gap > h - margin) { // short canvases: shrink everything to fit
            float scale = (h - margin * 1.4f) / (stripH * 2 + gap);
            frameW *= scale; frameH *= scale; rebate *= scale; stripH *= scale; gap *= scale;
        }
        float stripW = frameW * 3 + frameW * .035f * 4;
        float left = (w - stripW) / 2f;
        float top = (h - stripH * 2 - gap) / 2f;

        Paint film = new Paint(Paint.ANTI_ALIAS_FLAG);
        film.setColor(Color.rgb(24, 20, 18));
        Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG);
        hole.setColor(Color.rgb(236, 232, 224));
        Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        edge.setColor(Color.argb(210, 226, 186, 92));
        edge.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        edge.setTextSize(rebate * .34f);
        Paint image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        int firstNumber = 8 + random.nextInt(20);
        int keeper = 2 + (random.nextBoolean() ? 0 : 3); // the metered frame in either strip (index 2 or 5)
        RectF keeperRect = null;
        for (int strip = 0; strip < 2; strip++) {
            float y = top + strip * (stripH + gap);
            // Slight hand-placed skew of each strip.
            canvas.save();
            canvas.rotate((random.nextFloat() - .5f) * .8f, left + stripW / 2f, y + stripH / 2f);
            canvas.drawRect(left, y, left + stripW, y + stripH, film);
            float pitch = frameW * .1f;
            for (float x = left + pitch * .5f; x < left + stripW - pitch * .3f; x += pitch) {
                // Holes on the outer band of each rebate; edge printing goes on the inner band.
                float holeW = pitch * .5f, holeH = rebate * .34f;
                canvas.drawRoundRect(new RectF(x, y + rebate * .1f, x + holeW, y + rebate * .1f + holeH), holeW * .2f, holeW * .2f, hole);
                canvas.drawRoundRect(new RectF(x, y + stripH - rebate * .1f - holeH, x + holeW, y + stripH - rebate * .1f), holeW * .2f, holeW * .2f, hole);
            }
            for (int i = 0; i < 3; i++) {
                int index = strip * 3 + i;
                float x = left + frameW * .035f + i * (frameW * 1.035f);
                RectF target = new RectF(x, y + rebate, x + frameW, y + rebate + frameH);
                image.setColorFilter(exposure(BRACKET[index]));
                canvas.drawBitmap(photo, reframe(photo, random), target, image);
                int number = firstNumber + index;
                float bottomText = y + rebate + frameH + rebate * .43f;
                canvas.drawText(String.valueOf(number), x + frameW * .04f, bottomText, edge);
                canvas.drawText(number + "A  \u25B8", x + frameW * .55f, bottomText, edge);
                if (i == 1) canvas.drawText("KONO 400", x + frameW * .3f, y + rebate * .9f, edge);
                if (index == keeper) {
                    float[] points = {target.left, target.top, target.right, target.bottom};
                    canvas.getMatrix().mapPoints(points);
                    keeperRect = new RectF(points[0], points[1], points[2], points[3]);
                }
            }
            canvas.restore();
        }
        if (keeperRect != null) greasePencil(canvas, keeperRect, w, random);
        return sheet;
    }

    /** A 3:2 crop of the photo, nudged and zoomed a little like a re-framed shot. */
    private static Rect reframe(Bitmap photo, Random random) {
        int pw = photo.getWidth(), ph = photo.getHeight();
        float zoom = 1f + random.nextFloat() * .09f;
        float cropW = Math.min(pw, ph * 1.5f) / zoom, cropH = cropW / 1.5f;
        float cx = pw / 2f + (random.nextFloat() - .5f) * (pw - cropW) * .9f;
        float cy = ph / 2f + (random.nextFloat() - .5f) * (ph - cropH) * .9f;
        int l = Math.round(Math.max(0, Math.min(pw - cropW, cx - cropW / 2f)));
        int t = Math.round(Math.max(0, Math.min(ph - cropH, cy - cropH / 2f)));
        return new Rect(l, t, Math.min(pw, l + Math.round(cropW)), Math.min(ph, t + Math.round(cropH)));
    }

    /** Print exposure: brighter/darker on already-encoded values (about gamma 2.2). */
    private static ColorMatrixColorFilter exposure(float stops) {
        float gain = (float) Math.pow(2, stops / 2.2);
        ColorMatrix matrix = new ColorMatrix();
        matrix.setScale(gain, gain, gain, 1f);
        return new ColorMatrixColorFilter(matrix);
    }

    /** Two loose red strokes around the keeper, like a chinagraph pencil. */
    private static void greasePencil(Canvas canvas, RectF frame, int width, Random random) {
        Paint pencil = new Paint(Paint.ANTI_ALIAS_FLAG);
        pencil.setStyle(Paint.Style.STROKE);
        pencil.setStrokeCap(Paint.Cap.ROUND);
        pencil.setStrokeJoin(Paint.Join.ROUND);
        pencil.setColor(Color.argb(220, 206, 40, 36));
        pencil.setStrokeWidth(Math.max(1.5f, width * .0065f));
        float cx = frame.centerX(), cy = frame.centerY();
        for (int pass = 0; pass < 2; pass++) {
            float rx = frame.width() * (.6f + pass * .03f), ry = frame.height() * (.66f + pass * .04f);
            Path path = new Path();
            float start = (float) (random.nextFloat() * Math.PI * 2);
            int steps = 48;
            for (int i = 0; i <= steps + 5; i++) { // overshoot the start a little, like a real loop
                double a = start + i * Math.PI * 2 / steps;
                float wobble = 1f + (random.nextFloat() - .5f) * .035f;
                float x = cx + (float) Math.cos(a) * rx * wobble, y = cy + (float) Math.sin(a) * ry * wobble;
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            canvas.drawPath(path, pencil);
        }
    }

    private static Bitmap rotate(Bitmap bitmap, float degrees) {
        Matrix matrix = new Matrix();
        matrix.postRotate(degrees);
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
    }
}
