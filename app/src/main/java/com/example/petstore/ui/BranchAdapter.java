package com.example.petstore.ui;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;

import java.util.List;

public class BranchAdapter extends RecyclerView.Adapter<BranchAdapter.BranchViewHolder> {

    private List<Branch> branchList;
    private Context context;
    private OnBranchSelectedListener listener;

    public interface OnBranchSelectedListener {

        void onSelected(Branch branch);
    }

    public BranchAdapter(
            Context context, List<Branch> branchList, OnBranchSelectedListener listener) {
        this.context = context;
        this.branchList = branchList;
        this.listener = listener;
    }

    public void updateList(List<Branch> newList) {
        branchList = newList;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public BranchViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_branch, parent, false);
        return new BranchViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull BranchViewHolder holder, int position) {
        Branch branch = branchList.get(position);
        holder.tvBranchName.setText(branch.name);
        holder.tvAddress.setText("📍 " + branch.address);
        holder.tvPhone.setText("📞 " + branch.phone);
        if (branch.distance >= 0) {
            String prefix = branch.distanceEstimated ? "Ước tính %.1f km" : "Cách %.1f km";
            holder.tvDistance.setText(
                    String.format(
                            java.util.Locale.forLanguageTag("vi-VN"), prefix, branch.distance));
        } else {
            holder.tvDistance.setText("Chưa có khoảng cách");
        }
        holder.btnDirection.setOnClickListener(
                v -> {
                    Uri navigationUri =
                            Uri.parse(
                                    "google.navigation:q="
                                            + branch.lat
                                            + ","
                                            + branch.lng
                                            + "&mode=d");
                    Intent mapIntent = new Intent(Intent.ACTION_VIEW, navigationUri);
                    mapIntent.setPackage("com.google.android.apps.maps");
                    try {
                        context.startActivity(mapIntent);
                    } catch (Exception e) {
                        String fallbackUrl =
                                "https://www.google.com/maps/dir/?api=1&destination="
                                        + branch.lat
                                        + ","
                                        + branch.lng;
                        Intent browserIntent =
                                new Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl));
                        try {
                            context.startActivity(browserIntent);
                        } catch (ActivityNotFoundException | SecurityException unavailable) {
                            Toast.makeText(context, R.string.map_unavailable, Toast.LENGTH_LONG)
                                    .show();
                        }
                    }
                });
        holder.itemView.setOnClickListener(
                v -> {
                    if (listener != null) {
                        listener.onSelected(branch);
                    }
                });
    }

    @Override
    public int getItemCount() {
        return branchList.size();
    }

    static class BranchViewHolder extends RecyclerView.ViewHolder {

        TextView tvBranchName, tvAddress, tvPhone, tvDistance, btnDirection;

        public BranchViewHolder(@NonNull View itemView) {
            super(itemView);
            tvBranchName = itemView.findViewById(R.id.tvBranchName);
            tvAddress = itemView.findViewById(R.id.tvAddress);
            tvPhone = itemView.findViewById(R.id.tvPhone);
            btnDirection = itemView.findViewById(R.id.btnDirection);
            tvDistance = itemView.findViewById(R.id.tvDistance);
        }
    }
}
