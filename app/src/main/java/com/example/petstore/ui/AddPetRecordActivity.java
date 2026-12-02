package com.example.petstore.ui;

import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Filter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.TextViewCompat;

import ai.onnxruntime.OrtException;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy;
import com.bumptech.glide.request.FutureTarget;
import com.example.petstore.R;
import com.example.petstore.room.AppDatabase;
import com.example.petstore.room.PetRecord;
import com.example.petstore.service.PetCareRepository;
import com.example.petstore.utils.BreedCatalog;
import com.example.petstore.utils.DialogActions;
import com.example.petstore.utils.PetBreedClassifier;
import com.example.petstore.utils.PetImageCodec;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;

import java.io.IOException;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class AddPetRecordActivity extends AppCompatActivity {

    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi-VN");
    private static final double CARE_PER_DAY = 50_000;
    private static final double TRANSPORT_PER_KM = 5_000;
    private ImageView imgPetAvatar;
    private TextView tvSelectImage, tvStatus, tvTotalCost, tvFoodType, tvFoodArrow, breedHint;
    private View cardSelectAvatar, layoutSelectFood, editActions, breedPanel;
    private TextView tvBaseCostLabel, tvBaseCostDetail, tvFoodCostDetail, tvShipCostDetail;
    private EditText edtPetName, edtPetAge, edtMedicalHistory;
    private AutoCompleteTextView edtPetBreed;
    private RadioGroup rgSendMethod, rgPostCare;
    private Button btnSelectBranch,
            btnStartDate,
            btnEndDate,
            btnSubmitRecord,
            btnCancelRecord,
            btnSuggestBreed;
    private Button btnFinishCareEarly;
    private ProgressBar progressBarSubmit;
    private final ExecutorService classifierExecutor = Executors.newSingleThreadExecutor();
    private PetCareRepository repository;
    private ListenerRegistration listener;
    private String uid;
    private String branchName;
    private String draftCloudId;
    private boolean distanceEstimated;
    private double currentDistance = -1;
    private Uri selectedImageUri;
    private Calendar calendarStart, calendarEnd;
    private int recordIdToEdit;
    private PetRecord editingRecord;
    private boolean saving;
    private boolean predicting;
    private int breedRequest;
    private Future<?> pendingBreedTask;
    private PetBreedClassifier.Result breedResult;
    private String breedError;
    private ActivityResultLauncher<String[]> imagePicker;
    private ActivityResultLauncher<Intent> branchPicker;
    private final String[] foodNames = {
        "Hạt Royal Canin", "Hạt mềm Zenith", "Pate tươi", "Sữa bột Bio"
    };
    private final double[] foodPrices = {150_000, 120_000, 80_000, 60_000};
    private final boolean[] selectedFoodItems = new boolean[foodNames.length];

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_pet_record);
        initViews();
        setupLaunchers();
        setupListeners();
        uid = PetCareRepository.currentUid();
        if (uid == null) {
            finish();
            return;
        }
        repository = new PetCareRepository(this, uid);
        draftCloudId =
                savedInstanceState == null
                        ? UUID.randomUUID().toString()
                        : savedInstanceState.getString(
                                "draftCloudId", UUID.randomUUID().toString());
        recordIdToEdit = getIntent().getIntExtra("record_id", -1);
        if (recordIdToEdit != -1) {
            AppDatabase db = AppDatabase.getInstance(this);
            editingRecord = db.petRecordDao().getRecordById(uid, recordIdToEdit);
            if (editingRecord == null || editingRecord.syncStatus == PetRecord.CANCEL) {
                showError("Hồ sơ này không còn khả dụng.");
                finish();
                return;
            }
            displayRecord(editingRecord);
            db.petRecordDao()
                    .observeRecord(uid, recordIdToEdit)
                    .observe(this, this::onRecordChanged);
        }
        if (savedInstanceState != null && isEditable()) {
            restoreDraft(savedInstanceState);
        }
        renderImage();
        updateTotalCost();
        updateFormState();
        if (isEditable()) {
            loadBreedCatalog();
        }
        if (selectedImageUri != null && isEditable()) {
            analyzeBreed(selectedImageUri);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (editingRecord != null) {
            listener =
                    FirebaseFirestore.getInstance()
                            .collection(PetRecord.COLLECTION)
                            .whereEqualTo("ownerUid", uid)
                            .addSnapshotListener(
                                    MetadataChanges.INCLUDE,
                                    (snapshot, error) -> {
                                        if (snapshot != null) {
                                            repository.mergeCloud(snapshot);
                                        }
                                    });
        }
    }

    @Override
    protected void onStop() {
        if (listener != null) {
            listener.remove();
            listener = null;
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        classifierExecutor.shutdownNow();
        if (isFinishing() && !saving && selectedImageUri != null) {
            releaseImageGrant(selectedImageUri);
        }
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(
                "draftImage", selectedImageUri == null ? null : selectedImageUri.toString());
        state.putString("draftBranch", branchName);
        state.putDouble("draftDistance", currentDistance);
        state.putBoolean("draftDistanceEstimated", distanceEstimated);
        state.putString("draftCloudId", draftCloudId);
        state.putString("draftStart", btnStartDate.getText().toString());
        state.putString("draftEnd", btnEndDate.getText().toString());
        state.putBooleanArray("draftFood", selectedFoodItems.clone());
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        if (editingRecord != null && !isEditable()) {
            displayRecord(editingRecord);
            updateTotalCost();
            updateFormState();
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        View focus = getCurrentFocus();
        if (event.getAction() == MotionEvent.ACTION_DOWN && focus instanceof EditText) {
            Rect bounds = new Rect();
            focus.getGlobalVisibleRect(bounds);
            if (!bounds.contains((int) event.getRawX(), (int) event.getRawY())) {
                focus.clearFocus();
                InputMethodManager keyboard =
                        (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (keyboard != null) {
                    keyboard.hideSoftInputFromWindow(focus.getWindowToken(), 0);
                }
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private void initViews() {
        imgPetAvatar = findViewById(R.id.imgPetAvatar);
        cardSelectAvatar = findViewById(R.id.cardSelectAvatar);
        tvSelectImage = findViewById(R.id.tvSelectImage);
        tvStatus = findViewById(R.id.tvCareRecordStatus);
        btnSelectBranch = findViewById(R.id.btnSelectBranch);
        edtPetName = findViewById(R.id.edtPetName);
        edtPetBreed = findViewById(R.id.edtPetBreed);
        edtPetBreed.addOnLayoutChangeListener(
                (view,
                        left,
                        top,
                        right,
                        bottom,
                        previousLeft,
                        previousTop,
                        previousRight,
                        previousBottom) -> {
                    if (right > left) {
                        edtPetBreed.setDropDownWidth(right - left);
                    }
                });
        edtPetAge = findViewById(R.id.edtPetAge);
        edtMedicalHistory = findViewById(R.id.edtMedicalHistory);
        tvFoodType = findViewById(R.id.tvFoodType);
        tvFoodArrow = findViewById(R.id.tvFoodArrow);
        layoutSelectFood = findViewById(R.id.layoutSelectFood);
        rgSendMethod = findViewById(R.id.rgSendMethod);
        rgPostCare = findViewById(R.id.rgPostCare);
        btnStartDate = findViewById(R.id.btnStartDate);
        btnEndDate = findViewById(R.id.btnEndDate);
        tvTotalCost = findViewById(R.id.tvTotalCost);
        tvBaseCostLabel = findViewById(R.id.tvBaseCostLabel);
        tvBaseCostDetail = findViewById(R.id.tvBaseCostDetail);
        tvFoodCostDetail = findViewById(R.id.tvFoodCostDetail);
        tvShipCostDetail = findViewById(R.id.tvShipCostDetail);
        btnSubmitRecord = findViewById(R.id.btnSubmitRecord);
        progressBarSubmit = findViewById(R.id.progressBarSubmit);
        btnCancelRecord = findViewById(R.id.btnCancelRecord);
        btnFinishCareEarly = findViewById(R.id.btnFinishCareEarly);
        editActions = findViewById(R.id.careRecordEditActions);
        btnSuggestBreed = findViewById(R.id.btnSuggestBreed);
        breedPanel = findViewById(R.id.breedSuggestionPanel);
        breedHint = findViewById(R.id.tvBreedHint);
    }

    private void setupLaunchers() {
        imagePicker =
                registerForActivityResult(
                        new ActivityResultContracts.OpenDocument(),
                        uri -> {
                            if (uri == null) {
                                return;
                            }
                            try {
                                getContentResolver()
                                        .takePersistableUriPermission(
                                                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            } catch (SecurityException ignored) {
                                // Quyền hiện tại vẫn cho phép đọc ảnh trong lần chỉnh sửa này.
                            }
                            if (selectedImageUri != null && !selectedImageUri.equals(uri)) {
                                releaseImageGrant(selectedImageUri);
                            }
                            selectedImageUri = uri;
                            renderImage();
                            analyzeBreed(uri);
                        });
        branchPicker =
                registerForActivityResult(
                        new ActivityResultContracts.StartActivityForResult(),
                        result -> {
                            if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                                branchName = result.getData().getStringExtra("selected_branch");
                                currentDistance =
                                        result.getData().getDoubleExtra("branch_distance", -1);
                                distanceEstimated =
                                        result.getData()
                                                .getBooleanExtra(
                                                        "branch_distance_estimated", false);
                                btnSelectBranch.setText(branchName);
                                updateTotalCost();
                            }
                        });
    }

    private void setupListeners() {
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        View.OnClickListener chooseImage = v -> imagePicker.launch(new String[] {"image/*"});
        imgPetAvatar.setOnClickListener(chooseImage);
        tvSelectImage.setOnClickListener(chooseImage);
        cardSelectAvatar.setOnClickListener(chooseImage);
        btnSelectBranch.setOnClickListener(
                v -> branchPicker.launch(new Intent(this, BranchListActivity.class)));
        btnStartDate.setOnClickListener(v -> showDatePickerDialog(btnStartDate, true));
        btnEndDate.setOnClickListener(v -> showDatePickerDialog(btnEndDate, false));
        View.OnClickListener chooseFood = v -> showMultiChoiceFoodBottomSheet();
        layoutSelectFood.setOnClickListener(chooseFood);
        tvFoodType.setOnClickListener(chooseFood);
        tvFoodArrow.setOnClickListener(chooseFood);
        rgSendMethod.setOnCheckedChangeListener((group, checkedId) -> updateTotalCost());
        rgPostCare.setOnCheckedChangeListener((group, checkedId) -> updateTotalCost());
        btnSubmitRecord.setOnClickListener(v -> saveRecord());
        btnCancelRecord.setOnClickListener(v -> showCancelConfirmDialog());
        btnFinishCareEarly.setOnClickListener(v -> confirmEarlyPickup());
        btnSuggestBreed.setOnClickListener(v -> suggestBreed());
    }

    private void showMultiChoiceFoodBottomSheet() {
        BottomSheetDialog bottomSheetDialog = new BottomSheetDialog(this);
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_food_selection, null);
        bottomSheetDialog.setContentView(dialogView);
        LinearLayout llFoodContainer = dialogView.findViewById(R.id.llFoodContainer);
        Button btnConfirmFood = dialogView.findViewById(R.id.btnConfirmFood);
        boolean[] tempSelected = selectedFoodItems.clone();
        for (int i = 0; i < foodNames.length; i++) {
            final int index = i;
            LinearLayout itemLayout = new LinearLayout(this);
            itemLayout.setOrientation(LinearLayout.HORIZONTAL);
            itemLayout.setGravity(Gravity.CENTER_VERTICAL);
            itemLayout.setPadding(24, 20, 24, 20);
            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            params.setMargins(0, 0, 0, 16);
            itemLayout.setLayoutParams(params);
            LinearLayout textContainer = new LinearLayout(this);
            textContainer.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams textParams =
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            textContainer.setLayoutParams(textParams);
            TextView tvName = new TextView(this);
            tvName.setText(foodNames[i]);
            TextViewCompat.setTextAppearance(tvName, R.style.PetItemTitle);
            TextView tvPrice = new TextView(this);
            tvPrice.setText(String.format(VIETNAMESE, "+%,.0f đ/ngày", foodPrices[i]));
            TextViewCompat.setTextAppearance(tvPrice, R.style.PetBodySmall);
            textContainer.addView(tvName);
            textContainer.addView(tvPrice);
            CheckBox checkBox = new CheckBox(this);
            checkBox.setChecked(tempSelected[i]);
            checkBox.setOnCheckedChangeListener(
                    (buttonView, isChecked) -> {
                        tempSelected[index] = isChecked;
                    });
            itemLayout.setOnClickListener(v -> checkBox.setChecked(!checkBox.isChecked()));
            itemLayout.addView(textContainer);
            itemLayout.addView(checkBox);
            llFoodContainer.addView(itemLayout);
        }
        btnConfirmFood.setOnClickListener(
                v -> {
                    System.arraycopy(tempSelected, 0, selectedFoodItems, 0, tempSelected.length);
                    updateFoodSelectionText();
                    updateTotalCost();
                    bottomSheetDialog.dismiss();
                });
        bottomSheetDialog.show();
    }

    private void updateFoodSelectionText() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < foodNames.length; i++) {
            if (selectedFoodItems[i]) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(foodNames[i]);
            }
        }
        if (sb.length() == 0) {
            tvFoodType.setText("Chọn thức ăn");
        } else {
            tvFoodType.setText(sb.toString());
        }
    }

    private void showDatePickerDialog(Button targetButton, boolean isStart) {
        Calendar calendar = Calendar.getInstance();
        if (isStart && calendarStart != null) {
            calendar = (Calendar) calendarStart.clone();
        } else if (!isStart && calendarEnd != null) {
            calendar = (Calendar) calendarEnd.clone();
        }
        int year = calendar.get(Calendar.YEAR);
        int month = calendar.get(Calendar.MONTH);
        int day = calendar.get(Calendar.DAY_OF_MONTH);
        DatePickerDialog datePickerDialog =
                new DatePickerDialog(
                        this,
                        (view, selectedYear, selectedMonth, selectedDay) -> {
                            Calendar selectedCal = Calendar.getInstance();
                            selectedCal.clear();
                            selectedCal.set(selectedYear, selectedMonth, selectedDay, 0, 0, 0);
                            if (isStart) {
                                calendarStart = selectedCal;
                            } else {
                                calendarEnd = selectedCal;
                            }
                            String selectedDate =
                                    String.format(
                                            Locale.ROOT,
                                            "%02d/%02d/%d",
                                            selectedDay,
                                            selectedMonth + 1,
                                            selectedYear);
                            targetButton.setText(selectedDate);
                            updateTotalCost();
                        },
                        year,
                        month,
                        day);
        Calendar today = Calendar.getInstance();
        today.set(Calendar.HOUR_OF_DAY, 0);
        today.set(Calendar.MINUTE, 0);
        today.set(Calendar.SECOND, 0);
        today.set(Calendar.MILLISECOND, 0);
        if (editingRecord == null) {
            datePickerDialog.getDatePicker().setMinDate(today.getTimeInMillis());
        }
        if (isStart && calendarEnd != null) {
            datePickerDialog.getDatePicker().setMaxDate(calendarEnd.getTimeInMillis());
        } else if (!isStart && calendarStart != null) {
            datePickerDialog.getDatePicker().setMinDate(calendarStart.getTimeInMillis());
        }
        datePickerDialog.show();
        DialogActions.regular(
                datePickerDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE));
        DialogActions.regular(
                datePickerDialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE));
    }

    private void displayRecord(PetRecord record) {
        ((TextView) findViewById(R.id.tvTitle)).setText("Chi tiết hồ sơ");
        edtPetName.setText(record.petName);
        edtPetBreed.setText(record.petBreed, false);
        edtPetAge.setText(String.valueOf(record.petAge));
        edtMedicalHistory.setText(record.medicalHistory);
        branchName = record.branchName;
        currentDistance = record.distance;
        distanceEstimated = false;
        btnSelectBranch.setText(branchName);
        setDates(record.startDate, record.endDate);
        for (int i = 0; i < foodNames.length; i++) {
            selectedFoodItems[i] =
                    record.foodType != null && record.foodType.contains(foodNames[i]);
        }
        updateFoodSelectionText();
        rgSendMethod.check(
                "Tự mang đến".equals(record.sendMethod) ? R.id.rbSelfSend : R.id.rbPickup);
        rgPostCare.check(
                "Đến đón về".equals(record.postCareMethod)
                        ? R.id.rbSelfPickup
                        : R.id.rbDeliverHome);
    }

    private void onRecordChanged(PetRecord latest) {
        if (latest == null || latest.syncStatus == PetRecord.CANCEL) {
            finish();
            return;
        }
        boolean changedFromEditable = editingRecord.canEdit() && !latest.canEdit();
        editingRecord = latest;
        if (changedFromEditable) {
            selectedImageUri = null;
            displayRecord(latest);
            renderImage();
            updateTotalCost();
        }
        updateFormState();
    }

    private void restoreDraft(Bundle state) {
        String image = state.getString("draftImage");
        selectedImageUri = image == null ? null : Uri.parse(image);
        branchName = state.getString("draftBranch");
        currentDistance = state.getDouble("draftDistance", -1);
        distanceEstimated = state.getBoolean("draftDistanceEstimated");
        btnSelectBranch.setText(branchName == null ? "Chọn chi nhánh" : branchName);
        setDates(state.getString("draftStart"), state.getString("draftEnd"));
        boolean[] choices = state.getBooleanArray("draftFood");
        if (choices != null && choices.length == selectedFoodItems.length) {
            System.arraycopy(choices, 0, selectedFoodItems, 0, choices.length);
            updateFoodSelectionText();
        }
    }

    private void setDates(String start, String end) {
        calendarStart = parseDate(start);
        calendarEnd = parseDate(end);
        btnStartDate.setText(calendarStart == null ? "Từ ngày" : start);
        btnEndDate.setText(calendarEnd == null ? "Đến ngày" : end);
    }

    private Calendar parseDate(String date) {
        if (date != null) {
            String[] parts = date.split("/");
            if (parts.length == 3) {
                try {
                    Calendar calendar = Calendar.getInstance();
                    calendar.clear();
                    calendar.setLenient(false);
                    calendar.set(
                            Integer.parseInt(parts[2]),
                            Integer.parseInt(parts[1]) - 1,
                            Integer.parseInt(parts[0]));
                    calendar.getTimeInMillis();
                    return calendar;
                } catch (IllegalArgumentException ignored) {
                    // Ngày đã lưu bị thiếu hoặc không hợp lệ sẽ được hiển thị là chưa chọn.
                }
            }
        }
        return null;
    }

    private boolean isEditable() {
        return editingRecord == null || editingRecord.canEdit();
    }

    private void updateFormState() {
        boolean editable = isEditable();
        boolean enabled = editable && !saving;
        for (View view :
                new View[] {
                    imgPetAvatar,
                    cardSelectAvatar,
                    tvSelectImage,
                    layoutSelectFood,
                    tvFoodType,
                    tvFoodArrow,
                    btnSelectBranch,
                    btnStartDate,
                    btnEndDate
                }) {
            view.setClickable(enabled);
        }
        for (EditText input :
                new EditText[] {edtPetName, edtPetBreed, edtPetAge, edtMedicalHistory}) {
            input.setFocusable(enabled);
            input.setFocusableInTouchMode(enabled);
            input.setCursorVisible(enabled);
        }
        for (RadioGroup group : new RadioGroup[] {rgSendMethod, rgPostCare}) {
            for (int i = 0; i < group.getChildCount(); i++) {
                group.getChildAt(i).setClickable(enabled);
                group.getChildAt(i).setFocusable(enabled);
            }
        }
        tvSelectImage.setVisibility(editable ? View.VISIBLE : View.GONE);
        breedPanel.setVisibility(editable ? View.VISIBLE : View.GONE);
        btnSuggestBreed.setEnabled(enabled && !predicting);
        if (predicting) {
            breedHint.setText("Đang phân tích ảnh trên thiết bị…");
            btnSuggestBreed.setText("Đang nhận diện…");
        } else if (breedResult != null) {
            if (breedResult.suggestions.isEmpty()) {
                breedHint.setText(
                        breedResult.multiplePets
                                ? "Có nhiều thú cưng trong ảnh. Chọn ảnh chỉ có thú cưng cần nhận diện."
                                : "Chưa thấy rõ chó hoặc mèo. Hãy chọn ảnh thấy rõ mặt và thân.");
                btnSuggestBreed.setText("Chọn ảnh khác");
            } else {
                PetBreedClassifier.Prediction best = breedResult.suggestions.get(0);
                breedHint.setText(
                        breedResult.highConfidence
                                ? "Gợi ý gần nhất · " + best.label
                                : "Chưa đủ chắc để chọn một giống. Xem các gợi ý để đối chiếu.");
                btnSuggestBreed.setText("Xem gợi ý giống");
            }
        } else if (breedError != null) {
            breedHint.setText(breedError);
            btnSuggestBreed.setText("Thử lại");
        } else {
            breedHint.setText("Chọn ảnh thấy rõ mặt và thân của một thú cưng.");
            btnSuggestBreed.setText(imageModel() == null ? "Chọn ảnh" : "Nhận diện ảnh");
        }
        btnSubmitRecord.setVisibility(editable ? View.VISIBLE : View.GONE);
        editActions.setVisibility(editable ? View.VISIBLE : View.GONE);
        btnSubmitRecord.setEnabled(enabled);
        btnSubmitRecord.setText(recordIdToEdit == -1 ? "Hoàn tất thủ tục" : "Lưu lại");
        btnCancelRecord.setVisibility(editingRecord != null && editable ? View.VISIBLE : View.GONE);
        btnCancelRecord.setEnabled(enabled);
        boolean canFinishEarly = editingRecord != null && editingRecord.canPickUpEarly();
        btnFinishCareEarly.setVisibility(canFinishEarly ? View.VISIBLE : View.GONE);
        btnFinishCareEarly.setEnabled(canFinishEarly && !saving);
        progressBarSubmit.setVisibility(saving ? View.VISIBLE : View.GONE);
        if (editingRecord != null) {
            String pickup = editingRecord.pickupStatusLabel();
            tvStatus.setText(
                    pickup.isEmpty() ? editingRecord.status : editingRecord.status + "\n" + pickup);
            tvStatus.setVisibility(View.VISIBLE);
        }
    }

    private Object imageModel() {
        if (selectedImageUri != null) {
            return selectedImageUri;
        }
        return editingRecord == null ? null : editingRecord.imageModel();
    }

    private void renderImage() {
        Object image = imageModel();
        if (image != null) {
            imgPetAvatar.setPadding(0, 0, 0, 0);
            imgPetAvatar.setImageTintList(null);
        }
        Glide.with(this)
                .load(image)
                .centerCrop()
                .placeholder(R.drawable.ic_pet_photo)
                .error(R.drawable.ic_pet_photo)
                .into(imgPetAvatar);
    }

    private void suggestBreed() {
        if (predicting || saving || !isEditable()) {
            return;
        }
        Object image = imageModel();
        if (image == null || (breedResult != null && breedResult.suggestions.isEmpty())) {
            imagePicker.launch(new String[] {"image/*"});
        } else if (breedResult != null) {
            showBreedOptions(image);
        } else {
            analyzeBreed(image);
        }
    }

    private void loadBreedCatalog() {
        Context application = getApplicationContext();
        classifierExecutor.execute(
                () -> {
                    try {
                        BreedCatalog catalog = BreedCatalog.load(application);
                        runOnUiThread(
                                () -> {
                                    if (isFinishing() || isDestroyed()) {
                                        return;
                                    }
                                    edtPetBreed.setThreshold(1);
                                    edtPetBreed.setAdapter(
                                            new BreedSuggestionsAdapter(this, catalog));
                                    updateFormState();
                                });
                    } catch (IOException error) {
                        Log.e("PetBreed", "Could not open breed catalog", error);
                    }
                });
    }

    private void analyzeBreed(Object image) {
        if (!isEditable() || saving) {
            return;
        }
        if (pendingBreedTask != null) {
            pendingBreedTask.cancel(true);
        }
        int request = ++breedRequest;
        breedResult = null;
        breedError = null;
        predicting = true;
        updateFormState();
        Context application = getApplicationContext();
        pendingBreedTask =
                classifierExecutor.submit(
                        () -> {
                            FutureTarget<Bitmap> target = null;
                            try {
                                Bitmap bitmap;
                                try {
                                    target =
                                            Glide.with(application)
                                                    .asBitmap()
                                                    .load(image)
                                                    .disallowHardwareConfig()
                                                    .downsample(DownsampleStrategy.FIT_CENTER)
                                                    .dontTransform()
                                                    .submit(960, 960);
                                    bitmap = target.get(20, TimeUnit.SECONDS);
                                } catch (ExecutionException
                                        | TimeoutException
                                        | RuntimeException e) {
                                    runOnUiThread(
                                            () ->
                                                    finishBreedAnalysis(
                                                            request,
                                                            image,
                                                            null,
                                                            "Chưa mở được ảnh. Hãy chọn lại ảnh trong thư viện."));
                                    return;
                                }
                                try (PetBreedClassifier classifier =
                                        new PetBreedClassifier(application)) {
                                    PetBreedClassifier.Result result = classifier.classify(bitmap);
                                    runOnUiThread(
                                            () ->
                                                    finishBreedAnalysis(
                                                            request, image, result, null));
                                } catch (IOException
                                        | OrtException
                                        | RuntimeException
                                        | LinkageError e) {
                                    Log.e("PetBreed", "Breed inference failed", e);
                                    runOnUiThread(
                                            () ->
                                                    finishBreedAnalysis(
                                                            request,
                                                            image,
                                                            null,
                                                            "AI chưa chạy được trên thiết bị. Bạn có thể nhập giống."));
                                }
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            } finally {
                                if (target != null) {
                                    Glide.with(application).clear(target);
                                }
                            }
                        });
    }

    private void finishBreedAnalysis(
            int request, Object image, PetBreedClassifier.Result result, String error) {
        if (isFinishing() || isDestroyed() || request != breedRequest) {
            return;
        }
        predicting = false;
        pendingBreedTask = null;
        if (Objects.equals(image, imageModel()) && isEditable()) {
            breedResult = result;
            breedError = error;
        }
        updateFormState();
    }

    private void showBreedOptions(Object image) {
        List<PetBreedClassifier.Prediction> suggestions = breedResult.suggestions;
        String[] choices =
                suggestions.stream()
                        .map(
                                prediction ->
                                        prediction.referencePhotos > 0
                                                ? prediction.label
                                                : prediction.label + " · Đối chiếu theo tên")
                        .toArray(String[]::new);
        new MaterialAlertDialogBuilder(this)
                .setTitle(
                        breedResult.highConfidence ? "Gợi ý giống thú cưng" : "Các giống gần nhất")
                .setItems(
                        choices,
                        (dialog, which) -> {
                            if (isEditable() && !saving && Objects.equals(image, imageModel())) {
                                edtPetBreed.setText(suggestions.get(which).label, false);
                            }
                        })
                .setNegativeButton(
                        "Nhập thủ công",
                        (dialog, which) -> {
                            edtPetBreed.requestFocus();
                            InputMethodManager keyboard =
                                    getSystemService(InputMethodManager.class);
                            if (keyboard != null) {
                                keyboard.showSoftInput(
                                        edtPetBreed, InputMethodManager.SHOW_IMPLICIT);
                            }
                        })
                .show();
    }

    private int getCareDays() {
        if (calendarStart == null || calendarEnd == null || calendarEnd.before(calendarStart)) {
            return 0;
        }
        long duration = calendarEnd.getTimeInMillis() - calendarStart.getTimeInMillis();
        return (int) Math.round(duration / 86_400_000.0) + 1;
    }

    private double foodPerDay() {
        double total = 0;
        for (int i = 0; i < foodNames.length; i++) {
            if (selectedFoodItems[i]) {
                total += foodPrices[i];
            }
        }
        return total;
    }

    private int assistedLegs() {
        int legs = rgSendMethod.getCheckedRadioButtonId() == R.id.rbPickup ? 1 : 0;
        return legs + (rgPostCare.getCheckedRadioButtonId() == R.id.rbDeliverHome ? 1 : 0);
    }

    private double transportFee() {
        return currentDistance < 0
                ? 0
                : assistedLegs() * Math.round(currentDistance * TRANSPORT_PER_KM);
    }

    private void updateTotalCost() {
        int days = getCareDays();
        double base = days * CARE_PER_DAY;
        double food = days * foodPerDay();
        double transport = transportFee();
        boolean needsDistance = assistedLegs() > 0 && currentDistance < 0;
        tvBaseCostLabel.setText(String.format(VIETNAMESE, "Phí chăm sóc cơ bản (%d ngày)", days));
        tvBaseCostDetail.setText(money(base));
        tvFoodCostDetail.setText(money(food));
        String transportCost = money(transport);
        if (distanceEstimated && assistedLegs() > 0) {
            transportCost = "Ước tính " + transportCost;
        }
        tvShipCostDetail.setText(needsDistance ? "Chưa có khoảng cách" : transportCost);
        tvTotalCost.setText(needsDistance ? "Chờ khoảng cách" : money(base + food + transport));
    }

    private String money(double value) {
        return String.format(VIETNAMESE, "%,.0f đ", value);
    }

    private void saveRecord() {
        if (!isEditable() || saving) {
            return;
        }
        String name = edtPetName.getText().toString().trim();
        String breed = edtPetBreed.getText().toString().trim();
        String medicalHistory = edtMedicalHistory.getText().toString().trim();
        String ageInput = edtPetAge.getText().toString().trim();
        int age;
        try {
            age = Integer.parseInt(ageInput);
            if (age < 0 || age > 100) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException e) {
            edtPetAge.setError("Tuổi phải là số nguyên từ 0 đến 100.");
            age = -1;
        }
        if (TextUtils.isEmpty(name)) {
            edtPetName.setError("Nhập tên thú cưng.");
            edtPetName.requestFocus();
            return;
        }
        if (TextUtils.isEmpty(breed)) {
            edtPetBreed.setError("Nhập giống thú cưng.");
            edtPetBreed.requestFocus();
            return;
        }
        if (age < 0) {
            edtPetAge.requestFocus();
            return;
        }
        if (TextUtils.isEmpty(medicalHistory)) {
            edtMedicalHistory.setError("Nhập bệnh án hoặc ghi Không.");
            edtMedicalHistory.requestFocus();
            return;
        }
        if (imageModel() == null) {
            showError("Vui lòng chọn ảnh đại diện cho thú cưng.");
            return;
        }
        if (TextUtils.isEmpty(branchName) || getCareDays() == 0) {
            showError("Chọn chi nhánh và ngày gửi, ngày đón hợp lệ.");
            return;
        }
        if (foodPerDay() == 0) {
            showError("Chọn thức ăn hoặc sữa cho thú cưng.");
            return;
        }
        if (rgSendMethod.getCheckedRadioButtonId() == View.NO_ID
                || rgPostCare.getCheckedRadioButtonId() == View.NO_ID) {
            showError("Chọn cách gửi và đón thú cưng.");
            return;
        }
        if (assistedLegs() > 0 && currentDistance < 0) {
            showError("Bật vị trí và chọn lại chi nhánh để tính phí vận chuyển.");
            return;
        }
        PetRecord draft = new PetRecord();
        draft.firestoreId = draftCloudId;
        draft.petName = name;
        draft.petBreed = breed;
        draft.petAge = age;
        draft.medicalHistory = medicalHistory;
        draft.branchName = branchName;
        draft.startDate = btnStartDate.getText().toString();
        draft.endDate = btnEndDate.getText().toString();
        draft.foodType = tvFoodType.getText().toString();
        draft.foodPrice = foodPerDay();
        draft.sendMethod =
                rgSendMethod.getCheckedRadioButtonId() == R.id.rbSelfSend
                        ? "Tự mang đến"
                        : "Người đến đón";
        draft.postCareMethod =
                rgPostCare.getCheckedRadioButtonId() == R.id.rbSelfPickup
                        ? "Đến đón về"
                        : "Đưa về tận nhà";
        draft.distance = currentDistance;
        draft.totalCost = getCareDays() * (CARE_PER_DAY + draft.foodPrice) + transportFee();
        Uri newImage = selectedImageUri;
        draft.imageUrl = editingRecord == null ? null : editingRecord.imageUrl;
        draft.petImageUri = editingRecord == null ? null : editingRecord.petImageUri;
        saving = true;
        updateFormState();
        PetCareRepository.runLocal(
                () -> {
                    String message;
                    boolean success = false;
                    try {
                        if (newImage != null) {
                            draft.imageUrl =
                                    PetImageCodec.encode(getApplicationContext(), newImage);
                            draft.petImageUri = null;
                        }
                        success = repository.save(draft, recordIdToEdit);
                        if (success && newImage != null) {
                            releaseImageGrant(newImage);
                        }
                        message =
                                success
                                        ? "Đã lưu hồ sơ trên thiết bị."
                                        : "Hồ sơ đã đổi trạng thái.";
                    } catch (IOException | SecurityException e) {
                        message = "Không thể đọc ảnh. Vui lòng chọn ảnh khác.";
                    } catch (RuntimeException e) {
                        message = "Không thể lưu hồ sơ. Vui lòng thử lại.";
                    }
                    final boolean saved = success;
                    final String result = message;
                    runOnUiThread(() -> finishAction(saved, result));
                });
    }

    private void showCancelConfirmDialog() {
        DialogActions.showDanger(
                new MaterialAlertDialogBuilder(this)
                        .setTitle("Hủy hồ sơ")
                        .setMessage("Bạn có muốn hủy hồ sơ đang chờ tiếp nhận này không?")
                        .setPositiveButton(
                                "Hủy hồ sơ",
                                (dialog, which) ->
                                        queueRecordAction(
                                                PetRecord.CANCEL, "Đã lưu yêu cầu hủy hồ sơ."))
                        .setNegativeButton("Đóng", null));
    }

    private void confirmEarlyPickup() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Xin đón " + editingRecord.petName + " về sớm?")
                .setMessage("Admin sẽ xem xét yêu cầu. Bạn sẽ nhận thông báo khi có quyết định.")
                .setNegativeButton("Quay lại", null)
                .setPositiveButton(
                        "Gửi yêu cầu",
                        (dialog, which) ->
                                queueRecordAction(
                                        PetRecord.PICK_UP_EARLY,
                                        "Đã lưu yêu cầu đón sớm để đồng bộ."))
                .show();
    }

    private void queueRecordAction(int action, String confirmation) {
        saving = true;
        updateFormState();
        PetCareRepository.runLocal(
                () -> {
                    try {
                        boolean queued = repository.queueAction(recordIdToEdit, action);
                        runOnUiThread(
                                () ->
                                        finishAction(
                                                queued,
                                                queued
                                                        ? confirmation
                                                        : "Hồ sơ đã đổi trạng thái."));
                    } catch (RuntimeException failure) {
                        runOnUiThread(
                                () ->
                                        finishAction(
                                                false, "Chưa lưu được yêu cầu. Vui lòng thử lại."));
                    }
                });
    }

    private void finishAction(boolean success, String message) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        showError(message);
        if (success) {
            finish();
        } else {
            saving = false;
            updateFormState();
        }
    }

    private void releaseImageGrant(Uri uri) {
        try {
            getContentResolver()
                    .releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Nguồn ảnh này chỉ cấp quyền đọc tạm thời.
        }
    }

    private void showError(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private static final class BreedSuggestionsAdapter extends ArrayAdapter<String> {

        private final BreedCatalog catalog;

        private final Filter nameFilter =
                new Filter() {

                    @Override
                    protected FilterResults performFiltering(CharSequence query) {
                        List<String> matches = catalog.search(query, 16);
                        FilterResults result = new FilterResults();
                        result.values = matches;
                        result.count = matches.size();
                        return result;
                    }

                    @Override
                    protected void publishResults(CharSequence query, FilterResults results) {
                        setNotifyOnChange(false);
                        clear();
                        if (results.values instanceof List<?>) {
                            for (Object match : (List<?>) results.values) {
                                add((String) match);
                            }
                        }
                        notifyDataSetChanged();
                    }
                };

        BreedSuggestionsAdapter(Context context, BreedCatalog catalog) {
            super(context, R.layout.item_pet_dropdown);
            this.catalog = catalog;
        }

        @Override
        public Filter getFilter() {
            return nameFilter;
        }
    }
}
