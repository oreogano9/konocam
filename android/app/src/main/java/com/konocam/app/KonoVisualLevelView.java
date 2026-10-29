package com.konocam.app;

import android.content.Context;
import android.animation.ValueAnimator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Lives inside the native preview shell, not behind its TextureView. */
final class KonoVisualLevelView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private float orientation;
    private float orientationTarget;
    private boolean orientationInitialized;
    private ValueAnimator orientationAnimator;
    private float tilt;
    private boolean red;
    private boolean bubble;
    private float bubbleX;
    private float bubbleY;
    private float dotScale = 1f;
    private ValueAnimator dotAnimator;
    private ValueAnimator morphAnimator;
    private float morph;
    private final Path outerPath = new Path();
    private final RectF centerShape = new RectF();

    KonoVisualLevelView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setClickable(false);
    }

    void update(double orientation, double tilt, boolean red, boolean bubble, double bubbleX, double bubbleY) {
        // Freeze the line reference near the camera axis, where roll is unstable.
        if (!bubble) {
            animateOrientation(KonoLevelRotation.screenReference((float) orientation));
            this.tilt = (float) tilt;
        }
        if (bubble != this.bubble) {
            if (morphAnimator != null) morphAnimator.cancel();
            float target = bubble ? 1f : 0f;
            morphAnimator = ValueAnimator.ofFloat(morph, target);
            morphAnimator.setDuration(Math.max(1, Math.round(360 * Math.abs(target - morph))));
            morphAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
            morphAnimator.addUpdateListener(animation -> {
                morph = (float) animation.getAnimatedValue();
                postInvalidateOnAnimation();
            });
            morphAnimator.start();
        }
        boolean grow = bubble && red;
        if (grow != (this.bubble && this.red)) {
            if (dotAnimator != null) dotAnimator.cancel();
            dotAnimator = ValueAnimator.ofFloat(dotScale, grow ? 1.45f : 1f);
            dotAnimator.setDuration(180);
            dotAnimator.setInterpolator(new DecelerateInterpolator());
            dotAnimator.addUpdateListener(animation -> {
                dotScale = (float) animation.getAnimatedValue();
                postInvalidateOnAnimation();
            });
            dotAnimator.start();
        }
        this.red = red;
        this.bubble = bubble;
        this.bubbleX = (float) bubbleX;
        this.bubbleY = (float) bubbleY;
        postInvalidateOnAnimation();
    }

    private void animateOrientation(float target) {
        if (!orientationInitialized) {
            orientationInitialized = true;
            orientation = orientationTarget = target;
            return;
        }
        if (Math.abs(KonoLevelRotation.targetNear(orientationTarget, target) - orientationTarget) < .01f) return;
        if (orientationAnimator != null) orientationAnimator.cancel();
        orientationTarget = KonoLevelRotation.targetNear(orientation, target);
        orientationAnimator = ValueAnimator.ofFloat(orientation, orientationTarget);
        orientationAnimator.setDuration(280);
        orientationAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        orientationAnimator.addUpdateListener(animation -> {
            orientation = (float) animation.getAnimatedValue();
            postInvalidateOnAnimation();
        });
        orientationAnimator.start();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.save();
        canvas.translate(getWidth() / 2f, getHeight() / 2f);
        canvas.save();
        canvas.rotate(orientation);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2f * density);
        paint.setColor(Color.WHITE);
        paint.setAlpha(77);
        outerPath.rewind();
        for (int side = 0; side < 2; side++) {
            for (int step = 0; step <= KonoLevelMorph.STEPS; step++) {
                float along = step / (float) KonoLevelMorph.STEPS;
                float x = KonoLevelMorph.x(side == 0, along, morph) * density;
                float y = KonoLevelMorph.y(side == 0, along, morph) * density;
                if (step == 0) outerPath.moveTo(x, y); else outerPath.lineTo(x, y);
            }
        }
        canvas.drawPath(outerPath, paint);
        canvas.restore();

        float radius = KonoLevelMorph.RADIUS * density;
        canvas.translate(bubbleX * radius * morph, bubbleY * radius * morph);
        canvas.rotate(KonoLevelMorph.centerAngle(orientation, tilt, red && !bubble, morph));
        float dotRadius = 4f * dotScale;
        float halfWidth = KonoLevelMorph.mix(13f, dotRadius, morph) * density;
        float halfHeight = KonoLevelMorph.mix(1f, dotRadius, morph) * density;
        centerShape.set(-halfWidth, -halfHeight, halfWidth, halfHeight);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(red ? Color.rgb(255, 23, 59) : Color.WHITE);
        paint.setAlpha(red ? 153 : 77);
        canvas.drawRoundRect(centerShape, halfHeight, halfHeight, paint);
        canvas.restore();
    }

    @Override protected void onDetachedFromWindow() {
        if (orientationAnimator != null) orientationAnimator.cancel();
        orientation = orientationTarget;
        if (dotAnimator != null) dotAnimator.cancel();
        if (morphAnimator != null) morphAnimator.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE) {
            if (orientationAnimator != null) orientationAnimator.cancel();
            orientation = orientationTarget;
            if (dotAnimator != null) dotAnimator.cancel();
            if (morphAnimator != null) morphAnimator.cancel();
            morph = bubble ? 1f : 0f;
            dotScale = bubble && red ? 1.45f : 1f;
        }
    }
}
