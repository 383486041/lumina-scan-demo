package com.example.lumiscan.ui.activity

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.lumiscan.ui.widget.SignatureGuideOverlayView

class SignatureScanCropActivity : AppCompatActivity() {

    enum class SubjectType(val guidePreset: SignatureGuideOverlayView.GuidePreset) {
        SIGNATURE(SignatureGuideOverlayView.GuidePreset.SIGNATURE),
        STAMP(SignatureGuideOverlayView.GuidePreset.STAMP)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_OK, intent)
        finish()
    }

    companion object {
        private const val EXTRA_IMAGE_PATH = "extra_image_path"
        private const val EXTRA_SUBJECT_TYPE = "extra_subject_type"

        fun createIntent(
            context: Context,
            imagePath: String,
            subjectType: SubjectType
        ): Intent {
            return Intent(context, SignatureScanCropActivity::class.java).apply {
                putExtra(EXTRA_IMAGE_PATH, imagePath)
                putExtra(EXTRA_SUBJECT_TYPE, subjectType.name)
            }
        }
    }
}
