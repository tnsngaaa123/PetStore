package com.example.petstore.ui;

import static org.junit.Assert.*;

import android.animation.ValueAnimator;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;

import androidx.appcompat.view.ContextThemeWrapper;

import com.example.petstore.HomeActivity;
import com.example.petstore.R;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class HomeNavigationTest {

    private Context themed() {
        return new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_PetStore);
    }

    private BottomNavigationView bar() {
        View root = LayoutInflater.from(themed()).inflate(R.layout.activity_home, null);
        measureRoot(root);
        return root.findViewById(R.id.bottom_navigation);
    }

    private View icon(BottomNavigationView bar, int id) {
        return bar.findViewById(id)
                .findViewById(com.google.android.material.R.id.navigation_bar_item_icon_view);
    }

    private void assertSettled(BottomNavigationView bar, int selected) {
        for (int i = 0; i < bar.getMenu().size(); i++) {
            int id = bar.getMenu().getItem(i).getItemId();
            View icon = icon(bar, id);
            assertEquals(0f, icon.getRotation(), .001f);
            assertEquals(id == selected ? 1.12f : 1f, icon.getScaleX(), .001f);
            assertEquals(icon.getScaleX(), icon.getScaleY(), .001f);
        }
    }

    private void advanceFrames(int count) {
        for (int frame = 0; frame < count; frame++) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS);
        }
    }

    private void measureRoot(View root) {
        float density = root.getResources().getDisplayMetrics().density;
        int width = Math.round(360 * density), height = Math.round(640 * density);
        root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }

    @Test
    public void selectingTabsShiftsTheirWidthAndShowsOnlyTheSelectedLabel() {
        BottomNavigationView bar = bar();
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        assertTrue(ValueAnimator.areAnimatorsEnabled());
        HomeTabMotion motion = new HomeTabMotion(bar);
        motion.select(R.id.nav_store, false);
        assertSettled(bar, R.id.nav_store);
        int previousWidth = bar.findViewById(R.id.nav_store).getWidth();
        bar.setOnItemSelectedListener(
                item -> {
                    motion.select(item.getItemId(), true);
                    return true;
                });
        bar.setSelectedItemId(R.id.nav_pet_care);
        measureRoot(bar.getRootView());
        advanceFrames(20);
        assertTrue(bar.findViewById(R.id.nav_store).getWidth() < previousWidth);
        assertTrue(
                bar.findViewById(R.id.nav_pet_care).getWidth()
                        > bar.findViewById(R.id.nav_profile).getWidth());
        assertSettled(bar, R.id.nav_pet_care);
        for (int i = 0; i < bar.getMenu().size(); i++) {
            int id = bar.getMenu().getItem(i).getItemId();
            View label =
                    bar.findViewById(id)
                            .findViewById(
                                    com.google.android.material.R.id
                                            .navigation_bar_item_large_label_view);
            assertEquals(
                    id == R.id.nav_pet_care ? View.VISIBLE : View.GONE,
                    ((View) label.getParent()).getVisibility());
        }
        bar.setSelectedItemId(R.id.nav_cart);
        advanceFrames(5);
        bar.setSelectedItemId(R.id.nav_profile);
        advanceFrames(32);
        assertSettled(bar, R.id.nav_profile);
    }

    @Test
    public void allFiveAdminTabsAnimateAndKeepTheLastSelectionInBothThemes() {
        for (boolean night : new boolean[] {false, true}) {
            Context app = RuntimeEnvironment.getApplication();
            android.content.res.Configuration config =
                    new android.content.res.Configuration(app.getResources().getConfiguration());
            config.uiMode =
                    (config.uiMode & ~android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                            | (night
                                    ? android.content.res.Configuration.UI_MODE_NIGHT_YES
                                    : android.content.res.Configuration.UI_MODE_NIGHT_NO);
            Context context =
                    new ContextThemeWrapper(
                            app.createConfigurationContext(config), R.style.Theme_PetStore);
            View root = LayoutInflater.from(context).inflate(R.layout.activity_admin, null);
            root.findViewById(R.id.admin_shell).setVisibility(View.VISIBLE);
            root.findViewById(R.id.admin_checking).setVisibility(View.GONE);
            measureRoot(root);
            BottomNavigationView bar = root.findViewById(R.id.admin_bottom_navigation);
            HomeTabMotion motion = new HomeTabMotion(bar);
            ShadowChoreographer.setPaused(true);
            ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
            bar.setOnItemSelectedListener(
                    item -> {
                        motion.select(item.getItemId(), true);
                        return true;
                    });
            for (int i = 0; i < bar.getMenu().size(); i++) {
                bar.setSelectedItemId(bar.getMenu().getItem(i).getItemId());
                measureRoot(root);
                advanceFrames(4);
            }
            advanceFrames(24);
            assertSettled(bar, R.id.nav_admin_account);
            assertTrue(
                    bar.findViewById(R.id.nav_admin_account).getWidth()
                            > bar.findViewById(R.id.nav_admin_orders).getWidth());
        }
    }

    @Test
    @Config(sdk = 24)
    public void disablingAnimationsOnNougatKeepsSelectionVisibleImmediately() {
        BottomNavigationView bar = bar();
        Settings.Global.putFloat(
                bar.getContext().getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        new HomeTabMotion(bar).select(R.id.nav_cart, true);
        assertSettled(bar, R.id.nav_cart);
    }

    @Test
    public void detailCartReturnsToCheckoutWithAllItemsWhileBuyNowTargetsOne() {
        try (var controller = Robolectric.buildActivity(ProductDetailActivity.class).create()) {
            ProductDetailActivity detail = controller.get();
            assertTrue(detail.findViewById(R.id.btnHeaderCart).hasOnClickListeners());
            detail.openCheckout();
            Intent checkout = Shadows.shadowOf(detail).getNextStartedActivity();
            assertEquals(HomeActivity.class.getName(), checkout.getComponent().getClassName());
            assertTrue(checkout.getBooleanExtra("navigate_to_cart", false));
            assertTrue(checkout.getBooleanExtra("select_all_cart", false));
            assertTrue(detail.isFinishing());
            Intent buy = HomeActivity.checkoutIntent(detail, "bag");
            assertEquals("bag", buy.getStringExtra("select_cart_product"));
            assertFalse(buy.getBooleanExtra("select_all_cart", false));
        }
    }
}
