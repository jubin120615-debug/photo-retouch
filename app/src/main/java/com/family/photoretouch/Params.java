package com.family.photoretouch;

/** 보정 값 묶음. 카메라 미리보기, 보정 화면, 저장 모두 같은 값을 씀 */
final class Params {
    static final String[] ADJ_NAMES = {
            "밝기", "대비", "채도", "색온도", "색조", "하이라이트", "그림자", "선명도", "비네팅", "페이드"
    };
    static final int BRIGHT = 0, CONTRAST = 1, SAT = 2, TEMP = 3, TINT = 4,
            HIGH = 5, SHADOW = 6, SHARP = 7, VIGNETTE = 8, FADE = 9;
    /** 0~100 만 쓰는 항목 (나머지는 -100~100) */
    static final boolean[] POSITIVE_ONLY = {
            false, false, false, false, false, false, false, true, false, true
    };

    final float[] adj = new float[ADJ_NAMES.length]; // -1 ~ 1
    int filter = 0;
    float filterStrength = 1f; // 0 ~ 1
    float beauty = 0f;         // 0 ~ 1 피부 보정

    Params copy() {
        Params p = new Params();
        System.arraycopy(adj, 0, p.adj, 0, adj.length);
        p.filter = filter;
        p.filterStrength = filterStrength;
        p.beauty = beauty;
        return p;
    }

    void resetAdjust() {
        for (int i = 0; i < adj.length; i++) adj[i] = 0f;
    }
}
