package com.example.petstore.utils;

import android.content.Context;
import android.widget.Button;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.widget.TextViewCompat;

import com.example.petstore.R;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class DialogActions {

    private DialogActions() {}

    public static AlertDialog showDanger(MaterialAlertDialogBuilder builder) {
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> danger(dialog, AlertDialog.BUTTON_POSITIVE));
        dialog.show();
        return dialog;
    }

    public static void danger(AlertDialog dialog, int which) {
        Button button = dialog.getButton(which);
        if (button == null) {
            return;
        }
        regular(button);
        Context context = button.getContext();
        button.setTextColor(ContextCompat.getColorStateList(context, R.color.pet_danger_text));
        if (button instanceof MaterialButton) {
            ((MaterialButton) button)
                    .setIconTint(ContextCompat.getColorStateList(context, R.color.pet_danger_text));
        }
    }

    public static void regular(Button button) {
        if (button == null) {
            return;
        }
        Context context = button.getContext();
        TextViewCompat.setTextAppearance(button, R.style.PetButtonText);
        button.setTypeface(ResourcesCompat.getFont(context, R.font.pet_type_600));
        button.setTextColor(ContextCompat.getColorStateList(context, R.color.pet_brand_text));
        button.setAllCaps(false);
        float density = context.getResources().getDisplayMetrics().density;
        button.setMinHeight(Math.round(48 * density));
        button.setPadding(
                Math.round(16 * density),
                Math.round(12 * density),
                Math.round(16 * density),
                Math.round(12 * density));
    }
}
