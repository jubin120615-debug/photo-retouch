package com.family.photoretouch;

import android.opengl.GLES11Ext;
import android.opengl.GLES20;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * 보정 셰이더. 카메라 실시간 미리보기(oes=true)와 사진 보정/저장(oes=false)이 같은 계산을 써서
 * 화면에서 본 그대로 저장됨.
 */
final class FilterProgram {

    static final float[] IDENTITY = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    /** 비트맵을 화면에 바로 세워서 그릴 때 (위아래 뒤집기) */
    static final float[] FLIP_Y = {1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1};

    private static final String VERT = """
            attribute vec2 aPos;
            attribute vec2 aUv;
            uniform mat4 uTexMatrix;
            varying vec2 vUv;
            varying vec2 vPos;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
                vUv = (uTexMatrix * vec4(aUv, 0.0, 1.0)).xy;
                vPos = aUv;
            }
            """;

    private static final String BODY = """
            varying vec2 vUv;
            varying vec2 vPos;
            uniform float uAdj[10];
            uniform float uBeauty;
            uniform float uStrength;
            uniform mat3 uFMat;
            uniform vec3 uFOff;
            uniform float uFFade;
            uniform vec3 uFShadow;
            uniform vec3 uFHigh;
            uniform vec2 uRadius;
            uniform vec2 uPx;

            float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }

            void main() {
                vec3 c = texture2D(uTex, vUv).rgb;

                if (uBeauty > 0.001) {
                    vec3 sum = c;
                    float ws = 1.0;
                    for (int i = 0; i < 12; i++) {
                        float a = float(i) * 0.5235988;
                        vec2 d = vec2(cos(a), sin(a)) * uRadius;
                        vec3 s1 = texture2D(uTex, vUv + d).rgb;
                        float w1 = exp(-dot(s1 - c, s1 - c) * 40.0);
                        vec3 s2 = texture2D(uTex, vUv + d * 0.5).rgb;
                        float w2 = exp(-dot(s2 - c, s2 - c) * 40.0);
                        sum += s1 * w1 + s2 * w2;
                        ws += w1 + w2;
                    }
                    vec3 sm = sum / ws;
                    float cb = -0.1687 * c.r - 0.3313 * c.g + 0.5 * c.b;
                    float cr = 0.5 * c.r - 0.4187 * c.g - 0.0813 * c.b;
                    float skin = smoothstep(-0.22, -0.14, cb) * (1.0 - smoothstep(0.0, 0.05, cb))
                               * smoothstep(0.01, 0.05, cr) * (1.0 - smoothstep(0.20, 0.27, cr));
                    float k = uBeauty * skin;
                    c = mix(c, sm, k);
                    c = c + k * 0.05 * (1.0 - c);
                }

                if (uAdj[7] > 0.001) {
                    vec3 b = (texture2D(uTex, vUv + vec2(uPx.x, 0.0)).rgb
                            + texture2D(uTex, vUv - vec2(uPx.x, 0.0)).rgb
                            + texture2D(uTex, vUv + vec2(0.0, uPx.y)).rgb
                            + texture2D(uTex, vUv - vec2(0.0, uPx.y)).rgb) * 0.25;
                    c = c + (c - b) * uAdj[7] * 2.5;
                }

                vec3 f = clamp(uFMat * c + uFOff, 0.0, 1.0);
                float fl = luma(f);
                f += uFShadow * (1.0 - fl) * (1.0 - fl) + uFHigh * fl * fl;
                f = f * (1.0 - uFFade * 0.25) + uFFade * 0.1;
                c = mix(c, clamp(f, 0.0, 1.0), uStrength);

                c = c * pow(2.0, uAdj[0] * 0.8);
                c = (c - 0.5) * (1.0 + uAdj[1] * 0.6) + 0.5;

                float l = luma(clamp(c, 0.0, 1.0));
                c += uAdj[6] * 0.3 * (1.0 - smoothstep(0.0, 0.55, l));
                c += uAdj[5] * 0.3 * smoothstep(0.45, 1.0, l);

                c.r += uAdj[3] * 0.08 + uAdj[4] * 0.02;
                c.b += -uAdj[3] * 0.08 + uAdj[4] * 0.02;
                c.g -= uAdj[4] * 0.06;

                l = luma(c);
                c = mix(vec3(l), c, 1.0 + uAdj[2]);

                c = c * (1.0 - uAdj[9] * 0.25) + uAdj[9] * 0.1;

                float dv = distance(vPos, vec2(0.5)) * 1.4142;
                c = c * (1.0 - uAdj[8] * smoothstep(0.35, 1.0, dv) * 0.7);

                gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
            }
            """;

