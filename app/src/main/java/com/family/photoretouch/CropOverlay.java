package com.family.photoretouch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** 자르기 틀. 모서리를 끌어 크기 조절, 안쪽을 끌어 이동 */
final class CropOverlay extends View {
    private static final float MIN = 0.08f;

    private final Paint dim = new Paint();
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint();
    private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF crop = new RectF(Geometry.FULL);
    private RectF img = new RectF();
    private int iw = 1, ih = 1;
    private float ratio = 0f; // 0 = 자유
    private final int pad, touch, handleLen;
    private int mode = -1;
    private float lastX, lastY;

    CropOverlay(Context c, int pad) {
        super(c);
        this.pad = pad;
        touch = Ui.dp(c, 36);
        handleLen = Ui.dp(c, 18);
        dim.setColor(0x99000000);
        border.setColor(0xFFFFFFFF);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(Ui.dp(c, 1.5f));
        grid.setColor(0x80FFFFFF);
        grid.setStrokeWidth(1);
        handle.setColor(0xFFFFFFFF);
        handle.setStrokeWidth(Ui.dp(c, 4));
        handle.setStrokeCap(Paint.Cap.ROUND);
    }

    void setImage(int w, int h) {
        iw = Math.max(1, w);
        ih = Math.max(1, h);
        invalidate();
    }

    void setCrop(RectF r) {
        crop.set(r);
        invalidate();
    }

    RectF getCrop() {
        return new RectF(crop);
    }

    /** r = 가로/세로 비율, 0이면 자유 */
    void setRatio(float r) {
        ratio = r;
        if (r > 0) {
            float k = (float) iw / (r * ih);
            float w = 1f, h = k;
            if (h > 1f) {
                h = 1f;
                w = 1f / k;
            }
            crop.set(0.5f - w / 2, 0.5f - h / 2, 0.5f + w / 2, 0.5f + h / 2);
        }
        invalidate();
    }

    private RectF toView(RectF n) {
        return new RectF(img.left + n.left * img.width(), img.top + n.top * img.height(),
                img.left + n.right * img.width(), img.top + n.bottom * img.height());
    }

    @Override
    protected void onDraw(Canvas c) {
        img = EditorActivity.fit(getWidth(), getHeight(), iw, ih, pad);
        RectF r = toView(crop);
        int W = getWidth(), H = getHeight();
        c.drawRect(0, 0, W, r.top, dim);
        c.drawRect(0, r.bottom, W, H, dim);
        c.drawRect(0, r.top, r.left, r.bottom, dim);
        c.drawRect(r.right, r.top, W, r.bottom, dim);
        for (int i = 1; i < 3; i++) {
            float x = r.left + r.width() * i / 3f, y = r.top + r.height() * i / 3f;
            c.drawLine(x, r.top, x, r.bottom, grid);
            c.drawLine(r.left, y, r.right, y, grid);
        }
        c.drawRect(r, border);
        float L = handleLen;
        c.drawLine(r.left, r.top, r.left + L, r.top, handle);
        c.drawLine(r.left, r.top, r.left, r.top + L, handle);
        c.drawLine(r.right, r.top, r.right - L, r.top, handle);
        c.drawLine(r.right, r.top, r.right, r.top + L, handle);
        c.drawLine(r.left, r.bottom, r.left + L, r.bottom, handle);
        c.drawLine(r.left, r.bottom, r.left, r.bottom - L, handle);
        c.drawLine(r.right, r.bottom, r.right - L, r.bottom, handle);
        c.drawLine(r.right, r.bottom, r.right, r.bottom - L, handle);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                RectF r = toView(crop);
                float[][] corners = {{r.left, r.top}, {r.right, r.top}, {r.left, r.bottom}, {r.right, r.bottom}};
                mode = -1;
                for (int i = 0; i < 4; i++) {
                    if (Math.hypot(x - corners[i][0], y - corners[i][1]) < touch) {
                        mode = i;
                        break;
                    }
                }
                if (mode < 0 && r.contains(x, y)) mode = 4;
                lastX = x;
                lastY = y;
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (mode == 4) {
                    float dx = (x - lastX) / img.width(), dy = (y - lastY) / img.height();
                    dx = Math.max(-crop.left, Math.min(1f - crop.right, dx));
                    dy = Math.max(-crop.top, Math.min(1f - crop.bottom, dy));
                    crop.offset(dx, dy);
                } else if (mode >= 0) {
                    resize(mode, (x - img.left) / img.width(), (y - img.top) / img.height());
                }
                lastX = x;
                lastY = y;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mode = -1;
                return true;
            default:
                return true;
        }
    }

    private void resize(int corner, float nx, float ny) {
        boolean left = corner == 0 || corner == 2;
        boolean topC = corner == 0 || corner == 1;
        float ax = left ? crop.right : crop.left;
        float ay = topC ? crop.bottom : crop.top;
        float sx = left ? -1 : 1, sy = topC ? -1 : 1;
        float px = Math.max(0f, Math.min(1f, nx)), py = Math.max(0f, Math.min(1f, ny));
        float maxW = left ? ax : 1f - ax, maxH = topC ? ay : 1f - ay;
        float w = Math.max(MIN, (px - ax) * sx), h = Math.max(MIN, (py - ay) * sy);
        if (ratio > 0) {
            float k = (float) iw / (ratio * ih);
            h = w * k;
            if (h > maxH) {
                h = maxH;
                w = h / k;
            }
            if (w > maxW) {
                w = maxW;
                h = w * k;
            }
        } else {
            w = Math.min(w, maxW);
            h = Math.min(h, maxH);
        }
        float l = left ? ax - w : ax, t = topC ? ay - h : ay;
        crop.set(l, t, l + w, t + h);
    }
}
