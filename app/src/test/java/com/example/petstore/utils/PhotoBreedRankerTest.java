package com.example.petstore.utils;

import static org.junit.Assert.assertEquals;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class PhotoBreedRankerTest {

    @Test
    public void rankingPreservesScoresForOneTwoThreeAndNoReferencePhotos() throws Exception {
        String config =
                "{\"version\":1,\"dimensions\":3,\"weights\":[1,1,1],"
                        + "\"samples_per_breed\":[1,2,3,0],\"legacy_weight\":0,\"neighbor_weight\":1,"
                        + "\"neighbor_floor\":0,\"linear_weight\":0,\"confidence_margin\":[0,0],"
                        + "\"confidence_support\":0,\"strong_detection\":0}";
        ByteBuffer data = ByteBuffer.allocate(106).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 16; i++) {
            data.putFloat(0);
        }
        for (int i = 0; i < 6; i++) {
            data.putFloat(.1f);
        }
        for (int value : new int[] {8, 8, 2, 8, 6, 4}) {
            data.put((byte) value).put((byte) 0).put((byte) 0);
        }
        PhotoBreedRanker ranker = new PhotoBreedRanker(config, data.array(), 4, 3);
        List<BreedRanker.Score> baseline =
                Arrays.asList(
                        new BreedRanker.Score(0, 0, 0),
                        new BreedRanker.Score(1, 0, 0),
                        new BreedRanker.Score(2, 0, 0),
                        new BreedRanker.Score(3, 0, 0));
        List<PhotoBreedRanker.Candidate> result =
                ranker.rank(baseline, new float[][] {{1}, {0}}, new float[] {0});
        float[] expected = {.8f, .635f, .69f, 0f};
        assertEquals(4, result.size());
        for (PhotoBreedRanker.Candidate candidate : result) {
            assertEquals(expected[candidate.index], candidate.support, .00001f);
        }
        assertEquals(0, result.get(0).index);
    }
}
