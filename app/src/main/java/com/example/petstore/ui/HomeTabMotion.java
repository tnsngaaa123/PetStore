package com.example.petstore.ui;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.os.Build;
import android.provider.Settings;
import android.view.Menu;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.util.ArrayList;

public final class HomeTabMotion {

    private static final float ACTIVE_SCALE = 1.12f;
    private final BottomNavigationView navigation;
    private AnimatorSet running;

    public HomeTabMotion(BottomNavigationView navigation) {
        this.navigation = navigation;
    }

    public void select(int selectedId, boolean tapped) {
        if (running != null) {
            running.cancel();
            running = null;
        }
        boolean animate = tapped && motionEnabled();
        ArrayList<Animator> icons = new ArrayList<>();
        Menu menu = navigation.getMenu();
        for (int i = 0; i < menu.size(); i++) {
            int id = menu.getItem(i).getItemId();
            View tab = navigation.findViewById(id);
            if (tab == null) {
                continue;
            }
            View icon =
                    tab.findViewById(
                            com.google.android.material.R.id.navigation_bar_item_icon_view);
            if (icon == null) {
                continue;
            }
            float scale = id == selectedId ? ACTIVE_SCALE : 1f;
            if (animate) {
                icons.add(
                        ObjectAnimator.ofPropertyValuesHolder(
                                icon,
                                PropertyValuesHolder.ofFloat(View.SCALE_X, icon.getScaleX(), scale),
                                PropertyValuesHolder.ofFloat(
                                        View.SCALE_Y, icon.getScaleY(), scale)));
            } else {
                icon.setScaleX(scale);
                icon.setScaleY(scale);
            }
        }
        if (!icons.isEmpty()) {
            running = new AnimatorSet();
            running.playTogether(icons);
            running.setDuration(220);
            running.setInterpolator(new DecelerateInterpolator());
            running.start();
        }
    }

    private boolean motionEnabled() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return ValueAnimator.areAnimatorsEnabled();
        }
        return Settings.Global.getFloat(
                        navigation.getContext().getContentResolver(),
                        Settings.Global.ANIMATOR_DURATION_SCALE,
                        1f)
                > 0f;
    }
}
