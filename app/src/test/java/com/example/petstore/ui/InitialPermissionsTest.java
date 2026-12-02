package com.example.petstore.ui;

import static org.junit.Assert.*;

import android.Manifest;
import android.app.Application;
import android.content.Context;

import com.example.petstore.utils.InitialPermissions;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class InitialPermissionsTest {

    private Context context;

    @Before
    public void prepare() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("initial_permissions", 0).edit().clear().commit();
        context.getSharedPreferences("AppPrefs", 0).edit().clear().commit();
    }

    @Test
    public void initialRequestRunsOnlyOnce() {
        assertTrue(InitialPermissions.shouldRequest(context));
        InitialPermissions.remember(context);
        assertFalse(InitialPermissions.shouldRequest(context));
    }

    @Test
    public void upgradingAnExistingInstallDoesNotTriggerTheFirstRunPrompt() {
        context.getSharedPreferences("AppPrefs", 0)
                .edit()
                .putBoolean("isFirstTime", false)
                .commit();
        assertFalse(InitialPermissions.shouldRequest(context));
    }

    @Test
    public void approximateLocationIsEnoughWithoutRequestingPrecisionAgain() {
        Shadows.shadowOf((Application) context)
                .grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION);
        assertEquals(0, InitialPermissions.missing(context).length);
    }

    @Test
    public void notificationPermissionIsIncludedOnlyOnAndroid13AndLater() {
        assertEquals(2, InitialPermissions.runtimePermissions(32).length);
        assertTrue(
                java.util.Arrays.asList(InitialPermissions.runtimePermissions(33))
                        .contains(Manifest.permission.POST_NOTIFICATIONS));
    }
}
