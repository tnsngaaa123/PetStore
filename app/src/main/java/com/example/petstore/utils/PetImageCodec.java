package com.example.petstore.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

public final class PetImageCodec {

    public static final String JPEG_PREFIX = "data:image/jpeg;base64,";

    private static final int MAX_DIMENSION = 640;
    private static final int MAX_JPEG_BYTES = 85_000;

    private PetImageCodec() {}

    public static String encode(Context context, Uri uri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream stream = open(context, uri)) {
            BitmapFactory.decodeStream(stream, null, options);
        }
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            throw new IOException("Định dạng ảnh không được hỗ trợ");
        }
        options.inSampleSize = 1;
        int longest = Math.max(options.outWidth, options.outHeight);
        while (longest / options.inSampleSize >= 2 * MAX_DIMENSION) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        Bitmap image;
        try (InputStream stream = open(context, uri)) {
            image = BitmapFactory.decodeStream(stream, null, options);
        }
        if (image == null) {
            throw new IOException("Không đọc được ảnh");
        }
        Matrix transform = orientation(context, uri);
        if (!transform.isIdentity()) {
            Bitmap rotated =
                    Bitmap.createBitmap(
                            image, 0, 0, image.getWidth(), image.getHeight(), transform, true);
            if (rotated != image) {
                image.recycle();
            }
            image = rotated;
        }
        image = resize(image, MAX_DIMENSION);
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            for (int size = MAX_DIMENSION; size >= 320; size -= 160) {
                image = resize(image, size);
                for (int quality = 84; quality >= 44; quality -= 10) {
                    bytes.reset();
                    if (!image.compress(Bitmap.CompressFormat.JPEG, quality, bytes)) {
                        throw new IOException("Không nén được ảnh");
                    }
                    if (bytes.size() <= MAX_JPEG_BYTES) {
                        return JPEG_PREFIX
                                + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
                    }
                }
            }
            throw new IOException("Ảnh quá lớn. Vui lòng chọn ảnh khác.");
        } finally {
            image.recycle();
        }
    }

    private static InputStream open(Context context, Uri uri) throws IOException {
        InputStream stream = context.getContentResolver().openInputStream(uri);
        if (stream == null) {
            throw new IOException("Không mở được ảnh");
        }
        return stream;
    }

    private static Bitmap resize(Bitmap image, int maxDimension) {
        int longest = Math.max(image.getWidth(), image.getHeight());
        if (longest <= maxDimension) {
            return image;
        }
        float ratio = (float) maxDimension / longest;
        Bitmap resized =
                Bitmap.createScaledBitmap(
                        image,
                        Math.max(1, Math.round(image.getWidth() * ratio)),
                        Math.max(1, Math.round(image.getHeight() * ratio)),
                        true);
        if (resized != image) {
            image.recycle();
        }
        return resized;
    }

    private static Matrix orientation(Context context, Uri uri) {
        Matrix transform = new Matrix();
        try (InputStream stream = open(context, uri)) {
            ExifInterface exif = new ExifInterface(stream);
            int orientation =
                    exif.getAttributeInt(
                            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            switch (orientation) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                    transform.setScale(-1, 1);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    transform.setRotate(180);
                    break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                    transform.setScale(1, -1);
                    break;
                case ExifInterface.ORIENTATION_TRANSPOSE:
                    transform.setRotate(90);
                    transform.postScale(-1, 1);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_90:
                    transform.setRotate(90);
                    break;
                case ExifInterface.ORIENTATION_TRANSVERSE:
                    transform.setRotate(270);
                    transform.postScale(-1, 1);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    transform.setRotate(270);
                    break;
                default:
                    break;
            }
        } catch (IOException ignored) {
            // Một số định dạng ảnh không có dữ liệu EXIF.
        }
        return transform;
    }
}
