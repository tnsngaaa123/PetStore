package com.example.petstore.utils;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

public class BreedRankerTest {

    @Test
    public void keepsTheClosestTextProfileAmongTheFirstThreeSuggestions() {
        int[] species = {0, 0, 0, 0, 1};
        float[][] text = {{.8f, .2f}, {.7f, .3f}, {.75f, .25f}, {.9f, .1f}, {.99f, .01f}};
        float[][] references = {{1, 0}, {1, 0}, {1, 0}, null, null};
        int[] photos = {8, 8, 8, 0, 0};
        List<BreedRanker.Score> result =
                BreedRanker.rank(
                        new float[] {1, 0},
                        0,
                        species,
                        text,
                        references,
                        photos,
                        new float[5],
                        new float[5],
                        .5f,
                        .05f,
                        .16f,
                        .67f);
        assertEquals(4, result.size());
        assertEquals(0, result.get(0).index);
        assertEquals(2, result.get(1).index);
        assertEquals(3, result.get(2).index);
    }

    @Test
    public void canDeclineAnImageWithNoCatOrDogMatch() {
        float[][] coarse = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        assertEquals(-1, BreedRanker.petSpecies(new float[] {0, 0, 1}, coarse, 0));
        assertEquals(0, BreedRanker.petSpecies(new float[] {1, 0, 0}, coarse, 0));
        assertEquals(1, BreedRanker.petSpecies(new float[] {0, 1, 0}, coarse, 0));
    }
}
