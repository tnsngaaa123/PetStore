package com.example.petstore.ui;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.petstore.R;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.EmailAuthProvider;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

public class ChangePasswordActivity extends AppCompatActivity {

    private EditText edtOldPassword, edtNewPassword, edtConfirmNewPassword;
    private Button btnChangePassword;
    private ProgressBar progressBar;
    private TextView btnBack;
    private FirebaseUser currentUser;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_change_password);
        currentUser = FirebaseAuth.getInstance().getCurrentUser();
        edtOldPassword = findViewById(R.id.edtOldPassword);
        edtNewPassword = findViewById(R.id.edtNewPassword);
        edtConfirmNewPassword = findViewById(R.id.edtConfirmNewPassword);
        btnChangePassword = findViewById(R.id.btnChangePassword);
        progressBar = findViewById(R.id.progressBar);
        btnBack = findViewById(R.id.btnBack);
        btnBack.setOnClickListener(v -> finish());
        btnChangePassword.setOnClickListener(v -> handleChangePassword());
    }

    private void setLoading(boolean isLoading) {
        if (isLoading) {
            btnChangePassword.setText("");
            btnChangePassword.setEnabled(false);
            progressBar.setVisibility(View.VISIBLE);
        } else {
            btnChangePassword.setText("Xác nhận đổi mật khẩu");
            btnChangePassword.setEnabled(true);
            progressBar.setVisibility(View.GONE);
        }
    }

    private void handleChangePassword() {
        if (currentUser == null || currentUser.getEmail() == null) {
            Toast.makeText(this, "Phiên đăng nhập đã hết hạn", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        String oldPass = edtOldPassword.getText().toString().trim();
        String newPass = edtNewPassword.getText().toString().trim();
        String confirmPass = edtConfirmNewPassword.getText().toString().trim();
        if (TextUtils.isEmpty(oldPass)
                || TextUtils.isEmpty(newPass)
                || TextUtils.isEmpty(confirmPass)) {
            Toast.makeText(this, "Vui lòng nhập đầy đủ thông tin", Toast.LENGTH_SHORT).show();
            return;
        }
        if (newPass.length() < 6) {
            Toast.makeText(this, "Mật khẩu mới phải có ít nhất 6 ký tự", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!newPass.equals(confirmPass)) {
            Toast.makeText(this, "Mật khẩu xác nhận không khớp", Toast.LENGTH_SHORT).show();
            return;
        }
        setLoading(true);
        AuthCredential credential =
                EmailAuthProvider.getCredential(currentUser.getEmail(), oldPass);
        currentUser
                .reauthenticate(credential)
                .addOnCompleteListener(
                        task -> {
                            if (task.isSuccessful()) {
                                currentUser
                                        .updatePassword(newPass)
                                        .addOnCompleteListener(
                                                updateTask -> {
                                                    setLoading(false);
                                                    if (updateTask.isSuccessful()) {
                                                        Toast.makeText(
                                                                        ChangePasswordActivity.this,
                                                                        "Đổi mật khẩu thành công!",
                                                                        Toast.LENGTH_SHORT)
                                                                .show();
                                                        finish();
                                                    } else {
                                                        Toast.makeText(
                                                                        ChangePasswordActivity.this,
                                                                        "Lỗi: "
                                                                                + updateTask
                                                                                        .getException()
                                                                                        .getMessage(),
                                                                        Toast.LENGTH_SHORT)
                                                                .show();
                                                    }
                                                });
                            } else {
                                setLoading(false);
                                Toast.makeText(
                                                ChangePasswordActivity.this,
                                                "Mật khẩu cũ không chính xác",
                                                Toast.LENGTH_SHORT)
                                        .show();
                            }
                        });
    }
}
