package com.example.petstore;

import android.os.Bundle;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.navigation.fragment.NavHostFragment;

import com.example.petstore.service.NotificationDelivery;
import com.example.petstore.utils.AccountRouter;
import com.example.petstore.utils.InitialPermissions;
import com.example.petstore.utils.NetworkUtil;
import com.example.petstore.utils.UserProfileStore;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

public class MainActivity extends AppCompatActivity {

    private boolean authenticationShown;
    private int sessionRequest;
    private boolean initialPermissionRequest;

    private final ActivityResultLauncher<String[]> permissions =
            registerForActivityResult(
                    new ActivityResultContracts.RequestMultiplePermissions(), result -> {});

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        initialPermissionRequest = InitialPermissions.shouldRequest(this);
        findViewById(R.id.btnRetrySession).setOnClickListener(v -> restoreSession());
        findViewById(R.id.btnSessionSignIn)
                .setOnClickListener(
                        v -> {
                            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
                            if (user != null) {
                                boolean admin =
                                        "admin"
                                                .equals(
                                                        UserProfileStore.preferences(
                                                                        this, user.getUid())
                                                                .getString("role", ""));
                                NotificationDelivery.stop(this, user.getUid(), admin);
                            }
                            FirebaseAuth.getInstance().signOut();
                            showAuthentication();
                        });
        if (FirebaseAuth.getInstance().getCurrentUser() == null) {
            showAuthentication();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (!authenticationShown) {
            restoreSession();
        }
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (!initialPermissionRequest || isFinishing()) {
            return;
        }
        initialPermissionRequest = false;
        InitialPermissions.remember(this);
        String[] needed = InitialPermissions.missing(this);
        for (String permission : needed) {
            if (android.Manifest.permission.POST_NOTIFICATIONS.equals(permission)) {
                NotificationDelivery.rememberRequest(this);
            }
        }
        if (needed.length > 0) {
            permissions.launch(needed);
        }
    }

    private void restoreSession() {
        final int request = ++sessionRequest;
        FirebaseUser account = FirebaseAuth.getInstance().getCurrentUser();
        if (account == null) {
            showAuthentication();
            return;
        }
        findViewById(R.id.sessionProgress).setVisibility(View.VISIBLE);
        findViewById(R.id.sessionError).setVisibility(View.GONE);
        findViewById(R.id.sessionActions).setVisibility(View.GONE);
        String cachedRole =
                UserProfileStore.preferences(this, account.getUid()).getString("role", "");
        if (!NetworkUtil.isNetworkAvailable(this) && "user".equals(cachedRole)) {
            AccountRouter.open(this, cachedRole);
            return;
        }
        // Phiên user được dùng dữ liệu ngoại tuyến; quyền admin cần xác minh từ máy chủ.
        AccountRouter.fetchRole(this, account)
                .addOnSuccessListener(
                        this,
                        role -> {
                            if (!isCurrentRequest(request, account)) {
                                return;
                            }
                            AccountRouter.open(this, role);
                        })
                .addOnFailureListener(
                        this,
                        error -> {
                            if (!isCurrentRequest(request, account)) {
                                return;
                            }
                            if ("user".equals(cachedRole)) {
                                AccountRouter.open(this, cachedRole);
                            } else {
                                findViewById(R.id.sessionProgress).setVisibility(View.GONE);
                                findViewById(R.id.sessionError).setVisibility(View.VISIBLE);
                                findViewById(R.id.sessionActions).setVisibility(View.VISIBLE);
                            }
                        });
    }

    private boolean isCurrentRequest(int request, FirebaseUser account) {
        if (request != sessionRequest || authenticationShown || isFinishing() || isDestroyed()) {
            return false;
        }
        FirebaseUser current = FirebaseAuth.getInstance().getCurrentUser();
        if (current != null && account.getUid().equals(current.getUid())) {
            return true;
        }
        restoreSession();
        return false;
    }

    private void showAuthentication() {
        if (getSupportFragmentManager().isStateSaved()) {
            return;
        }
        ++sessionRequest;
        authenticationShown = true;
        findViewById(R.id.sessionPanel).setVisibility(View.GONE);
        findViewById(R.id.nav_host_fragment).setVisibility(View.VISIBLE);
        // Chỉ tạo màn hình xác thực khi không khôi phục được phiên đăng nhập.
        if (getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment) == null) {
            NavHostFragment host = NavHostFragment.create(R.navigation.nav_graph);
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.nav_host_fragment, host)
                    .setPrimaryNavigationFragment(host)
                    .commitNow();
        }
    }
}
