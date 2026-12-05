package com.example.lumiscan.ui.activity;

import android.graphics.Bitmap;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.example.lumiscan.R;
import com.example.lumiscan.ui.widget.CropOverlayView;

import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;

/**
 * PDF 识别范围选择器。
 * 负责管理 activity_text_selection.xml 中的 PDF 选区浮层，并输出每页裁剪比例。
 */
public class PdfTextRangeSelector {

    public interface Callback {
        Bitmap renderPdfPage(PdfRenderer renderer, int pageIndex);

        String savePdfPreviewImage(Bitmap bitmap, String pdfTitle);

        void showOcrLoading(String hint);

        void hideOcrLoading();

        void onPdfRangeSubmitted(String pdfPath, String pdfTitle, ArrayList<RectF> pageRanges);
    }

    private final AppCompatActivity activity;
    private final ExecutorService executor;
    private final Callback callback;

    private View root;
    private View btnClose;
    private View btnSubmitTop;
    private View btnSubmitBottom;
    private View btnPrev;
    private View btnNext;
    private View btnRatio11;
    private View btnRatio34;
    private View btnRatio32;
    private View btnRatio169;
    private View btnFull;
    private View btnReset;
    private ImageView ivPage;
    private TextView tvIndicator;
    private CropOverlayView cropOverlayView;

    private String pendingPdfPath;
    private String pendingPdfTitle;
    private int pageCount;
    private int currentPageIndex;
    private final ArrayList<RectF> pageRanges = new ArrayList<>();

    private ParcelFileDescriptor descriptor;
    private PdfRenderer renderer;

    public PdfTextRangeSelector(@NonNull AppCompatActivity activity,
                                @NonNull ExecutorService executor,
                                @NonNull Callback callback) {
        this.activity = activity;
        this.executor = executor;
        this.callback = callback;
    }

    public void setupListeners(Runnable closeAction) {
        root = activity.findViewById(R.id.layout_pdf_range_select);
        btnClose = activity.findViewById(R.id.btn_pdf_range_close);
        btnSubmitTop = activity.findViewById(R.id.btn_pdf_range_submit);
        btnSubmitBottom = activity.findViewById(R.id.btn_pdf_range_submit_bottom);
        btnPrev = activity.findViewById(R.id.btn_pdf_range_prev);
        btnNext = activity.findViewById(R.id.btn_pdf_range_next);
        btnRatio11 = activity.findViewById(R.id.btn_pdf_range_ratio_1_1);
        btnRatio34 = activity.findViewById(R.id.btn_pdf_range_ratio_3_4);
        btnRatio32 = activity.findViewById(R.id.btn_pdf_range_ratio_3_2);
        btnRatio169 = activity.findViewById(R.id.btn_pdf_range_ratio_16_9);
        btnFull = activity.findViewById(R.id.btn_pdf_range_full);
        btnReset = activity.findViewById(R.id.btn_pdf_range_reset);
        ivPage = activity.findViewById(R.id.iv_pdf_range_page);
        tvIndicator = activity.findViewById(R.id.tv_pdf_range_indicator);
        cropOverlayView = activity.findViewById(R.id.crop_pdf_range);

        if (btnClose != null) {
            btnClose.setOnClickListener(v -> {
                hide();
                if (closeAction != null) {
                    closeAction.run();
                }
            });
        }

        View.OnClickListener submitListener = v -> submit();
        if (btnSubmitTop != null) btnSubmitTop.setOnClickListener(submitListener);
        if (btnSubmitBottom != null) btnSubmitBottom.setOnClickListener(submitListener);

        if (btnPrev != null) btnPrev.setOnClickListener(v -> switchPage(currentPageIndex - 1));
        if (btnNext != null) btnNext.setOnClickListener(v -> switchPage(currentPageIndex + 1));

        if (btnRatio11 != null) btnRatio11.setOnClickListener(v -> applyAspect(1f));
        if (btnRatio34 != null) btnRatio34.setOnClickListener(v -> applyAspect(3f / 4f));
        if (btnRatio32 != null) btnRatio32.setOnClickListener(v -> applyAspect(3f / 2f));
        if (btnRatio169 != null) btnRatio169.setOnClickListener(v -> applyAspect(16f / 9f));
        if (btnFull != null) btnFull.setOnClickListener(v -> resetFullPage());
        if (btnReset != null) btnReset.setOnClickListener(v -> resetInset());
    }

