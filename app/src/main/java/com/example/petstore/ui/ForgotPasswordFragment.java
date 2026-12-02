package com.example.petstore.ui;

import android.os.Bundle;
import android.text.TextUtils;
import android.util.Patterns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;

import com.example.petstore.R;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.auth.FirebaseAuth;

public class ForgotPasswordFragment extends Fragment {

    private EditText edtEmailReset;
    private TextInputLayout tilEmailReset;
    private Button btnResetPassword;
    private ProgressBar progressBarReset;
    private TextView tvBackToLogin;
    private FirebaseAuth mAuth;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_forgot_password, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mAuth = FirebaseAuth.getInstance();
        edtEmailReset = view.findViewById(R.id.edtEmailReset);
        tilEmailReset = view.findViewById(R.id.tilEmailReset);
        btnResetPassword = view.findViewById(R.id.btnResetPassword);
        progressBarReset = view.findViewById(R.id.progressBarReset);
        tvBackToLogin = view.findViewById(R.id.tvBackToLogin);
        btnResetPassword.setOnClickListener(v -> resetPassword());
        tvBackToLogin.setOnClickListener(
                v -> {
                    if (getView() != null) {
                        Navigation.findNavController(getView()).navigateUp();
                    }
                });
    }

    private void setLoading(boolean isLoading) {
        if (isLoading) {
            progressBarReset.setVisibility(View.VISIBLE);
            btnResetPassword.setText("");
            btnResetPassword.setEnabled(false);
        } else {
            progressBarReset.setVisibility(View.GONE);
            btnResetPassword.setText("Gửi liên kết khôi phục");
            btnResetPassword.setEnabled(true);
        }
    }

    private void resetPassword() {
        String email = edtEmailReset.getText().toString().trim();
        tilEmailReset.setError(null);
        if (TextUtils.isEmpty(email)) {
            tilEmailReset.setError("Vui lòng nhập Email");
            edtEmailReset.requestFocus();
            return;
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            tilEmailReset.setError("Định dạng email không hợp lệ");
            edtEmailReset.requestFocus();
            return;
        }
        setLoading(true);
        View requestView = getView();
        mAuth.sendPasswordResetEmail(email)
                .addOnCompleteListener(
                        task -> {
                            if (!isAdded() || getView() == null || getView() != requestView) {
                                return;
                            }
                            setLoading(false);
                            if (task.isSuccessful()) {
                                Toast.makeText(
                                                getContext(),
                                                "Đã gửi email khôi phục đến hộp thư",
                                                Toast.LENGTH_LONG)
                                        .show();
                                if (getView() != null) {
                                    Navigation.findNavController(getView()).navigateUp();
                                }
                            } else {
                                Toast.makeText(
                                                getContext(),
                                                "Lỗi: " + task.getException().getMessage(),
                                                Toast.LENGTH_SHORT)
                                        .show();
                            }
                        });
    }
}
