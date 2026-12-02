package com.example.petstore.ui;

import android.os.Bundle;
import android.text.TextUtils;
import android.util.Patterns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;

import com.example.petstore.R;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.UserProfileChangeRequest;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

public class RegisterFragment extends Fragment {

    private EditText edtName, edtEmail, edtPassword, edtAge, edtPhone, edtConfirmPassword;
    private MaterialAutoCompleteTextView edtGender;
    private TextInputLayout tilEmailReg,
            tilPhoneReg,
            tilPasswordReg,
            tilConfirmPasswordReg,
            tilGenderReg;
    private Button btnRegister;
    private TextView tvBackToLogin;
    private ProgressBar progressBarReg;
    private FirebaseAuth mAuth;
    private FirebaseFirestore db;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_register, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mAuth = FirebaseAuth.getInstance();
        db = FirebaseFirestore.getInstance();
        edtName = view.findViewById(R.id.edtNameReg);
        edtEmail = view.findViewById(R.id.edtEmailReg);
        edtPassword = view.findViewById(R.id.edtPasswordReg);
        edtAge = view.findViewById(R.id.edtAgeReg);
        edtGender = view.findViewById(R.id.edtGenderReg);
        edtGender.setKeyListener(null);
        edtGender.setShowSoftInputOnFocus(false);
        edtGender.setAdapter(
                new ArrayAdapter<>(
                        requireContext(),
                        R.layout.item_pet_dropdown,
                        getResources().getStringArray(R.array.profile_genders)));
        edtPhone = view.findViewById(R.id.edtPhoneReg);
        edtConfirmPassword = view.findViewById(R.id.edtConfirmPasswordReg);
        tilEmailReg = view.findViewById(R.id.tilEmailReg);
        tilPhoneReg = view.findViewById(R.id.tilPhoneReg);
        tilPasswordReg = view.findViewById(R.id.tilPasswordReg);
        tilConfirmPasswordReg = view.findViewById(R.id.tilConfirmPasswordReg);
        tilGenderReg = view.findViewById(R.id.tilGenderReg);
        edtGender.setOnItemClickListener(
                (parent, item, position, id) -> tilGenderReg.setError(null));
        btnRegister = view.findViewById(R.id.btnRegister);
        progressBarReg = view.findViewById(R.id.progressBarReg);
        tvBackToLogin = view.findViewById(R.id.tvBackToLogin);
        btnRegister.setOnClickListener(v -> registerUser());
        tvBackToLogin.setOnClickListener(v -> Navigation.findNavController(v).navigateUp());
    }

    private void setLoading(boolean isLoading) {
        if (isLoading) {
            progressBarReg.setVisibility(View.VISIBLE);
            btnRegister.setText("");
            btnRegister.setEnabled(false);
        } else {
            progressBarReg.setVisibility(View.GONE);
            btnRegister.setText("Đăng ký");
            btnRegister.setEnabled(true);
        }
    }

    private void registerUser() {
        String name = edtName.getText().toString().trim();
        String age = edtAge.getText().toString().trim();
        String gender = edtGender.getText().toString().trim();
        String email = edtEmail.getText().toString().trim();
        String phone = edtPhone.getText().toString().trim();
        String password = edtPassword.getText().toString().trim();
        String confirmPassword = edtConfirmPassword.getText().toString().trim();
        tilEmailReg.setError(null);
        tilPhoneReg.setError(null);
        tilPasswordReg.setError(null);
        tilConfirmPasswordReg.setError(null);
        tilGenderReg.setError(null);
        if (!Arrays.asList(getResources().getStringArray(R.array.profile_genders))
                .contains(gender)) {
            tilGenderReg.setError("Chọn Nam, Nữ hoặc Khác");
            edtGender.requestFocus();
            return;
        }
        if (TextUtils.isEmpty(name)
                || TextUtils.isEmpty(age)
                || TextUtils.isEmpty(gender)
                || TextUtils.isEmpty(email)
                || TextUtils.isEmpty(phone)
                || TextUtils.isEmpty(password)) {
            Toast.makeText(getContext(), "Vui lòng nhập đủ thông tin", Toast.LENGTH_SHORT).show();
            return;
        }
        if (name.length() > 100 || email.length() > 254) {
            Toast.makeText(requireContext(), "Họ tên hoặc email quá dài.", Toast.LENGTH_SHORT)
                    .show();
            return;
        }
        if (!age.matches("(?:[1-9][0-9]?|1[01][0-9]|120)")) {
            edtAge.setError("Nhập tuổi từ 1 đến 120");
            return;
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            tilEmailReg.setError("Định dạng email không hợp lệ");
            edtEmail.requestFocus();
            return;
        }
        if (!phone.matches("^0\\d{9}$")) {
            tilPhoneReg.setError("Số điện thoại phải gồm 10 chữ số và bắt đầu bằng 0");
            edtPhone.requestFocus();
            return;
        }
        String passwordPattern =
                "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[@$!%*?&_\\-.,#^()+=\"'])(?!.*\\s).{6,}$";
        if (!password.matches(passwordPattern)) {
            tilPasswordReg.setError("Mật khẩu không đạt yêu cầu bảo mật");
            edtPassword.requestFocus();
            Toast.makeText(getContext(), "Vui lòng kiểm tra lại mật khẩu!", Toast.LENGTH_LONG)
                    .show();
            return;
        }
        if (!password.equals(confirmPassword)) {
            tilConfirmPasswordReg.setError("Mật khẩu nhập lại không khớp");
            edtConfirmPassword.requestFocus();
            return;
        }
        setLoading(true);
        createAuthAccount(email, password, name, age, gender, phone);
    }

    private void createAuthAccount(
            String email, String password, String name, String age, String gender, String phone) {
        View requestView = getView();
        mAuth.createUserWithEmailAndPassword(email, password)
                .addOnCompleteListener(
                        task -> {
                            FirebaseUser account =
                                    task.isSuccessful() ? task.getResult().getUser() : null;
                            if (!task.isSuccessful() || account == null) {
                                if (!isAdded() || getView() == null || getView() != requestView) {
                                    return;
                                }
                                setLoading(false);
                                if (task.getException()
                                        instanceof FirebaseAuthUserCollisionException) {
                                    tilEmailReg.setError("Email đã tồn tại");
                                    edtEmail.requestFocus();
                                } else {
                                    String message =
                                            task.getException() instanceof FirebaseNetworkException
                                                    ? "Mất kết nối mạng. Vui lòng thử lại."
                                                    : "Chưa tạo được tài khoản. Vui lòng thử lại.";
                                    Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT)
                                            .show();
                                }
                                return;
                            }
                            account.updateProfile(
                                    new UserProfileChangeRequest.Builder()
                                            .setDisplayName(name)
                                            .build());
                            Map<String, Object> profile = new HashMap<>();
                            profile.put("name", name);
                            profile.put("email", account.getEmail());
                            profile.put("age", age);
                            profile.put("gender", gender);
                            profile.put("phone", phone);
                            profile.put("role", "user");
                            profile.put("address", "");
                            db.collection("Users")
                                    .document(account.getUid())
                                    .set(profile)
                                    .addOnCompleteListener(
                                            save -> {
                                                FirebaseUser current = mAuth.getCurrentUser();
                                                if (current != null
                                                        && account.getUid()
                                                                .equals(current.getUid())) {
                                                    mAuth.signOut();
                                                }
                                                if (!isAdded()
                                                        || getView() == null
                                                        || getView() != requestView) {
                                                    return;
                                                }
                                                setLoading(false);
                                                String message =
                                                        save.isSuccessful()
                                                                ? "Đăng ký thành công. Hãy đăng nhập để tiếp tục."
                                                                : "Tài khoản đã tạo. Hãy đăng nhập để hoàn tất hồ sơ.";
                                                Toast.makeText(
                                                                requireContext(),
                                                                message,
                                                                Toast.LENGTH_LONG)
                                                        .show();
                                                Navigation.findNavController(requireView())
                                                        .navigateUp();
                                            });
                        });
    }
}
