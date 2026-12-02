package com.example.petstore.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.example.petstore.R;
import com.example.petstore.room.PetRecord;
import com.example.petstore.utils.StatusBadge;

import java.util.Collections;
import java.util.List;

public class PetRecordAdapter extends RecyclerView.Adapter<PetRecordAdapter.PetViewHolder> {

    public interface OnRecordActionListener {

        void onViewRecord(PetRecord record);

        void onPickupEarly(PetRecord record);
    }

    private final OnRecordActionListener listener;
    private List<PetRecord> records = Collections.emptyList();

    public PetRecordAdapter(OnRecordActionListener listener) {
        this.listener = listener;
    }

    public void updateData(List<PetRecord> records) {
        this.records = records;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public PetViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new PetViewHolder(
                LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_pet_record, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull PetViewHolder holder, int position) {
        PetRecord record = records.get(position);
        holder.name.setText(record.petName);
        holder.meta.setText(record.petBreed + " · " + record.petAge + " tuổi");
        StatusBadge.care(holder.status, record.status, "Đang chờ tiếp nhận");
        String pickup = record.pickupStatusLabel();
        holder.sync.setText(pickup.isEmpty() ? "Chờ đồng bộ" : pickup);
        holder.sync.setVisibility(
                record.syncStatus == PetRecord.SYNCED && pickup.isEmpty()
                        ? View.GONE
                        : View.VISIBLE);
        Glide.with(holder.image)
                .load(record.imageModel())
                .placeholder(R.drawable.ic_pet_care_tile)
                .error(R.drawable.ic_pet_care_tile)
                .centerCrop()
                .into(holder.image);
        holder.itemView.setOnClickListener(v -> listener.onViewRecord(record));
        holder.action.setVisibility(record.canPickUpEarly() ? View.VISIBLE : View.GONE);
        holder.action.setOnClickListener(v -> listener.onPickupEarly(record));
    }

    @Override
    public int getItemCount() {
        return records.size();
    }

    static class PetViewHolder extends RecyclerView.ViewHolder {

        final ImageView image;
        final TextView name, meta, status, sync;
        final Button action;

        PetViewHolder(View itemView) {
            super(itemView);
            image = itemView.findViewById(R.id.imgItemPetAvatar);
            name = itemView.findViewById(R.id.tvItemPetName);
            meta = itemView.findViewById(R.id.tvItemPetMeta);
            status = itemView.findViewById(R.id.tvItemStatus);
            sync = itemView.findViewById(R.id.tvItemSync);
            action = itemView.findViewById(R.id.btnAction);
        }
    }
}
