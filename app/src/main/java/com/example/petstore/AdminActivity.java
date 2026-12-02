package com.example.petstore;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;

import com.example.petstore.admin.AdminAddProductFragment;
import com.example.petstore.admin.AdminOrderFragment;
import com.example.petstore.admin.AdminPetCareFragment;
import com.example.petstore.admin.AdminProfileFragment;
import com.example.petstore.admin.AdminVoucherFragment;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.commerce.StarterCatalog;
import com.example.petstore.service.NotificationDelivery;
import com.example.petstore.ui.HomeTabMotion;
import com.example.petstore.ui.NotificationBell;
import com.example.petstore.utils.AccountRouter;
import com.example.petstore.utils.UserProfileStore;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.Source;

public class AdminActivity extends AppCompatActivity {

    public static final String OPEN_CARE_QUEUE = "open_admin_care_queue";
    private BottomNavigationView navigation;
    private NotificationBell bell;
    private HomeTabMotion tabMotion;
    private boolean verified;
    private boolean catalogLoading;
    private boolean catalogReady;
    private int activeTab;
    private String sessionUid;
    private boolean showPickupRequests;

    private final OnBackPressedCallback backToProducts =
            new OnBackPressedCallback(false) {

                @Override
                public void handleOnBackPressed() {
                    navigation.setSelectedItemId(R.id.nav_admin_add_product);
                }
            };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_admin);
        navigation = findViewById(R.id.admin_bottom_navigation);
        tabMotion = new HomeTabMotion(navigation);
        bell =
                new NotificationBell(
                        this,
                        findViewById(R.id.btnNotificationBell),
                        findViewById(R.id.tvNotificationCount));
        FirebaseUser account = FirebaseAuth.getInstance().getCurrentUser();
        sessionUid =
                state == null
                        ? (account == null ? null : account.getUid())
                        : state.getString("admin_uid");
        activeTab =
                state == null
                        ? R.id.nav_admin_add_product
                        : state.getInt("admin_tab", R.id.nav_admin_add_product);
        if (state == null && getIntent().getBooleanExtra(OPEN_CARE_QUEUE, false)) {
            activeTab = R.id.nav_admin_pet_care;
            showPickupRequests =
                    getIntent().getBooleanExtra(AdminPetCareFragment.SHOW_PICKUP_REQUESTS, false);
        }
        if (navigation.getMenu().findItem(activeTab) == null) {
            activeTab = R.id.nav_admin_add_product;
        }
        navigation.getMenu().findItem(activeTab).setChecked(true);
        tabMotion.select(activeTab, false);
        navigation.setOnItemReselectedListener(
                item -> {
                    if (verified) {
                        tabMotion.select(item.getItemId(), true);
                    }
                });
        navigation.setOnItemSelectedListener(
                item -> {
                    if (!verified) {
                        return false;
                    }
                    if (item.getItemId() != activeTab) {
                        showTab(item.getItemId(), true);
                    }
                    return true;
                });
        getOnBackPressedDispatcher().addCallback(this, backToProducts);
    }

    @Override
    protected void onStart() {
        super.onStart();
        FirebaseUser account = FirebaseAuth.getInstance().getCurrentUser();
        if (!sameAccount(account)) {
            AccountRouter.returnToLogin(this);
            return;
        }
        UserProfileStore.document(sessionUid)
                .get(Source.SERVER)
                .addOnSuccessListener(
                        this,
                        snapshot -> {
                            if (!sameAccount(FirebaseAuth.getInstance().getCurrentUser())) {
                                AccountRouter.returnToLogin(this);
                                return;
                            }
                            if (!"admin".equals(snapshot.getString("role"))) {
                                reject("Tài khoản không có quyền quản trị.");
                                return;
                            }
                            UserProfileStore.cache(this, sessionUid, snapshot);
                            verified = true;
                            findViewById(R.id.admin_checking).setVisibility(View.GONE);
                            findViewById(R.id.admin_shell).setVisibility(View.VISIBLE);
                            if (getSupportFragmentManager()
                                            .findFragmentById(R.id.admin_frame_layout)
                                    == null) {
                                showTab(activeTab);
                            }
                            backToProducts.setEnabled(activeTab != R.id.nav_admin_add_product);
                            bell.start(sessionUid, true);
                            addStarterProducts();
                        })
                .addOnFailureListener(
                        this, error -> reject("Cần kết nối để xác minh quyền quản trị."));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!intent.getBooleanExtra(OPEN_CARE_QUEUE, false)) {
            return;
        }
        showPickupRequests =
                intent.getBooleanExtra(AdminPetCareFragment.SHOW_PICKUP_REQUESTS, false);
        navigation.getMenu().findItem(R.id.nav_admin_pet_care).setChecked(true);
        if (verified) {
            showTab(R.id.nav_admin_pet_care);
        } else {
            activeTab = R.id.nav_admin_pet_care;
        }
    }

    @Override
    protected void onStop() {
        if (bell != null) {
            bell.stop();
        }
        if (tabMotion != null) {
            tabMotion.select(activeTab, false);
        }
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("admin_uid", sessionUid);
        state.putInt("admin_tab", activeTab);
    }

    private boolean sameAccount(FirebaseUser account) {
        return account != null && account.getUid().equals(sessionUid);
    }

    private void reject(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        if (sameAccount(FirebaseAuth.getInstance().getCurrentUser())) {
            NotificationDelivery.stop(this, sessionUid, true);
            FirebaseAuth.getInstance().signOut();
        }
        AccountRouter.returnToLogin(this);
    }

    private void addStarterProducts() {
        if (!verified
                || catalogLoading
                || catalogReady
                || !sameAccount(FirebaseAuth.getInstance().getCurrentUser())) {
            return;
        }
        catalogLoading = true;
        StarterCatalog.ensurePresent(getAssets())
                .addOnCompleteListener(
                        task -> {
                            catalogLoading = false;
                            catalogReady = task.isSuccessful();
                            if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)
                                    || !sameAccount(FirebaseAuth.getInstance().getCurrentUser())) {
                                return;
                            }
                            View frame = findViewById(R.id.admin_frame_layout);
                            if (!catalogReady) {
                                Snackbar.make(
                                                frame,
                                                Commerce.error(
                                                        task.getException(),
                                                        "Chưa thêm được danh mục mẫu."),
                                                Snackbar.LENGTH_LONG)
                                        .setAnchorView(navigation)
                                        .setAction("Thử lại", v -> addStarterProducts())
                                        .show();
                            } else if (task.getResult() > 0) {
                                Snackbar.make(
                                                frame,
                                                "Đã thêm " + task.getResult() + " sản phẩm mẫu.",
                                                Snackbar.LENGTH_SHORT)
                                        .setAnchorView(navigation)
                                        .show();
                            }
                        });
    }

    private void showTab(int tab) {
        showTab(tab, false);
    }

    private void showTab(int tab, boolean tapped) {
        Fragment screen;
        if (tab == R.id.nav_admin_pet_care) {
            screen = new AdminPetCareFragment();
            if (showPickupRequests) {
                Bundle options = new Bundle();
                options.putBoolean(AdminPetCareFragment.SHOW_PICKUP_REQUESTS, true);
                screen.setArguments(options);
                showPickupRequests = false;
            }
        } else if (tab == R.id.nav_admin_orders) {
            screen = new AdminOrderFragment();
        } else if (tab == R.id.nav_admin_vouchers) {
            screen = new AdminVoucherFragment();
        } else if (tab == R.id.nav_admin_account) {
            screen = new AdminProfileFragment();
        } else {
            screen = new AdminAddProductFragment();
        }
        activeTab = tab;
        navigation.getMenu().findItem(tab).setChecked(true);
        tabMotion.select(tab, tapped);
        backToProducts.setEnabled(tab != R.id.nav_admin_add_product);
        getSupportFragmentManager()
                .beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.admin_frame_layout, screen)
                .commit();
    }
}
