package com.family.photoretouch;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.net.Uri;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** 사진 보정 화면: 필터 / 보정 / 인물 / 자르기 / 가리기 */
public class EditorActivity extends Activity {
    private static final int REQ_WRITE = 3;
    private static final String[] TABS = {"필터", "보정", "인물", "자르기", "가리기"};
    private static final String[] RATIO_NAMES = {"자유", "원본", "1:1", "4:5", "3:4", "9:16", "16:9"};
    private static final float[] RATIOS = {0f, -1f, 1f, 4f / 5f, 3f / 4f, 9f / 16f, 16f / 9f};

    private Uri srcUri;
    private Bitmap base; // 화면용으로 줄인 원본 (방향 바로잡음)
    private final Geometry geo = new Geometry();
    private final Params params = new Params();
    private final Params plain = new Params();
    private GLSurfaceView glView;
    private EditRenderer renderer;
    private CropOverlay cropView;
    private LinearLayout panel;
    private final TextView[] tabViews = new TextView[TABS.length];
    private int tab = -1;
    private int selAdj = 0;
    private int ratioIdx = 0;
    private Bitmap[] thumbs;
    private ImageView[] thumbViews;
    private boolean dirty = false;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private int pad;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.lightBars(this);
        pad = Ui.dp(this, 16);

