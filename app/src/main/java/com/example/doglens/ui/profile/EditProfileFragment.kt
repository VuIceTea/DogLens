package com.example.doglens.ui.profile

import android.app.DatePickerDialog
import android.os.Bundle
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bumptech.glide.Glide
import com.example.doglens.R
import com.example.doglens.utils.bindPullRefresh
import com.example.doglens.MainActivity
import com.example.doglens.ui.auth.ChangePasswordFragment
import com.example.doglens.data.model.ProfileField
import com.example.doglens.data.remote.CloudinaryAvatarUploader
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class EditProfileFragment : Fragment(R.layout.fragment_edit_profile) {

    companion object {
        private const val ARG_PICK_AVATAR = "pickAvatar"

        fun newInstance(pickAvatar: Boolean) = EditProfileFragment().apply {
            arguments = bundleOf(ARG_PICK_AVATAR to pickAvatar)
        }
    }

    private val viewModel: EditProfileViewModel by viewModels()
    private val editableRows = mapOf(
        ProfileField.FULL_NAME to R.id.rowFullName,
        ProfileField.BIRTH_DATE to R.id.rowBirthDate,
        ProfileField.GENDER to R.id.rowGender,
        ProfileField.PHONE to R.id.rowPhone,
        ProfileField.ADDRESS to R.id.rowAddress
    )
    private val pickAvatar = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(viewModel::selectAvatar)
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?
    ) {
        super.onViewCreated(view, savedInstanceState)

        // 1. Thiết lập tiêu đề các nhóm
        setupSectionTitles(view)

        // 2. Thiết lập tên và icon từng dòng
        setupRows(view)
        removeLastRowDividers(view)
        setupEditors(view)

        // 3. Lắng nghe dữ liệu từ Firestore
        observeUser(view)
        bindPullRefresh(view.findViewById(R.id.pullRefresh)) { viewModel.refresh() }

        // 4. Nút quay lại
        view.findViewById<View>(R.id.btnBack)
            .setOnClickListener {
                parentFragmentManager.popBackStack()
            }

        view.findViewById<View>(R.id.rowChangePassword).setOnClickListener {
            (requireActivity() as MainActivity).openScreen(
                ChangePasswordFragment(),
                R.color.explore_background
            )
        }
        if (savedInstanceState == null && arguments?.getBoolean(ARG_PICK_AVATAR) == true) {
            openAvatarPicker()
        }
    }

    private fun setupEditors(view: View) {
        editableRows.forEach { (field, rowId) ->
            val row = view.findViewById<View>(rowId)
            row.isFocusable = true
            row.setOnClickListener {
                val state = viewModel.uiState.value
                if (!state.canEdit) return@setOnClickListener
                val title = row.findViewById<TextView>(R.id.rowLabel).text
                val value = state.value(field)
                when (field) {
                    ProfileField.BIRTH_DATE -> pickBirthDate(value)
                    ProfileField.GENDER -> pickGender(title, value)
                    else -> editText(field, title, value)
                }
            }
        }
        view.findViewById<View>(R.id.btnChangeAvatar).setOnClickListener {
            openAvatarPicker()
        }
        view.findViewById<View>(R.id.imgEditAvatar).setOnClickListener {
            openAvatarPicker()
        }
        val uploader = CloudinaryAvatarUploader(requireContext())
        view.findViewById<View>(R.id.btnSaveProfile).setOnClickListener {
            viewModel.saveProfile(uploader::uploadAvatar)
        }
    }

    private fun openAvatarPicker() {
        pickAvatar.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun editText(field: ProfileField, title: CharSequence, value: String) {
        val context = requireContext()
        val inputLayout = TextInputLayout(context).apply { hint = title }
        val input = TextInputEditText(inputLayout.context).apply {
            inputType = when (field) {
                ProfileField.PHONE -> InputType.TYPE_CLASS_PHONE
                ProfileField.FULL_NAME -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            }
            setSingleLine(true)
            setText(value)
            setSelection(text?.length ?: 0)
        }
        inputLayout.addView(input)
        val horizontalPadding = (24 * resources.displayMetrics.density).toInt()
        val container = FrameLayout(context).apply {
            setPadding(horizontalPadding, horizontalPadding / 2, horizontalPadding, 0)
            addView(inputLayout, FrameLayout.LayoutParams(-1, -2))
        }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(container)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Xong", null)
            .create()
        input.requestFocus()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.show()
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val text = input.text.toString().trim()
            if (field == ProfileField.FULL_NAME && text.isEmpty()) {
                inputLayout.error = "Vui lòng nhập họ và tên."
                return@setOnClickListener
            }
            viewModel.edit(field, text)
            dialog.dismiss()
        }
    }

    private fun pickBirthDate(value: String) {
        val format = SimpleDateFormat("dd/MM/yyyy", Locale.ROOT).apply { isLenient = false }
        val now = Calendar.getInstance()
        val selected = Calendar.getInstance().apply {
            runCatching { format.parse(value) }.getOrNull()?.takeIf { it <= now.time }?.let { time = it }
        }
        val dialog = DatePickerDialog(
            requireContext(),
            { _, year, month, day ->
                val date = Calendar.getInstance().apply { set(year, month, day) }
                viewModel.edit(ProfileField.BIRTH_DATE, format.format(date.time))
            },
            selected.get(Calendar.YEAR), selected.get(Calendar.MONTH), selected.get(Calendar.DAY_OF_MONTH)
        )
        dialog.datePicker.maxDate = now.timeInMillis
        if (value.isNotBlank()) {
            dialog.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, "Xóa ngày sinh") { _, _ ->
                viewModel.edit(ProfileField.BIRTH_DATE, "")
            }
        }
        dialog.show()
    }

    private fun pickGender(title: CharSequence, value: String) {
        val options = arrayOf("Nam", "Nữ", "Khác", "Không cung cấp")
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setSingleChoiceItems(options, if (value.isBlank()) options.lastIndex else options.indexOf(value)) { dialog, index ->
                viewModel.edit(ProfileField.GENDER, options[index].takeUnless { index == options.lastIndex }.orEmpty())
                dialog.dismiss()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun removeLastRowDividers(view: View) {

        // Item cuối của Thông tin cơ bản
        view.findViewById<View>(R.id.rowGender)
            .setBackgroundResource(R.drawable.bg_profile_row_last)

        // Item cuối của Thông tin liên hệ
        view.findViewById<View>(R.id.rowAddress)
            .setBackgroundResource(R.drawable.bg_profile_row_last)
    }


    // THIẾT LẬP TIÊU ĐỀ
    private fun setupSectionTitles(view: View) {

        fun setTitle(sectionId: Int, title: String) {
            val section = view.findViewById<View>(sectionId)

            section.findViewById<TextView>(R.id.sectionTitle)
                .text = title
        }

        setTitle(
            R.id.basicSectionTitle,
            "Thông tin cơ bản"
        )

        setTitle(
            R.id.contactSectionTitle,
            "Thông tin liên hệ"
        )

        setTitle(
            R.id.securitySectionTitle,
            "Bảo mật"
        )
    }

    // THIẾT LẬP ICON VÀ LABEL
    private fun setupRows(view: View) {

        fun setupRow(
            rowId: Int,
            iconRes: Int,
            label: String
        ) {
            val row = view.findViewById<View>(rowId)

            val iconView = row.findViewById<ImageView>(R.id.rowIcon)

            iconView.setImageResource(iconRes)
            row.findViewById<TextView>(R.id.rowLabel).text = label

            // Hai icon này có màu gốc khác bộ icon hồ sơ, nên áp dụng cùng màu xanh.
            iconView.imageTintList = if (
                rowId == R.id.rowEmail || rowId == R.id.rowPhone
            ) {
                ColorStateList.valueOf(Color.parseColor("#168FF2"))
            } else {
                null
            }
        }

        setupRow(
            R.id.rowFullName,
            R.drawable.ic_person_info,
            "Họ và tên"
        )

        setupRow(
            R.id.rowBirthDate,
            R.drawable.ic_calendar,
            "Ngày sinh"
        )

        setupRow(
            R.id.rowGender,
            R.drawable.ic_gender,
            "Giới tính"
        )

        setupRow(
            R.id.rowEmail,
            R.drawable.ic_email,
            "Địa chỉ email"
        )

        setupRow(
            R.id.rowPhone,
            R.drawable.ic_phone,
            "Số điện thoại"
        )

        setupRow(
            R.id.rowAddress,
            R.drawable.ic_location,
            "Địa chỉ"
        )

        // Email chỉ được xem, không chỉnh sửa trực tiếp
        val emailRow = view.findViewById<View>(R.id.rowEmail)

        // Email của tài khoản Google/Facebook chỉ dùng để hiển thị.
        // Ẩn toàn bộ action thay vì hiện khóa và thông báo "Không thể sửa".
        emailRow.findViewById<View>(R.id.rowActionContainer)
            .visibility = View.GONE
        emailRow.isEnabled = false
        emailRow.isClickable = false
        emailRow.isFocusable = false
    }

    // QUAN SÁT DỮ LIỆU
    private fun observeUser(view: View) {

        viewLifecycleOwner.lifecycleScope.launch {

            viewLifecycleOwner.repeatOnLifecycle(
                Lifecycle.State.STARTED
            ) {

                viewModel.uiState.collect { state ->
                    displayUser(view, state)
                    val save = view.findViewById<View>(R.id.btnSaveProfile)
                    save.isEnabled = state.canEdit && state.hasChanges
                    save.alpha = if (save.isEnabled) 1f else 0.55f
                    save.findViewById<TextView>(R.id.tvSaveProfileLabel).text =
                        if (state.isSaving) "Đang lưu..." else "Lưu thay đổi"
                    editableRows.values.forEach { rowId ->
                        view.findViewById<View>(rowId).isEnabled = state.canEdit
                    }
                    view.findViewById<View>(R.id.btnChangeAvatar).isEnabled = state.canEdit
                    view.findViewById<View>(R.id.imgEditAvatar).isEnabled = state.canEdit

                    val message = if (state.isSaved) "Đã lưu thay đổi." else state.error
                    message?.let {
                        Toast.makeText(
                            requireContext(),
                            it,
                            Toast.LENGTH_SHORT
                        ).show()
                        viewModel.dismissMessage()
                    }
                }
            }
        }
    }

    // HIỂN THỊ THÔNG TIN NGƯỜI DÙNG
    private fun displayUser(view: View, state: EditProfileUiState) {
        fun setValue(rowId: Int, value: String) {

            val row = view.findViewById<View>(rowId)

            val textView = row.findViewById<TextView>(
                R.id.rowValue
            )

            if (value.isBlank()) {
                textView.text = "Chưa cập nhật"
                textView.setTextColor(
                    android.graphics.Color.parseColor("#A2AAC4")
                )

            } else {
                textView.text = value
                textView.setTextColor(
                    android.graphics.Color.parseColor("#10245E")
                )
            }
        }

        editableRows.forEach { (field, rowId) -> setValue(rowId, state.value(field)) }
        val user = state.user
        setValue(R.id.rowEmail, user?.email.orEmpty())

        // Hiển thị ảnh đại diện
        val savedAvatar = user?.customAvatarUrl?.takeIf { user.hasCustomAvatar && it.isNotBlank() }
            ?: user?.avatarUrl

        val imgAvatar = view.findViewById<ImageView>(
            R.id.imgEditAvatar
        )

        Glide.with(this)
            .load(state.avatar ?: savedAvatar)
            .placeholder(R.drawable.avatar_golden_retriever)
            .error(R.drawable.avatar_golden_retriever)
            .circleCrop()
            .into(imgAvatar)
    }
}
