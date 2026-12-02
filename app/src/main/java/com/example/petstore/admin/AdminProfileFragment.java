package com.example.petstore.admin;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.petstore.R;
import com.example.petstore.service.NotificationDelivery;
import com.example.petstore.ui.ChangePasswordActivity;
import com.example.petstore.utils.AccountRouter;
import com.example.petstore.utils.DialogActions;
import com.example.petstore.utils.UserProfileStore;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

public class AdminProfileFragment extends Fragment {

    public AdminProfileFragment() {
        super(R.layout.fragment_admin_profile);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        FirebaseUser account = FirebaseAuth.getInstance().getCurrentUser();
        if (account == null) {
            return;
        }
        String name =
                UserProfileStore.preferences(requireContext(), account.getUid())
                        .getString("name", "");
        if (!TextUtils.isEmpty(name)) {
            ((TextView) view.findViewById(R.id.tvAdminAccountName)).setText(name);
        }
        TextView email = view.findViewById(R.id.tvAdminAccountEmail);
        email.setText(account.getEmail());
        email.setVisibility(TextUtils.isEmpty(account.getEmail()) ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.btnAdminChangePassword)
                .setOnClickListener(
                        v ->
                                startActivity(
                                        new Intent(
                                                requireContext(), ChangePasswordActivity.class)));
        view.findViewById(R.id.btnAdminAnnouncements)
                .setOnClickListener(
                        v ->
                                startActivity(
                                        new Intent(
                                                requireContext(),
                                                AdminAnnouncementsActivity.class)));
        view.findViewById(R.id.btnAdminLogout)
                .setOnClickListener(
                        v ->
                                DialogActions.showDanger(
                                        new MaterialAlertDialogBuilder(requireContext())
                                                .setTitle("Đăng xuất khỏi PetStore?")
                                                .setMessage(
                                                        "Bạn có thể đăng nhập lại để tiếp tục quản lý cửa hàng.")
                                                .setNegativeButton("Ở lại", null)
                                                .setPositiveButton(
                                                        "Đăng xuất",
                                                        (dialog, which) -> {
                                                            NotificationDelivery.stop(
                                                                    requireContext(),
                                                                    account.getUid(),
                                                                    true);
                                                            FirebaseAuth.getInstance().signOut();
                                                            AccountRouter.returnToLogin(
                                                                    requireActivity());
                                                        })));
    }
}
