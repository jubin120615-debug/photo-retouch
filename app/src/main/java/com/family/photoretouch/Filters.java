package com.family.photoretouch;

/** 필터 목록. 각 필터는 색 행렬 + 대비 + 페이드 + 어두운 곳/밝은 곳 색 입히기로 만듦 */
final class Filters {

    static final class Filter {
        final String name;
        final int swatch;
        final float[] mat = new float[9]; // GLSL 용 열 우선(column-major)
        final float[] off = new float[3];
        final float fade;
        final float[] shadow;
        final float[] high;

        Filter(String name, int swatch, float sat, float con,
               float rg, float gg, float bg, float fade, float[] shadow, float[] high) {
            this.name = name;
            this.swatch = swatch;
            this.fade = fade;
            this.shadow = shadow;
            this.high = high;
            float[] l = {0.299f, 0.587f, 0.114f};
            float[] g = {rg, gg, bg};
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) {
                    float s = (1f - sat) * l[j] + (i == j ? sat : 0f);
                    mat[j * 3 + i] = con * g[i] * s;
                }
                off[i] = 0.5f * (1f - con);
            }
        }
    }

    private static float[] v(float r, float g, float b) {
        return new float[]{r, g, b};
    }

    private static final float[] Z = {0f, 0f, 0f};

    static final Filter[] ALL = {
            new Filter("원본", 0xFFD1D5DB, 1f, 1f, 1f, 1f, 1f, 0f, Z, Z),
            new Filter("맑음", 0xFF7CC4F5, 1.15f, 1.08f, 1.02f, 1.02f, 1.0f, 0f, Z, v(0.01f, 0.01f, 0.01f)),
            new Filter("따뜻함", 0xFFF5B971, 1.05f, 1.0f, 1.08f, 1.02f, 0.92f, 0.05f, v(0.02f, 0f, -0.02f), v(0.03f, 0.01f, -0.02f)),
            new Filter("시원함", 0xFF8EC5E8, 1.0f, 1.0f, 0.95f, 1.02f, 1.08f, 0f, v(0f, 0.01f, 0.02f), v(-0.01f, 0f, 0.03f)),
            new Filter("필름", 0xFFC9B48A, 0.9f, 1.05f, 1.03f, 1.0f, 0.95f, 0.35f, v(0f, 0.03f, 0.04f), v(0.04f, 0.02f, -0.02f)),
            new Filter("빈티지", 0xFFD2A679, 0.75f, 0.95f, 1.1f, 1.0f, 0.85f, 0.5f, v(0.04f, 0.02f, 0f), v(0.03f, 0.02f, -0.03f)),
            new Filter("파스텔", 0xFFF2C6DE, 0.8f, 0.85f, 1.03f, 1.0f, 1.03f, 0.45f, Z, v(0.02f, 0f, 0.03f)),
            new Filter("노을", 0xFFF08A5D, 1.15f, 1.05f, 1.12f, 0.98f, 0.88f, 0f, v(0.03f, -0.01f, 0.03f), v(0.05f, 0.02f, -0.03f)),
            new Filter("숲", 0xFF7FB77E, 1.05f, 1.05f, 0.96f, 1.06f, 0.96f, 0f, v(0f, 0.02f, 0.01f), Z),
            new Filter("시티", 0xFF6C8EAD, 0.85f, 1.15f, 0.97f, 1.0f, 1.05f, 0f, v(-0.01f, 0.01f, 0.04f), v(0.03f, 0.02f, 0f)),
            new Filter("인물", 0xFFF3C9B5, 0.95f, 0.98f, 1.04f, 1.0f, 0.98f, 0.1f, Z, v(0.02f, 0.01f, 0f)),
            new Filter("음식", 0xFFE9A23B, 1.25f, 1.08f, 1.05f, 1.02f, 0.95f, 0f, Z, v(0.02f, 0.01f, 0f)),
            new Filter("흑백", 0xFF9CA3AF, 0f, 1.05f, 1f, 1f, 1f, 0f, Z, Z),
            new Filter("진한 흑백", 0xFF4B5563, 0f, 1.35f, 1f, 1f, 1f, 0f, Z, Z),
            new Filter("세피아", 0xFFB08D6A, 0f, 1.0f, 1.07f, 0.95f, 0.78f, 0.15f, Z, Z),
    };

    private Filters() {}
}
