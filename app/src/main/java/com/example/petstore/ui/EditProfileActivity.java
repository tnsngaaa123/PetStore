package com.example.petstore.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.petstore.R;
import com.example.petstore.utils.NetworkUtil;
import com.example.petstore.utils.UserProfileStore;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class EditProfileActivity extends AppCompatActivity {

    private static final String TAG = "EditProfileActivity";
    private static final String API_BASE_URL = "https://provinces.open-api.vn/api";
    private TextView btnBackEditProfile, tvFullAddressPreview, tvShipFeePreview;
    private EditText edtFullName, edtAge, edtGender, edtPhone;
    private EditText edtProvince, edtDistrict, edtWard, edtStreetAddress;
    private MaterialButton btnSaveProfile;
    private SharedPreferences prefs;
    private final ExecutorService networkExecutor = Executors.newFixedThreadPool(3);
    private final Map<String, Integer> provinceCodeMap = new HashMap<>();
    private final Map<String, Integer> districtCodeMap = new HashMap<>();
    private final List<String> provinceNames = new ArrayList<>();
    private final List<String> districtNames = new ArrayList<>();
    private final List<String> wardNames = new ArrayList<>();
    private int selectedProvinceCode = -1;
    private int selectedDistrictCode = -1;

    // Nhóm tỉnh thành theo bốn vùng để tính phí giao hàng.
    private final List<String> mienNamProvinces =
            Arrays.asList(
                    "Hồ Chí Minh",
                    "Bình Dương",
                    "Đồng Nai",
                    "Tây Ninh",
                    "Bình Phước",
                    "Bà Rịa - Vũng Tàu");
    private final List<String> mienTayProvinces =
            Arrays.asList(
                    "Cần Thơ",
                    "Long An",
                    "Tiền Giang",
                    "Bến Tre",
                    "Trà Vinh",
                    "Vĩnh Long",
                    "Đồng Tháp",
                    "An Giang",
                    "Kiên Giang",
                    "Hậu Giang",
                    "Sóc Trăng",
                    "Bạc Liêu",
                    "Cà Mau");
    private final List<String> mienBacProvinces =
            Arrays.asList(
                    "Hà Nội",
                    "Hải Phòng",
                    "Quảng Ninh",
                    "Bắc Ninh",
                    "Hà Nam",
                    "Hải Dương",
                    "Hưng Yên",
                    "Nam Định",
                    "Ninh Bình",
                    "Thái Bình",
                    "Vĩnh Phúc",
                    "Bắc Giang",
                    "Bắc Kạn",
                    "Cao Bằng",
                    "Hà Giang",
                    "Lạng Sơn",
                    "Phú Thọ",
                    "Thái Nguyên",
                    "Tuyên Quang",
                    "Yên Bái",
                    "Điện Biên",
                    "Hòa Bình",
                    "Lai Châu",
                    "Sơn La",
                    "Lào Cai");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_edit_profile);
        FirebaseUser account = FirebaseAuth.getInstance().getCurrentUser();
        if (account == null) {
            finish();
            return;
        }
        prefs = UserProfileStore.preferences(this, account.getUid());
        initViews();
        loadSavedData();
        setupListeners();
        fetchProvincesFromApi();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (networkExecutor != null && !networkExecutor.isShutdown()) {
            networkExecutor.shutdown();
        }
    }

    private void initViews() {
        btnBackEditProfile = findViewById(R.id.btnBackEditProfile);
        edtFullName = findViewById(R.id.edtFullName);
        edtAge = findViewById(R.id.edtAge);
        edtGender = findViewById(R.id.edtGender);
        edtPhone = findViewById(R.id.edtPhone);
        edtProvince = findViewById(R.id.edtProvince);
        edtDistrict = findViewById(R.id.edtDistrict);
        edtWard = findViewById(R.id.edtWard);
        edtStreetAddress = findViewById(R.id.edtStreetAddress);
        tvFullAddressPreview = findViewById(R.id.tvFullAddressPreview);
        tvShipFeePreview = findViewById(R.id.tvShipFeePreview);
        btnSaveProfile = findViewById(R.id.btnSaveProfile);
    }

    private void loadSavedData() {
        edtFullName.setText(prefs.getString("name", ""));
        edtAge.setText(prefs.getString("age", ""));
        edtGender.setText(prefs.getString("gender", "Nam"));
        edtPhone.setText(prefs.getString("phone", ""));
        edtProvince.setText(prefs.getString("province", ""));
        edtDistrict.setText(prefs.getString("district", ""));
        edtWard.setText(prefs.getString("ward", ""));
        edtStreetAddress.setText(prefs.getString("street_address", ""));
        if (edtStreetAddress.getText().length() == 0 && edtProvince.getText().length() == 0) {
            String legacyAddress = prefs.getString("address", "");
            String[] parts = legacyAddress.split(", ");
            if (parts.length >= 4) {
                int split = parts.length - 3;
                edtStreetAddress.setText(TextUtils.join(", ", Arrays.copyOfRange(parts, 0, split)));
                edtWard.setText(parts[split]);
                edtDistrict.setText(parts[split + 1]);
                edtProvince.setText(parts[split + 2]);
            } else {
                edtStreetAddress.setText(legacyAddress);
            }
        }
        updateAddressPreviewAndShipFee();
    }

    private void setupListeners() {
        if (btnBackEditProfile != null) {
            btnBackEditProfile.setOnClickListener(v -> finish());
        }
        edtGender.setOnClickListener(
                v ->
                        new MaterialAlertDialogBuilder(this)
                                .setTitle("Chọn giới tính")
                                .setItems(
                                        R.array.profile_genders,
                                        (dialog, which) ->
                                                edtGender.setText(
                                                        getResources()
                                                                .getStringArray(
                                                                        R.array.profile_genders)[
                                                                which]))
                                .setNegativeButton("Đóng", null)
                                .show());
        edtProvince.setOnClickListener(
                v -> {
                    if (provinceNames.isEmpty()) {
                        promptAddressField("Tỉnh / Thành phố", edtProvince);
                        fetchProvincesFromApi();
                        return;
                    }
                    showSearchableDialog(
                            "Chọn Tỉnh / Thành phố",
                            provinceNames,
                            selectedProvince -> {
                                if (!selectedProvince.equals(edtProvince.getText().toString())) {
                                    edtProvince.setText(selectedProvince);
                                    edtDistrict.setText("");
                                    edtWard.setText("");
                                    districtNames.clear();
                                    wardNames.clear();
                                    Integer code = provinceCodeMap.get(selectedProvince);
                                    if (code != null) {
                                        selectedProvinceCode = code;
                                        fetchDistrictsFromApi(selectedProvinceCode);
                                    }
                                    updateAddressPreviewAndShipFee();
                                }
                            });
                });
        edtDistrict.setOnClickListener(
                v -> {
                    String province = edtProvince.getText().toString().trim();
                    if (TextUtils.isEmpty(province)) {
                        Toast.makeText(
                                        this,
                                        "Vui lòng chọn Tỉnh / Thành phố trước!",
                                        Toast.LENGTH_SHORT)
                                .show();
                        return;
                    }
                    if (selectedProvinceCode == -1 && provinceCodeMap.containsKey(province)) {
                        selectedProvinceCode = provinceCodeMap.get(province);
                    }
                    if (districtNames.isEmpty()) {
                        promptAddressField("Quận / Huyện", edtDistrict);
                        if (selectedProvinceCode != -1) {
                            fetchDistrictsFromApi(selectedProvinceCode);
                        }
                        return;
                    }
                    showSearchableDialog(
                            "Chọn Quận / Huyện thuộc " + province,
                            districtNames,
                            selectedDistrict -> {
                                if (!selectedDistrict.equals(edtDistrict.getText().toString())) {
                                    edtDistrict.setText(selectedDistrict);
                                    edtWard.setText("");
                                    wardNames.clear();
                                    Integer code = districtCodeMap.get(selectedDistrict);
                                    if (code != null) {
                                        selectedDistrictCode = code;
                                        fetchWardsFromApi(selectedDistrictCode);
                                    }
                                    updateAddressPreviewAndShipFee();
                                }
                            });
                });
        edtWard.setOnClickListener(
                v -> {
                    String district = edtDistrict.getText().toString().trim();
                    if (TextUtils.isEmpty(district)) {
                        Toast.makeText(
                                        this,
                                        "Vui lòng chọn Quận / Huyện trước!",
                                        Toast.LENGTH_SHORT)
                                .show();
                        return;
                    }
                    if (selectedDistrictCode == -1 && districtCodeMap.containsKey(district)) {
                        selectedDistrictCode = districtCodeMap.get(district);
                    }
                    if (wardNames.isEmpty()) {
                        promptAddressField("Phường / Xã", edtWard);
                        if (selectedDistrictCode != -1) {
                            fetchWardsFromApi(selectedDistrictCode);
                        } else {
                            String province = edtProvince.getText().toString().trim();
                            if (!TextUtils.isEmpty(province)
                                    && provinceCodeMap.containsKey(province)) {
                                fetchDistrictsFromApi(provinceCodeMap.get(province));
                            }
                        }
                        return;
                    }
                    showSearchableDialog(
                            "Chọn Phường / Xã thuộc " + district,
                            wardNames,
                            selectedWard -> {
                                edtWard.setText(selectedWard);
                                updateAddressPreviewAndShipFee();
                            });
                });
        edtStreetAddress.addTextChangedListener(
                new TextWatcher() {

                    @Override
                    public void beforeTextChanged(
                            CharSequence s, int start, int count, int after) {}

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                        updateAddressPreviewAndShipFee();
                    }

                    @Override
                    public void afterTextChanged(Editable s) {}
                });
        btnSaveProfile.setOnClickListener(v -> processSaveProfile());
    }

    private void promptAddressField(String title, EditText field) {
        View content = getLayoutInflater().inflate(R.layout.dialog_profile_text, null);
        EditText input = content.findViewById(R.id.edtProfileText);
        input.setText(field.getText());
        input.setSelectAllOnFocus(true);
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setView(content)
                .setNegativeButton("Quay lại", null)
                .setPositiveButton(
                        "Lưu",
                        (dialog, action) -> {
                            field.setText(input.getText().toString().trim());
                            if (field == edtProvince) {
                                selectedProvinceCode = -1;
                                selectedDistrictCode = -1;
                                edtDistrict.setText("");
                                edtWard.setText("");
                                districtNames.clear();
                                wardNames.clear();
                            } else if (field == edtDistrict) {
                                selectedDistrictCode = -1;
                                edtWard.setText("");
                                wardNames.clear();
                            }
                            updateAddressPreviewAndShipFee();
                        })
                .show();
    }

    private void fetchProvincesFromApi() {
        networkExecutor.execute(
                () -> {
                    HttpURLConnection conn = null;
                    try {
                        URL url = new URL(API_BASE_URL + "/?depth=1");
                        conn = (HttpURLConnection) url.openConnection();
                        conn.setRequestMethod("GET");
                        conn.setConnectTimeout(5000);
                        conn.setReadTimeout(5000);
                        if (conn.getResponseCode() == 200) {
                            StringBuilder sb = new StringBuilder();
                            try (BufferedReader reader =
                                    new BufferedReader(
                                            new InputStreamReader(conn.getInputStream()))) {
                                String line;
                                while ((line = reader.readLine()) != null) {
                                    sb.append(line);
                                }
                            }
                            JSONArray array = new JSONArray(sb.toString());
                            List<String> tempProvinces = new ArrayList<>();
                            Map<String, Integer> tempProvMap = new HashMap<>();
                            for (int i = 0; i < array.length(); i++) {
                                JSONObject obj = array.getJSONObject(i);
                                String name = obj.getString("name");
                                int code = obj.getInt("code");
                                tempProvinces.add(name);
                                tempProvMap.put(name, code);
                            }
                            runOnUiThread(
                                    () -> {
                                        if (isFinishing() || isDestroyed()) {
                                            return;
                                        }
                                        provinceNames.clear();
                                        provinceNames.addAll(tempProvinces);
                                        provinceCodeMap.clear();
                                        provinceCodeMap.putAll(tempProvMap);
                                        String curProvince =
                                                edtProvince.getText().toString().trim();
                                        if (!TextUtils.isEmpty(curProvince)
                                                && provinceCodeMap.containsKey(curProvince)) {
                                            selectedProvinceCode = provinceCodeMap.get(curProvince);
                                            fetchDistrictsFromApi(selectedProvinceCode);
                                        }
                                    });
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error fetching provinces", e);
                    } finally {
                        if (conn != null) {
                            conn.disconnect();
                        }
                    }
                });
    }

    private void fetchDistrictsFromApi(int provinceCode) {
        networkExecutor.execute(
                () -> {
                    HttpURLConnection conn = null;
                    try {
                        URL url = new URL(API_BASE_URL + "/p/" + provinceCode + "?depth=2");
                        conn = (HttpURLConnection) url.openConnection();
                        conn.setRequestMethod("GET");
                        conn.setConnectTimeout(5000);
                        conn.setReadTimeout(5000);
                        if (conn.getResponseCode() == 200) {
                            StringBuilder sb = new StringBuilder();
                            try (BufferedReader reader =
                                    new BufferedReader(
                                            new InputStreamReader(conn.getInputStream()))) {
                                String line;
                                while ((line = reader.readLine()) != null) {
                                    sb.append(line);
                                }
                            }
                            JSONObject response = new JSONObject(sb.toString());
                            JSONArray districts = response.getJSONArray("districts");
                            List<String> tempDistricts = new ArrayList<>();
                            Map<String, Integer> tempDistMap = new HashMap<>();
                            for (int i = 0; i < districts.length(); i++) {
                                JSONObject obj = districts.getJSONObject(i);
                                String name = obj.getString("name");
                                int code = obj.getInt("code");
                                tempDistricts.add(name);
                                tempDistMap.put(name, code);
                            }
                            runOnUiThread(
                                    () -> {
                                        if (isFinishing()
                                                || isDestroyed()
                                                || selectedProvinceCode != provinceCode) {
                                            return;
                                        }
                                        districtNames.clear();
                                        districtNames.addAll(tempDistricts);
                                        districtCodeMap.clear();
                                        districtCodeMap.putAll(tempDistMap);
                                        String curDistrict =
                                                edtDistrict.getText().toString().trim();
                                        if (!TextUtils.isEmpty(curDistrict)
                                                && districtCodeMap.containsKey(curDistrict)) {
                                            selectedDistrictCode = districtCodeMap.get(curDistrict);
                                            fetchWardsFromApi(selectedDistrictCode);
                                        }
                                    });
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error fetching districts", e);
                    } finally {
                        if (conn != null) {
                            conn.disconnect();
                        }
                    }
                });
    }

    private void fetchWardsFromApi(int districtCode) {
        networkExecutor.execute(
                () -> {
                    HttpURLConnection conn = null;
                    try {
                        URL url = new URL(API_BASE_URL + "/d/" + districtCode + "?depth=2");
                        conn = (HttpURLConnection) url.openConnection();
                        conn.setRequestMethod("GET");
                        conn.setConnectTimeout(5000);
                        conn.setReadTimeout(5000);
                        if (conn.getResponseCode() == 200) {
                            StringBuilder sb = new StringBuilder();
                            try (BufferedReader reader =
                                    new BufferedReader(
                                            new InputStreamReader(conn.getInputStream()))) {
                                String line;
                                while ((line = reader.readLine()) != null) {
                                    sb.append(line);
                                }
                            }
                            JSONObject response = new JSONObject(sb.toString());
                            JSONArray wards = response.getJSONArray("wards");
                            List<String> tempWards = new ArrayList<>();
                            for (int i = 0; i < wards.length(); i++) {
                                JSONObject obj = wards.getJSONObject(i);
                                tempWards.add(obj.getString("name"));
                            }
                            runOnUiThread(
                                    () -> {
                                        if (isFinishing()
                                                || isDestroyed()
                                                || selectedDistrictCode != districtCode) {
                                            return;
                                        }
                                        wardNames.clear();
                                        wardNames.addAll(tempWards);
                                    });
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error fetching wards", e);
                    } finally {
                        if (conn != null) {
                            conn.disconnect();
                        }
                    }
                });
    }

    private double calculateShipFeeByRegion(String province) {
        if (TextUtils.isEmpty(province)) {
            return 26000;
        }
        String region = province.replaceFirst("^(Tỉnh |Thành phố |TP\\. ?)", "");
        if (mienNamProvinces.contains(region)) {
            return 26000;
        }
        if (mienTayProvinces.contains(region)) {
            return 30000;
        }
        if (mienBacProvinces.contains(region)) {
            return 40000;
        }
        return 36000;
    }

    private void updateAddressPreviewAndShipFee() {
        String street = edtStreetAddress.getText().toString().trim();
        String ward = edtWard.getText().toString().trim();
        String district = edtDistrict.getText().toString().trim();
        String province = edtProvince.getText().toString().trim();
        StringBuilder sb = new StringBuilder();
        if (!street.isEmpty()) {
            sb.append(street).append(", ");
        }
        if (!ward.isEmpty()) {
            sb.append(ward).append(", ");
        }
        if (!district.isEmpty()) {
            sb.append(district).append(", ");
        }
        if (!province.isEmpty()) {
            sb.append(province);
        }
        String fullAddress = sb.toString();
        if (fullAddress.endsWith(", ")) {
            fullAddress = fullAddress.substring(0, fullAddress.length() - 2);
        }
        if (fullAddress.isEmpty()) {
            tvFullAddressPreview.setText("Địa chỉ định dạng: Chưa chọn đủ");
            tvShipFeePreview.setText("Phí giao hàng dự kiến: --");
        } else {
            tvFullAddressPreview.setText("Địa chỉ định dạng: " + fullAddress);
            double fee = calculateShipFeeByRegion(province);
            tvShipFeePreview.setText(
                    String.format(
                            java.util.Locale.forLanguageTag("vi-VN"),
                            "Phí giao hàng dự kiến: %,.0f đ",
                            fee));
        }
    }

    private interface OnItemSelectedListener {

        void onSelected(String item);
    }

    private void showSearchableDialog(
            String title, List<String> baseItems, OnItemSelectedListener listener) {
        String customEntryPrefix = "Sử dụng: \"";
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(title);
        View layout = getLayoutInflater().inflate(R.layout.dialog_profile_choice, null);
        EditText edtSearch = layout.findViewById(R.id.edtChoiceSearch);
        ListView listView = layout.findViewById(R.id.listProfileChoices);
        List<String> displayList = new ArrayList<>(baseItems);
        ArrayAdapter<String> adapter =
                new ArrayAdapter<>(this, R.layout.item_pet_dropdown, displayList);
        listView.setAdapter(adapter);
        builder.setView(layout);
        AlertDialog dialog = builder.create();
        edtSearch.addTextChangedListener(
                new TextWatcher() {

                    @Override
                    public void beforeTextChanged(
                            CharSequence s, int start, int count, int after) {}

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                        String query = s.toString().trim();
                        displayList.clear();
                        if (!query.isEmpty()) {
                            displayList.add(customEntryPrefix + query + "\"");
                            for (String item : baseItems) {
                                if (item.toLowerCase(java.util.Locale.ROOT)
                                        .contains(query.toLowerCase(java.util.Locale.ROOT))) {
                                    displayList.add(item);
                                }
                            }
                        } else {
                            displayList.addAll(baseItems);
                        }
                        adapter.notifyDataSetChanged();
                    }

                    @Override
                    public void afterTextChanged(Editable s) {}
                });
        listView.setOnItemClickListener(
                (parent, view, position, id) -> {
                    String selected = adapter.getItem(position);
                    if (selected != null) {
                        if (selected.startsWith(customEntryPrefix) && selected.endsWith("\"")) {
                            selected =
                                    selected.substring(
                                            customEntryPrefix.length(), selected.length() - 1);
                        }
                        listener.onSelected(selected);
                    }
                    dialog.dismiss();
                });
        dialog.show();
    }

    private void processSaveProfile() {
        String name = edtFullName.getText().toString().trim();
        String phone = edtPhone.getText().toString().trim();
        String age = edtAge.getText().toString().trim();
        String gender = edtGender.getText().toString().trim();
        String province = edtProvince.getText().toString().trim();
        String district = edtDistrict.getText().toString().trim();
        String ward = edtWard.getText().toString().trim();
        String street = edtStreetAddress.getText().toString().trim();
        if (TextUtils.isEmpty(name)) {
            Toast.makeText(this, "Vui lòng nhập họ và tên!", Toast.LENGTH_SHORT).show();
            return;
        }
        if (TextUtils.isEmpty(phone)) {
            Toast.makeText(this, "Vui lòng nhập số điện thoại!", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!phone.matches("0[0-9]{9}")) {
            edtPhone.setError("Số điện thoại cần 10 chữ số và bắt đầu bằng 0");
            return;
        }
        if (!age.isEmpty() && !age.matches("(?:[1-9][0-9]?|1[01][0-9]|120)")) {
            edtAge.setError("Nhập tuổi từ 1 đến 120");
            return;
        }
        if (TextUtils.isEmpty(province)
                || TextUtils.isEmpty(district)
                || TextUtils.isEmpty(ward)
                || TextUtils.isEmpty(street)) {
            Toast.makeText(
                            this,
                            "Vui lòng chọn đầy đủ Tỉnh, Quận, Phường và Số nhà!",
                            Toast.LENGTH_SHORT)
                    .show();
            return;
        }
        String fullAddress = street + ", " + ward + ", " + district + ", " + province;
        if (name.length() > 100
                || province.length() > 100
                || district.length() > 100
                || ward.length() > 100
                || street.length() > 200
                || fullAddress.length() > 512) {
            Toast.makeText(
                            this,
                            "Họ tên hoặc địa chỉ quá dài. Vui lòng rút gọn.",
                            Toast.LENGTH_SHORT)
                    .show();
            return;
        }
        double shipFee = calculateShipFeeByRegion(province);
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            finish();
            return;
        }
        Map<String, Object> data = new HashMap<>();
        data.put("name", name);
        data.put("age", age);
        data.put("gender", gender);
        data.put("address", fullAddress);
        data.put("phone", phone);
        data.put("province", province);
        data.put("district", district);
        data.put("ward", ward);
        data.put("street_address", street);
        data.put("shipFee", (long) shipFee);
        Context appContext = getApplicationContext();
        UserProfileStore.save(appContext, user.getUid(), data)
                .addOnFailureListener(
                        error ->
                                Toast.makeText(
                                                appContext,
                                                "Không thể đồng bộ hồ sơ. Vui lòng thử lại.",
                                                Toast.LENGTH_LONG)
                                        .show());
        String message =
                NetworkUtil.isNetworkAvailable(this)
                        ? "Đã lưu thay đổi hồ sơ"
                        : "Đã lưu trên máy. Sẽ đồng bộ khi có mạng.";
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        finish();
    }
}
