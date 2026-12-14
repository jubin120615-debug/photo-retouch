package com.family.photoretouch;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaActionSound;
import android.net.Uri;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.OrientationEventListener;
import android.view.Surface;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** 실시간 필터 + 피부 보정 카메라 */
public class CameraActivity extends Activity {
    private static final int REQ_PERM = 1;

    private GLSurfaceView glView;
    private CamRenderer renderer;
    private final Params params = new Params();

    private CameraManager manager;
    private HandlerThread camThread;
    private Handler camHandler;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private SurfaceTexture surfaceTexture;
    private Surface previewSurface;

    private boolean front = false, torch = false, hasFlash = false, resumed = false, busy = false;
    private boolean afContinuous = false;
    private int sensorOrientation = 90, deviceOrientation = 0, timerSec = 0;
    private Params pendingParams;
    private boolean pendingFront;
    private Uri lastUri;

    private TextView torchBtn, timerBtn, countdown, filterToast, origBtn, beautyValue;
    private ImageView thumb;
    private View flashView;
    private final List<TextView> filterChips = new ArrayList<>();
    private SharedPreferences prefs;
    private OrientationEventListener orientationListener;
    private MediaActionSound sound;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.lightBars(this);
        prefs = getSharedPreferences("camera", MODE_PRIVATE);
        manager = (CameraManager) getSystemService(CAMERA_SERVICE);
        params.beauty = prefs.getFloat("beauty", 0.4f);
        params.filter = Math.min(prefs.getInt("filter", 0), Filters.ALL.length - 1);
        front = prefs.getBoolean("front", false);
        sound = new MediaActionSound();
        sound.load(MediaActionSound.SHUTTER_CLICK);
        buildUi();
        orientationListener = new OrientationEventListener(this) {
            @Override
            public void onOrientationChanged(int o) {
                if (o == ORIENTATION_UNKNOWN) return;
                deviceOrientation = ((o + 45) / 90 * 90) % 360;
            }
        };
    }

    // ---------------- 화면 ----------------

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.WHITE);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        top.addView(topButton("닫기", v -> finish()));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        torchBtn = topButton("라이트 끔", v -> toggleTorch());
        timerBtn = topButton("타이머 끔", v -> toggleTimer());
        top.addView(torchBtn);
        top.addView(timerBtn);
        top.addView(topButton("전환", v -> switchCamera()));
        root.addView(top, new LinearLayout.LayoutParams(-1, Ui.dp(this, 52)));

        FrameLayout stage = new FrameLayout(this);
        stage.setBackgroundColor(Ui.WHITE);
        AspectFrame frame = new AspectFrame(this);
        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        renderer = new CamRenderer();
        renderer.params = params.copy();
        glView.setRenderer(renderer);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        frame.addView(glView, new FrameLayout.LayoutParams(-1, -1));

        flashView = new View(this);
        flashView.setBackgroundColor(Ui.WHITE);
        flashView.setAlpha(0f);
        frame.addView(flashView, new FrameLayout.LayoutParams(-1, -1));

        countdown = Ui.text(this, "", 96, Ui.WHITE, true);
        countdown.setGravity(Gravity.CENTER);
        countdown.setShadowLayer(12, 0, 0, 0x99000000);
        frame.addView(countdown, new FrameLayout.LayoutParams(-1, -1));

        filterToast = Ui.text(this, "", 22, Ui.WHITE, true);
        filterToast.setGravity(Gravity.CENTER);
        filterToast.setShadowLayer(10, 0, 0, 0x99000000);
        filterToast.setAlpha(0f);
        frame.addView(filterToast, new FrameLayout.LayoutParams(-1, -1));

        GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (Math.abs(vx) < Math.abs(vy) || Math.abs(vx) < 400) return false;
                int n = Filters.ALL.length;
                selectFilter((params.filter + (vx < 0 ? 1 : n - 1)) % n, true);
                return true;
            }
        });
        glView.setOnTouchListener((v, e) -> gd.onTouchEvent(e));

        stage.addView(frame, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1f));

        // 필터 칩
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 4));
        for (int i = 0; i < Filters.ALL.length; i++) {
            final int idx = i;
            TextView c = Ui.chip(this, Filters.ALL[i].name);
            c.setOnClickListener(v -> selectFilter(idx, false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = Ui.dp(this, 8);
            chips.addView(c, lp);
            filterChips.add(c);
        }
        hs.addView(chips);
        root.addView(hs);

        // 피부 보정
        LinearLayout beautyRow = new LinearLayout(this);
        beautyRow.setGravity(Gravity.CENTER_VERTICAL);
        beautyRow.setPadding(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20), 0);
        beautyRow.addView(Ui.text(this, "피부 보정", 14, Ui.TEXT, false));
        SeekBar beauty = Ui.slider(this);
        beauty.setMax(100);
        beauty.setProgress(Math.round(params.beauty * 100));
        beautyRow.addView(beauty, new LinearLayout.LayoutParams(0, -2, 1f));
        beautyValue = Ui.text(this, String.valueOf(Math.round(params.beauty * 100)), 14, Ui.SUB, false);
        beautyValue.setGravity(Gravity.END);
        beautyRow.addView(beautyValue, new LinearLayout.LayoutParams(Ui.dp(this, 32), -2));
        beauty.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                params.beauty = p / 100f;
                beautyValue.setText(String.valueOf(p));
                pushParams();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {}

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                prefs.edit().putFloat("beauty", params.beauty).apply();
            }
        });
        root.addView(beautyRow);

        // 셔터 줄
        FrameLayout bottom = new FrameLayout(this);
        bottom.setPadding(Ui.dp(this, 24), Ui.dp(this, 8), Ui.dp(this, 24), Ui.dp(this, 16));

        thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(Ui.round(Ui.SOFT, Ui.dp(this, 12), Ui.LINE, Ui.dp(this, 1)));
        thumb.setClipToOutline(true);
        thumb.setOnClickListener(v -> openLast());
        bottom.addView(thumb, new FrameLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52),
                Gravity.START | Gravity.CENTER_VERTICAL));

        FrameLayout shutter = new FrameLayout(this);
        shutter.setBackground(Ui.oval(Ui.WHITE, Ui.ACCENT, Ui.dp(this, 4)));
        View inner = new View(this);
        inner.setBackground(Ui.oval(Ui.ACCENT, 0, 0));
        int in = Ui.dp(this, 8);
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(-1, -1);
        il.setMargins(in, in, in, in);
        shutter.addView(inner, il);
        shutter.setOnClickListener(v -> onShutter());
        bottom.addView(shutter, new FrameLayout.LayoutParams(Ui.dp(this, 76), Ui.dp(this, 76), Gravity.CENTER));

        origBtn = Ui.chip(this, "");
        origBtn.setTextSize(12);
        origBtn.setOnClickListener(v -> {
            prefs.edit().putBoolean("saveOriginal", !prefs.getBoolean("saveOriginal", false)).apply();
            updateOrigBtn();
        });
        bottom.addView(origBtn, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
        updateOrigBtn();
        root.addView(bottom, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
        selectFilter(params.filter, false);
    }

    private TextView topButton(String label, View.OnClickListener l) {
        TextView t = Ui.text(this, label, 15, Ui.TEXT, false);
        t.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        t.setOnClickListener(l);
        return t;
    }

    private void updateOrigBtn() {
        boolean on = prefs.getBoolean("saveOriginal", false);
        origBtn.setText(on ? "원본도 저장" : "원본 저장 안 함");
        Ui.setChip(origBtn, on);
    }

    private void selectFilter(int idx, boolean announce) {
        params.filter = idx;
        for (int i = 0; i < filterChips.size(); i++) Ui.setChip(filterChips.get(i), i == idx);
        prefs.edit().putInt("filter", idx).apply();
        pushParams();
        if (announce) {
            filterToast.setText(Filters.ALL[idx].name);
            filterToast.animate().cancel();
            filterToast.setAlpha(1f);
            filterToast.animate().alpha(0f).setStartDelay(600).setDuration(400).start();
        }
    }

    private void pushParams() {
        renderer.params = params.copy();
        glView.requestRender();
    }

    private void toggleTorch() {
        if (!hasFlash) {
            Toast.makeText(this, "이 카메라는 라이트가 없어요", Toast.LENGTH_SHORT).show();
            return;
        }
        torch = !torch;
        torchBtn.setText(torch ? "라이트 켬" : "라이트 끔");
        startPreview();
    }

    private void toggleTimer() {
        timerSec = timerSec == 0 ? 3 : timerSec == 3 ? 10 : 0;
        timerBtn.setText(timerSec == 0 ? "타이머 끔" : "타이머 " + timerSec + "초");
    }

    private void switchCamera() {
        closeCamera();
        front = !front;
        torch = false;
        torchBtn.setText("라이트 끔");
        prefs.edit().putBoolean("front", front).apply();
        openCameraIfAllowed();
    }

    private void openLast() {
        if (lastUri == null) {
            Toast.makeText(this, "먼저 사진을 찍어주세요", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, EditorActivity.class);
        i.setData(lastUri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(i);
    }

    // ---------------- 생명주기 ----------------

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        camThread = new HandlerThread("camera");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
        if (orientationListener.canDetectOrientation()) orientationListener.enable();
        glView.onResume();
    }

    @Override
    protected void onPause() {
        resumed = false;
        orientationListener.disable();
        closeCamera();
        glView.onPause();
        if (camThread != null) {
            camThread.quitSafely();
            camThread = null;
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdown();
        sound.release();
        if (surfaceTexture != null) surfaceTexture.release();
    }

    private void onSurfaceReady(SurfaceTexture st) {
        if (surfaceTexture != null && surfaceTexture != st) surfaceTexture.release();
        surfaceTexture = st;
        if (resumed) openCameraIfAllowed();
    }

    private void openCameraIfAllowed() {
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.CAMERA);
        }
        if (Build.VERSION.SDK_INT < 29 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), REQ_PERM);
            return;
        }
        openCamera();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_PERM) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "카메라 권한이 있어야 촬영할 수 있어요", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (resumed && surfaceTexture != null) openCamera();
    }

    // ---------------- 카메라 ----------------

    private void openCamera() {
        if (device != null || surfaceTexture == null || camHandler == null) return;
        try {
            String id = null;
            for (String cid : manager.getCameraIdList()) {
                Integer facing = manager.getCameraCharacteristics(cid).get(CameraCharacteristics.LENS_FACING);
                int want = front ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
                if (facing != null && facing == want) {
                    id = cid;
                    break;
                }
            }
            if (id == null) {
                String[] all = manager.getCameraIdList();
                if (all.length == 0) {
                    Toast.makeText(this, "카메라를 찾지 못했어요", Toast.LENGTH_LONG).show();
                    return;
                }
                id = all[0];
            }
            CameraCharacteristics ch = manager.getCameraCharacteristics(id);
            Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = so == null ? 90 : so;
            Boolean fl = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            hasFlash = fl != null && fl;
            int[] afModes = ch.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
            afContinuous = false;
            if (afModes != null) {
                for (int m : afModes) {
                    if (m == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) afContinuous = true;
                }
            }
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) return;
            Size preview = pick43(map.getOutputSizes(SurfaceTexture.class), 1920);
            Size jpeg = pick43(map.getOutputSizes(ImageFormat.JPEG), Integer.MAX_VALUE);

            surfaceTexture.setDefaultBufferSize(preview.getWidth(), preview.getHeight());
            renderer.bufW = preview.getWidth();
            renderer.bufH = preview.getHeight();

            reader = ImageReader.newInstance(jpeg.getWidth(), jpeg.getHeight(), ImageFormat.JPEG, 2);
            reader.setOnImageAvailableListener(r -> {
                byte[] data;
                try (Image img = r.acquireNextImage()) {
                    if (img == null) return;
                    ByteBuffer bb = img.getPlanes()[0].getBuffer();
                    data = new byte[bb.remaining()];
                    bb.get(data);
                } catch (Exception e) {
                    runOnUiThread(() -> busy = false);
                    return;
                }
                onJpeg(data);
            }, camHandler);

            manager.openCamera(id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice d) {
                    device = d;
                    createSession();
                }

                @Override
                public void onDisconnected(CameraDevice d) {
                    d.close();
                    if (device == d) device = null;
                }

                @Override
                public void onError(CameraDevice d, int error) {
                    d.close();
                    if (device == d) device = null;
                    runOnUiThread(() -> Toast.makeText(CameraActivity.this,
                            "카메라를 열지 못했어요 (" + error + ")", Toast.LENGTH_LONG).show());
                }
            }, camHandler);
        } catch (SecurityException | CameraAccessException e) {
            Toast.makeText(this, "카메라를 열지 못했어요", Toast.LENGTH_LONG).show();
        }
    }

    /** 4:3 비율 중에서 긴 변이 limit 이하인 가장 큰 크기 */
    private static Size pick43(Size[] sizes, int limit) {
        Size best = null, any = null;
        for (Size s : sizes) {
            int w = Math.max(s.getWidth(), s.getHeight()), h = Math.min(s.getWidth(), s.getHeight());
            if (any == null || (long) s.getWidth() * s.getHeight() > (long) any.getWidth() * any.getHeight()) {
                if (w <= limit) any = s;
            }
            if (Math.abs(w * 3 - h * 4) > w / 50) continue;
            if (w > limit) continue;
            if (best == null || (long) s.getWidth() * s.getHeight() > (long) best.getWidth() * best.getHeight()) {
                best = s;
            }
        }
        if (best != null) return best;
        if (any != null) return any;
        return sizes[0];
    }

    @SuppressWarnings("deprecation")
    private void createSession() {
        try {
            previewSurface = new Surface(surfaceTexture);
            device.createCaptureSession(Arrays.asList(previewSurface, reader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession s) {
                            if (device == null) return;
                            session = s;
                            startPreview();
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession s) {
                            runOnUiThread(() -> Toast.makeText(CameraActivity.this,
                                    "카메라 화면을 준비하지 못했어요", Toast.LENGTH_LONG).show());
                        }
                    }, camHandler);
        } catch (Exception e) {
            runOnUiThread(() -> Toast.makeText(this, "카메라 화면을 준비하지 못했어요", Toast.LENGTH_LONG).show());
        }
    }

    private void startPreview() {
        if (device == null || session == null) return;
        try {
            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(previewSurface);
            applyCommon(b);
            session.setRepeatingRequest(b.build(), null, camHandler);
        } catch (Exception ignored) {
        }
    }

    private void applyCommon(CaptureRequest.Builder b) {
        if (afContinuous) b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
        b.set(CaptureRequest.FLASH_MODE, torch && hasFlash
                ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
    }

    private void closeCamera() {
        try {
            if (session != null) session.close();
        } catch (Exception ignored) {
        }
        session = null;
        if (device != null) device.close();
        device = null;
        if (reader != null) reader.close();
        reader = null;
        previewSurface = null;
    }

    // ---------------- 촬영 ----------------

    private void onShutter() {
        if (busy || session == null) return;
        if (timerSec == 0) {
            capture();
            return;
        }
        busy = true;
        final int[] left = {timerSec};
        Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (!resumed) {
                    busy = false;
                    countdown.setText("");
                    return;
                }
                if (left[0] == 0) {
                    countdown.setText("");
                    busy = false;
                    capture();
                    return;
                }
                countdown.setText(String.valueOf(left[0]));
                left[0]--;
                countdown.postDelayed(this, 1000);
            }
        };
        tick.run();
    }

    private void capture() {
        if (busy || session == null || device == null || reader == null) return;
        busy = true;
        pendingParams = params.copy();
        pendingFront = front;
        try {
            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(reader.getSurface());
            b.addTarget(previewSurface);
            applyCommon(b);
            int dev = deviceOrientation;
            int jo = front ? (sensorOrientation - dev + 360) % 360 : (sensorOrientation + dev) % 360;
            b.set(CaptureRequest.JPEG_ORIENTATION, jo);
            b.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
            session.capture(b.build(), null, camHandler);
            sound.play(MediaActionSound.SHUTTER_CLICK);
            flashView.animate().cancel();
            flashView.setAlpha(0.8f);
            flashView.animate().alpha(0f).setDuration(250).start();
        } catch (Exception e) {
            busy = false;
            Toast.makeText(this, "촬영하지 못했어요", Toast.LENGTH_SHORT).show();
        }
    }

    private void onJpeg(byte[] data) {
        final Params p = pendingParams != null ? pendingParams : params.copy();
        final boolean mirror = pendingFront;
        final boolean saveOriginal = prefs.getBoolean("saveOriginal", false);
        runOnUiThread(() -> busy = false);
        io.execute(() -> {
            try {
                String name = "PR_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.KOREA).format(new Date());
                if (saveOriginal) ImageIO.saveJpeg(this, data, name + "_원본");
                Bitmap b = ImageIO.decode(data, 4096);
                if (mirror) b = ImageIO.mirror(b);
                Bitmap out = ImageProcessor.process(b, p);
                Uri uri = ImageIO.saveBitmap(this, out, name);
                int tw = 160, th = Math.max(1, Math.round(160f * out.getHeight() / out.getWidth()));
                Bitmap small = Bitmap.createScaledBitmap(out, tw, th, true);
                runOnUiThread(() -> {
                    lastUri = uri;
                    thumb.setImageBitmap(small);
                });
            } catch (Throwable t) {
                runOnUiThread(() -> Toast.makeText(this, "저장하지 못했어요: " + t.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        });
    }

    // ---------------- 미리보기 그리기 ----------------

    private class CamRenderer implements GLSurfaceView.Renderer {
        volatile Params params = new Params();
        volatile int bufW = 1440, bufH = 1080;
        private int tex;
        private SurfaceTexture st;
        private FilterProgram prog;
        private final float[] m = new float[16];

        @Override
        public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            int[] t = new int[1];
            GLES20.glGenTextures(1, t, 0);
            tex = t[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            prog = new FilterProgram(true);
            final SurfaceTexture s = new SurfaceTexture(tex);
            s.setOnFrameAvailableListener(x -> glView.requestRender());
            st = s;
            runOnUiThread(() -> onSurfaceReady(s));
        }

        @Override
        public void onSurfaceChanged(GL10 gl, int w, int h) {
            GLES20.glViewport(0, 0, w, h);
        }

        @Override
        public void onDrawFrame(GL10 gl) {
            GLES20.glClearColor(1f, 1f, 1f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            SurfaceTexture s = st;
            if (s == null) return;
            try {
                s.updateTexImage();
            } catch (Exception e) {
                return;
            }
            s.getTransformMatrix(m);
            prog.draw(tex, m, params, bufW, bufH);
        }
    }

    /** 미리보기를 세로 3:4 비율로 맞추는 틀 */
    static class AspectFrame extends FrameLayout {
        AspectFrame(Context c) {
            super(c);
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            int h = w * 4 / 3;
            int availH = MeasureSpec.getSize(hSpec);
            if (MeasureSpec.getMode(hSpec) != MeasureSpec.UNSPECIFIED && h > availH) {
                h = availH;
                w = h * 3 / 4;
            }
            super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
    }
}
