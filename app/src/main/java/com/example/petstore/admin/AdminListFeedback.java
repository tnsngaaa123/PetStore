package com.example.petstore.admin;

import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;

import com.example.petstore.R;

final class AdminListFeedback {

    private final View container;
    private final View progress;
    private final ImageView icon;
    private final TextView title;
    private final TextView message;
    private final View retryButton;

    AdminListFeedback(View screen) {
        container = screen.findViewById(R.id.admin_feedback);
        progress = container.findViewById(R.id.admin_feedback_progress);
        icon = container.findViewById(R.id.admin_feedback_icon);
        title = container.findViewById(R.id.admin_feedback_title);
        message = container.findViewById(R.id.admin_feedback_message);
        retryButton = container.findViewById(R.id.admin_feedback_retry);
    }

    void loading(String label) {
        show(0, label, null, null);
    }

    void show(
            @DrawableRes int drawable,
            String heading,
            @Nullable String detail,
            @Nullable Runnable retry) {
        title.setText(heading);
        message.setText(detail);
        message.setVisibility(detail == null ? View.GONE : View.VISIBLE);
        icon.setImageResource(drawable);
        icon.setVisibility(drawable == 0 ? View.GONE : View.VISIBLE);
        progress.setVisibility(drawable == 0 ? View.VISIBLE : View.GONE);
        retryButton.setVisibility(retry == null ? View.GONE : View.VISIBLE);
        retryButton.setOnClickListener(retry == null ? null : v -> retry.run());
        container.setVisibility(View.VISIBLE);
    }

    void hide() {
        container.setVisibility(View.GONE);
    }
}
