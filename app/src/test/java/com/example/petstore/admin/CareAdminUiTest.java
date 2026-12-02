package com.example.petstore.admin;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.room.PetRecord;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Arrays;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class CareAdminUiTest {

    @Before
    public void signedOutFixture() {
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
    }

    private Context themed(boolean night) {
        Context app = RuntimeEnvironment.getApplication();
        Configuration config = new Configuration(app.getResources().getConfiguration());
        config.uiMode =
                (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | (night
                                ? Configuration.UI_MODE_NIGHT_YES
                                : Configuration.UI_MODE_NIGHT_NO);
        config.fontScale = 1.3f;
        return new ContextThemeWrapper(
                app.createConfigurationContext(config), R.style.Theme_PetStore);
    }

    private PetRecord record(String id, String owner, String status, String date) {
        PetRecord record = new PetRecord();
        record.firestoreId = id;
        record.ownerUid = owner;
        record.petName = id;
        record.petBreed = "Mèo Anh lông ngắn";
        record.petAge = 2;
        record.status = status;
        record.startDate = date;
        record.endDate = date;
        record.branchName = "Chi nhánh Quận 1";
        record.medicalHistory = new String(new char[700]).replace("\0", "Lưu ý sức khỏe ");
        return record;
    }

    @Test
    public void caringAndCompletedDetailsShowCustomerFieldsAndKeepActionsReachable() {
        for (boolean night : new boolean[] {false, true}) {
            for (String status :
                    new String[] {PetRecord.CARING, PetRecord.COMPLETED, PetRecord.PENDING}) {
                Context context = themed(night);
                View root = LayoutInflater.from(context).inflate(R.layout.dialog_care_record, null);
                CareRecordDetails.bind(root, record("Milo", "a", status, "01/12/2026"));
                CareRecordDetails.customer(
                        root,
                        new CareCustomer(
                                "a",
                                "Nguyễn Minh An",
                                "0901234567",
                                "12 Nguyễn Huệ, Phường Bến Nghé, Quận 1, Thành phố Hồ Chí Minh"),
                        null);
                assertEquals(
                        "Nguyễn Minh An",
                        ((TextView) root.findViewById(R.id.tvCareCustomerName))
                                .getText()
                                .toString());
                assertEquals(
                        "0901234567",
                        ((TextView) root.findViewById(R.id.tvCareCustomerPhone))
                                .getText()
                                .toString());
                assertTrue(
                        ((TextView) root.findViewById(R.id.tvCareCustomerAddress))
                                .getText()
                                .toString()
                                .contains("Hồ Chí Minh"));
                float density = context.getResources().getDisplayMetrics().density;
                int width = Math.round(320 * density), height = Math.round(480 * density);
                root.measure(
                        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                root.layout(0, 0, width, height);
                NestedScrollView scroller = root.findViewById(R.id.scrollCareDetails);
                assertTrue(scroller.getChildAt(0).getHeight() > scroller.getHeight());
                int actionId =
                        PetRecord.COMPLETED.equals(status)
                                ? R.id.btnCareDetailsDone
                                : R.id.btnCareApprove;
                View action = root.findViewById(actionId);
                assertEquals(View.VISIBLE, action.getVisibility());
                android.graphics.Rect bounds = new android.graphics.Rect();
                action.getDrawingRect(bounds);
                ((ViewGroup) root).offsetDescendantRectToMyCoords(action, bounds);
                assertTrue(bounds.top >= scroller.getBottom());
                assertTrue(bounds.bottom <= height);
            }
        }
    }

    @Test
    public void phoneSuggestionsClickAndKeyboardSearchReturnTheCustomersRecordsAcrossStatuses() {
        try (var controller = Robolectric.buildActivity(AppCompatActivity.class).create()) {
            AppCompatActivity activity = controller.get();
            activity.setTheme(R.style.Theme_PetStore);
            controller.start().resume().visible();
            AdminPetCareFragment fragment = new AdminPetCareFragment();
            activity.getSupportFragmentManager()
                    .beginTransaction()
                    .replace(android.R.id.content, fragment)
                    .commitNow();
            Map<String, CareCustomer> customers = ReflectionHelpers.getField(fragment, "customers");
            customers.put("a", new CareCustomer("a", "Nguyễn Minh An", "0901234567", "Quận 1"));
            customers.put("b", new CareCustomer("b", "Bình", "0987654321", "Quận 2"));
            ReflectionHelpers.setField(
                    fragment,
                    "records",
                    CareRecordSearch.recentFirst(
                            Arrays.asList(
                                    record("Cũ", "a", PetRecord.PENDING, "31/12/2025"),
                                    record("Mới", "a", PetRecord.COMPLETED, "01/12/2026"),
                                    record("Khác", "b", PetRecord.CARING, "20/11/2026"))));
            ReflectionHelpers.setField(fragment, "recordsReady", true);
            View root = fragment.requireView();
            TextView search = root.findViewById(R.id.edtCarePhoneSearch);
            search.requestFocus();
            search.setText("090");
            RecyclerView list = root.findViewById(R.id.rvAdminPetRecords);
            assertEquals(2, list.getAdapter().getItemCount());
            LinearLayout suggestions = root.findViewById(R.id.layoutCareSuggestions);
            assertEquals(
                    "0901234567 - Nguyễn Minh An",
                    ((TextView) suggestions.getChildAt(0)).getText().toString());
            RecyclerView.ViewHolder holder = list.getAdapter().createViewHolder(list, 0);
            bind(list, holder);
            assertEquals(
                    "Mới",
                    ((TextView) holder.itemView.findViewById(R.id.tvAdminPetName))
                            .getText()
                            .toString());
            holder.itemView.findViewById(R.id.btnAdminPetDetails).performClick();
            androidx.appcompat.app.AlertDialog dialog =
                    ReflectionHelpers.getField(fragment, "detailsDialog");
            assertTrue(dialog.isShowing());
            assertEquals(
                    "Nguyễn Minh An",
                    ((TextView) dialog.findViewById(R.id.tvCareCustomerName)).getText().toString());
            dialog.findViewById(R.id.btnCareDetailsDone).performClick();
            assertFalse(dialog.isShowing());
            suggestions.getChildAt(0).performClick();
            assertEquals(2, list.getAdapter().getItemCount());
            assertEquals(View.GONE, root.findViewById(R.id.cardCareSuggestions).getVisibility());
            search.setText("098");
            search.onEditorAction(EditorInfo.IME_ACTION_SEARCH);
            assertEquals(1, list.getAdapter().getItemCount());
            RecyclerView.ViewHolder caring = list.getAdapter().createViewHolder(list, 0);
            bind(list, caring);
            caring.itemView.findViewById(R.id.btnAdminPetDetails).performClick();
            androidx.appcompat.app.AlertDialog details =
                    ReflectionHelpers.getField(fragment, "detailsDialog");
            details.findViewById(R.id.btnCareApprove).performClick();
            androidx.appcompat.app.AlertDialog confirmation =
                    ReflectionHelpers.getField(fragment, "detailsDialog");
            assertEquals(
                    "Hoàn tất",
                    confirmation
                            .getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                            .getText()
                            .toString());
            confirmation
                    .getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE)
                    .performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            androidx.appcompat.app.AlertDialog reopened =
                    ReflectionHelpers.getField(fragment, "detailsDialog");
            assertTrue(reopened.isShowing());
            reopened.findViewById(R.id.btnCloseCareRecord).performClick();
            search.setText("111111");
            search.onEditorAction(EditorInfo.IME_ACTION_SEARCH);
            assertEquals(0, list.getAdapter().getItemCount());
            search.setText("");
            assertEquals(3, list.getAdapter().getItemCount());
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void bind(RecyclerView list, RecyclerView.ViewHolder holder) {
        ((RecyclerView.Adapter) list.getAdapter()).bindViewHolder(holder, 0);
    }
}
