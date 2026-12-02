package com.example.petstore.admin;

import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.example.petstore.R;
import com.example.petstore.commerce.Commerce;
import com.example.petstore.room.PetRecord;
import com.example.petstore.utils.StatusBadge;

public final class CareRecordDetails {

    private CareRecordDetails() {}

    public static void bind(View view, PetRecord record) {
        value(view, R.id.tvCareDetailPetName, record.petName, R.string.care_not_recorded);
        TextView meta = view.findViewById(R.id.tvCareDetailPetMeta);
        meta.setText(
                view.getResources()
                        .getString(
                                R.string.care_pet_meta,
                                fallback(view, record.petBreed, R.string.care_not_recorded),
                                record.petAge));
        StatusBadge.care(view.findViewById(R.id.tvCareDetailStatus), record.status, "Chờ duyệt");
        TextView pickup = view.findViewById(R.id.tvCareDetailPickup);
        pickup.setText(record.pickupStatusLabel());
        pickup.setVisibility(record.pickupStatusLabel().isEmpty() ? View.GONE : View.VISIBLE);
        ImageView image = view.findViewById(R.id.imgCareDetailPet);
        Glide.with(image)
                .load(record.imageModel())
                .placeholder(R.drawable.ic_pet_care_tile)
                .error(R.drawable.ic_pet_care_tile)
                .centerCrop()
                .into(image);
        value(view, R.id.tvCareStartDate, record.startDate, R.string.care_not_recorded);
        value(view, R.id.tvCareEndDate, record.endDate, R.string.care_not_recorded);
        value(view, R.id.tvCareBranch, record.branchName, R.string.care_not_recorded);
        value(view, R.id.tvCareSend, record.sendMethod, R.string.care_not_recorded);
        value(view, R.id.tvCareReturn, record.postCareMethod, R.string.care_not_recorded);
        value(view, R.id.tvCareFood, record.foodType, R.string.care_not_recorded);
        value(view, R.id.tvCareMedical, record.medicalHistory, R.string.care_not_recorded);
        ((TextView) view.findViewById(R.id.tvCareTotal)).setText(Commerce.money(record.totalCost));
        boolean pending = PetRecord.PENDING.equals(record.status);
        boolean pickupRequested = record.hasPendingPickup();
        boolean caring = PetRecord.CARING.equals(record.status);
        TextView reject = view.findViewById(R.id.btnCareReject);
        reject.setVisibility(pending || pickupRequested ? View.VISIBLE : View.GONE);
        reject.setText(pickupRequested ? R.string.care_reject_pickup : R.string.care_reject);
        TextView approve = view.findViewById(R.id.btnCareApprove);
        approve.setVisibility(pending || pickupRequested || caring ? View.VISIBLE : View.GONE);
        if (pending) {
            approve.setText(R.string.care_approve);
        } else if (pickupRequested) {
            approve.setText(R.string.care_approve_pickup);
        } else {
            approve.setText(R.string.care_complete);
        }
        view.findViewById(R.id.btnCareDetailsDone)
                .setVisibility(pending || pickupRequested || caring ? View.GONE : View.VISIBLE);
    }

    public static void customer(View view, CareCustomer customer, String message) {
        value(
                view,
                R.id.tvCareCustomerName,
                customer == null ? null : customer.name,
                R.string.care_customer_unset);
        value(
                view,
                R.id.tvCareCustomerPhone,
                customer == null ? null : customer.phone,
                R.string.care_customer_unset);
        value(
                view,
                R.id.tvCareCustomerAddress,
                customer == null ? null : customer.address,
                R.string.care_customer_unset);
        TextView status = view.findViewById(R.id.tvCareCustomerMessage);
        status.setText(message);
        status.setVisibility(message == null || message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static void value(View view, int id, String text, int missing) {
        ((TextView) view.findViewById(id)).setText(fallback(view, text, missing));
    }

    private static String fallback(View view, String text, int missing) {
        return text == null || text.trim().isEmpty()
                ? view.getResources().getString(missing)
                : text;
    }
}
