package com.example.petstore.ui;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;

import androidx.appcompat.view.ContextThemeWrapper;

import com.example.petstore.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class BranchDirectionsTest {

    private static class DirectionsContext extends ContextThemeWrapper {

        final List<Intent> attempts = new ArrayList<>();

        final int unavailableApps;

        DirectionsContext(int unavailableApps) {
            super(RuntimeEnvironment.getApplication(), R.style.Theme_PetStore);
            this.unavailableApps = unavailableApps;
        }

        @Override
        public void startActivity(Intent intent) {
            attempts.add(intent);
            if (attempts.size() <= unavailableApps) {
                throw new ActivityNotFoundException("Fixture has no handler");
            }
        }
    }

    private void openDirections(DirectionsContext context) {
        Branch branch =
                new Branch(
                        "Chi nhánh Quận 1",
                        "Quận 1",
                        "0901234567",
                        "Hồ Chí Minh",
                        "Quận 1",
                        10.7769,
                        106.7009);
        BranchAdapter adapter =
                new BranchAdapter(context, Collections.singletonList(branch), selected -> {});
        BranchAdapter.BranchViewHolder holder =
                adapter.onCreateViewHolder(new LinearLayout(context), 0);
        adapter.onBindViewHolder(holder, 0);
        holder.itemView.findViewById(R.id.btnDirection).performClick();
    }

    @Test
    public void directionsUseGoogleMapsWhenAvailable() {
        DirectionsContext context = new DirectionsContext(0);
        openDirections(context);
        assertEquals(1, context.attempts.size());
        assertEquals("com.google.android.apps.maps", context.attempts.get(0).getPackage());
    }

    @Test
    public void directionsFallBackToBrowserWhenMapsIsUnavailable() {
        DirectionsContext context = new DirectionsContext(1);
        openDirections(context);
        assertEquals(2, context.attempts.size());
        assertTrue(
                context.attempts
                        .get(1)
                        .getDataString()
                        .startsWith("https://www.google.com/maps/dir/"));
    }

    @Test
    public void missingMapsAndBrowserShowAMessageWithoutCrashing() {
        DirectionsContext context = new DirectionsContext(2);
        openDirections(context);
        assertEquals(2, context.attempts.size());
        assertEquals(
                context.getString(R.string.map_unavailable), ShadowToast.getTextOfLatestToast());
    }
}
