package com.family.photoretouch;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;

/** 회전·좌우반전·자르기. 미리보기(작은 사진)와 저장(원본 크기)에 똑같이 적용 */
final class Geometry {
    static final RectF FULL = new RectF(0, 0, 1, 1);

    int rot = 0;          // 시계 방향 90도 단위
    boolean flip = false; // 회전 뒤 좌우 반전
    final RectF crop = new RectF(FULL);

    void rotate() {
        rot = flip ? (rot + 3) % 4 : (rot + 1) % 4;
        crop.set(FULL);
    }

    void mirror() {
        flip = !flip;
        crop.set(FULL);
    }

    void reset() {
        rot = 0;
        flip = false;
        crop.set(FULL);
    }

    boolean isIdentity() {
        return rot == 0 && !flip && isFull(crop);
    }

    static boolean isFull(RectF r) {
        return r.left <= 0.001f && r.top <= 0.001f && r.right >= 0.999f && r.bottom >= 0.999f;
    }

    Bitmap apply(Bitmap src, boolean withCrop) {
        Bitmap r = src;
        if (rot != 0 || flip) {
            Matrix m = new Matrix();
            m.postRotate(rot * 90);
            if (flip) m.postScale(-1, 1);
            r = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
        }
        if (!withCrop || isFull(crop)) return r;
        int w = r.getWidth(), h = r.getHeight();
        int x = Math.max(0, Math.min(w - 1, Math.round(crop.left * w)));
        int y = Math.max(0, Math.min(h - 1, Math.round(crop.top * h)));
        int cw = Math.max(1, Math.min(w - x, Math.round(crop.width() * w)));
        int ch = Math.max(1, Math.min(h - y, Math.round(crop.height() * h)));
        return Bitmap.createBitmap(r, x, y, cw, ch);
    }
}
