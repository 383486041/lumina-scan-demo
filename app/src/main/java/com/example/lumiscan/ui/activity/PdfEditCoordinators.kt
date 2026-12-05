package com.example.lumiscan.ui.activity

import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.view.MotionEvent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.example.lumiscan.databinding.ActivityPdfEditBinding
import com.example.lumiscan.ui.viewmodel.PdfEditStampTab
import com.example.lumiscan.ui.viewmodel.PdfEditViewModel
import com.example.lumiscan.ui.widget.PdfEditCanvasView

class PdfEditImportCoordinator(
    private val activity: AppCompatActivity,
    private val onSignatureReady: (Bitmap) -> Unit,
    private val onStampReady: (Bitmap) -> Unit
) {
    fun launchHandwriteSignature() = Unit
    fun launchScanSignature() = Unit
    fun launchImportSignature() = Unit
    fun launchScanStamp() = Unit
    fun launchImportStamp() = Unit
}

class PdfEditStampCoordinator(
    private val activity: AppCompatActivity,
    private val binding: ActivityPdfEditBinding,
    private val viewModel: PdfEditViewModel,
    private val exitCurrentTool: () -> Unit,
    private val dpToPx: (Float) -> Float
) {
    fun saveSignatureToHistory(bitmap: Bitmap) = Unit
    fun addSignatureToCanvas(bitmap: Bitmap) = Unit
    fun addImportedStampToCanvas(bitmap: Bitmap) = Unit
    fun setupPresetStampListeners() = Unit
}

class PdfEditTextOverlayCoordinator(
    private val activity: AppCompatActivity,
    private val binding: ActivityPdfEditBinding,
    private val onOverlayCommitted: () -> Unit,
    private val dpToPx: (Float) -> Float
) {
    fun adjustTextOverlayForImeIfNeeded() = Unit
    fun commitTextOverlay() = onOverlayCommitted()
    fun handleCanvasTextTap(x: Float, y: Float) = Unit
    fun showTextEditOverlay(element: PdfEditCanvasView.TextElement) = Unit
    fun handleOutsideTouch(event: MotionEvent): Boolean = false
}

class PdfEditBottomPanelCoordinator(
    private val binding: ActivityPdfEditBinding,
    private val selectedTint: Int,
    private val unselectedTint: Int,
    private val pageNavBaseMarginPx: Int,
    private val floatingControlsGapPx: Int,
    private val editActionsGapPx: Int,
    private val editActionsLiftPx: Int,
    private val selectedTabLiftPx: Float,
    private val onEnterTextMode: () -> Unit,
    private val onEnterStampMode: () -> Unit,
    private val onEnterTextRemovalMode: () -> Unit
) {
    fun setupBottomPanelInsets() = Unit
    fun setupAdaptiveBottomLayout() = Unit
    fun updateToolSelection(mode: PdfEditCanvasView.EditMode?, stampTab: PdfEditStampTab) = Unit
    fun showOptionPanelForTool(mode: PdfEditCanvasView.EditMode, stampTab: PdfEditStampTab) {
        when (mode) {
            PdfEditCanvasView.EditMode.TEXT -> onEnterTextMode()
            PdfEditCanvasView.EditMode.STAMP -> onEnterStampMode()
            PdfEditCanvasView.EditMode.TEXT_REMOVAL -> onEnterTextRemovalMode()
            else -> Unit
        }
    }
    fun hideAllOptionPanels() = Unit
}