        Intent in = getIntent();
        srcUri = in.getData();
        if (srcUri == null && Intent.ACTION_SEND.equals(in.getAction())) {
            srcUri = in.getParcelableExtra(Intent.EXTRA_STREAM);
        }
        if (srcUri == null) {
            Toast.makeText(this, "사진을 찾지 못했어요", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        buildUi();

        io.execute(() -> {
            try {
                Bitmap b = ImageIO.load(this, srcUri, 2048);
                runOnUiThread(() -> {
                    base = b;
                    selectTab(0);
                    makeThumbs();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    Toast.makeText(this, "사진을 불러오지 못했어요", Toast.LENGTH_LONG).show();
                    finish();
                });
            }
        });
    }

    // ---------------- 화면 ----------------

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.WHITE);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        TextView back = barButton("뒤로", Ui.TEXT);
        back.setOnClickListener(v -> onBackPressed());
        top.addView(back);
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView compare = barButton("원본 보기", Ui.SUB);
        compare.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                renderer.params = plain;
                glView.requestRender();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                renderer.params = params.copy();
                glView.requestRender();
            }
            return true;
        });
        top.addView(compare);
        TextView save = barButton("저장", Ui.ACCENT);
        save.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        save.setOnClickListener(v -> save());
        top.addView(save);
        root.addView(top, new LinearLayout.LayoutParams(-1, Ui.dp(this, 52)));

        FrameLayout stage = new FrameLayout(this);
        stage.setBackgroundColor(Ui.SOFT);
        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        renderer = new EditRenderer();
        glView.setRenderer(renderer);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        stage.addView(glView, new FrameLayout.LayoutParams(-1, -1));
        cropView = new CropOverlay(this, pad);
        cropView.setVisibility(View.GONE);
        stage.addView(cropView, new FrameLayout.LayoutParams(-1, -1));
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1f));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 6));
        panel.setMinimumHeight(Ui.dp(this, 150));
        root.addView(panel, new LinearLayout.LayoutParams(-1, -2));

        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        root.addView(line, new LinearLayout.LayoutParams(-1, 1));
        LinearLayout tabs = new LinearLayout(this);
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            TextView t = Ui.text(this, TABS[i], 14, Ui.SUB, false);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> selectTab(idx));
            tabViews[i] = t;
            tabs.addView(t, new LinearLayout.LayoutParams(0, Ui.dp(this, 56), 1f));
        }
        root.addView(tabs);
        setContentView(root);
    }

    private TextView barButton(String label, int color) {
        TextView t = Ui.text(this, label, 16, color, false);
        t.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        return t;
    }

    private void selectTab(int i) {
        if (base == null) return;
        if (tab == 3 && i != 3) geo.crop.set(cropView.getCrop());
        tab = i;
        for (int k = 0; k < tabViews.length; k++) {
            tabViews[k].setTextColor(k == i ? Ui.ACCENT : Ui.SUB);
            tabViews[k].setTypeface(k == i ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
        }
        panel.removeAllViews();
        switch (i) {
            case 0: buildFilterPanel(); break;
            case 1: buildAdjustPanel(); break;
            case 2: buildPortraitPanel(); break;
            case 3: buildCropPanel(); break;
            default: buildMaskPanel(); break;
        }
        cropView.setVisibility(i == 3 ? View.VISIBLE : View.GONE);
        refreshImage();
        if (i == 3) cropView.setCrop(geo.crop);
    }

    private void refreshImage() {
        if (base == null) return;
        Bitmap b = geo.apply(base, tab != 3);
        renderer.setImage(b);
        if (tab == 3) cropView.setImage(b.getWidth(), b.getHeight());
        renderer.params = params.copy();
        glView.requestRender();
    }

    private void changed() {
        dirty = true;
        renderer.params = params.copy();
        glView.requestRender();
    }

    private HorizontalScrollView row(LinearLayout content) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        content.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        hs.addView(content);
        return hs;
    }

    private LinearLayout.LayoutParams gap() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = Ui.dp(this, 8);
        return lp;
    }

    /** 이름 + 슬라이더 + 숫자 한 줄 */
    private interface OnValue {
        void set(int v);
    }

    private View sliderRow(String label, int min, int max, int value, OnValue cb) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), 0);
        TextView name = Ui.text(this, label, 14, Ui.TEXT, false);
        r.addView(name, new LinearLayout.LayoutParams(Ui.dp(this, 72), -2));
        SeekBar s = Ui.slider(this);
        s.setMax(max - min);
        s.setProgress(value - min);
        r.addView(s, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView num = Ui.text(this, String.valueOf(value), 14, Ui.SUB, false);
        num.setGravity(Gravity.END);
        r.addView(num, new LinearLayout.LayoutParams(Ui.dp(this, 40), -2));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean user) {
                num.setText(String.valueOf(p + min));
                if (user) cb.set(p + min);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {}

            @Override
            public void onStopTrackingTouch(SeekBar sb) {}
        });
        return r;
    }

    // ---- 필터 ----
    private void buildFilterPanel() {
        LinearLayout items = new LinearLayout(this);
        thumbViews = new ImageView[Filters.ALL.length];
        for (int i = 0; i < Filters.ALL.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            if (thumbs != null && thumbs[i] != null) iv.setImageBitmap(thumbs[i]);
            thumbViews[i] = iv;
            item.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 64), Ui.dp(this, 64)));
            TextView name = Ui.text(this, Filters.ALL[i].name, 12, Ui.TEXT, false);
            name.setPadding(0, Ui.dp(this, 4), 0, 0);
            item.addView(name);
            item.setOnClickListener(v -> {
                params.filter = idx;
                markFilter();
                changed();
            });
            items.addView(item, gap());
        }
        panel.addView(row(items));
        markFilter();
        panel.addView(sliderRow("강도", 0, 100, Math.round(params.filterStrength * 100), v -> {
            params.filterStrength = v / 100f;
            changed();
        }));
    }

    private void markFilter() {
        if (thumbViews == null) return;
        for (int i = 0; i < thumbViews.length; i++) {
            boolean sel = i == params.filter;
            thumbViews[i].setBackground(Ui.round(Filters.ALL[i].swatch, Ui.dp(this, 12),
                    Ui.ACCENT, sel ? Ui.dp(this, 3) : 0));
            int p = sel ? Ui.dp(this, 3) : 0;
            thumbViews[i].setPadding(p, p, p, p);
        }
    }

    private void makeThumbs() {
        final Bitmap src = base;
        io.execute(() -> {
            try {
                float s = 200f / Math.max(src.getWidth(), src.getHeight());
                Bitmap small = Bitmap.createScaledBitmap(src, Math.max(1, Math.round(src.getWidth() * s)),
                        Math.max(1, Math.round(src.getHeight() * s)), true);
                Params[] list = new Params[Filters.ALL.length];
                for (int i = 0; i < list.length; i++) {
                    list[i] = new Params();
                    list[i].filter = i;
                }
                Bitmap[] out = ImageProcessor.processAll(small, list);
                runOnUiThread(() -> {
                    thumbs = out;
                    if (tab == 0 && thumbViews != null) {
                        for (int i = 0; i < thumbViews.length; i++) thumbViews[i].setImageBitmap(out[i]);
                    }
                });
            } catch (Throwable ignored) {
            }
        });
    }

    // ---- 보정 ----
    private void buildAdjustPanel() {
        LinearLayout chips = new LinearLayout(this);
        TextView[] cs = new TextView[Params.ADJ_NAMES.length];
        LinearLayout sliderHolder = new LinearLayout(this);
        sliderHolder.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < cs.length; i++) {
            final int idx = i;
            cs[i] = Ui.chip(this, Params.ADJ_NAMES[i]);
            cs[i].setOnClickListener(v -> {
                selAdj = idx;
                for (int k = 0; k < cs.length; k++) Ui.setChip(cs[k], k == idx);
                showAdjSlider(sliderHolder);
            });
            chips.addView(cs[i], gap());
        }
        for (int k = 0; k < cs.length; k++) Ui.setChip(cs[k], k == selAdj);
        panel.addView(row(chips));
        panel.addView(sliderHolder);
        showAdjSlider(sliderHolder);

        TextView reset = Ui.text(this, "보정 초기화", 13, Ui.SUB, false);
        reset.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), Ui.dp(this, 4));
        reset.setOnClickListener(v -> {
            params.resetAdjust();
            changed();
            showAdjSlider(sliderHolder);
        });
        panel.addView(reset);
    }

    private void showAdjSlider(LinearLayout holder) {
        holder.removeAllViews();
        final int idx = selAdj;
        int min = Params.POSITIVE_ONLY[idx] ? 0 : -100;
        holder.addView(sliderRow(Params.ADJ_NAMES[idx], min, 100, Math.round(params.adj[idx] * 100), v -> {
            params.adj[idx] = v / 100f;
            changed();
        }));
    }

    // ---- 인물 ----
    private void buildPortraitPanel() {
        panel.addView(sliderRow("피부 보정", 0, 100, Math.round(params.beauty * 100), v -> {
            params.beauty = v / 100f;
            changed();
        }));
        TextView note = Ui.text(this, "잡티 제거 · 치아 미백 · 눈 · 얼굴형 · 입술색은 3단계 업데이트에서 추가돼요",
                13, Ui.SUB, false);
        note.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), 0);
        panel.addView(note);
    }

    // ---- 자르기 ----
    private void buildCropPanel() {
        LinearLayout chips = new LinearLayout(this);
        TextView[] cs = new TextView[RATIO_NAMES.length];
        for (int i = 0; i < cs.length; i++) {
            final int idx = i;
            cs[i] = Ui.chip(this, RATIO_NAMES[i]);
            cs[i].setOnClickListener(v -> {
                ratioIdx = idx;
                for (int k = 0; k < cs.length; k++) Ui.setChip(cs[k], k == idx);
                applyRatio();
                dirty = true;
            });
            chips.addView(cs[i], gap());
        }
        for (int k = 0; k < cs.length; k++) Ui.setChip(cs[k], k == ratioIdx);
        panel.addView(row(chips));

        LinearLayout actions = new LinearLayout(this);
        actions.setPadding(Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12), 0);
        TextView rot = Ui.chip(this, "회전");
        rot.setOnClickListener(v -> {
            geo.rotate();
            dirty = true;
            refreshImage();
            applyRatio();
        });
        TextView flip = Ui.chip(this, "좌우 반전");
        flip.setOnClickListener(v -> {
            geo.mirror();
            dirty = true;
            refreshImage();
            applyRatio();
        });
        TextView reset = Ui.chip(this, "처음 상태로");
        reset.setOnClickListener(v -> {
            geo.reset();
            ratioIdx = 0;
            for (int k = 0; k < cs.length; k++) Ui.setChip(cs[k], k == 0);
            refreshImage();
            cropView.setRatio(0f);
            cropView.setCrop(Geometry.FULL);
        });
        actions.addView(rot, gap());
        actions.addView(flip, gap());
        actions.addView(reset, gap());
        panel.addView(actions);
    }

    private void applyRatio() {
        float r = RATIOS[ratioIdx];
        if (r < 0) {
            cropView.setRatio(0f);
            cropView.setCrop(Geometry.FULL);
        } else if (r == 0f) {
            cropView.setRatio(0f);
            cropView.setCrop(Geometry.FULL);
        } else {
            cropView.setRatio(r);
        }
    }

    // ---- 가리기 ----
    private void buildMaskPanel() {
        TextView note = Ui.text(this, "모자이크 · 가리기는 2단계 업데이트에서 추가돼요", 14, Ui.SUB, false);
        note.setGravity(Gravity.CENTER);
        note.setPadding(Ui.dp(this, 20), Ui.dp(this, 40), Ui.dp(this, 20), 0);
        panel.addView(note, new LinearLayout.LayoutParams(-1, -2));
    }

    // ---------------- 저장 ----------------

    @SuppressWarnings("deprecation")
    private void save() {
        if (base == null) return;
        if (Build.VERSION.SDK_INT < 29 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE);
            return;
        }
        if (tab == 3) geo.crop.set(cropView.getCrop());
        final Params p = params.copy();
        final Geometry g = new Geometry();
        g.rot = geo.rot;
        g.flip = geo.flip;
        g.crop.set(geo.crop);

        ProgressDialog dlg = new ProgressDialog(this);
        dlg.setMessage("저장하는 중…");
        dlg.setCancelable(false);
        dlg.show();
        io.execute(() -> {
            try {
                Bitmap full = ImageIO.load(this, srcUri, 4096);
                Bitmap shaped = g.apply(full, true);
                Bitmap out = ImageProcessor.process(shaped, p);
                String name = "PR_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.KOREA).format(new Date());
                ImageIO.saveBitmap(this, out, name);
                runOnUiThread(() -> {
                    dlg.dismiss();
                    dirty = false;
                    Toast.makeText(this, "갤러리 '" + ImageIO.ALBUM + "' 앨범에 저장했어요", Toast.LENGTH_LONG).show();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    dlg.dismiss();
                    Toast.makeText(this, "저장하지 못했어요: " + t.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_WRITE && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            save();
        }
    }

    @Override
    public void onBackPressed() {
        if (!dirty) {
            super.onBackPressed();
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("저장하지 않고 나갈까요?")
                .setPositiveButton("나가기", (d, w) -> finish())
                .setNegativeButton("취소", null)
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        glView.onResume();
    }

    @Override
    protected void onPause() {
        glView.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdown();
    }

    /** 화면(vw×vh) 안에 사진(iw×ih)을 여백 pad 두고 가운데 맞춤했을 때의 위치 */
    static RectF fit(int vw, int vh, int iw, int ih, int pad) {
        float aw = Math.max(1, vw - 2 * pad), ah = Math.max(1, vh - 2 * pad);
        float s = Math.min(aw / iw, ah / ih);
        float w = iw * s, h = ih * s;
        float x = (vw - w) / 2f, y = (vh - h) / 2f;
        return new RectF(x, y, x + w, y + h);
    }

    // ---------------- 그리기 ----------------

    private class EditRenderer implements GLSurfaceView.Renderer {
        volatile Params params = new Params();
        private volatile Bitmap pending;
        private Bitmap current;
        private FilterProgram prog;
        private int tex = 0, iw = 1, ih = 1, vw = 1, vh = 1;

        void setImage(Bitmap b) {
            pending = b;
        }

        @Override
        public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            prog = new FilterProgram(false);
            tex = 0;
            if (pending == null && current != null) pending = current;
        }

        @Override
        public void onSurfaceChanged(GL10 gl, int w, int h) {
            vw = w;
            vh = h;
        }

        @Override
        public void onDrawFrame(GL10 gl) {
            Bitmap b = pending;
            if (b != null) {
                pending = null;
                if (tex == 0) {
                    int[] t = new int[1];
                    GLES20.glGenTextures(1, t, 0);
                    tex = t[0];
                }
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
                iw = b.getWidth();
                ih = b.getHeight();
                current = b;
            }
            GLES20.glViewport(0, 0, vw, vh);
            GLES20.glClearColor(0.953f, 0.957f, 0.965f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            if (tex == 0) return;
            RectF r = fit(vw, vh, iw, ih, pad);
            GLES20.glViewport(Math.round(r.left), Math.round(vh - r.bottom), Math.round(r.width()), Math.round(r.height()));
            prog.draw(tex, FilterProgram.FLIP_Y, params, iw, ih);
        }
    }
}
