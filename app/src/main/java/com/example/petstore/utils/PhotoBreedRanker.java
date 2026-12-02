package com.example.petstore.utils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class PhotoBreedRanker {

    private static final int MIN_REFERENCES = 4;
    private static final int RESULTS = 5;
    private final int dimensions;
    private final float[] weights = new float[3];
    private final float[][] classifierWeights;
    private final float[] bias;
    private final float[] referenceScale;
    private final byte[] references;
    private final int[] referenceOffsets;
    private final int[] referenceCounts;
    private final float legacyWeight, neighborWeight, neighborFloor, linearWeight;
    private final float[] confidenceMargins;
    private final float confidenceSupport;
    final float strongDetection;

    PhotoBreedRanker(String description, byte[] data, int count, int expectedDimensions)
            throws IOException {
        try {
            JSONObject config = new JSONObject(description);
            dimensions = config.getInt("dimensions");
            if (config.getInt("version") != 1 || dimensions != expectedDimensions) {
                throw new IOException("Unexpected breed ranker shape");
            }
            JSONArray proportion = config.getJSONArray("weights");
            for (int index = 0; index < weights.length; index++) {
                weights[index] = (float) proportion.getDouble(index);
            }
            JSONArray perBreed = config.getJSONArray("samples_per_breed");
            if (perBreed.length() != count) {
                throw new IOException("Photo samples and breed catalog differ");
            }
            referenceOffsets = new int[count];
            referenceCounts = new int[count];
            int total = 0;
            for (int index = 0; index < count; index++) {
                referenceCounts[index] = perBreed.getInt(index);
                if (referenceCounts[index] < 0) {
                    throw new IOException("Negative sample count");
                }
                referenceOffsets[index] = total;
                total = Math.addExact(total, referenceCounts[index]);
            }
            legacyWeight = (float) config.getDouble("legacy_weight");
            neighborWeight = (float) config.getDouble("neighbor_weight");
            neighborFloor = (float) config.getDouble("neighbor_floor");
            linearWeight = (float) config.getDouble("linear_weight");
            JSONArray confidence = config.getJSONArray("confidence_margin");
            confidenceMargins =
                    new float[] {(float) confidence.getDouble(0), (float) confidence.getDouble(1)};
            confidenceSupport = (float) config.getDouble("confidence_support");
            strongDetection = (float) config.getDouble("strong_detection");
            long size =
                    ((long) count * dimensions + count + total) * Float.BYTES
                            + (long) total * dimensions;
            if (size != data.length) {
                throw new IOException("Incomplete breed photo profiles");
            }
            ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            classifierWeights = new float[count][dimensions];
            for (float[] row : classifierWeights) {
                for (int index = 0; index < dimensions; index++) {
                    row[index] = buffer.getFloat();
                }
            }
            bias = new float[count];
            for (int index = 0; index < count; index++) {
                bias[index] = buffer.getFloat();
            }
            referenceScale = new float[total];
            for (int index = 0; index < total; index++) {
                referenceScale[index] = buffer.getFloat();
            }
            references = new byte[total * dimensions];
            buffer.get(references);
        } catch (JSONException | ArithmeticException failure) {
            throw new IOException("Invalid breed ranker profile", failure);
        }
    }

    List<Candidate> rank(List<BreedRanker.Score> baseline, float[][] detail, float[] clip) {
        float[] feature = new float[dimensions];
        int featureOffset = 0;
        for (int group = 0; group < 3; group++) {
            float[] vector = group < 2 ? detail[group] : clip;
            for (float value : vector) {
                feature[featureOffset++] = value * weights[group];
            }
        }
        List<Candidate> candidates = new ArrayList<>();
        Candidate nameMatch = null;
        float bestName = Float.NEGATIVE_INFINITY;
        for (BreedRanker.Score baselineScore : baseline) {
            int index = baselineScore.index;
            float support = nearest(feature, index);
            float floor =
                    referenceCounts[index] >= MIN_REFERENCES
                            ? neighborFloor
                            : Math.max(.71f, neighborFloor);
            float visual = neighborWeight * Math.max(0, support - floor);
            float learned =
                    linearWeight
                            * Math.max(
                                    0,
                                    BreedRanker.dot(feature, classifierWeights[index])
                                            + bias[index]);
            Candidate candidate =
                    new Candidate(
                            index,
                            legacyWeight * baselineScore.value + visual + learned,
                            support,
                            referenceCounts[index]);
            candidates.add(candidate);
            if (baselineScore.text > bestName
                    || (baselineScore.text == bestName
                            && nameMatch != null
                            && index < nameMatch.index)) {
                bestName = baselineScore.text;
                nameMatch = candidate;
            }
        }
        candidates.sort(
                Comparator.comparingDouble((Candidate item) -> item.score)
                        .reversed()
                        .thenComparingInt(item -> item.index));
        List<Candidate> top =
                new ArrayList<>(candidates.subList(0, Math.min(RESULTS, candidates.size())));
        if (top.size() == RESULTS
                && nameMatch != null
                && nameMatch.references < MIN_REFERENCES
                && !top.contains(nameMatch)) {
            top.set(RESULTS - 1, nameMatch);
        }
        return top;
    }

    boolean confident(List<Candidate> results, int species) {
        if (results.size() < 2) {
            return false;
        }
        Candidate best = results.get(0);
        return best.references >= MIN_REFERENCES
                && best.support >= confidenceSupport
                && best.score - results.get(1).score >= confidenceMargins[species];
    }

    private float nearest(float[] query, int breed) {
        int count = referenceCounts[breed];
        if (count == 0) {
            return 0;
        }
        float first = Float.NEGATIVE_INFINITY;
        float second = first;
        float third = first;
        for (int row = referenceOffsets[breed]; row < referenceOffsets[breed] + count; row++) {
            float sum = 0;
            int start = row * dimensions;
            for (int index = 0; index < dimensions; index++) {
                sum += query[index] * references[start + index];
            }
            float score = sum * referenceScale[row];
            if (score >= first) {
                third = second;
                second = first;
                first = score;
            } else if (score >= second) {
                third = second;
                second = score;
            } else if (score > third) {
                third = score;
            }
        }
        float average;
        if (count == 1) {
            average = first;
        } else if (count == 2) {
            average = (first + second) / 2f;
        } else {
            average = (first + second + third) / 3f;
        }
        return .45f * first + .55f * average;
    }

    static final class Candidate {

        final int index, references;
        final float score, support;

        Candidate(int index, float score, float support, int references) {
            this.index = index;
            this.score = score;
            this.support = support;
            this.references = references;
        }
    }
}
