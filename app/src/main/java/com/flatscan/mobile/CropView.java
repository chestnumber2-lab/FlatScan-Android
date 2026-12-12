package com.flatscan.mobile;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

public final class CropView extends View {
    private static final int INK = 0xff18262a, MINT = 0xff5eead4, TEAL = 0xff087f78;
    private final Bitmap photo;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF frame = new RectF();
    private final Path page = new Path(), shade = new Path(), lens = new Path();
    private final float density;
    private double[] q;
    private int active = -1, pointer;
    private float gripX, gripY;

    public CropView(Context context, Bitmap photo, double[] corners) {
        super(context);
        this.photo = photo;
        density = getResources().getDisplayMetrics().density;
        q = corners.clone();
        setContentDescription("Document crop. Drag four corner handles to the page edges.");
    }

    public double[] corners() {
        return q.clone();
    }

    public void setCorners(double[] corners) {
        endDrag();
        q = corners.clone();
        invalidate();
    }

    private float dp(float n) {
        return n * density;
    }

    private float x(int i) {
        return frame.left + (float) q[2 * i] * frame.width();
    }

    private float y(int i) {
        return frame.top + (float) q[2 * i + 1] * frame.height();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldW, int oldH) {
        endDrag();
        float pad = dp(20);
        float scale =
                Math.min(
                        (width - 2 * pad) / photo.getWidth(),
                        (height - 2 * pad) / photo.getHeight());
        if (scale <= 0) {
            frame.setEmpty();
            return;
        }
        float w = photo.getWidth() * scale, h = photo.getHeight() * scale;
        frame.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(INK);
        if (frame.isEmpty()) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        canvas.drawBitmap(photo, null, frame, paint);

        page.rewind();
        page.moveTo(x(0), y(0));
        for (int i = 1; i < 4; i++) page.lineTo(x(i), y(i));
        page.close();
        shade.rewind();
        shade.addRect(frame, Path.Direction.CW);
        shade.addPath(page);
        shade.setFillType(Path.FillType.EVEN_ODD);
        paint.setColor(0x90000c0b);
        canvas.drawPath(shade, paint);
        paint.setColor(MINT);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        canvas.drawPath(page, paint);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 4; i++) {
            float r = dp(i == active ? 14 : 11);
            paint.setColor(0x55000000);
            canvas.drawCircle(x(i), y(i) + dp(1), r + dp(1), paint);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(x(i), y(i), r, paint);
            paint.setColor(TEAL);
            canvas.drawCircle(x(i), y(i), r - dp(3), paint);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(x(i), y(i), dp(2), paint);
        }
        if (active >= 0) drawLoupe(canvas);
    }

    private void drawLoupe(Canvas canvas) {
        // Place the magnified detail on the side opposite the hand.
        float radius = Math.min(dp(52), Math.min(getWidth() / 5f, getHeight() / 3f));
        float cx = x(active) < getWidth() / 2f ? getWidth() - radius - dp(10) : radius + dp(10);
        float cy = radius + dp(10);
        lens.rewind();
        lens.addCircle(cx, cy, radius, Path.Direction.CW);
        int layer = canvas.save();
        canvas.clipPath(lens);
        canvas.drawColor(INK);
        canvas.translate(cx, cy);
        canvas.scale(3f, 3f);
        canvas.translate(-x(active), -y(active));
        canvas.drawBitmap(photo, null, frame, paint);
        canvas.restoreToCount(layer);

        // A two-tone reticle remains visible on white paper and dark backgrounds.
        paint.setStyle(Paint.Style.STROKE);
        for (int pass = 0; pass < 2; pass++) {
            paint.setColor(pass == 0 ? INK : MINT);
            paint.setStrokeWidth(dp(pass == 0 ? 3 : 1.5f));
            canvas.drawLine(cx - dp(14), cy, cx + dp(14), cy, paint);
            canvas.drawLine(cx, cy - dp(14), cx, cy + dp(14), paint);
        }
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(dp(3));
        canvas.drawCircle(cx, cy, radius, paint);
    }

    private void endDrag() {
        if (active < 0) return;
        active = -1;
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled() || frame.isEmpty()) {
            endDrag();
            return false;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            float px = event.getX(), py = event.getY();
            double best = dp(40);
            active = -1;
            for (int i = 0; i < 4; i++) {
                double d = Math.hypot(px - x(i), py - y(i));
                if (d < best) {
                    best = d;
                    active = i;
                }
            }
            if (active < 0) return false;
            pointer = event.getPointerId(0);
            gripX = x(active) - px;
            gripY = y(active) - py;
            getParent().requestDisallowInterceptTouchEvent(true);
            invalidate();
            return true;
        }
        if (active < 0) return false;
        int index = event.findPointerIndex(pointer);
        if (action == MotionEvent.ACTION_CANCEL || index < 0) {
            endDrag();
            return true;
        }
        boolean released =
                action == MotionEvent.ACTION_UP
                        || (action == MotionEvent.ACTION_POINTER_UP
                                && event.getActionIndex() == index);
        if (action == MotionEvent.ACTION_MOVE || released) {
            double[] next = q.clone();
            next[2 * active] =
                    Geometry.clamp((event.getX(index) + gripX - frame.left) / frame.width());
            next[2 * active + 1] =
                    Geometry.clamp((event.getY(index) + gripY - frame.top) / frame.height());
            if (Geometry.valid(next)) {
                q = next;
                invalidate();
            }
        }
        if (released) {
            endDrag();
            performClick();
        }
        return true;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
