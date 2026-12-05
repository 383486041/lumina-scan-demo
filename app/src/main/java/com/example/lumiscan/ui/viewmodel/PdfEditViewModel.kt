package com.example.lumiscan.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.example.lumiscan.ui.widget.PdfEditCanvasView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PdfEditStampTab {
    STAMP,
    SEAL
}

data class PdfEditUiState(
    val currentPageIndex: Int = 0,
    val totalPages: Int = 0,
    val currentTool: PdfEditCanvasView.EditMode = PdfEditCanvasView.EditMode.NONE,
    val currentStampTab: PdfEditStampTab = PdfEditStampTab.STAMP,
    val isSaving: Boolean = false
)

class PdfEditViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(PdfEditUiState())
    val uiState: StateFlow<PdfEditUiState> = _uiState.asStateFlow()

    fun setCurrentPageIndex(value: Int) {
        _uiState.value = _uiState.value.copy(currentPageIndex = value)
    }

    fun setTotalPages(value: Int) {
        _uiState.value = _uiState.value.copy(totalPages = value)
    }

    fun setCurrentTool(value: PdfEditCanvasView.EditMode) {
        _uiState.value = _uiState.value.copy(currentTool = value)
    }

    fun setCurrentStampTab(value: PdfEditStampTab) {
        _uiState.value = _uiState.value.copy(currentStampTab = value)
    }

    fun setSaving(value: Boolean) {
        _uiState.value = _uiState.value.copy(isSaving = value)
    }

    fun refreshSignatureHistory() = Unit
}
