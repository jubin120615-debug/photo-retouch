package com.family.photoretouch;

import android.graphics.Bitmap;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** 화면 없이 GPU로 사진 한 장(또는 여러 장)에 보정을 적용해 새 비트맵으로 돌려줌 */
final class ImageProcessor {

    private ImageProcessor() {}

    static Bitmap process(Bitmap src, Params p) {
        return processAll(src, new Params[]{p})[0];
    }

    static synchronized Bitmap[] processAll(Bitmap src, Params[] list) {
        EGLDisplay dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] ver = new int[2];
        EGL14.eglInitialize(dpy, ver, 0, ver, 1);
        int[] attr = {
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
        };
        EGLConfig[] cfg = new EGLConfig[1];
        int[] num = new int[1];
        EGL14.eglChooseConfig(dpy, attr, 0, cfg, 0, 1, num, 0);
        if (num[0] == 0) throw new RuntimeException("GPU 설정을 찾지 못했어요");
        EGLContext ctx = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        EGLSurface surf = EGL14.eglCreatePbufferSurface(dpy, cfg[0],
                new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
        EGL14.eglMakeCurrent(dpy, surf, surf, ctx);
        try {
            int[] max = new int[1];
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, max, 0);
            Bitmap in = src;
            int limit = Math.max(1024, max[0]);
            if (in.getWidth() > limit || in.getHeight() > limit) {
                float s = (float) limit / Math.max(in.getWidth(), in.getHeight());
                in = Bitmap.createScaledBitmap(in, Math.round(in.getWidth() * s), Math.round(in.getHeight() * s), true);
            }
            if (in.getConfig() != Bitmap.Config.ARGB_8888) in = in.copy(Bitmap.Config.ARGB_8888, false);
            int w = in.getWidth(), h = in.getHeight();

            int[] tex = new int[2];
            GLES20.glGenTextures(2, tex, 0);
            bindParams(tex[0]);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, in, 0);
            bindParams(tex[1]);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);

            int[] fb = new int[1];
            GLES20.glGenFramebuffers(1, fb, 0);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0]);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, tex[1], 0);
            GLES20.glViewport(0, 0, w, h);

            FilterProgram prog = new FilterProgram(false);
            ByteBuffer buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            Bitmap[] out = new Bitmap[list.length];
            for (int i = 0; i < list.length; i++) {
                prog.draw(tex[0], FilterProgram.IDENTITY, list[i], w, h);
                buf.rewind();
                GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf);
                buf.rewind();
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                b.copyPixelsFromBuffer(buf);
                out[i] = b;
            }
            prog.release();
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            GLES20.glDeleteFramebuffers(1, fb, 0);
            GLES20.glDeleteTextures(2, tex, 0);
            return out;
        } finally {
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(dpy, surf);
            EGL14.eglDestroyContext(dpy, ctx);
        }
    }

    private static void bindParams(int tex) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    }
}
