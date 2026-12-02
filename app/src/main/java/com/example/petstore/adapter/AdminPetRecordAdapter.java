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
import com.example.petstore.admin.CareCustomer;
import com.example.petstore.room.PetRecord;
import com.example.petstore.utils.StatusBadge;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class AdminPetRecordAdapter
        extends RecyclerView.Adapter<AdminPetRecordAdapter.RecordViewHolder> {

    public interface OnRecordClickListener {

        void onRecordClick(PetRecord record);
    }

    private Map<String, CareCustomer> customers = Collections.emptyMap();
    private List<PetRecord> records = Collections.emptyList();
    private final Set<String> processing = new HashSet<>();
    private final OnRecordClickListener listener;

    public AdminPetRecordAdapter(OnRecordClickListener listener) {
        this.listener = listener;
    }

    public void updateData(List<PetRecord> records, Map<String, CareCustomer> customers) {
        this.records = records;
        this.customers = customers;
        notifyDataSetChanged();
    }

    public boolean setBusy(String recordId, boolean busy) {
        boolean changed = busy ? processing.add(recordId) : processing.remove(recordId);
        if (changed) {
            for (int index = 0; index < records.size(); index++) {
                if (recordId.equals(records.get(index).firestoreId)) {
                    notifyItemChanged(index);
                    break;
                }
            }
        }
        return changed;
    }

    @NonNull
    @Override
    public RecordViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new RecordViewHolder(
                LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_admin_pet_record, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecordViewHolder holder, int position) {
        PetRecord record = records.get(position);
        holder.name.setText(record.petName);
        holder.meta.setText(record.petBreed + " · " + record.petAge + " tuổi");
        CareCustomer customer = customers.get(record.ownerUid);
        if (customer == null) {
            holder.customer.setText(R.string.care_customer_unavailable_short);
        } else {
            holder.customer.setText(
                    holder.itemView
                            .getResources()
                            .getString(
                                    R.string.care_customer_row,
                                    customer.name.isEmpty()
                                            ? holder.itemView
                                                    .getResources()
                                                    .getString(R.string.care_customer_unknown)
                                            : customer.name,
                                    customer.phone.isEmpty()
                                            ? holder.itemView
                                                    .getResources()
                                                    .getString(R.string.care_no_customer_phone)
                                            : customer.phone));
        }
        holder.details.setText(
                record.branchName + "\n" + record.startDate + " – " + record.endDate);
        StatusBadge.care(holder.status, record.status, "Chờ duyệt");
        holder.open.setEnabled(!processing.contains(record.firestoreId));
        holder.open.setContentDescription("Xem hồ sơ của " + record.petName);
        holder.open.setOnClickListener(view -> listener.onRecordClick(record));
        Glide.with(holder.image)
                .load(record.imageModel())
                .placeholder(R.drawable.ic_pet_care_tile)
                .error(R.drawable.ic_pet_care_tile)
                .centerCrop()
                .into(holder.image);
    }

    @Override
    public int getItemCount() {
        return records.size();
    }

    static final class RecordViewHolder extends RecyclerView.ViewHolder {

        final TextView name, meta, details, status, customer;
        final ImageView image;
        final Button open;

        RecordViewHolder(View view) {
            super(view);
            customer = view.findViewById(R.id.tvAdminPetCustomer);
            name = view.findViewById(R.id.tvAdminPetName);
            meta = view.findViewById(R.id.tvAdminPetMeta);
            details = view.findViewById(R.id.tvAdminPetDetails);
            status = view.findViewById(R.id.tvAdminPetStatus);
            image = view.findViewById(R.id.imgAdminPet);
            open = view.findViewById(R.id.btnAdminPetDetails);
        }
    }
}