    public void prepare(String pdfPath, String pdfTitle) {
        if (root == null) {
            return;
        }
        pendingPdfPath = pdfPath;
        pendingPdfTitle = pdfTitle;

        callback.showOcrLoading("正在加载PDF页面...");
        executor.execute(() -> {
            closeRenderer();
            try {
                File pdfFile = new File(pdfPath);
                if (!pdfFile.exists()) {
                    activity.runOnUiThread(() -> callback.hideOcrLoading());
                    return;
                }
                descriptor = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY);
                renderer = new PdfRenderer(descriptor);
                pageCount = renderer.getPageCount();
                pageRanges.clear();
                for (int i = 0; i < pageCount; i++) {
                    pageRanges.add(new RectF(0f, 0f, 1f, 1f));
                }
                currentPageIndex = 0;
                activity.runOnUiThread(() -> {
                    callback.hideOcrLoading();
                    show();
                    renderCurrentPage();
                });
            } catch (Exception ignored) {
                activity.runOnUiThread(() -> callback.hideOcrLoading());
                closeRenderer();
            }
        });
    }

    private void submit() {
        if (pendingPdfPath == null || pageRanges.isEmpty()) {
            hide();
            return;
        }
        saveCurrentRatio();
        hide();
        callback.onPdfRangeSubmitted(pendingPdfPath, pendingPdfTitle, new ArrayList<>(pageRanges));
        closeRenderer();
    }

    private void show() {
        if (root != null) {
            root.setVisibility(View.VISIBLE);
        }
    }

    private void hide() {
        if (root != null) {
            root.setVisibility(View.GONE);
        }
    }

    private void switchPage(int targetIndex) {
        if (targetIndex < 0 || targetIndex >= pageCount) {
            return;
        }
        saveCurrentRatio();
        currentPageIndex = targetIndex;
        renderCurrentPage();
    }

    private void renderCurrentPage() {
        if (renderer == null || currentPageIndex < 0 || currentPageIndex >= pageCount) {
            return;
        }
        Bitmap bitmap = callback.renderPdfPage(renderer, currentPageIndex);
        if (bitmap == null) {
            return;
        }
        ivPage.setImageBitmap(bitmap);
        ivPage.post(() -> {
            if (cropOverlayView == null || ivPage.getDrawable() == null) {
                return;
            }
            RectF imageRect = calculateImageDisplayRect(ivPage);
            cropOverlayView.setImageRect(imageRect);
            RectF ratio = pageRanges.get(currentPageIndex);
            if (ratio == null) {
                ratio = new RectF(0f, 0f, 1f, 1f);
            }
            cropOverlayView.setCropRectRatio(ratio);
            updatePageIndicator();
            updatePageNavState();
        });
    }

    private void saveCurrentRatio() {
        if (cropOverlayView == null || currentPageIndex < 0 || currentPageIndex >= pageRanges.size()) {
            return;
        }
        pageRanges.set(currentPageIndex, cropOverlayView.getCropRectRatio());
    }

    private void applyAspect(float ratio) {
        if (cropOverlayView != null) {
            cropOverlayView.setCropRectForAspectRatio(ratio);
        }
    }

    private void resetFullPage() {
        if (cropOverlayView != null) {
            cropOverlayView.resetCropRect();
        }
    }

    private void resetInset() {
        if (cropOverlayView != null) {
            cropOverlayView.resetCropRectWithInset(0.1f, 0.12f);
        }
    }

    private void updatePageIndicator() {
        if (tvIndicator != null) {
            tvIndicator.setText((currentPageIndex + 1) + "/" + Math.max(pageCount, 1));
        }
    }

    private void updatePageNavState() {
        boolean hasPrev = currentPageIndex > 0;
        boolean hasNext = currentPageIndex < pageCount - 1;
        if (btnPrev != null) {
            btnPrev.setEnabled(hasPrev);
            btnPrev.setAlpha(hasPrev ? 1f : 0.35f);
        }
        if (btnNext != null) {
            btnNext.setEnabled(hasNext);
            btnNext.setAlpha(hasNext ? 1f : 0.35f);
        }
    }

    private RectF calculateImageDisplayRect(ImageView imageView) {
        float viewWidth = imageView.getWidth();
        float viewHeight = imageView.getHeight();
        if (viewWidth <= 0f || viewHeight <= 0f || imageView.getDrawable() == null) {
            return new RectF(0f, 0f, viewWidth, viewHeight);
        }

        float drawableWidth = imageView.getDrawable().getIntrinsicWidth();
        float drawableHeight = imageView.getDrawable().getIntrinsicHeight();
        if (drawableWidth <= 0f || drawableHeight <= 0f) {
            return new RectF(0f, 0f, viewWidth, viewHeight);
        }

        float scale = Math.min(viewWidth / drawableWidth, viewHeight / drawableHeight);
        float contentWidth = drawableWidth * scale;
        float contentHeight = drawableHeight * scale;
        float left = (viewWidth - contentWidth) / 2f;
        float top = (viewHeight - contentHeight) / 2f;
        return new RectF(left, top, left + contentWidth, top + contentHeight);
    }

    private void closeRenderer() {
        try {
            if (renderer != null) {
                renderer.close();
                renderer = null;
            }
            if (descriptor != null) {
                descriptor.close();
                descriptor = null;
            }
        } catch (Exception ignored) {
            renderer = null;
            descriptor = null;
        }
    }
}