    private final boolean oes;
    private final int prog;
    private final int aPos, aUv, uTexMatrix, uTex, uAdj, uBeauty, uStrength,
            uFMat, uFOff, uFFade, uFShadow, uFHigh, uRadius, uPx;
    private final FloatBuffer quad;

    FilterProgram(boolean oes) {
        this.oes = oes;
        String head = oes ? "#extension GL_OES_EGL_image_external : require\n" : "";
        head += "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n";
        head += "uniform " + (oes ? "samplerExternalOES" : "sampler2D") + " uTex;\n";
        prog = link(VERT, head + BODY);
        aPos = GLES20.glGetAttribLocation(prog, "aPos");
        aUv = GLES20.glGetAttribLocation(prog, "aUv");
        uTexMatrix = GLES20.glGetUniformLocation(prog, "uTexMatrix");
        uTex = GLES20.glGetUniformLocation(prog, "uTex");
        uAdj = GLES20.glGetUniformLocation(prog, "uAdj");
        uBeauty = GLES20.glGetUniformLocation(prog, "uBeauty");
        uStrength = GLES20.glGetUniformLocation(prog, "uStrength");
        uFMat = GLES20.glGetUniformLocation(prog, "uFMat");
        uFOff = GLES20.glGetUniformLocation(prog, "uFOff");
        uFFade = GLES20.glGetUniformLocation(prog, "uFFade");
        uFShadow = GLES20.glGetUniformLocation(prog, "uFShadow");
        uFHigh = GLES20.glGetUniformLocation(prog, "uFHigh");
        uRadius = GLES20.glGetUniformLocation(prog, "uRadius");
        uPx = GLES20.glGetUniformLocation(prog, "uPx");

        float[] q = {-1, -1, 0, 0, 1, -1, 1, 0, -1, 1, 0, 1, 1, 1, 1, 1};
        quad = ByteBuffer.allocateDirect(q.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(q).position(0);
    }

    /** w, h = 원본 텍스처 크기 (번짐 반경을 사진 크기와 상관없이 같게 맞추는 데 씀) */
    void draw(int tex, float[] texMatrix, Params p, int w, int h) {
        GLES20.glUseProgram(prog);
        int target = oes ? GLES11Ext.GL_TEXTURE_EXTERNAL_OES : GLES20.GL_TEXTURE_2D;
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(target, tex);
        GLES20.glUniform1i(uTex, 0);
        GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, texMatrix, 0);
        GLES20.glUniform1fv(uAdj, p.adj.length, p.adj, 0);
        GLES20.glUniform1f(uBeauty, p.beauty);

        Filters.Filter f = Filters.ALL[Math.max(0, Math.min(p.filter, Filters.ALL.length - 1))];
        GLES20.glUniform1f(uStrength, p.filter == 0 ? 0f : p.filterStrength);
        GLES20.glUniformMatrix3fv(uFMat, 1, false, f.mat, 0);
        GLES20.glUniform3fv(uFOff, 1, f.off, 0);
        GLES20.glUniform1f(uFFade, f.fade);
        GLES20.glUniform3fv(uFShadow, 1, f.shadow, 0);
        GLES20.glUniform3fv(uFHigh, 1, f.high, 0);

        float s = Math.max(1, Math.min(w, h));
        GLES20.glUniform2f(uRadius, 0.009f * s / w, 0.009f * s / h);
        GLES20.glUniform2f(uPx, 1.2f * s / (1080f * w), 1.2f * s / (1080f * h));

        quad.position(0);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glEnableVertexAttribArray(aPos);
        quad.position(2);
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glEnableVertexAttribArray(aUv);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    void release() {
        GLES20.glDeleteProgram(prog);
    }

    private static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(s);
            GLES20.glDeleteShader(s);
            throw new RuntimeException("셰이더 오류: " + log);
        }
        return s;
    }

    private static int link(String v, String f) {
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, v));
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, f));
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("셰이더 연결 오류: " + GLES20.glGetProgramInfoLog(p));
        return p;
    }
}
