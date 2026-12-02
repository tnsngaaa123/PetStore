package com.example.petstore.ui;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.bumptech.glide.Glide;
import com.example.petstore.R;
import com.example.petstore.service.NotificationDelivery;
import com.example.petstore.service.PushRegistration;
import com.example.petstore.utils.AccountRouter;
import com.example.petstore.utils.DialogActions;
import com.example.petstore.utils.NetworkUtil;
import com.example.petstore.utils.PetImageCodec;
import com.example.petstore.utils.UserProfileStore;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ProfileFragment extends Fragment {

    private String uid;
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();
    private final ActivityResultLauncher<String> selectAvatar =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::saveAvatar);

    private final ActivityResultLauncher<String> phonePermission =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    granted -> {
                        if (granted && isAdded() && NotificationDelivery.sameAccount(uid)) {
                            NotificationDelivery.checkNow(requireContext(), uid, false);
                        }
                    });

    private final SharedPreferences.OnSharedPreferenceChangeListener profileChanges =
            (prefs, key) -> renderProfile();
    private SharedPreferences profile;
    private SwipeRefreshLayout refresh;
    private SwitchMaterial notifications;
    private boolean rendering;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_profile, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        FirebaseUser account = FirebaseAuth.getInstance().getCurrentUser();
        if (account == null) {
            return;
        }
        uid = account.getUid();
        profile = UserProfileStore.preferences(requireContext(), uid);
        profile.registerOnSharedPreferenceChangeListener(profileChanges);
        refresh = view.findViewById(R.id.swipeRefreshLayout);
        refresh.setColorSchemeColors(ContextCompat.getColor(requireContext(), R.color.pet_primary));
        refresh.setOnRefreshListener(() -> refreshEmail(true));
        notifications = view.findViewById(R.id.switchNotification);
        TextView accountAction = view.findViewById(R.id.btnOrderHistory);
        notifications.setTypeface(accountAction.getTypeface());
        notifications.setTextSize(
                android.util.TypedValue.COMPLEX_UNIT_PX, accountAction.getTextSize());
        notifications.setOnCheckedChangeListener(
                (button, enabled) -> {
                    if (!rendering) {
                        changeNotifications(enabled);
                    }
                });
        view.findViewById(R.id.layoutAvatarClick)
                .setOnClickListener(v -> selectAvatar.launch("image/*"));
        view.findViewById(R.id.imgUserAvatar)
                .setOnClickListener(v -> selectAvatar.launch("image/*"));
        view.findViewById(R.id.btnEditProfile)
                .setOnClickListener(v -> open(EditProfileActivity.class));
        view.findViewById(R.id.btnChangePassword)
                .setOnClickListener(v -> open(ChangePasswordActivity.class));
        view.findViewById(R.id.btnChangeEmail)
                .setOnClickListener(v -> open(ChangeEmailActivity.class));
        view.findViewById(R.id.btnOrderHistory)
                .setOnClickListener(v -> open(OrderHistoryActivity.class));
        view.findViewById(R.id.btnLogout)
                .setOnClickListener(
                        v ->
                                DialogActions.showDanger(
                                        new MaterialAlertDialogBuilder(requireContext())
                                                .setTitle("Đăng xuất khỏi PetStore?")
                                                .setMessage(
                                                        "Bạn có thể đăng nhập lại để tiếp tục mua"
                                                            + " sắm và chăm sóc thú cưng.")
                                                .setNegativeButton("Ở lại", null)
                                                .setPositiveButton(
                                                        "Đăng xuất",
                                                        (dialog, which) -> {
                                                            NotificationDelivery.stop(
                                                                    requireContext(), uid, false);
                                                            FirebaseAuth.getInstance().signOut();
                                                            AccountRouter.returnToLogin(
                                                                    requireActivity());
                                                        })));
        renderProfile();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshEmail(false);
    }

    private void refreshEmail(boolean manual) {
        FirebaseUser account = FirebaseAuth.getInstance().getCurrentUser();
        if (account == null
                || profile == null
                || !isAdded()
                || !NetworkUtil.isNetworkAvailable(requireContext())) {
            if (refresh != null) {
                refresh.setRefreshing(false);
            }
            return;
        }
        account.reload()
                .addOnCompleteListener(
                        task -> {
                            if (getView() == null) {
                                return;
                            }
                            refresh.setRefreshing(false);
                            if (!task.isSuccessful()) {
                                if (manual) {
                                    toast("Không thể làm mới hồ sơ. Vui lòng thử lại.");
                                }
                                return;
                            }
                            renderProfile();
                            String email = account.getEmail();
                            if (email != null && !email.equals(profile.getString("email", ""))) {
                                account.getIdToken(true)
                                        .addOnSuccessListener(
                                                token -> {
                                                    if (getView() != null) {
                                                        saveField("email", email);
                                                    }
                                                });
                            }
                        });
    }

    private void saveAvatar(Uri uri) {
        if (uri == null || !isAdded() || uid == null) {
            return;
        }
        Context context = requireContext().getApplicationContext();
        imageExecutor.execute(
                () -> {
                    try {
                        String avatar = PetImageCodec.encode(context, uri);
                        new android.os.Handler(android.os.Looper.getMainLooper())
                                .post(
                                        () -> {
                                            FirebaseUser current =
                                                    FirebaseAuth.getInstance().getCurrentUser();
                                            if (current == null || !uid.equals(current.getUid())) {
                                                return;
                                            }
                                            UserProfileStore.save(
                                                            context,
                                                            uid,
                                                            Collections.singletonMap(
                                                                    "avatarBase64", avatar))
                                                    .addOnFailureListener(
                                                            error ->
                                                                    toast(
                                                                            "Không thể đồng bộ ảnh"
                                                                                + " đại diện."));
                                        });
                    } catch (IOException | RuntimeException error) {
                        new android.os.Handler(android.os.Looper.getMainLooper())
                                .post(() -> toast("Không đọc được ảnh. Vui lòng chọn ảnh khác."));
                    }
                });
    }

    private void saveField(String key, Object value) {
        UserProfileStore.save(requireContext(), uid, Collections.singletonMap(key, value))
                .addOnFailureListener(error -> toast("Không thể đồng bộ thay đổi hồ sơ."));
    }

    private void changeNotifications(boolean enabled) {
        Context context = requireContext();
        saveField(NotificationDelivery.SETTING, enabled);
        PushRegistration.sync(context, uid);
        if (!enabled) {
            NotificationDelivery.cancelVisible(context, uid, false);
        } else if (NotificationDelivery.phoneAllows(context)) {
            NotificationDelivery.checkNow(context, uid, false);
        } else if (Build.VERSION.SDK_INT >= 33
                && NotificationDelivery.needsPermission(context)
                && (!NotificationDelivery.askedBefore(context)
                        || shouldShowRequestPermissionRationale(
                                Manifest.permission.POST_NOTIFICATIONS))) {
            NotificationDelivery.rememberRequest(context);
            phonePermission.launch(Manifest.permission.POST_NOTIFICATIONS);
        } else {
            startActivity(NotificationDelivery.settings(context));
        }
    }

    private void renderProfile() {
        View view = getView();
        if (view == null || profile == null) {
            return;
        }
        FirebaseUser account = FirebaseAuth.getInstance().getCurrentUser();
        String authEmail = account == null ? null : account.getEmail();
        setText(view, R.id.tvProfileName, value("name", "Người dùng"));
        setText(
                view,
                R.id.tvProfileEmail,
                authEmail != null ? authEmail : value("email", "Chưa cập nhật email"));
        setText(view, R.id.tvProfilePhone, value("phone", "Chưa cập nhật"));
        setText(view, R.id.tvProfileAge, value("age", "Chưa cập nhật"));
        setText(view, R.id.tvProfileGender, value("gender", "Chưa cập nhật"));
        setText(view, R.id.tvProfileAddress, value("address", "Chưa cập nhật"));
        String avatar = value("avatarBase64", "");
        String data =
                avatar.isEmpty() || avatar.startsWith("data:")
                        ? avatar
                        : PetImageCodec.JPEG_PREFIX + avatar.replace("\n", "").replace("\r", "");
        ShapeableImageView image = view.findViewById(R.id.imgUserAvatar);
        Glide.with(this)
                .load(data.isEmpty() ? null : data)
                .centerCrop()
                .dontAnimate()
                .placeholder(R.drawable.ic_pet_profile_tile)
                .fallback(R.drawable.ic_pet_profile_tile)
                .error(R.drawable.ic_pet_profile_tile)
                .into(image);
        rendering = true;
        notifications.setChecked(profile.getBoolean(NotificationDelivery.SETTING, true));
        rendering = false;
    }

    private String value(String key, String fallback) {
        String value = profile.getString(key, "");
        return value.isEmpty() ? fallback : value;
    }

    private void setText(View view, int id, String text) {
        ((TextView) view.findViewById(id)).setText(text);
    }

    private void open(Class<?> screen) {
        startActivity(new Intent(requireContext(), screen));
    }

    private void toast(String message) {
        if (getView() != null && isAdded()) {
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onDestroyView() {
        if (profile != null) {
            profile.unregisterOnSharedPreferenceChangeListener(profileChanges);
        }
        refresh = null;
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        imageExecutor.shutdown();
        super.onDestroy();
    }
}
