package com.example.petstore.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class PetVision implements AutoCloseable {

    static final int DETAIL_DIMENSION = 384;
    private static final int DETECTOR_SIZE = 416;
    private static final int DETAIL_SIZE = 224;
    private static final float DETECTION_THRESHOLD = .36f;
    private static final int[] STRIDES = {8, 16, 32};
    private static final float[] IMAGENET_MEAN = {.485f, .456f, .406f};
    private static final float[] IMAGENET_STD = {.229f, .224f, .225f};
    private final OrtEnvironment environment;
    private final OrtSession detector;
    private final OrtSession detailEncoder;

    PetVision(Context context, OrtEnvironment environment) throws IOException, OrtException {
        this.environment = environment;
        detector = PetBreedClassifier.openEncoder(context, environment, "breed_pet_detector.onnx");
        try {
            detailEncoder =
                    PetBreedClassifier.openEncoder(
                            context, environment, "breed_detail_encoder.onnx");
        } catch (IOException | OrtException | RuntimeException failure) {
            detector.close();
            throw failure;
        }
    }

    Detection detect(Bitmap image) throws OrtException {
        Bitmap input = fit(image, DETECTOR_SIZE, Color.rgb(114, 114, 114), false);
        float[][] outputs;
        try {
            outputs =
                    run(
                            detector,
                            pixels(input, null, null, true),
                            DETECTOR_SIZE,
                            "images",
                            "output");
        } finally {
            input.recycle();
        }
        float scale = DETECTOR_SIZE / (float) Math.max(image.getWidth(), image.getHeight());
        List<Detection> detections = new ArrayList<>();
        Detection best = null;
        int offset = 0;
        for (int stride : STRIDES) {
            int grid = DETECTOR_SIZE / stride;
            for (int y = 0; y < grid; y++) {
                for (int x = 0; x < grid; x++) {
                    float[] row = outputs[offset++];
                    boolean dog = row[21] >= row[20];
                    float score = row[4] * row[dog ? 21 : 20];
                    if (score < DETECTION_THRESHOLD) {
                        continue;
                    }
                    float cx = (row[0] + x) * stride / scale;
                    float cy = (row[1] + y) * stride / scale;
                    float width = (float) Math.exp(row[2]) * stride / scale;
                    float height = (float) Math.exp(row[3]) * stride / scale;
                    Rect bounds =
                            new Rect(
                                    Math.max(0, (int) Math.floor(cx - .61f * width)),
                                    Math.max(0, (int) Math.floor(cy - .61f * height)),
                                    Math.min(image.getWidth(), (int) Math.ceil(cx + .61f * width)),
                                    Math.min(
                                            image.getHeight(),
                                            (int) Math.ceil(cy + .61f * height)));
                    if (bounds.width() < 20 || bounds.height() < 20) {
                        continue;
                    }
                    Detection candidate =
                            new Detection(bounds, dog ? BreedCatalog.DOG : BreedCatalog.CAT, score);
                    detections.add(candidate);
                    if (best == null || score > best.score) {
                        best = candidate;
                    }
                }
            }
        }
        if (best == null) {
            return null;
        }
        for (Detection candidate : detections) {
            if (candidate.score >= .55f
                    && candidate.score >= .7f * best.score
                    && area(candidate.bounds) >= .35f * area(best.bounds)
                    && intersectionOverUnion(candidate.bounds, best.bounds) < .22f) {
                best.multiple = true;
                break;
            }
        }
        return best;
    }

    float[][] encode(Bitmap image, Detection detection) throws OrtException {
        Bitmap crop = image;
        if (detection != null) {
            Rect region = detection.bounds;
            crop =
                    Bitmap.createBitmap(
                            image, region.left, region.top, region.width(), region.height());
        }
        Bitmap input = fit(crop, DETAIL_SIZE, Color.rgb(123, 116, 104), true);
        try {
            float[][] tokens =
                    run(
                            detailEncoder,
                            pixels(input, IMAGENET_MEAN, IMAGENET_STD, false),
                            DETAIL_SIZE,
                            "pixel_values",
                            "last_hidden_state");
            if (tokens.length < 2 || tokens[0].length != DETAIL_DIMENSION) {
                throw new IllegalStateException("Unexpected DINOv2 output");
            }
            float[] pooled = new float[DETAIL_DIMENSION];
            for (int row = 1; row < tokens.length; row++) {
                for (int column = 0; column < pooled.length; column++) {
                    pooled[column] += tokens[row][column];
                }
            }
            return new float[][] {
                BreedRanker.unitVector(tokens[0]), BreedRanker.unitVector(pooled)
            };
        } finally {
            input.recycle();
            if (crop != image) {
                crop.recycle();
            }
        }
    }

    private float[][] run(
            OrtSession session, FloatBuffer data, int size, String inputName, String outputName)
            throws OrtException {
        try (OnnxTensor input =
                        OnnxTensor.createTensor(environment, data, new long[] {1, 3, size, size});
                OrtSession.Result result =
                        session.run(
                                Collections.singletonMap(inputName, input),
                                Collections.singleton(outputName))) {
            return ((float[][][]) result.get(0).getValue())[0];
        }
    }

    private static Bitmap fit(Bitmap source, int size, int background, boolean center) {
        Bitmap canvas = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas target = new Canvas(canvas);
        target.drawColor(background);
        float ratio = size / (float) Math.max(source.getWidth(), source.getHeight());
        int width = Math.max(1, (int) (source.getWidth() * ratio));
        int height = Math.max(1, (int) (source.getHeight() * ratio));
        int x = center ? (size - width) / 2 : 0;
        int y = center ? (size - height) / 2 : 0;
        target.drawBitmap(
                source,
                null,
                new RectF(x, y, x + width, y + height),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        return canvas;
    }

    static FloatBuffer pixels(Bitmap image, float[] mean, float[] std, boolean bgr) {
        int[] colors = new int[image.getWidth() * image.getHeight()];
        image.getPixels(colors, 0, image.getWidth(), 0, 0, image.getWidth(), image.getHeight());
        FloatBuffer data =
                ByteBuffer.allocateDirect(colors.length * 3 * Float.BYTES)
                        .order(ByteOrder.nativeOrder())
                        .asFloatBuffer();
        for (int channel = 0; channel < 3; channel++) {
            int shift = (bgr ? channel : 2 - channel) * 8;
            for (int color : colors) {
                float value = (color >>> shift) & 255;
                data.put(mean == null ? value : (value / 255f - mean[channel]) / std[channel]);
            }
        }
        data.rewind();
        return data;
    }

    private static int area(Rect rect) {
        return rect.width() * rect.height();
    }

    private static float intersectionOverUnion(Rect first, Rect second) {
        int width =
                Math.max(
                        0, Math.min(first.right, second.right) - Math.max(first.left, second.left));
        int height =
                Math.max(
                        0, Math.min(first.bottom, second.bottom) - Math.max(first.top, second.top));
        int intersection = width * height;
        return (float) intersection / (area(first) + area(second) - intersection);
    }

    @Override
    public void close() throws OrtException {
        try {
            detailEncoder.close();
        } finally {
            detector.close();
        }
    }

    static final class Detection {

        final Rect bounds;
        final int species;
        final float score;

        boolean multiple;

        Detection(Rect bounds, int species, float score) {
            this.bounds = bounds;
            this.species = species;
            this.score = score;
        }
    }
}
