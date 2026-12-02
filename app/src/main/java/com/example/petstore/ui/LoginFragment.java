package com.example.petstore.ui;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;

import com.example.petstore.R;
import com.example.petstore.utils.AccountRouter;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

public class LoginFragment extends Fragment {

    private EditText edtEmail, edtPassword;
    private TextInputLayout tilEmail, tilPassword;
    private Button btnLogin;
    private TextView tvGoToRegister, tvForgotPassword, tvLoginError;
    private ProgressBar progressBarLogin;
    private FirebaseAuth mAuth;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_login, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mAuth = FirebaseAuth.getInstance();
        edtEmail = view.findViewById(R.id.edtEmail);
        edtPassword = view.findViewById(R.id.edtPassword);
        tilEmail = view.findViewById(R.id.tilEmail);
        tilPassword = view.findViewById(R.id.tilPassword);
        btnLogin = view.findViewById(R.id.btnLogin);
        tvGoToRegister = view.findViewById(R.id.tvGoToRegister);
        tvForgotPassword = view.findViewById(R.id.tvForgotPassword);
        progressBarLogin = view.findViewById(R.id.progressBarLogin);
        tvLoginError = view.findViewById(R.id.tvLoginError);
        btnLogin.setOnClickListener(v -> loginUser());
        tvGoToRegister.setOnClickListener(
                v -> Navigation.findNavController(v).navigate(R.id.action_login_to_register));
        tvForgotPassword.setOnClickListener(
                v -> Navigation.findNavController(v).navigate(R.id.action_login_to_forgotPassword));
        TextWatcher hideErrorTextWatcher =
                new TextWatcher() {

                    @Override
                    public void beforeTextChanged(
                            CharSequence s, int start, int count, int after) {}

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                        tvLoginError.setVisibility(View.GONE);
                    }

                    @Override
                    public void afterTextChanged(Editable s) {}
                };
        edtEmail.addTextChangedListener(hideErrorTextWatcher);
        edtPassword.addTextChangedListener(hideErrorTextWatcher);
    }

    private void setLoading(boolean isLoading) {
        if (isLoading) {
            progressBarLogin.setVisibility(View.VISIBLE);
            btnLogin.setText("");
            btnLogin.setEnabled(false);
        } else {
            progressBarLogin.setVisibility(View.GONE);
            btnLogin.setText("Đăng nhập");
            btnLogin.setEnabled(true);
        }
    }

    private void loginUser() {
        String email = edtEmail.getText().toString().trim();
        String password = edtPassword.getText().toString().trim();
        tilEmail.setError(null);
        tilPassword.setError(null);
        tvLoginError.setVisibility(View.GONE);
        if (TextUtils.isEmpty(email)) {
            tilEmail.setError("Vui lòng nhập email");
            edtEmail.requestFocus();
            return;
        }
        if (TextUtils.isEmpty(password)) {
            tilPassword.setError("Vui lòng nhập mật khẩu");
            edtPassword.requestFocus();
            return;
        }
        setLoading(true);
        View requestView = getView();
        mAuth.signInWithEmailAndPassword(email, password)
                .addOnCompleteListener(
                        task -> {
                            if (!isAdded() || getView() == null || getView() != requestView) {
                                return;
                            }
                            FirebaseUser account =
                                    task.isSuccessful() ? task.getResult().getUser() : null;
                            if (!task.isSuccessful() || account == null) {
                                String message =
                                        task.getException() instanceof FirebaseNetworkException
                                                ? "Không kết nối được. Vui lòng thử lại."
                                                : "Email hoặc mật khẩu chưa đúng.";
                                showLoginError(message);
                                return;
                            }
                            FirebaseUser signedIn = mAuth.getCurrentUser();
                            if (signedIn == null || !signedIn.getUid().equals(account.getUid())) {
                                return;
                            }
                            AccountRouter.fetchRole(requireActivity(), account)
                                    .addOnCompleteListener(
                                            profile -> {
                                                if (!isAdded()
                                                        || getView() == null
                                                        || getView() != requestView) {
                                                    return;
                                                }
                                                FirebaseUser current = mAuth.getCurrentUser();
                                                if (current == null
                                                        || !current.getUid()
                                                                .equals(account.getUid())) {
                                                    return;
                                                }
                                                if (profile.isSuccessful()) {
                                                    AccountRouter.open(
                                                            requireActivity(), profile.getResult());
                                                } else {
                                                    mAuth.signOut();
                                                    showLoginError(
                                                            "Chưa xác minh được hồ sơ tài khoản. Vui lòng thử lại.");
                                                }
                                            });
                        });
    }

    private void showLoginError(String message) {
        setLoading(false);
        tvLoginError.setText(message);
        tvLoginError.setVisibility(View.VISIBLE);
    }
}
