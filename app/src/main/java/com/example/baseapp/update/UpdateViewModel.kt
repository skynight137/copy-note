package com.example.baseapp.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Loading : UpdateUiState
    data class Current(val version: String) : UpdateUiState
    data class Available(val release: ReleaseInfo) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

class UpdateViewModel(
    private val currentVersion: String,
    private val checker: UpdateChecker,
) : ViewModel() {
    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()
    private var checkJob: Job? = null

    fun checkForUpdate() {
        checkJob?.cancel()
        checkJob = viewModelScope.launch(Dispatchers.IO) {
            _state.value = UpdateUiState.Loading
            checker.check()
                .onSuccess { release ->
                    _state.value = if (compareVersions(release.version, currentVersion) > 0) {
                        UpdateUiState.Available(release)
                    } else {
                        UpdateUiState.Current(currentVersion)
                    }
                }
                .onFailure { error ->
                    _state.value = UpdateUiState.Error(
                        error.message ?: "Unable to check for updates",
                    )
                }
        }
    }

    override fun onCleared() {
        checkJob?.cancel()
        super.onCleared()
    }

    companion object {
        fun factory(currentVersion: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    UpdateViewModel(currentVersion, UpdateChecker()) as T
            }
    }
}