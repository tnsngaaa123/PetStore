package com.example.petstore.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.example.petstore.HomeActivity;
import com.example.petstore.R;

public class ThankYouActivity extends AppCompatActivity {

    private View btnBackToCart;
    private Button btnBackHome;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_thank_you);
        initViews();
        setupListeners();
        // Quay về trang chủ khi bấm Back để tránh đặt trùng đơn.
        getOnBackPressedDispatcher()
                .addCallback(
                        this,
                        new OnBackPressedCallback(true) {

                            @Override
                            public void handleOnBackPressed() {
                                navigateToHome();
                            }
                        });
    }

    private void initViews() {
        btnBackToCart = findViewById(R.id.btnBackToCart);
        btnBackHome = findViewById(R.id.btnBackHome);
    }

    private void setupListeners() {
        if (btnBackToCart != null) {
            btnBackToCart.setOnClickListener(v -> finish());
        }
        if (btnBackHome != null) {
            btnBackHome.setOnClickListener(v -> navigateToHome());
        }
    }

    private void navigateToHome() {
        Intent intent = new Intent(ThankYouActivity.this, HomeActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        finish();
    }
}
