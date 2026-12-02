package com.example.petstore.ui;

import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.petstore.R;
import com.google.android.material.button.MaterialButton;

public class EmailVerificationSentActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            setContentView(R.layout.activity_email_verification_sent);
            TextView btnBack = findViewById(R.id.btnBackSuccess);
            MaterialButton btnReturnProfile = findViewById(R.id.btnReturnProfile);
            if (btnBack != null) {
                btnBack.setOnClickListener(v -> finish());
            }
            if (btnReturnProfile != null) {
                btnReturnProfile.setOnClickListener(v -> finish());
            }
        } catch (Exception e) {
            Toast.makeText(this, "Lỗi giao diện: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }
}
