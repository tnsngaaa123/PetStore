package com.example.petstore.ui;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.petstore.R;
import com.example.petstore.utils.NetworkUtil;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class BranchListActivity extends AppCompatActivity {

    private TextView btnBack;
    private Spinner spinProvince, spinDistrict;
    private RecyclerView rvBranches;
    private Button btnSearchBranch;
    private BranchAdapter adapter;
    private List<Branch> allBranches = new ArrayList<>();
    private List<Branch> filteredBranches = new ArrayList<>();
    private String[] provinces = {"Thành phố Hồ Chí Minh"};
    private String[] districts = {"Tất cả", "Quận 1", "Gò Vấp", "Thành phố Thủ Đức"};
    private static final int LOCATION_PERMISSION_REQUEST_CODE = 100;
    private LocationManager locationManager;
    private LocationListener locationListener;
    private final ExecutorService routeExecutor = Executors.newFixedThreadPool(4);
    private long locationVersion;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_branch_list);
        initData();
        initViews();
        setupSpinners();
        filterBranches();
        checkLocationPermissionAndRequestLiveLocation();
    }

    private void initData() {
        allBranches.add(
                new Branch(
                        "(HCM) Chi nhánh Quận 1",
                        "123 Nguyễn Trãi, P. Bến Thành, Quận 1, HCM",
                        "0123456789",
                        "Thành phố Hồ Chí Minh",
                        "Quận 1",
                        10.7769,
                        106.7009));
        allBranches.add(
                new Branch(
                        "(HCM) Chi nhánh Gò Vấp",
                        "456 Quang Trung, P. 10, Gò Vấp, HCM",
                        "0987654321",
                        "Thành phố Hồ Chí Minh",
                        "Gò Vấp",
                        10.8383,
                        106.6661));
        allBranches.add(
                new Branch(
                        "(HCM) Bình Chiểu",
                        "1089/4/2A đường Tỉnh Lộ 43, Thành phố Thủ Đức, HCM",
                        "02873081088",
                        "Thành phố Hồ Chí Minh",
                        "Thành phố Thủ Đức",
                        10.8872,
                        106.7329));
        allBranches.add(
                new Branch(
                        "(HCM) DP Linh Chiểu 2",
                        "106B Đường 17, P. Linh Chiểu, Thành phố Thủ Đức, HCM",
                        "0393822033",
                        "Thành phố Hồ Chí Minh",
                        "Thành phố Thủ Đức",
                        10.8541,
                        106.7645));
    }

    private void initViews() {
        btnBack = findViewById(R.id.btnBack);
        spinProvince = findViewById(R.id.spinProvince);
        spinDistrict = findViewById(R.id.spinDistrict);
        btnSearchBranch = findViewById(R.id.btnSearchBranch);
        rvBranches = findViewById(R.id.rvBranches);
        rvBranches.setLayoutManager(new LinearLayoutManager(this));
        adapter =
                new BranchAdapter(
                        this,
                        filteredBranches,
                        branch -> {
                            Intent returnIntent = new Intent();
                            returnIntent.putExtra("SELECTED_BRANCH_NAME", branch.name);
                            returnIntent.putExtra("selected_branch", branch.name);
                            returnIntent.putExtra("branch_distance", branch.distance);
                            returnIntent.putExtra(
                                    "branch_distance_estimated", branch.distanceEstimated);
                            setResult(RESULT_OK, returnIntent);
                            finish();
                        });
        rvBranches.setAdapter(adapter);
        btnSearchBranch.setOnClickListener(v -> filterBranches());
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> finish());
        }
    }

    private void setupSpinners() {
        ArrayAdapter<String> provAdapter =
                new ArrayAdapter<>(this, R.layout.item_pet_dropdown, provinces);
        spinProvince.setAdapter(provAdapter);
        ArrayAdapter<String> distAdapter =
                new ArrayAdapter<>(this, R.layout.item_pet_dropdown, districts);
        spinDistrict.setAdapter(distAdapter);
    }

    private void filterBranches() {
        String selectedDist = spinDistrict.getSelectedItem().toString();
        filteredBranches.clear();
        for (Branch b : allBranches) {
            if (selectedDist.equals("Tất cả") || b.district.equals(selectedDist)) {
                filteredBranches.add(b);
            }
        }
        if (adapter != null) {
            adapter.updateList(filteredBranches);
        }
    }

    private void checkLocationPermissionAndRequestLiveLocation() {
        if (hasLocationPermission()) {
            startLocationUpdates();
        } else {
            ActivityCompat.requestPermissions(
                    this,
                    new String[] {
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    },
                    LOCATION_PERMISSION_REQUEST_CODE);
        }
    }

    private boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                        == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(
                                this, Manifest.permission.ACCESS_COARSE_LOCATION)
                        == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_PERMISSION_REQUEST_CODE && hasLocationPermission()) {
            startLocationUpdates();
        }
    }

    private void startLocationUpdates() {
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager == null) {
            return;
        }
        locationListener =
                new LocationListener() {

                    @Override
                    public void onLocationChanged(@NonNull Location location) {
                        updateDistances(location);
                    }

                    @Override
                    public void onProviderEnabled(@NonNull String provider) {}

                    @Override
                    public void onProviderDisabled(@NonNull String provider) {}

                    @Override
                    public void onStatusChanged(String provider, int status, Bundle extras) {}
                };
        Location recent = null;
        for (String provider : locationManager.getProviders(true)) {
            if (!LocationManager.GPS_PROVIDER.equals(provider)
                    && !LocationManager.NETWORK_PROVIDER.equals(provider)) {
                continue;
            }
            try {
                Location cached = locationManager.getLastKnownLocation(provider);
                if (cached != null && (recent == null || cached.getTime() > recent.getTime())) {
                    recent = cached;
                }
                locationManager.requestSingleUpdate(provider, locationListener, getMainLooper());
            } catch (SecurityException | IllegalArgumentException ignored) {
                // Nguồn định vị này không dùng được với quyền vị trí hiện tại.
            }
        }
        long maxCacheAgeNanos = java.util.concurrent.TimeUnit.MINUTES.toNanos(5);
        if (recent != null
                && SystemClock.elapsedRealtimeNanos() - recent.getElapsedRealtimeNanos()
                        <= maxCacheAgeNanos) {
            updateDistances(recent);
        }
    }

    private void updateDistances(Location origin) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        long version = ++locationVersion;
        boolean online = NetworkUtil.isNetworkAvailable(this);
        for (Branch branch : allBranches) {
            float[] result = new float[1];
            Location.distanceBetween(
                    origin.getLatitude(), origin.getLongitude(), branch.lat, branch.lng, result);
            branch.distance = result[0] / 1000.0;
            branch.distanceEstimated = true;
            if (online) {
                routeExecutor.execute(() -> updateDrivingDistance(origin, branch, version));
            }
        }
        adapter.notifyDataSetChanged();
    }

    private void updateDrivingDistance(Location origin, Branch branch, long version) {
        HttpURLConnection connection = null;
        try {
            URL url =
                    new URL(
                            "https://router.project-osrm.org/route/v1/driving/"
                                    + origin.getLongitude()
                                    + ","
                                    + origin.getLatitude()
                                    + ";"
                                    + branch.lng
                                    + ","
                                    + branch.lat
                                    + "?overview=false");
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestProperty("Accept", "application/json");
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return;
            }
            StringBuilder response = new StringBuilder();
            try (BufferedReader reader =
                    new BufferedReader(new InputStreamReader(connection.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
            }
            JSONArray routes = new JSONObject(response.toString()).getJSONArray("routes");
            if (routes.length() > 0) {
                double kilometers = routes.getJSONObject(0).getDouble("distance") / 1000;
                runOnUiThread(
                        () -> {
                            if (!isFinishing() && !isDestroyed() && locationVersion == version) {
                                branch.distance = kilometers;
                                branch.distanceEstimated = false;
                                adapter.notifyDataSetChanged();
                            }
                        });
            }
        } catch (java.io.IOException | org.json.JSONException ignored) {
            // Giữ khoảng cách GPS có nhãn ước tính khi không lấy được tuyến đường.
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    @Override
    protected void onDestroy() {
        routeExecutor.shutdownNow();
        super.onDestroy();
        if (locationManager != null && locationListener != null) {
            try {
                locationManager.removeUpdates(locationListener);
            } catch (SecurityException e) {
                e.printStackTrace();
            }
        }
    }
}
