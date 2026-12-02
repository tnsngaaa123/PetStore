package com.example.petstore.utils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class BreedRanker {

    private BreedRanker() {}

    static float[] unitVector(float[] vector) {
        double squared = 0;
        for (float value : vector) {
            squared += (double) value * value;
        }
        float norm = (float) Math.sqrt(squared);
        if (!Float.isFinite(norm) || norm < 1e-8f) {
            throw new IllegalStateException("Invalid image embedding");
        }
        float[] result = new float[vector.length];
        for (int i = 0; i < vector.length; i++) {
            result[i] = vector[i] / norm;
        }
        return result;
    }

    static int petSpecies(float[] image, float[][] coarse, float petMargin) {
        float dog = dot(image, coarse[0]);
        float cat = dot(image, coarse[1]);
        float other = -1;
        for (int i = 2; i < coarse.length; i++) {
            other = Math.max(other, dot(image, coarse[i]));
        }
        if (Math.max(dog, cat) - other < petMargin) {
            return -1;
        }
        return dog >= cat ? 0 : 1;
    }

    static List<Score> rank(
            float[] image,
            int species,
            int[] speciesByBreed,
            float[][] text,
            float[][] references,
            int[] referencePhotos,
            float[] textOffsets,
            float[] referenceBias,
            float weight,
            float floor,
            float sparseWeight,
            float sparseFloor) {
        List<Score> scores = new ArrayList<>();
        Score bestByText = null;
        for (int i = 0; i < text.length; i++) {
            if (speciesByBreed[i] == species) {
                float byText = dot(image, text[i]) - textOffsets[i];
                float combined = byText;
                if (referencePhotos[i] >= 4) {
                    combined +=
                            weight
                                    * Math.max(
                                            0,
                                            dot(image, references[i]) + referenceBias[i] - floor);
                } else if (referencePhotos[i] > 0) {
                    combined += sparseWeight * Math.max(0, dot(image, references[i]) - sparseFloor);
                }
                Score score = new Score(i, combined, byText);
                scores.add(score);
                if (bestByText == null || byText > bestByText.text) {
                    bestByText = score;
                }
            }
        }
        scores.sort(Comparator.comparingDouble((Score item) -> item.value).reversed());
        int textPosition = scores.indexOf(bestByText);
        if (textPosition >= 3) {
            scores.remove(textPosition);
            scores.add(2, bestByText);
        }
        return scores;
    }

    static float dot(float[] first, float[] second) {
        float value = 0;
        for (int i = 0; i < first.length; i++) {
            value += first[i] * second[i];
        }
        return value;
    }

    static final class Score {

        final int index;
        final float value;
        final float text;

        Score(int index, float value, float text) {
            this.index = index;
            this.value = value;
            this.text = text;
        }
    }
}
