package com.example.petstore.ui;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.adapter.PetRecordAdapter;
import com.example.petstore.room.AppDatabase;
import com.example.petstore.room.PetRecord;
import com.example.petstore.service.PetCareRepository;
import com.example.petstore.utils.NetworkUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;

public class PetCareFragment extends Fragment implements PetRecordAdapter.OnRecordActionListener {

    private TextView offlineBanner;
    private ConnectivityManager connectivity;
    private ConnectivityManager.NetworkCallback networkCallback;
    private ListenerRegistration listener;
    private PetCareRepository repository;
    private String uid;
    private boolean cloudUnavailable;

    public PetCareFragment() {
        super(R.layout.fragment_pet_care);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        uid = PetCareRepository.currentUid();
        repository = null;
        offlineBanner = view.findViewById(R.id.tvOfflineBanner);
        TextView emptyState = view.findViewById(R.id.tvEmptyState);
        View emptyPanel = view.findViewById(R.id.careEmpty);
        RecyclerView list = view.findViewById(R.id.rvPetRecords);
        View create = view.findViewById(R.id.btnAddPet);
        if (uid == null) {
            emptyState.setText("Vui lòng đăng nhập để gửi thú cưng.");
            create.setEnabled(false);
            return;
        }
        repository = new PetCareRepository(requireContext(), uid);
        create.setOnClickListener(
                v -> startActivity(new Intent(requireContext(), AddPetRecordActivity.class)));
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        PetRecordAdapter adapter = new PetRecordAdapter(this);
        list.setAdapter(adapter);
        AppDatabase.getInstance(requireContext())
                .petRecordDao()
                .observeVisibleRecords(uid)
                .observe(
                        getViewLifecycleOwner(),
                        records -> {
                            adapter.updateData(records);
                            emptyPanel.setVisibility(records.isEmpty() ? View.VISIBLE : View.GONE);
                            list.setVisibility(records.isEmpty() ? View.GONE : View.VISIBLE);
                        });
        repository.enqueueSync();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (repository == null) {
            return;
        }
        listener =
                FirebaseFirestore.getInstance()
                        .collection(PetRecord.COLLECTION)
                        .whereEqualTo("ownerUid", uid)
                        .addSnapshotListener(
                                MetadataChanges.INCLUDE,
                                (snapshot, error) -> {
                                    if (snapshot != null) {
                                        repository.mergeCloud(snapshot);
                                        if (!snapshot.getMetadata().isFromCache()) {
                                            cloudUnavailable = false;
                                            updateNetworkBanner();
                                        }
                                    } else if (error != null) {
                                        cloudUnavailable = true;
                                        updateNetworkBanner();
                                    }
                                });
        connectivity =
                (ConnectivityManager)
                        requireContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connectivity != null) {
            networkCallback =
                    new ConnectivityManager.NetworkCallback() {

                        @Override
                        public void onAvailable(@NonNull Network network) {
                            updateNetworkBanner();
                        }

                        @Override
                        public void onLost(@NonNull Network network) {
                            updateNetworkBanner();
                        }

                        @Override
                        public void onCapabilitiesChanged(
                                @NonNull Network network,
                                @NonNull NetworkCapabilities capabilities) {
                            updateNetworkBanner();
                        }
                    };
            connectivity.registerDefaultNetworkCallback(networkCallback);
        }
        updateNetworkBanner();
    }

    private void updateNetworkBanner() {
        FragmentActivity activity = getActivity();
        if (activity == null) {
            return;
        }
        activity.runOnUiThread(
                () -> {
                    if (getView() == null) {
                        return;
                    }
                    boolean offline = !NetworkUtil.isNetworkAvailable(activity);
                    offlineBanner.setText(
                            offline
                                    ? "Bạn đang ngoại tuyến. Dữ liệu sẽ được đồng bộ khi có mạng."
                                    : "Chưa tải được hồ sơ từ máy chủ. Đang hiển thị dữ liệu trên thiết bị.");
                    offlineBanner.setVisibility(
                            offline || cloudUnavailable ? View.VISIBLE : View.GONE);
                });
    }

    @Override
    public void onStop() {
        if (listener != null) {
            listener.remove();
            listener = null;
        }
        if (networkCallback != null) {
            connectivity.unregisterNetworkCallback(networkCallback);
            networkCallback = null;
        }
        super.onStop();
    }

    @Override
    public void onViewRecord(PetRecord record) {
        Intent intent = new Intent(requireContext(), AddPetRecordActivity.class);
        intent.putExtra("record_id", record.id);
        startActivity(intent);
    }

    @Override
    public void onPickupEarly(PetRecord record) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Xin đón " + record.petName + " về sớm?")
                .setMessage("Admin sẽ xem xét yêu cầu. Bạn sẽ nhận thông báo khi có quyết định.")
                .setNegativeButton("Đóng", null)
                .setPositiveButton(
                        "Gửi yêu cầu",
                        (dialog, which) -> {
                            Context context = requireContext().getApplicationContext();
                            PetCareRepository.runLocal(
                                    () -> {
                                        boolean queued =
                                                repository.queueAction(
                                                        record.id, PetRecord.PICK_UP_EARLY);
                                        android.os.Handler main =
                                                new android.os.Handler(
                                                        android.os.Looper.getMainLooper());
                                        main.post(
                                                () ->
                                                        Toast.makeText(
                                                                        context,
                                                                        queued
                                                                                ? "Đã lưu yêu cầu đón sớm để đồng bộ."
                                                                                : "Hồ sơ đã đổi trạng thái.",
                                                                        Toast.LENGTH_SHORT)
                                                                .show());
                                    });
                        })
                .show();
    }
}
