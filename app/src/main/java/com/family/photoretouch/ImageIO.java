package com.family.photoretouch;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** 사진 불러오기(방향 바로잡기 포함)와 갤러리 '포토리터치' 앨범에 저장하기 */
final class ImageIO {
    static final String ALBUM = "포토리터치";

    private ImageIO() {}

    interface Source {
        InputStream open() throws IOException;
    }

    interface Writer {
        void write(OutputStream out) throws IOException;
    }

    static Bitmap load(Context c, Uri uri, int maxSide) throws IOException {
        ContentResolver cr = c.getContentResolver();
        return decode(() -> {
            InputStream in = cr.openInputStream(uri);
            if (in == null) throw new IOException("사진을 열 수 없어요");
            return in;
        }, maxSide);
    }

    static Bitmap decode(byte[] jpeg, int maxSide) throws IOException {
        return decode(() -> new ByteArrayInputStream(jpeg), maxSide);
    }

    private static Bitmap decode(Source src, int maxSide) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = src.open()) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        int orient = ExifInterface.ORIENTATION_NORMAL;
        try (InputStream in = src.open()) {
            orient = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception ignored) {
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2;
        o.inSampleSize = sample;
        Bitmap bmp;
        try (InputStream in = src.open()) {
            bmp = BitmapFactory.decodeStream(in, null, o);
        }
        if (bmp == null) throw new IOException("사진을 읽을 수 없어요");

        Matrix m = new Matrix();
        float scale = (float) maxSide / Math.max(bmp.getWidth(), bmp.getHeight());
        if (scale < 1f) m.postScale(scale, scale);
        switch (orient) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_180: m.postRotate(180); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.postScale(1, -1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE: m.postRotate(90); m.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_90: m.postRotate(90); break;
            case ExifInterface.ORIENTATION_TRANSVERSE: m.postRotate(-90); m.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_270: m.postRotate(-90); break;
            default: break;
        }
        if (m.isIdentity()) return bmp;
        return Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
    }

    static Bitmap mirror(Bitmap b) {
        Matrix m = new Matrix();
        m.postScale(-1, 1);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, false);
    }

    static Uri saveBitmap(Context c, Bitmap b, String name) throws IOException {
        return save(c, name, out -> b.compress(Bitmap.CompressFormat.JPEG, 95, out));
    }

    static Uri saveJpeg(Context c, byte[] data, String name) throws IOException {
        return save(c, name, out -> out.write(data));
    }

    private static Uri save(Context c, String name, Writer w) throws IOException {
        ContentResolver cr = c.getContentResolver();
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DISPLAY_NAME, name + ".jpg");
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + ALBUM);
            v.put(MediaStore.Images.Media.IS_PENDING, 1);
            Uri uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new IOException("저장 위치를 만들 수 없어요");
            try (OutputStream out = cr.openOutputStream(uri)) {
                if (out == null) throw new IOException("저장할 수 없어요");
                w.write(out);
            }
            v.clear();
            v.put(MediaStore.Images.Media.IS_PENDING, 0);
            cr.update(uri, v, null, null);
            return uri;
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_PICTURES), ALBUM);
            if (!dir.exists() && !dir.mkdirs()) throw new IOException("앨범 폴더를 만들 수 없어요");
            File f = new File(dir, name + ".jpg");
            try (OutputStream out = new FileOutputStream(f)) {
                w.write(out);
            }
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DATA, f.getAbsolutePath());
            v.put(MediaStore.Images.Media.DISPLAY_NAME, f.getName());
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            Uri uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            return uri != null ? uri : Uri.fromFile(f);
        }
    }
}
