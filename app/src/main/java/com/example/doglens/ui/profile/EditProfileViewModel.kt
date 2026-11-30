package com.example.doglens.ui.profile

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.doglens.data.AppContainer
import com.example.doglens.data.model.ProfileField
import com.example.doglens.data.model.User
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

data class EditProfileUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val user: User? = null,
    val fields: Map<ProfileField, String> = emptyMap(),
    val avatar: Uri? = null,
    val isSaved: Boolean = false,
    val error: String? = null
) {
    val canEdit: Boolean get() = user != null && !isSaving
    val hasChanges: Boolean get() = fields.isNotEmpty() || avatar != null

    fun value(field: ProfileField): String =
        fields[field] ?: user?.let(field.valueOfUser).orEmpty()
}

class EditProfileViewModel : ViewModel() {
    private val userRepository = AppContainer.userRepository
    private var uploadedAvatarUrl: String? = null

    private val _uiState = MutableStateFlow(EditProfileUiState())
    val uiState: StateFlow<EditProfileUiState> = _uiState.asStateFlow()

    init {
        loadUser()
    }

    suspend fun refresh() {
        if (_uiState.value.isSaving) return
        val auth = FirebaseAuth.getInstance()
        val uid = auth.currentUser?.uid ?: return
        val user = userRepository.refreshUser(uid)
        if (auth.currentUser?.uid == uid && !_uiState.value.isSaving) {
            _uiState.value = _uiState.value.copy(
                isLoading = false, user = user, error = if (user == null) "Không tìm thấy hồ sơ người dùng." else null
            )
        }
    }

    // Lấy thông tin người dùng hiện tại
    private fun loadUser() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null) {
            _uiState.value = EditProfileUiState(
                isLoading = false,
                error = "Không tìm thấy tài khoản đăng nhập"
            )
            return
        }
        viewModelScope.launch {
            userRepository.observeUser(uid)
                .catch { exception ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = exception.message ?: "Không tìm thấy thông tin người dùng."
                    )
                }.collect { user ->
                    val state = _uiState.value
                    _uiState.value = state.copy(
                        isLoading = false,
                        user = user,
                        error = if (user == null) "Không tìm thấy hồ sơ người dùng." else state.error
                    )
                }
        }
    }

    fun edit(field: ProfileField, value: String) {
        val state = _uiState.value
        val user = state.user ?: return
        if (!state.canEdit) return
        val text = value.trim()
        val fields = if (text == field.valueOfUser(user)) state.fields - field
        else state.fields + (field to text)
        _uiState.value = state.copy(fields = fields)
    }

    fun selectAvatar(uri: Uri) {
        val state = _uiState.value
        // A picker opened from Profile can return while Firestore is still loading.
        if (state.isSaving || state.avatar == uri || FirebaseAuth.getInstance().currentUser == null) return
        uploadedAvatarUrl = null
        _uiState.value = state.copy(avatar = uri)
    }

    fun saveProfile(uploadAvatar: suspend (Uri) -> String) {
        val state = _uiState.value
        val user = state.user ?: return
        if (!state.canEdit || !state.hasChanges) return
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser?.uid != user.id) {
            _uiState.value = state.copy(error = "Phiên đăng nhập đã thay đổi. Vui lòng đăng nhập lại.")
            return
        }
        _uiState.value = state.copy(isSaving = true, isSaved = false, error = null)
        viewModelScope.launch {
            try {
                val avatarUrl = state.avatar?.let { uri ->
                    uploadedAvatarUrl ?: uploadAvatar(uri).also { uploadedAvatarUrl = it }
                }
                check(auth.currentUser?.uid == user.id) { "Phiên đăng nhập đã thay đổi." }
                userRepository.updateProfile(user.id, state.fields, avatarUrl)
                uploadedAvatarUrl = null
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    fields = emptyMap(),
                    avatar = null,
                    isSaved = true,
                    error = null
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (exception: Exception) {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    error = if (state.avatar != null && uploadedAvatarUrl == null) {
                        "Không thể tải ảnh đại diện. Hãy thử ảnh JPG, PNG hoặc WebP dưới 5 MB."
                    } else {
                        "Không thể lưu thay đổi. Vui lòng thử lại."
                    }
                )
            }
        }
    }

    fun dismissMessage() {
        _uiState.value = _uiState.value.copy(isSaved = false, error = null)
    }
}
