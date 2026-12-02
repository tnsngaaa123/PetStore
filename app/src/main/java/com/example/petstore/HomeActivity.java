package com.example.petstore;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;

import com.example.petstore.ui.CartDialogFragment;
import com.example.petstore.ui.CartFragment;
import com.example.petstore.ui.HomeTabMotion;
import com.example.petstore.ui.NotificationBell;
import com.example.petstore.ui.PetCareFragment;
import com.example.petstore.ui.ProfileFragment;
import com.example.petstore.ui.StoreFragment;
import com.example.petstore.utils.AccountRouter;
import com.example.petstore.utils.NetworkUtil;
import com.example.petstore.utils.UserProfileStore;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;

public class HomeActivity extends AppCompatActivity implements CartDialogFragment.CheckoutHost {

    public static final String OPEN_CARE = "navigate_to_pet_care";
    private ListenerRegistration profileListener;
    private BottomNavigationView navigation;
    private HomeTabMotion tabMotion;
    private TextView title;
    private int activeTab = R.id.nav_store;
    private NotificationBell bell;
    private ConnectivityManager connectivity;
    private String sessionUid;
    private boolean monitoringNetwork;
    private boolean started;

    private final FirebaseAuth.AuthStateListener authState =
            auth -> {
                if (started && !sameAccount(auth.getCurrentUser()) && !isFinishing()) {
                    AccountRouter.returnToLogin(this);
                }
            };

    private final ConnectivityManager.NetworkCallback networkState =
            new ConnectivityManager.NetworkCallback() {

                @Override
                public void onAvailable(@NonNull Network network) {
                    refreshOfflineBanner();
                }

                @Override
                public void onLost(@NonNull Network network) {
                    refreshOfflineBanner();
                }

                @Override
                public void onCapabilitiesChanged(
                        @NonNull Network network, @NonNull NetworkCapabilities capabilities) {
                    refreshOfflineBanner();
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        sessionUid =
                savedInstanceState == null
                        ? (user != null ? user.getUid() : null)
                        : savedInstanceState.getString("sessionUid");
        if (!sameAccount(user)) {
            AccountRouter.returnToLogin(this);
            return;
        }
        setContentView(R.layout.activity_home);
        connectivity = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        navigation = findViewById(R.id.bottom_navigation);
        tabMotion = new HomeTabMotion(navigation);
        title = findViewById(R.id.tvHomeTitle);
        bell =
                new NotificationBell(
                        this,
                        findViewById(R.id.btnNotificationBell),
                        findViewById(R.id.tvNotificationCount));
        findViewById(R.id.btnHeaderCart)
                .setOnClickListener(
                        v ->
                                CartDialogFragment.showForAccount(
                                        getSupportFragmentManager(), sessionUid));
        navigation.setOnItemReselectedListener(item -> tabMotion.select(item.getItemId(), true));
        navigation.setOnItemSelectedListener(
                item -> {
                    showTab(item.getItemId(), null, true);
                    refreshOfflineBanner();
                    return true;
                });
        if (savedInstanceState == null) {
            if (!openFromIntent(getIntent())) {
                showTab(R.id.nav_store, null, false);
            }
        } else {
            activeTab = savedInstanceState.getInt("home_tab", R.id.nav_store);
            navigation.getMenu().findItem(activeTab).setChecked(true);
            tabMotion.select(activeTab, false);
            updateTitle(activeTab);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        FirebaseAuth auth = FirebaseAuth.getInstance();
        FirebaseUser user = auth.getCurrentUser();
        if (!sameAccount(user)) {
            if (!isFinishing()) {
                AccountRouter.returnToLogin(this);
            }
            return;
        }
        started = true;
        profileListener = UserProfileStore.observe(this, sessionUid);
        bell.start(sessionUid, false);
        updateTitle(navigation.getSelectedItemId());
        auth.addAuthStateListener(authState);
        if (connectivity != null) {
            connectivity.registerDefaultNetworkCallback(networkState);
            monitoringNetwork = true;
        }
        refreshOfflineBanner();
    }

    @Override
    protected void onStop() {
        started = false;
        if (tabMotion != null) {
            tabMotion.select(activeTab, false);
        }
        if (bell != null) {
            bell.stop();
        }
        FirebaseAuth.getInstance().removeAuthStateListener(authState);
        if (profileListener != null) {
            profileListener.remove();
            profileListener = null;
        }
        if (monitoringNetwork) {
            connectivity.unregisterNetworkCallback(networkState);
            monitoringNetwork = false;
        }
        super.onStop();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openFromIntent(intent);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("sessionUid", sessionUid);
        state.putInt("home_tab", activeTab);
    }

    private boolean sameAccount(FirebaseUser user) {
        return user != null && user.getUid().equals(sessionUid);
    }

    private boolean openFromIntent(Intent intent) {
        if (intent.getBooleanExtra(OPEN_CARE, false)) {
            showTab(R.id.nav_pet_care, null, false);
            refreshOfflineBanner();
            return true;
        }
        if (!intent.getBooleanExtra("navigate_to_cart", false)) {
            return false;
        }
        if (intent.getBooleanExtra("select_all_cart", false)) {
            openCheckout();
        } else {
            Bundle options = new Bundle();
            options.putString("select_cart_product", intent.getStringExtra("select_cart_product"));
            showTab(R.id.nav_cart, options, false);
        }
        return true;
    }

    public static Intent checkoutIntent(Context context, String productId) {
        Intent intent =
                new Intent(context, HomeActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra("navigate_to_cart", true);
        if (productId == null) {
            intent.putExtra("select_all_cart", true);
        } else {
            intent.putExtra("select_cart_product", productId);
        }
        return intent;
    }

    @Override
    public void openCheckout() {
        Bundle options = new Bundle();
        options.putBoolean("select_all_cart", true);
        showTab(R.id.nav_cart, options, false);
    }

    private void showTab(int itemId, Bundle options, boolean tapped) {
        activeTab = itemId;
        navigation.getMenu().findItem(itemId).setChecked(true);
        tabMotion.select(itemId, tapped);
        Fragment screen;
        if (itemId == R.id.nav_pet_care) {
            screen = new PetCareFragment();
        } else if (itemId == R.id.nav_cart) {
            screen = new CartFragment();
            if (options != null) {
                screen.setArguments(options);
            }
        } else if (itemId == R.id.nav_profile) {
            screen = new ProfileFragment();
        } else {
            screen = new StoreFragment();
        }
        updateTitle(itemId);
        getSupportFragmentManager().beginTransaction().replace(R.id.frame_layout, screen).commit();
    }

    private void updateTitle(int tab) {
        if (tab == R.id.nav_pet_care) {
            title.setText("Gửi thú cưng");
        } else if (tab == R.id.nav_cart) {
            title.setText("Thanh toán");
        } else if (tab == R.id.nav_profile) {
            title.setText("Hồ sơ");
        } else {
            title.setText("Cửa hàng");
        }
        findViewById(R.id.btnHeaderCart)
                .setVisibility(tab == R.id.nav_cart ? View.GONE : View.VISIBLE);
    }

    private void refreshOfflineBanner() {
        runOnUiThread(
                () -> {
                    if (navigation == null || !started) {
                        return;
                    }
                    boolean show =
                            navigation.getSelectedItemId() != R.id.nav_pet_care
                                    && !NetworkUtil.isNetworkAvailable(this);
                    findViewById(R.id.home_offline_notice)
                            .setVisibility(show ? View.VISIBLE : View.GONE);
                });
    }
}
