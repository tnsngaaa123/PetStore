package com.example.petstore.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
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
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseUser;

public class ChangeEmailActivity extends AppCompatActivity {

    private EditText edtOldEmail, edtCurrentPassword, edtNewEmail;
    private Button btnChangeEmail;
    private ProgressBar progressBar;
    private TextView btnBack;
    private FirebaseUser currentUser;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_change_email);
        currentUser = FirebaseAuth.getInstance().getCurrentUser();
        edtOldEmail = findViewById(R.id.edtOldEmail);
        edtCurrentPassword = findViewById(R.id.edtCurrentPassword);
        edtNewEmail = findViewById(R.id.edtNewEmail);
        btnChangeEmail = findViewById(R.id.btnChangeEmail);
        progressBar = findViewById(R.id.progressBar);
        btnBack = findViewById(R.id.btnBack);
        btnBack.setOnClickListener(v -> finish());
        btnChangeEmail.setOnClickListener(v -> handleChangeEmail());
    }

    private void setLoading(boolean isLoading) {
        if (isLoading) {
            btnChangeEmail.setText("");
            btnChangeEmail.setEnabled(false);
            progressBar.setVisibility(View.VISIBLE);
        } else {
            btnChangeEmail.setText("Xác nhận");
            btnChangeEmail.setEnabled(true);
            progressBar.setVisibility(View.GONE);
        }
    }

    private void handleChangeEmail() {
        if (currentUser == null || currentUser.getEmail() == null) {
            Toast.makeText(
                            this,
                            "Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại!",
                            Toast.LENGTH_SHORT)
                    .show();
            finish();
            return;
        }
        String oldEmail = edtOldEmail.getText().toString().trim();
        String currentPassword = edtCurrentPassword.getText().toString().trim();
        String newEmail = edtNewEmail.getText().toString().trim();
        if (TextUtils.isEmpty(oldEmail)) {
            Toast.makeText(this, "Vui lòng nhập Email hiện tại", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!oldEmail.equalsIgnoreCase(currentUser.getEmail())) {
            Toast.makeText(this, "Email hiện tại không chính xác", Toast.LENGTH_SHORT).show();
            return;
        }
        if (TextUtils.isEmpty(currentPassword)) {
            Toast.makeText(this, "Vui lòng nhập mật khẩu", Toast.LENGTH_SHORT).show();
            return;
        }
        if (TextUtils.isEmpty(newEmail)
                || !android.util.Patterns.EMAIL_ADDRESS.matcher(newEmail).matches()) {
            Toast.makeText(this, "Email mới không hợp lệ", Toast.LENGTH_SHORT).show();
            return;
        }
        if (newEmail.equalsIgnoreCase(oldEmail)) {
            Toast.makeText(this, "Email mới không được trùng với Email cũ!", Toast.LENGTH_SHORT)
                    .show();
            return;
        }
        setLoading(true);
        AuthCredential credential = EmailAuthProvider.getCredential(oldEmail, currentPassword);
        currentUser
                .reauthenticate(credential)
                .addOnCompleteListener(
                        reauthTask -> {
                            if (reauthTask.isSuccessful()) {
                                currentUser
                                        .verifyBeforeUpdateEmail(newEmail)
                                        .addOnCompleteListener(
                                                task -> {
                                                    setLoading(false);
                                                    if (task.isSuccessful()) {
                                                        try {
                                                            Intent intent =
                                                                    new Intent(
                                                                            ChangeEmailActivity
                                                                                    .this,
                                                                            EmailVerificationSentActivity
                                                                                    .class);
                                                            startActivity(intent);
                                                            finish();
                                                        } catch (ActivityNotFoundException e) {
                                                            Toast.makeText(
                                                                            ChangeEmailActivity
                                                                                    .this,
                                                                            "Vui lòng kiểm tra hộp thư Email của bạn để xác nhận!",
                                                                            Toast.LENGTH_LONG)
                                                                    .show();
                                                            finish();
                                                        }
                                                    } else {
                                                        Exception exception = task.getException();
                                                        if (exception
                                                                instanceof
                                                                FirebaseAuthUserCollisionException) {
                                                            Toast.makeText(
                                                                            ChangeEmailActivity
                                                                                    .this,
                                                                            "Email này đã được đăng ký bởi một tài khoản khác!",
                                                                            Toast.LENGTH_LONG)
                                                                    .show();
                                                        } else {
                                                            Toast.makeText(
                                                                            ChangeEmailActivity
                                                                                    .this,
                                                                            "Lỗi: "
                                                                                    + (exception
                                                                                                    != null
                                                                                            ? exception
                                                                                                    .getMessage()
                                                                                            : "Không thể đổi email"),
                                                                            Toast.LENGTH_SHORT)
                                                                    .show();
                                                        }
                                                    }
                                                });
                            } else {
                                setLoading(false);
                                Toast.makeText(
                                                ChangeEmailActivity.this,
                                                "Mật khẩu hiện tại không chính xác!",
                                                Toast.LENGTH_SHORT)
                                        .show();
                            }
                        });
    }
}
