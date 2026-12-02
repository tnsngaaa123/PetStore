package com.example.petstore.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;
import androidx.viewpager2.widget.ViewPager2;

import com.example.petstore.R;
import com.example.petstore.adapter.OnboardingAdapter;
import com.example.petstore.model.OnboardingItem;

import me.relex.circleindicator.CircleIndicator3;

import java.util.ArrayList;
import java.util.List;

public class OnboardingFragment extends Fragment {

    private ViewPager2 viewPager;
    private Button btnNext;
    private TextView tvSkip;
    private OnboardingAdapter adapter;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_onboarding, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        SharedPreferences sharedPreferences =
                requireActivity().getSharedPreferences("AppPrefs", Context.MODE_PRIVATE);
        boolean isFirstTime = sharedPreferences.getBoolean("isFirstTime", true);
        if (!isFirstTime) {
            navigateToLogin();
            return;
        }
        viewPager = view.findViewById(R.id.viewPagerOnboarding);
        btnNext = view.findViewById(R.id.btnNext);
        tvSkip = view.findViewById(R.id.tvSkip);
        CircleIndicator3 indicator = view.findViewById(R.id.indicator);
        setupOnboardingItems();
        indicator.setViewPager(viewPager);
        viewPager.registerOnPageChangeCallback(
                new ViewPager2.OnPageChangeCallback() {

                    @Override
                    public void onPageSelected(int position) {
                        if (position == adapter.getItemCount() - 1) {
                            btnNext.setText("Bắt đầu");
                        } else {
                            btnNext.setText("Tiếp theo");
                        }
                    }
                });
        btnNext.setOnClickListener(
                v -> {
                    if (viewPager.getCurrentItem() + 1 < adapter.getItemCount()) {
                        viewPager.setCurrentItem(viewPager.getCurrentItem() + 1);
                    } else {
                        completeOnboarding();
                    }
                });
        tvSkip.setOnClickListener(v -> completeOnboarding());
    }

    private void setupOnboardingItems() {
        List<OnboardingItem> items = new ArrayList<>();
        items.add(
                new OnboardingItem(
                        R.drawable.ic_pet_store,
                        "Mua sắm cho thú cưng",
                        "Tìm thức ăn và phụ kiện, chọn số lượng rồi đặt hàng trong app."));
        items.add(
                new OnboardingItem(
                        R.drawable.ic_pet_care,
                        "Đặt lịch chăm sóc",
                        "Chọn chi nhánh, lịch gửi và hình thức đưa đón phù hợp."));
        items.add(
                new OnboardingItem(
                        R.drawable.ic_pet_spark,
                        "Gợi ý giống qua ảnh",
                        "AI hỗ trợ điền giống chó, mèo khi tạo hồ sơ chăm sóc."));
        adapter = new OnboardingAdapter(items);
        viewPager.setAdapter(adapter);
    }

    private void completeOnboarding() {
        SharedPreferences sharedPreferences =
                requireActivity().getSharedPreferences("AppPrefs", Context.MODE_PRIVATE);
        sharedPreferences.edit().putBoolean("isFirstTime", false).apply();
        navigateToLogin();
    }

    private void navigateToLogin() {
        if (getView() != null) {
            Navigation.findNavController(getView()).navigate(R.id.action_onboarding_to_login);
        }
    }
}
