package com.example.petstore.utils;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PetBreedClassifier implements AutoCloseable {

    private static final int IMAGE_SIZE = 224;
    private static final int MAX_SUGGESTIONS = 5;
    private static final float[] MEAN = {0.48145466f, 0.4578275f, 0.40821073f};
    private static final float[] STD = {0.26862954f, 0.26130258f, 0.27577711f};
    private final BreedCatalog catalog;
    private final OrtEnvironment environment;
    private final OrtSession encoder;
    private final PetVision vision;
    private final PhotoBreedRanker photoRanker;
    private final int[] speciesByBreed;
    private final int[] referencePhotos;
    private final float[][] coarse;
    private final float[][] text;
    private final float[][] references;
    private final float[] textOffsets;
    private final float[] referenceBias;

    public PetBreedClassifier(Context context) throws IOException, OrtException {
        catalog = BreedCatalog.load(context);
        int count = catalog.breeds.size();
        int dimension = catalog.dimension;
        byte[] data = BreedCatalog.readAsset(context, "breed_profiles.bin");
        long expected = ((catalog.coarseRows + 2L * count) * dimension + 2L * count) * Float.BYTES;
        if (count < MAX_SUGGESTIONS
                || dimension != 512
                || catalog.coarseRows < 3
                || data.length != expected) {
            throw new IOException("Breed catalog and profiles do not match");
        }
        FloatBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
        coarse = new float[catalog.coarseRows][dimension];
        for (float[] vector : coarse) {
            buffer.get(vector);
        }
        text = new float[count][dimension];
        for (float[] vector : text) {
            buffer.get(vector);
        }
        references = new float[count][];
        speciesByBreed = new int[count];
        referencePhotos = new int[count];
        for (int index = 0; index < count; index++) {
            BreedCatalog.Breed breed = catalog.breeds.get(index);
            speciesByBreed[index] = breed.species;
            referencePhotos[index] = breed.referencePhotos;
            if (breed.referencePhotos > 0) {
                references[index] = new float[dimension];
                buffer.get(references[index]);
            } else {
                buffer.position(buffer.position() + dimension);
            }
        }
        textOffsets = new float[count];
        referenceBias = new float[count];
        buffer.get(textOffsets);
        buffer.get(referenceBias);
        String rankerConfig =
                new String(
                        BreedCatalog.readAsset(context, "breed_detail.json"),
                        StandardCharsets.UTF_8);
        photoRanker =
                new PhotoBreedRanker(
                        rankerConfig,
                        BreedCatalog.readAsset(context, "breed_detail.bin"),
                        count,
                        dimension + 2 * PetVision.DETAIL_DIMENSION);
        environment = OrtEnvironment.getEnvironment();
        encoder = openEncoder(context, environment, "breed_vision.onnx");
        try {
            vision = new PetVision(context, environment);
        } catch (IOException | OrtException | RuntimeException failure) {
            encoder.close();
            throw failure;
        }
    }

    public Result classify(Bitmap bitmap) throws OrtException {
        PetVision.Detection animal = vision.detect(bitmap);
        if (animal != null && animal.multiple) {
            return new Result(Collections.emptyList(), false, true);
        }
        FloatBuffer pixels = toPixels(bitmap);
        float[] embedding;
        try (OnnxTensor input =
                        OnnxTensor.createTensor(
                                environment, pixels, new long[] {1, 3, IMAGE_SIZE, IMAGE_SIZE});
                OrtSession.Result output =
                        encoder.run(
                                Collections.singletonMap("pixel_values", input),
                                Collections.singleton("image_embeds"))) {
            float[][] values = (float[][]) output.get(0).getValue();
            if (values.length != 1 || values[0].length != catalog.dimension) {
                throw new IllegalStateException("Unexpected breed embedding shape");
            }
            embedding = BreedRanker.unitVector(values[0]);
        }
        int species = BreedRanker.petSpecies(embedding, coarse, catalog.petMargin);
        if (animal != null && (species < 0 || animal.score >= photoRanker.strongDetection)) {
            species = animal.species;
        }
        if (species < 0) {
            return new Result(Collections.emptyList(), false, false);
        }
        List<BreedRanker.Score> baseline =
                BreedRanker.rank(
                        embedding,
                        species,
                        speciesByBreed,
                        text,
                        references,
                        referencePhotos,
                        textOffsets,
                        referenceBias,
                        catalog.referenceWeight,
                        catalog.referenceFloor,
                        catalog.sparseWeight,
                        catalog.sparseFloor);
        List<PhotoBreedRanker.Candidate> scores =
                photoRanker.rank(baseline, vision.encode(bitmap, animal), embedding);
        List<Prediction> suggestions = new ArrayList<>();
        for (PhotoBreedRanker.Candidate score : scores) {
            BreedCatalog.Breed breed = catalog.breeds.get(score.index);
            suggestions.add(new Prediction(breed.label, score.references));
        }
        return new Result(
                Collections.unmodifiableList(suggestions),
                photoRanker.confident(scores, species),
                false);
    }

    static OrtSession openEncoder(Context context, OrtEnvironment environment, String name)
            throws IOException, OrtException {
        try (AssetFileDescriptor asset = context.getAssets().openFd(name);
                FileInputStream input = asset.createInputStream();
                OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(2);
            options.setInterOpNumThreads(1);
            ByteBuffer model =
                    input.getChannel()
                            .map(
                                    FileChannel.MapMode.READ_ONLY,
                                    asset.getStartOffset(),
                                    asset.getLength());
            return environment.createSession(model, options);
        }
    }

    private static FloatBuffer toPixels(Bitmap bitmap) {
        int side = Math.min(bitmap.getWidth(), bitmap.getHeight());
        Bitmap square =
                Bitmap.createBitmap(
                        bitmap,
                        (bitmap.getWidth() - side) / 2,
                        (bitmap.getHeight() - side) / 2,
                        side,
                        side);
        Bitmap scaled = square;
        try {
            scaled = Bitmap.createScaledBitmap(square, IMAGE_SIZE, IMAGE_SIZE, true);
            return PetVision.pixels(scaled, MEAN, STD, false);
        } finally {
            if (scaled != square) {
                scaled.recycle();
            }
            if (square != bitmap) {
                square.recycle();
            }
        }
    }

    @Override
    public void close() throws OrtException {
        try {
            vision.close();
        } finally {
            encoder.close();
        }
    }

    public static final class Result {

        public final List<Prediction> suggestions;
        public final boolean highConfidence;
        public final boolean multiplePets;

        private Result(List<Prediction> suggestions, boolean highConfidence, boolean multiplePets) {
            this.suggestions = suggestions;
            this.highConfidence = highConfidence;
            this.multiplePets = multiplePets;
        }
    }

    public static final class Prediction {

        public final String label;
        public final int referencePhotos;

        private Prediction(String label, int referencePhotos) {
            this.label = label;
            this.referencePhotos = referencePhotos;
        }
    }
}
