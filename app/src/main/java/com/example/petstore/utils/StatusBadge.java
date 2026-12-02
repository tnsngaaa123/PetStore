package com.example.petstore.utils;

import android.widget.TextView;

import androidx.annotation.ColorRes;
import androidx.core.content.ContextCompat;

import com.example.petstore.R;
import com.example.petstore.room.PetRecord;

public final class StatusBadge {

    private StatusBadge() {}

    public static void set(
            TextView badge, String label, @ColorRes int foreground, @ColorRes int background) {
        badge.setText(label);
        badge.setTextColor(ContextCompat.getColor(badge.getContext(), foreground));
        badge.setBackgroundTintList(
                ContextCompat.getColorStateList(badge.getContext(), background));
    }

    public static String careLabel(String status, String pendingLabel) {
        if (PetRecord.CARING.equals(status)) {
            return "Đang chăm sóc";
        }
        if (PetRecord.COMPLETED.equals(status)) {
            return "Đã hoàn tất";
        }
        if (PetRecord.REJECTED.equals(status)) {
            return "Đã từ chối";
        }
        return pendingLabel;
    }

    public static void care(TextView badge, String status, String pendingLabel) {
        int foreground = R.color.pet_accent;
        int background = R.color.pet_accent_container;
        if (PetRecord.CARING.equals(status)) {
            foreground = R.color.pet_info;
            background = R.color.pet_info_container;
        } else if (PetRecord.COMPLETED.equals(status)) {
            foreground = R.color.pet_success;
            background = R.color.pet_success_container;
        } else if (PetRecord.REJECTED.equals(status)) {
            foreground = R.color.pet_on_error_container;
            background = R.color.pet_error_container;
        }
        set(badge, careLabel(status, pendingLabel), foreground, background);
    }
}
