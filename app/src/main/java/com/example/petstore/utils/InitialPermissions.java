package com.example.petstore.utils;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;

public final class InitialPermissions {

    private InitialPermissions() {}

    public static String[] runtimePermissions(int sdk) {
        return sdk >= 33
                ? new String[] {
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.POST_NOTIFICATIONS
                }
                : new String[] {
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION
                };
    }

    public static boolean shouldRequest(Context context) {
        if (context.getSharedPreferences("initial_permissions", Context.MODE_PRIVATE)
                .getBoolean("requested", false)) {
            return false;
        }
        return context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE)
                .getBoolean("isFirstTime", true);
    }

    public static void remember(Context context) {
        context.getSharedPreferences("initial_permissions", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("requested", true)
                .apply();
    }

    public static String[] missing(Context context) {
        ArrayList<String> missing = new ArrayList<>();
        boolean location =
                ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.ACCESS_COARSE_LOCATION)
                                == PackageManager.PERMISSION_GRANTED
                        || ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.ACCESS_FINE_LOCATION)
                                == PackageManager.PERMISSION_GRANTED;
        for (String permission : runtimePermissions(Build.VERSION.SDK_INT)) {
            if (location && !Manifest.permission.POST_NOTIFICATIONS.equals(permission)) {
                continue;
            }
            if (ContextCompat.checkSelfPermission(context, permission)
                    != PackageManager.PERMISSION_GRANTED) {
                missing.add(permission);
            }
        }
        return missing.toArray(new String[0]);
    }
}
