package com.example.petstore.ui;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.view.ContextThemeWrapper;

import com.example.petstore.MainActivity;
import com.example.petstore.R;
import com.example.petstore.utils.DialogActions;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class AccountUiTest {

    @Before
    public void prepareSignedOutAccount() {
        Context context = RuntimeEnvironment.getApplication();
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                    context,
                    new FirebaseOptions.Builder()
                            .setProjectId("demo-petstore")
                            .setApplicationId("1:1234567890:android:test")
                            .setApiKey("emulator-only-key")
                            .build());
        }
        FirebaseAuth.getInstance().signOut();
        context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("isFirstTime", false)
                .commit();
    }

    @Test
    public void returningToLoginAfterLogoutDoesNotCrash() {
        try (var screen = Robolectric.buildActivity(MainActivity.class).setup()) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertNotNull(screen.get().findViewById(R.id.btnLogin));
        }
    }

    @Test
    public void logoutConfirmationCanBeShownAndConfirmed() {
        try (var screen = Robolectric.buildActivity(AppCompatActivity.class).create()) {
            screen.get().setTheme(R.style.Theme_PetStore);
            final boolean[] confirmed = {false};
            AlertDialog dialog =
                    DialogActions.showDanger(
                            new MaterialAlertDialogBuilder(screen.get())
                                    .setTitle("Đăng xuất khỏi PetStore?")
                                    .setMessage("Bạn có thể đăng nhập lại để tiếp tục.")
                                    .setNegativeButton("Ở lại", null)
                                    .setPositiveButton(
                                            "Đăng xuất", (which, action) -> confirmed[0] = true));
            assertTrue(dialog.isShowing());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertTrue(confirmed[0]);
        }
    }

    private Context themed(boolean night, float scale) {
        Context app = RuntimeEnvironment.getApplication();
        Configuration config = new Configuration(app.getResources().getConfiguration());
        config.uiMode =
                (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | (night
                                ? Configuration.UI_MODE_NIGHT_YES
                                : Configuration.UI_MODE_NIGHT_NO);
        config.fontScale = scale;
        return new ContextThemeWrapper(
                app.createConfigurationContext(config), R.style.Theme_PetStore);
    }

    private View layout(int resource, boolean night, float scale) {
        Context context = themed(night, scale);
        View root = LayoutInflater.from(context).inflate(resource, null);
        float density = context.getResources().getDisplayMetrics().density;
        int width = Math.round(360 * density), height = Math.round(640 * density);
        root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        return root;
    }

    private void checkGenderFields(boolean night, float scale) {
        View root = layout(R.layout.fragment_register, night, scale);
        TextView age = root.findViewById(R.id.edtAgeReg),
                gender = root.findViewById(R.id.edtGenderReg);
        View ageField = (View) age.getParent().getParent(),
                genderField = (View) gender.getParent().getParent();
        assertEquals(ageField.getWidth(), genderField.getWidth());
        assertEquals(age.getHeight(), gender.getHeight());
        int[] a = new int[2], g = new int[2];
        age.getLocationOnScreen(a);
        gender.getLocationOnScreen(g);
        assertTrue(
                "Age and gender baselines should align",
                Math.abs(a[1] + age.getBaseline() - g[1] - gender.getBaseline()) <= 1);
        assertEquals(age.getPaddingStart(), gender.getPaddingStart());
    }

    @Test
    public void genderAndAgeAlignInLightTheme() {
        checkGenderFields(false, 1f);
    }

    @Test
    public void genderAndAgeAlignInDarkThemeWithLargerFont() {
        checkGenderFields(true, 1.3f);
    }

    @Test
    public void registrationLinkIsCenteredWhenItWraps() {
        View root = layout(R.layout.fragment_login, false, 1.3f);
        TextView link = root.findViewById(R.id.tvGoToRegister);
        assertEquals(
                Gravity.CENTER_HORIZONTAL, link.getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK);
        assertEquals(View.TEXT_ALIGNMENT_CENTER, link.getTextAlignment());
        assertEquals(
                ((View) link.getParent()).getWidth()
                        - ((View) link.getParent()).getPaddingLeft()
                        - ((View) link.getParent()).getPaddingRight(),
                link.getWidth());
    }

    @Test
    public void notificationPreferenceHasTheSameFontAsOtherAccountActions() {
        for (boolean night : new boolean[] {false, true}) {
            View root = layout(R.layout.fragment_profile, night, 1f);
            TextView action = root.findViewById(R.id.btnOrderHistory),
                    preference = root.findViewById(R.id.switchNotification);
            assertEquals(action.getTextSize(), preference.getTextSize(), 0f);
            assertEquals(action.getTypeface(), preference.getTypeface());
        }
    }

    private Bitmap drawLauncher(int resource, boolean night) {
        Drawable drawable = themed(night, 1f).getDrawable(resource);
        Bitmap image = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
        drawable.setBounds(0, 0, image.getWidth(), image.getHeight());
        drawable.draw(new Canvas(image));
        return image;
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void launcherPawAndLightBackgroundMatchPixelForPixelInNightMode() {
        for (int id : new int[] {R.mipmap.ic_launcher, R.mipmap.ic_launcher_round}) {
            Bitmap light = drawLauncher(id, false);
            assertTrue(light.sameAs(drawLauncher(id, true)));
            int orange = 0, peach = 0;
            for (int y = 0; y < light.getHeight(); y++) {
                for (int x = 0; x < light.getWidth(); x++) {
                    int pixel = light.getPixel(x, y);
                    if (pixel == 0xFFFF8A1F) {
                        orange++;
                    }
                    if (pixel == 0xFFFFDCBA) {
                        peach++;
                    }
                }
            }
            assertTrue("Orange paw is visible", orange > 100);
            assertTrue("Light peach background is visible", peach > 100);
        }
    }

    @Test
    public void bothProfilesKeepFilledLogoutAtTheEndOfTheirScrollableContent() {
        for (boolean night : new boolean[] {false, true}) {
            checkScrollableLogout(R.layout.fragment_profile, R.id.btnLogout, night);
            checkScrollableLogout(R.layout.fragment_admin_profile, R.id.btnAdminLogout, night);
        }
    }

    private void checkScrollableLogout(int layoutId, int buttonId, boolean night) {
        LinearLayout root = (LinearLayout) layout(layoutId, night, 1.3f);
        float density = root.getResources().getDisplayMetrics().density;
        int shortHeight = Math.round(300 * density);
        root.measure(
                View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(shortHeight, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, root.getMeasuredWidth(), shortHeight);
        MaterialButton button = root.findViewById(buttonId);
        LinearLayout content = (LinearLayout) button.getParent();
        ScrollView scroller = root.findViewById(R.id.profileScroll);
        assertSame(scroller, content.getParent());
        assertSame(button, content.getChildAt(content.getChildCount() - 1));
        assertEquals(0xFFE82020, button.getBackgroundTintList().getDefaultColor());
        assertEquals(Color.WHITE, button.getCurrentTextColor());
        assertEquals(Color.WHITE, button.getIconTint().getDefaultColor());
        assertTrue(button.getHeight() >= Math.round(48 * density));
        android.graphics.Rect bounds = new android.graphics.Rect();
        button.getDrawingRect(bounds);
        root.offsetDescendantRectToMyCoords(button, bounds);
        assertTrue("Logout starts below the visible area", bounds.top >= scroller.getBottom());
        scroller.scrollTo(0, content.getHeight());
        assertTrue(scroller.getScrollY() > 0);
        button.getDrawingRect(bounds);
        root.offsetDescendantRectToMyCoords(button, bounds);
        assertTrue(bounds.top >= scroller.getTop());
        assertTrue(bounds.bottom <= scroller.getBottom());
        assertTrue(bounds.bottom >= scroller.getBottom() - Math.round(20 * density));
    }
}
