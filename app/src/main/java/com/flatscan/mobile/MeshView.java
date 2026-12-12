package com.flatscan.mobile;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.widget.ImageView;

import java.util.Arrays;

/** Preview with optional controls for CurveModel.Mesh. Offsets are fractions of page height. */
public final class MeshView extends ImageView {
    private final Runnable onChange;
    private final double[] shifts = new double[9];
    private final RectF frame = new RectF();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path guides = new Path();
    private final float density;
    private boolean visible;
    private int active = -1, pointer;
    private float startY;
    private double initial;

    public MeshView(Context context, Runnable onChange) {
        super(context);
        this.onChange = onChange;
        density = getResources().getDisplayMetrics().density;
        setScaleType(ScaleType.FIT_CENTER);
        showHandles(false);
    }

    void showHandles(boolean visible) {
        this.visible = visible;
        if (!visible) endDrag();
        setContentDescription(
                visible
                        ? "Drag any of the nine points up or down to straighten the page."
                        : "Scan preview");
        invalidate();
    }

    double[] offsets() {
        return shifts.clone();
    }

    void reset() {
        endDrag();
        Arrays.fill(shifts, 0);
        invalidate();
        onChange.run();
    }

    private boolean updateFrame() {
        Drawable image = getDrawable();
        if (image == null) return false;
        frame.set(image.getBounds());
        getImageMatrix().mapRect(frame);
        frame.offset(getPaddingLeft(), getPaddingTop());
        return !frame.isEmpty();
    }

    private float x(int i) {
        return frame.left + frame.width() * ((i % 3 + 1) * .25f);
    }

    // A positive inverse sampling offset raises the corresponding region of ink.
    private float y(int i) {
        return frame.top + frame.height() * ((i / 3 + 1) * .25f - (float) shifts[i]);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!visible || !updateFrame()) return;

        guides.rewind();
        for (int row = 0; row < 3; row++) {
            guides.moveTo(x(row), frame.top);
            guides.lineTo(x(row), frame.bottom);
            float level = frame.top + (row + 1) * .25f * frame.height();
            guides.moveTo(frame.left, level);
            for (int col = 0; col < 3; col++) {
                int i = row * 3 + col;
                guides.lineTo(x(i), y(i));
            }
            guides.lineTo(frame.right, level);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * density);
        paint.setColor(0xaaffffff);
        canvas.drawPath(guides, paint);
        paint.setStrokeWidth(density);
        paint.setColor(0xba087f78);
        canvas.drawPath(guides, paint);

        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < shifts.length; i++) {
            float r = (i == active ? 12 : 9) * density;
            paint.setColor(0x500a2824);
            canvas.drawCircle(x(i), y(i) + density, r + density, paint);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(x(i), y(i), r, paint);
            paint.setColor(i == active ? 0xff064f4b : 0xff087f78);
            canvas.drawCircle(x(i), y(i), r - 2 * density, paint);
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(
                    x(i) - density,
                    y(i) - 3 * density,
                    x(i) + density,
                    y(i) + 3 * density,
                    density,
                    density,
                    paint);
        }
    }

    private void endDrag() {
        if (active < 0) return;
        active = -1;
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled() || !visible || !updateFrame()) {
            endDrag();
            return false;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            double best = 28 * density;
            active = -1;
            for (int i = 0; i < shifts.length; i++) {
                double d = Math.hypot(event.getX() - x(i), event.getY() - y(i));
                if (d < best) {
                    active = i;
                    best = d;
                }
            }
            if (active < 0) return false;
            pointer = event.getPointerId(0);
            startY = event.getY();
            initial = shifts[active];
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
            double dy = (startY - event.getY(index)) / frame.height();
            double shift = Math.max(-.06, Math.min(.06, initial + dy));
            if (shifts[active] != shift) {
                shifts[active] = shift;
                invalidate();
                onChange.run();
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
