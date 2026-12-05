package com.example.lumiscan.ui.activity;

import android.app.Dialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.example.lumiscan.R;
import com.example.lumiscan.data.local.SessionManager;
import com.example.lumiscan.data.remote.dto.ActivityPopupDto;
import com.example.lumiscan.data.repository.ActivityPopupRepository;
import com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment;
import com.example.lumiscan.data.local.database.AppDatabase;
import com.example.lumiscan.data.local.database.dao.DocumentDao;
import com.example.lumiscan.data.local.database.dao.PageDao;
import com.example.lumiscan.data.local.database.entity.DocumentEntity;
import com.example.lumiscan.data.local.database.entity.PageEntity;
import com.example.lumiscan.data.remote.CloudOcrService;
import com.example.lumiscan.data.remote.dto.CloudOCRInfo;
import com.example.lumiscan.data.repository.TextExtractRepository;
import com.example.lumiscan.data.local.database.entity.TextExtractEntity;
import com.example.lumiscan.data.service.DocumentService;
import com.example.lumiscan.ui.dialog.ShareActivityPopupHelper;
import com.example.lumiscan.ui.dialog.VipUpgradeDialog;
import com.example.lumiscan.ui.dialog.TranslationResultDialog;
import com.example.lumiscan.core.manager.OSSManager;
import com.example.lumiscan.core.manager.TranslationManager;
import com.example.lumiscan.ui.widget.SelectableTextLayout;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TextSelectionActivity extends AppCompatActivity {

    private static final String TAG = "TextSelectionActivity";
    private static final long ACTIVITY_POPUP_CHECK_DELAY_MS = 1000L;
    public static final String EXTRA_TEXT = "extra_text";
    public static final String EXTRA_IMAGE_PATH = "extra_image_path";
    public static final String EXTRA_FROM_PREVIEW = "extra_from_preview";
    public static final String EXTRA_DOCUMENT_ID = "extra_document_id";
    public static final String EXTRA_PENDING_OCR = "extra_pending_ocr";
    public static final String EXTRA_PENDING_PDF_OCR = "extra_pending_pdf_ocr";
    public static final String EXTRA_PDF_TEXT_RESULT = "extra_pdf_text_result";
    public static final String EXTRA_PDF_PATH = "extra_pdf_path";
    public static final String EXTRA_PDF_TITLE = "extra_pdf_title";
    private static final String PDF_TEXT_TITLE_PREFIX = "PDF文字提取_";

    private EditText etContent;
    private TextView tvCharCount;
    private TextView tvSegmentFull;
    private TextView tvSegmentSelect;
    private TextView tvCheckImage;
    private FrameLayout loadingContainer;
    private ImageView loadingGif;
    private LinearLayout layoutOcrLoading;
    private LinearLayout layoutPdfPageNav;
    private ImageView ivOcrLoading;
    private TextView tvOcrLoadingHint;
    private TextView tvPdfPageIndicator;
    private View btnPdfPrevPage;
    private View btnPdfNextPage;
    private PdfTextRangeSelector pdfTextRangeSelector;

    private String imagePath;
    private boolean isFromPreview;
    private String documentId;

    private boolean isProcessing = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private DocumentService documentService;
    private CloudOcrService cloudOCRService;
    private PageDao pageDao;
    private DocumentDao documentDao;
    private OSSManager ossManager;
    private TranslationManager translationManager;
    private ActivityPopupRepository activityPopupRepository;
    private boolean hasCheckedActivityPopup = false;
    private boolean isPdfOcrMode = false;
    private boolean suppressPdfTextWatcher = false;
    private final ArrayList<String> pdfPageTexts = new ArrayList<>();
    private int currentPdfPageIndex = 0;

    // 选字模式相关
    private ScrollView scrollSelectable;
    private SelectableTextLayout selectableTextLayout;
    private boolean isSelectMode = false;

    public static void start(Context context, String text, String imagePath) {
        start(context, text, imagePath, null, false);
    }

    public static void start(Context context, String text, String imagePath, String documentId) {
        start(context, text, imagePath, documentId, false);
    }

    public static void start(Context context, String text, String imagePath, String documentId, boolean fromPreview) {
        Intent intent = new Intent(context, TextSelectionActivity.class);
        intent.putExtra(EXTRA_TEXT, text);
        intent.putExtra(EXTRA_IMAGE_PATH, imagePath);
        intent.putExtra(EXTRA_FROM_PREVIEW, fromPreview);
        intent.putExtra(EXTRA_DOCUMENT_ID, documentId);
        context.startActivity(intent);
    }

    public static void startPdfTextResult(Context context, String text, String imagePath, String documentId) {
        Intent intent = new Intent(context, TextSelectionActivity.class);
        intent.putExtra(EXTRA_TEXT, text);
        intent.putExtra(EXTRA_IMAGE_PATH, imagePath);
        intent.putExtra(EXTRA_DOCUMENT_ID, documentId);
        intent.putExtra(EXTRA_PDF_TEXT_RESULT, true);
        context.startActivity(intent);
    }

    public static boolean isPdfTextExtractResult(String title, String text) {
        if (title != null && title.startsWith(PDF_TEXT_TITLE_PREFIX)) {
            return true;
        }
        return looksLikePdfPageText(text);
    }

    /**
     * 启动 TextSelectionActivity 并在后台进行 OCR 识别
     * 用户可以立即看到界面，OCR 在后台进行
     */
    public static void startWithPendingOcr(Context context, String imagePath) {
        Intent intent = new Intent(context, TextSelectionActivity.class);
        intent.putExtra(EXTRA_IMAGE_PATH, imagePath);
        intent.putExtra(EXTRA_FROM_PREVIEW, true);
        intent.putExtra(EXTRA_PENDING_OCR, true);
        context.startActivity(intent);
    }

    public static void startWithPendingPdf(Context context, String pdfPath, String title) {
        Intent intent = new Intent(context, TextSelectionActivity.class);
        intent.putExtra(EXTRA_PDF_PATH, pdfPath);
        intent.putExtra(EXTRA_PDF_TITLE, title);
        intent.putExtra(EXTRA_FROM_PREVIEW, true);
        intent.putExtra(EXTRA_PENDING_PDF_OCR, true);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_text_selection);

        documentService = DocumentService.Companion.getInstance(this);
        cloudOCRService = CloudOcrService.Companion.getInstance(this);
        ossManager = OSSManager.Companion.getInstance(this);
        translationManager = TranslationManager.Companion.getInstance(this);
        activityPopupRepository = new ActivityPopupRepository(this);
        AppDatabase database = AppDatabase.Companion.getDatabase(this);
        pageDao = database.pageDao();
        documentDao = database.documentDao();

        initViews();
        setupData();
        setupListeners();
        checkActivityPopups();

    }

    private void initViews() {
        etContent = findViewById(R.id.et_content);
        tvCharCount = findViewById(R.id.tv_char_count);
        tvSegmentFull = findViewById(R.id.tv_segment_full);
        tvSegmentSelect = findViewById(R.id.tv_segment_select);
        tvCheckImage = findViewById(R.id.tv_check_image);
        loadingContainer = findViewById(R.id.loading_container);
        loadingGif = findViewById(R.id.loading_gif);


        // OCR 加载状态组件
        layoutOcrLoading = findViewById(R.id.layout_ocr_loading);
        layoutPdfPageNav = findViewById(R.id.layout_pdf_page_nav);
        ivOcrLoading = findViewById(R.id.iv_ocr_loading);
        tvOcrLoadingHint = findViewById(R.id.tv_ocr_loading_hint);
        tvPdfPageIndicator = findViewById(R.id.tv_pdf_page_indicator);
        btnPdfPrevPage = findViewById(R.id.btn_pdf_prev_page);
        btnPdfNextPage = findViewById(R.id.btn_pdf_next_page);
        pdfTextRangeSelector = new PdfTextRangeSelector(this, executor, new PdfTextRangeSelector.Callback() {
            @Override
            public Bitmap renderPdfPage(PdfRenderer renderer, int pageIndex) {
                return TextSelectionActivity.this.renderPdfPage(renderer, pageIndex);
            }

            @Override
            public String savePdfPreviewImage(Bitmap bitmap, String pdfTitle) {
                return TextSelectionActivity.this.savePdfPreviewImage(bitmap, pdfTitle);
            }

            @Override
            public void showOcrLoading(String hint) {
                TextSelectionActivity.this.showOcrLoading(hint);
            }

            @Override
            public void hideOcrLoading() {
                TextSelectionActivity.this.hideOcrLoading();
            }

            @Override
            public void onPdfRangeSubmitted(String pdfPath, String pdfTitle, ArrayList<RectF> pageRanges) {
                performPendingPdfOcr(pdfPath, pdfTitle, pageRanges);
            }
        });

        // 选字模式组件
        scrollSelectable = findViewById(R.id.scroll_selectable);
        selectableTextLayout = findViewById(R.id.selectable_text_layout);

        // 加载 GIF 动画
        if (loadingGif != null) {
            Glide.with(this)
                    .asGif()
                    .load(R.drawable.loading)
                    .into(loadingGif);
        }

        // 加载 OCR loading GIF 动画
        if (ivOcrLoading != null) {
            Glide.with(this)
                    .asGif()
                    .load(R.drawable.loading)
                    .into(ivOcrLoading);
        }


    }

    private void setupData() {
        String text = getIntent().getStringExtra(EXTRA_TEXT);

        // 获取图片路径（来自 Intent）
        String intentImagePath = getIntent().getStringExtra(EXTRA_IMAGE_PATH);

        // 获取是否从预览进入的标志
        isFromPreview = getIntent().getBooleanExtra(EXTRA_FROM_PREVIEW, false);

        // 获取文档 ID
        documentId = getIntent().getStringExtra(EXTRA_DOCUMENT_ID);

        // 检查是否需要进行 OCR（从相机直接进入）
        boolean pendingOcr = getIntent().getBooleanExtra(EXTRA_PENDING_OCR, false);
        boolean pendingPdfOcr = getIntent().getBooleanExtra(EXTRA_PENDING_PDF_OCR, false);
        boolean pdfTextResult = getIntent().getBooleanExtra(EXTRA_PDF_TEXT_RESULT, false);
        String intentPdfPath = getIntent().getStringExtra(EXTRA_PDF_PATH);
        String intentPdfTitle = getIntent().getStringExtra(EXTRA_PDF_TITLE);

        // 对于云端文档，尝试从数据库获取本地缓存的图片路径
        if (isCloudDocument(documentId)) {
            resolveImagePathForCloudDocument(intentImagePath);
        } else {
            // 本地文档，直接使用传入的路径
            imagePath = intentImagePath;
            updateImageButtonVisibility();
        }

        // 处理文本内容
        if (pendingPdfOcr && intentPdfPath != null) {
            etContent.setText("");
            etContent.setHint("请选择识别范围");
            updateCharCount("");
            preparePdfRangeSelection(intentPdfPath, intentPdfTitle);
        } else if (pendingOcr && intentImagePath != null) {
            // 从相机进入，需要进行 OCR 识别
            // 立即显示界面，OCR 在后台进行
            etContent.setText("");
            etContent.setHint("正在识别文字...");
            updateCharCount("");
            performPendingOcr(intentImagePath);
        } else if (text != null && !text.isEmpty()) {
            // 已有文本内容，直接显示
            if (pdfTextResult || isPdfTextExtractResult(null, text)) {
                showPdfPages(parsePdfOutputPages(text));
                etContent.setHint("轻触文字可编辑");
            } else {
                etContent.setText(text);
                updateCharCount(text);
            }
        } else if (documentId != null && !documentId.isEmpty()) {
            // 没有传入文本但有文档 ID，尝试从本地缓存加载
            loadOcrFromCache();
        } else {
            // 没有文档 ID，显示空内容
            etContent.setText("");
            updateCharCount("");
        }
    }

    /**
     * 为云端文档解析图片路径
     * 优先级：1. 本地缓存目录 2. 数据库中的本地路径 3. OSS URL（并后台下载缓存）
     */
    private void resolveImagePathForCloudDocument(String intentImagePath) {
        executor.execute(() -> {
            try {
                String resolvedPath = intentImagePath;
                boolean needDownloadCache = false;
                String ossUrlForDownload = null;

                // 1. 首先检查本地缓存目录
                File localCacheFile = new File(getFilesDir(), "documents/image_cache/" + documentId + "/image.jpg");
                if (localCacheFile.exists()) {
                    resolvedPath = localCacheFile.getAbsolutePath();
                    Log.d(TAG, "使用本地缓存目录图片: " + resolvedPath);
                } else {
                    // 2. 从数据库查询该文档的第一页
                    List<PageEntity> pages = kotlinx.coroutines.BuildersKt.runBlocking(
                            kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                            (scope, continuation) -> pageDao.getPagesByDocumentOnce(documentId, continuation)
                    );

                    if (pages != null && !pages.isEmpty()) {
                        PageEntity firstPage = pages.get(0);

                        // 优先检查数据库中的本地文件是否存在
                        String localPath = firstPage.getImagePath();
                        if (localPath != null && !localPath.startsWith("http") && new File(localPath).exists()) {
                            // 本地文件存在，使用本地路径
                            resolvedPath = localPath;
                            Log.d(TAG, "使用数据库本地缓存图片: " + resolvedPath);
                        } else {
                            // 本地文件不存在，尝试获取 OSS URL
                            String ossUrl = firstPage.getOssUrl();
                            if (ossUrl != null && !ossUrl.isEmpty()) {
                                resolvedPath = ossUrl;
                                ossUrlForDownload = ossUrl;
                                needDownloadCache = true;
                                Log.d(TAG, "使用 OSS URL: " + resolvedPath);
                            } else if (localPath != null && localPath.startsWith("http")) {
                                // imagePath 本身就是 URL
                                resolvedPath = localPath;
                                ossUrlForDownload = localPath;
                                needDownloadCache = true;
                                Log.d(TAG, "使用 imagePath URL: " + resolvedPath);
                            }
                        }
                    }
                }

                // 如果都没有找到，使用 Intent 传入的路径
                if (resolvedPath == null || resolvedPath.isEmpty()) {
                    resolvedPath = intentImagePath;
                    if (intentImagePath != null && intentImagePath.startsWith("http")) {
                        ossUrlForDownload = intentImagePath;
                        needDownloadCache = true;
                    }
                }

                final String finalPath = resolvedPath;
                final boolean finalNeedDownload = needDownloadCache;
                final String finalOssUrl = ossUrlForDownload;

                runOnUiThread(() -> {
                    imagePath = finalPath;
                    updateImageButtonVisibility();

                    // 如果使用的是云端URL，后台下载并缓存图片
                    if (finalNeedDownload && finalOssUrl != null) {
                        downloadAndCacheImageInBackground(finalOssUrl);
                    }
                });

            } catch (Exception e) {
                Log.e(TAG, "解析云端文档图片路径失败: " + e.getMessage(), e);
                runOnUiThread(() -> {
                    imagePath = intentImagePath;
                    updateImageButtonVisibility();
                });
            }
        });
    }

    /**
     * 后台下载并缓存图片（不阻塞UI）
     */
    private void downloadAndCacheImageInBackground(String ossUrl) {
        ossManager.generateSignedUrlJava(
                ossUrl,
                signedUrl -> {
                    executor.execute(() -> {
                        try {
                            Log.d(TAG, "后台下载图片进行缓存: " + signedUrl);
                            Bitmap bitmap = downloadImageFromUrl(signedUrl);
                            if (bitmap != null) {
                                String localPath = saveImageToLocalCache(bitmap);
                                if (localPath != null) {
                                    Log.d(TAG, "后台图片缓存成功: " + localPath);
                                    // 更新 imagePath 为本地路径
                                    runOnUiThread(() -> {
                                        imagePath = localPath;
                                        // 不需要再次 updateImageButtonVisibility，因为已经可见
                                    });
                                }
                                // 不要在这里recycle，因为saveImageToLocalCache可能还在使用
                                // bitmap会被GC自动回收
                            }
                        } catch (Exception e) {
                            Log.e(TAG, "后台缓存图片失败: " + e.getMessage());
                        }
                    });
                    return kotlin.Unit.INSTANCE;
                },
                originalUrl -> {
                    // 签名失败，不缓存
                    Log.w(TAG, "图片URL签名失败，跳过缓存");
                    return kotlin.Unit.INSTANCE;
                }
        );
    }

    /**
     * 更新校验图片按钮的可见性
     */
    private void updateImageButtonVisibility() {
        if (imagePath == null || imagePath.isEmpty()) {
            tvCheckImage.setVisibility(View.GONE);
        } else if (imagePath.startsWith("http://") || imagePath.startsWith("https://")) {
            // 云端 URL，显示按钮
            tvCheckImage.setVisibility(View.VISIBLE);
        } else if (new File(imagePath).exists()) {
            // 本地文件存在，显示按钮
            tvCheckImage.setVisibility(View.VISIBLE);
        } else {
            tvCheckImage.setVisibility(View.GONE);
        }
    }

    private void setupListeners() {
        findViewById(R.id.btn_back).setOnClickListener(v -> handleBackPressed());

        findViewById(R.id.btn_copy).setOnClickListener(v -> {
            if (isPdfOcrMode) {
                showPdfCopyOptionsDialog();
                return;
            }
            String textToCopy;
            if (isSelectMode && selectableTextLayout != null) {
                // 选字模式：复制选中的文字
                String selected = selectableTextLayout.getSelectedText();
                textToCopy = (selected != null && !selected.isEmpty()) ? selected : getCurrentOutputText();
            } else {
                // 全文模式：复制全文
                textToCopy = getCurrentOutputText();
            }
            copyTextToClipboard(textToCopy);
        });

        findViewById(R.id.btn_export).setOnClickListener(v -> {
            if (!checkQuotaAndPrompt()) {
                return;
            }
            handleExportWord();
        });

        findViewById(R.id.btn_translate).setOnClickListener(v -> {
            handleTranslate();
        });

        findViewById(R.id.btn_confirm).setOnClickListener(v -> {
            if (isFromPreview) {
                // 从拍照预览进入，需要检查登录状态
                if (!SessionManager.INSTANCE.isLoggedIn(this)) {
                    showLoginDialog(() -> {
                        // 登录成功后保存文档
                        saveDocumentAfterLogin();
                    });
                    return;
                }
                // 已登录，保存当前内容并返回
                saveDocumentAfterLogin();
            } else {
                // 从列表进入，点击确认保存并收起键盘，不关闭界面
                saveTextAndHideKeyboard();
            }
        });
        
        findViewById(R.id.tv_check_image).setOnClickListener(v -> {
            showImagePreviewDialog();
        });

        etContent.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (isPdfOcrMode && !suppressPdfTextWatcher) {
                    saveCurrentPdfPageText(s.toString());
                }
                updateCharCount(s.toString());
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {}
        });
        tvSegmentFull.setOnClickListener(v -> updateSegment(true));
        tvSegmentSelect.setOnClickListener(v -> updateSegment(false));
        if (btnPdfPrevPage != null) {
            btnPdfPrevPage.setOnClickListener(v -> switchPdfPage(currentPdfPageIndex - 1));
        }
        if (btnPdfNextPage != null) {
            btnPdfNextPage.setOnClickListener(v -> switchPdfPage(currentPdfPageIndex + 1));
        }
        if (pdfTextRangeSelector != null) {
            pdfTextRangeSelector.setupListeners(this::finish);
        }
    }

    private void showPdfCopyOptionsDialog() {
        saveCurrentPdfPageText(etContent.getText().toString());
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.dialog_pdf_copy_options, null);
        dialog.setContentView(view);
        view.findViewById(R.id.btn_copy_current_page).setOnClickListener(v -> {
            copyTextToClipboard(getCurrentPdfPageText());
            dialog.dismiss();
        });
        view.findViewById(R.id.btn_copy_full_text).setOnClickListener(v -> {
            copyTextToClipboard(buildPdfOutputText());
            dialog.dismiss();
        });
        dialog.show();
        View bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (bottomSheet != null) {
            bottomSheet.setBackgroundResource(R.drawable.bg_dialog_bottom_sheet);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                bottomSheet.setClipToOutline(true);
                view.setClipToOutline(true);
            }
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN && etContent != null && etContent.hasFocus()) {
            if (etContent.getVisibility() == View.VISIBLE && !isTouchInsideView(etContent, event)) {
                if (isPdfOcrMode) {
                    saveCurrentPdfPageText(etContent.getText().toString());
                }
                hideKeyboardAndClearTextFocus();
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private boolean isTouchInsideView(View view, MotionEvent event) {
        Rect rect = new Rect();
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        rect.set(location[0], location[1], location[0] + view.getWidth(), location[1] + view.getHeight());
        return rect.contains((int) event.getRawX(), (int) event.getRawY());
    }

    private void hideKeyboardAndClearTextFocus() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && etContent != null) {
            imm.hideSoftInputFromWindow(etContent.getWindowToken(), 0);
        }
        if (etContent != null) {
            etContent.clearFocus();
        }
    }

    private String getCurrentPdfPageText() {
        if (!isPdfOcrMode) {
            return etContent.getText().toString();
        }
        if (currentPdfPageIndex < 0 || currentPdfPageIndex >= pdfPageTexts.size()) {
            return "";
        }
        return pdfPageTexts.get(currentPdfPageIndex) == null ? "" : pdfPageTexts.get(currentPdfPageIndex);
    }

    private void copyTextToClipboard(String textToCopy) {
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        android.content.ClipData clip = android.content.ClipData.newPlainText("OCR Result", textToCopy == null ? "" : textToCopy);
        if (clipboard != null) {
            clipboard.setPrimaryClip(clip);
            Toast.makeText(this, "已复制到剪贴板", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

    }



    private void updateCharCount(String text) {
        tvCharCount.setText("共 " + text.length() + "个字符");
    }

    private String getCurrentOutputText() {
        if (!isPdfOcrMode) {
            return etContent.getText().toString();
        }
        saveCurrentPdfPageText(etContent.getText().toString());
        return buildPdfOutputText();
    }

    private void saveCurrentPdfPageText(String text) {
        if (!isPdfOcrMode) return;
        if (currentPdfPageIndex < 0 || currentPdfPageIndex >= pdfPageTexts.size()) return;
        pdfPageTexts.set(currentPdfPageIndex, text == null ? "" : text);
    }

    private String buildPdfOutputText() {
        return buildPdfOutputText(pdfPageTexts);
    }

    private String buildPdfOutputText(List<String> pages) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < pages.size(); i++) {
            if (builder.length() > 0) {
                builder.append("\n\n");
            }
            builder.append("第").append(i + 1).append("页").append("\n");
            builder.append(pages.get(i) == null ? "" : pages.get(i).trim());
        }
        return builder.toString().trim();
    }

    private static boolean looksLikePdfPageText(String text) {
        if (text == null) return false;
        String trimmed = text.trim();
        if (!trimmed.startsWith("第1页")) return false;
        return trimmed.matches("(?s)^第1页\\s*\\n.*") &&
                (trimmed.matches("(?s).*\\n\\s*第2页\\s*\\n.*") || trimmed.length() > 0);
    }

    private ArrayList<String> parsePdfOutputPages(String text) {
        ArrayList<String> pages = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) {
            pages.add("");
            return pages;
        }

        String[] sections = text.trim().split("(?m)(?=^第\\d+页\\s*$)");
        for (String section : sections) {
            String clean = section.trim();
            if (clean.isEmpty()) continue;
            clean = clean.replaceFirst("^第\\d+页\\s*\\n?", "").trim();
            pages.add(clean);
        }

        if (pages.isEmpty()) {
            pages.add(text);
        }
        return pages;
    }

    private void showPdfPages(ArrayList<String> pages) {
        isPdfOcrMode = true;
        pdfPageTexts.clear();
        pdfPageTexts.addAll(pages);
        currentPdfPageIndex = 0;
        if (layoutPdfPageNav != null) {
            layoutPdfPageNav.setVisibility(pdfPageTexts.size() > 1 ? View.VISIBLE : View.GONE);
        }
        updatePdfPageUi();
    }

    private void switchPdfPage(int targetPageIndex) {
        if (!isPdfOcrMode) return;
        if (targetPageIndex < 0 || targetPageIndex >= pdfPageTexts.size()) return;
        saveCurrentPdfPageText(etContent.getText().toString());
        currentPdfPageIndex = targetPageIndex;
        updatePdfPageUi();
    }

    private void updatePdfPageUi() {
        if (!isPdfOcrMode || pdfPageTexts.isEmpty()) return;
        String pageText = pdfPageTexts.get(currentPdfPageIndex);
        suppressPdfTextWatcher = true;
        etContent.setText(pageText == null ? "" : pageText);
        etContent.setSelection(etContent.getText().length());
        suppressPdfTextWatcher = false;
        updateCharCount(etContent.getText().toString());
        if (isSelectMode) {
            updateSelectableText(pageText == null ? "" : pageText);
        }
        if (tvPdfPageIndicator != null) {
            tvPdfPageIndicator.setText((currentPdfPageIndex + 1) + "/" + pdfPageTexts.size());
        }
        boolean hasPrev = currentPdfPageIndex > 0;
        boolean hasNext = currentPdfPageIndex < pdfPageTexts.size() - 1;
        if (btnPdfPrevPage != null) {
            btnPdfPrevPage.setEnabled(hasPrev);
            btnPdfPrevPage.setAlpha(hasPrev ? 1f : 0.38f);
        }
        if (btnPdfNextPage != null) {
            btnPdfNextPage.setEnabled(hasNext);
            btnPdfNextPage.setAlpha(hasNext ? 1f : 0.38f);
        }
    }

    private void updateSegment(boolean isFull) {
        isSelectMode = !isFull;

        if (isFull) {
            // 全文模式
            tvSegmentFull.setBackgroundResource(R.drawable.bg_segment_selected);
            tvSegmentFull.setTextColor(ContextCompat.getColor(this, R.color.white));
            tvSegmentSelect.setBackground(null);
            tvSegmentSelect.setTextColor(ContextCompat.getColor(this, R.color.common_text_color));

            // 切换视图：显示 EditText，隐藏选字布局
            etContent.setVisibility(View.VISIBLE);
            scrollSelectable.setVisibility(View.GONE);

            // 从选字模式切换回来时，同步文本
            if (selectableTextLayout != null) {
                String fullText = selectableTextLayout.getFullText();
                if (isPdfOcrMode && fullText != null) {
                    saveCurrentPdfPageText(fullText);
                    suppressPdfTextWatcher = true;
                    etContent.setText(fullText);
                    etContent.setSelection(etContent.getText().length());
                    suppressPdfTextWatcher = false;
                    updateCharCount(fullText);
                }
            }
        } else {
            // 选字模式
            tvSegmentFull.setBackground(null);
            tvSegmentFull.setTextColor(ContextCompat.getColor(this, R.color.common_text_color));
            tvSegmentSelect.setBackgroundResource(R.drawable.bg_segment_selected);
            tvSegmentSelect.setTextColor(ContextCompat.getColor(this, R.color.white));

            // 切换视图：隐藏 EditText，显示选字布局
            etContent.setVisibility(View.GONE);
            scrollSelectable.setVisibility(View.VISIBLE);

            // 将当前文本同步到选字布局
            String currentText = etContent.getText().toString();
            updateSelectableText(currentText);
        }
    }

    private void updateSelectableText(String text) {
        if (selectableTextLayout == null) return;
        selectableTextLayout.setText(text == null ? "" : text);
        if (scrollSelectable != null) {
            scrollSelectable.scrollTo(0, 0);
        }
    }

    private void saveTextAndHideKeyboard() {
        // 收起虚拟键盘
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && etContent != null) {
            imm.hideSoftInputFromWindow(etContent.getWindowToken(), 0);
        }

        // 清除焦点
        if (etContent != null) {
            etContent.clearFocus();
        }

        // 保存到数据库
        if (documentId != null && !documentId.isEmpty()) {
            String newContent = getCurrentOutputText();
            TextExtractRepository repository = TextExtractRepository.Companion.getInstance(this);

            // 在后台线程中保存
            new Thread(() -> {
                try {
                    if (isCloudDocument(documentId)) {
                        // 云端文档：使用 TextExtractRepository 的统一方法
                        repository.updateCloudDocumentOcrContentSync(documentId, newContent);
                        // 同时保存到本地 txt 文件（持久化备份，避免重复调用OCR）
                        documentService.saveOcrContentToLocalFile(documentId, newContent);
                        // 同步更新云端 formats.text
                        documentService.syncOcrContentToCloudFormatJava(
                                documentId,
                                newContent,
                                result -> {
                                    Log.d(TAG, "OCR 文本已同步到云端 formats.text: " + documentId);
                                },
                                error -> {
                                    Log.w(TAG, "同步 OCR 文本到云端失败: " + error.getMessage());
                                }
                        );
                    } else {
                        // 本地文档：使用 TextExtractRepository
                        repository.updateOcrContentSync(documentId, newContent);
                    }

                    // 在主线程显示提示
                    runOnUiThread(() -> {
                        Toast.makeText(this, "保存成功", Toast.LENGTH_SHORT).show();

                        // 发送广播通知列表刷新
                        sendBroadcast(new Intent("com.example.lumiscan.DOCUMENT_SAVED"));
                    });
                } catch (Exception e) {
                    e.printStackTrace();
                    runOnUiThread(() -> {
                        Toast.makeText(this, "保存失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    });
                }
            }).start();
        } else {
            // 如果没有文档ID，只显示提示
            Toast.makeText(this, "保存成功", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * 判断是否为云端文档
     * 云端文档ID为纯数字（Long），本地文档ID为UUID
     */
    private boolean isCloudDocument(String docId) {
        if (docId == null || docId.isEmpty()) {
            return false;
        }
        try {
            Long.parseLong(docId);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private void showImagePreviewDialog() {
        if (imagePath == null || imagePath.isEmpty()) {
            Toast.makeText(this, "没有可预览的图片", Toast.LENGTH_SHORT).show();
            return;
        }

        Intent intent = new Intent(this, FullScreenImagePreviewActivity.class);
        intent.putExtra(FullScreenImagePreviewActivity.EXTRA_IMAGE_PATH, imagePath);
        startActivity(intent);
    }

    /**
     * 获取原图路径
     * 如果传入的是缩略图路径（thumb.jpg），尝试获取同目录下的原图（image.jpg）
     */
    private String getOriginalImagePath(String path) {
        if (path == null || path.isEmpty()) {
            return path;
        }

        File file = new File(path);
        String fileName = file.getName();

        // 如果是缩略图，尝试获取原图
        if (fileName.equals("thumb.jpg") || fileName.startsWith("thumb")) {
            File parentDir = file.getParentFile();
            if (parentDir != null) {
                // 尝试查找原图（image.jpg）
                File originalFile = new File(parentDir, "image.jpg");
                if (originalFile.exists()) {
                    Log.d(TAG, "使用原图: " + originalFile.getAbsolutePath());
                    return originalFile.getAbsolutePath();
                }

                // 如果 image.jpg 不存在，尝试查找其他 jpg 文件（排除 thumb）
                File[] jpgFiles = parentDir.listFiles((dir, name) ->
                    name.toLowerCase().endsWith(".jpg") && !name.toLowerCase().startsWith("thumb"));
                if (jpgFiles != null && jpgFiles.length > 0) {
                    Log.d(TAG, "使用原图: " + jpgFiles[0].getAbsolutePath());
                    return jpgFiles[0].getAbsolutePath();
                }
            }
        }

        // 返回原路径
        return path;
    }

    /**
     * 处理导出Word
     */
    private void handleExportWord() {
        String text = getCurrentOutputText();
        if (text.isEmpty()) {
            Toast.makeText(this, "没有可导出的内容", Toast.LENGTH_SHORT).show();
            return;
        }

        if (isProcessing) {
            return;
        }

        exportToWord(text);
    }

    /**
     * 检查会员状态，非会员直接弹出付费引导
     */
    private boolean checkQuotaAndPrompt() {
        if (SessionManager.INSTANCE.isVip(this)) {
            return true;
        }

        VipUpgradeDialog.Companion.newInstance().show(getSupportFragmentManager(), VipUpgradeDialog.TAG);
        return false;
    }

    private void checkActivityPopups() {
        if (hasCheckedActivityPopup || SessionManager.INSTANCE.isVip(this)) {
            return;
        }
        hasCheckedActivityPopup = true;
        long earliestShowTime = SystemClock.elapsedRealtime() + ACTIVITY_POPUP_CHECK_DELAY_MS;
        loadActivityPopups(earliestShowTime);
    }

    private void loadActivityPopups(long earliestShowTime) {
        ActivityPopupRepository repository = activityPopupRepository;
        if (repository == null || isFinishing() || isDestroyed()) {
            return;
        }

        new Thread(() -> {
            try {
                List<ActivityPopupDto.PopupItem> popups =
                        kotlinx.coroutines.BuildersKt.runBlocking(
                                kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                                (scope, continuation) -> repository.getPopupsToShow(
                                        ActivityPopupRepository.POSITION_SHARE,
                                        continuation
                                )
                        );

                if (popups == null || popups.isEmpty()) {
                    Log.d(TAG, "yyy ActivityPopup/load fetched: count=0");
                    return;
                }

                StringBuilder popupIds = new StringBuilder();
                for (ActivityPopupDto.PopupItem item : popups) {
                    if (popupIds.length() > 0) {
                        popupIds.append(",");
                    }
                    popupIds.append(item.getId());
                }
                Log.d(TAG, "yyy ActivityPopup/load fetched: count=" + popups.size() + ", ids=" + popupIds);

                ActivityPopupDto.PopupItem popup = ShareActivityPopupHelper.findEligiblePopup(popups);
                if (popup == null) {
                    Log.d(TAG, "yyy ActivityPopup/load selected: popupId=null");
                    return;
                }
                Log.d(TAG, "yyy ActivityPopup/load selected: popupId=" + popup.getId());
                ActivityPopupDto.PopupItem finalPopup = popup;
                long remainingDelay = earliestShowTime - SystemClock.elapsedRealtime();
                if (remainingDelay > 0) {
                    mainHandler.postDelayed(() -> runOnUiThread(() -> ShareActivityPopupHelper.showSharePopup(this, finalPopup, repository)), remainingDelay);
                } else {
                    runOnUiThread(() -> ShareActivityPopupHelper.showSharePopup(this, finalPopup, repository));
                }
            } catch (Exception e) {
                Log.e(TAG, "yyy ActivityPopup/load failed", e);
            }
        }, "text_selection_popup_loader").start();
    }

    /**
     * 导出为Word文档
     */
    private void exportToWord(String text) {
        isProcessing = true;
        setButtonsEnabled(false);
        Toast.makeText(this, "正在导出...", Toast.LENGTH_SHORT).show();

        executor.execute(() -> {
            File wordFile = createWordDocument(text);

            runOnUiThread(() -> {
                isProcessing = false;
                setButtonsEnabled(true);

                if (wordFile != null) {
                    // 保存到公共目录
                    saveToPublicDocuments(wordFile);
                    Toast.makeText(this, getString(R.string.export_word_success), Toast.LENGTH_SHORT).show();
                    // 分享文件
                    shareFile(wordFile);
                } else {
                    Toast.makeText(this, getString(R.string.export_word_failed), Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    /**
     * 使用Apache POI创建Word文档
     */
    private File createWordDocument(String text) {
        try {
            XWPFDocument document = new XWPFDocument();

            // 创建段落并添加文本
            XWPFParagraph paragraph = document.createParagraph();
            XWPFRun run = paragraph.createRun();

            // 处理换行符
            String[] lines = text.split("\n");
            for (int i = 0; i < lines.length; i++) {
                run.setText(lines[i]);
                if (i < lines.length - 1) {
                    run.addBreak();
                }
            }

            // 设置字体
            run.setFontFamily("宋体");
            run.setFontSize(12);

            // 保存到缓存目录
            String fileName = buildFileName();
            File outputFile = new File(getCacheDir(), fileName);

            FileOutputStream fos = new FileOutputStream(outputFile);
            document.write(fos);
            fos.close();
            document.close();

            Log.d(TAG, "Word document created: " + outputFile.getAbsolutePath());
            return outputFile;
        } catch (Exception e) {
            Log.e(TAG, "Create Word document failed", e);
            return null;
        }
    }

    /**
     * 保存到公共Documents目录
     */
    private void saveToPublicDocuments(File sourceFile) {
        try {
            String fileName = sourceFile.getName();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Android 10+使用MediaStore
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/LuminaScan");
                values.put(MediaStore.MediaColumns.IS_PENDING, 1);

                Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                Uri uri = getContentResolver().insert(collection, values);

                if (uri != null) {
                    OutputStream output = getContentResolver().openOutputStream(uri);
                    if (output != null) {
                        java.io.FileInputStream input = new java.io.FileInputStream(sourceFile);
                        byte[] buffer = new byte[4096];
                        int bytesRead;
                        while ((bytesRead = input.read(buffer)) != -1) {
                            output.write(buffer, 0, bytesRead);
                        }
                        input.close();
                        output.close();
                    }

                    values.clear();
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    getContentResolver().update(uri, values, null, null);
                }
            } else {
                // Android 9及以下
                File baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
                File targetDir = new File(baseDir, "LuminaScan");
                if (!targetDir.exists()) {
                    targetDir.mkdirs();
                }

                File destFile = new File(targetDir, fileName);
                java.io.FileInputStream input = new java.io.FileInputStream(sourceFile);
                FileOutputStream output = new FileOutputStream(destFile);
                byte[] buffer = new byte[4096];
                int bytesRead;
                while ((bytesRead = input.read(buffer)) != -1) {
                    output.write(buffer, 0, bytesRead);
                }
                input.close();
                output.close();
            }
        } catch (Exception e) {
            Log.e(TAG, "Save to public documents failed", e);
        }
    }

    /**
     * 分享文件
     */
    private void shareFile(File file) {
        try {
            Uri uri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    file
            );
            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(shareIntent, getString(R.string.export_option_word)));
        } catch (Exception e) {
            Log.e(TAG, "Share file failed", e);
            Toast.makeText(this, "分享失败", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * 构建文件名
     */
    private String buildFileName() {
        long timestamp = System.currentTimeMillis();
        String baseName = "文字提取";
        if (documentId != null && !documentId.isEmpty()) {
            baseName = "文档_" + documentId;
        }
        // 移除非法字符
        baseName = baseName.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (baseName.length() > 32) {
            baseName = baseName.substring(0, 32);
        }
        return baseName + "_" + timestamp + ".docx";
    }

    /**
     * 设置按钮启用状态
     */
    private void setButtonsEnabled(boolean enabled) {
        findViewById(R.id.btn_copy).setEnabled(enabled);
        findViewById(R.id.btn_export).setEnabled(enabled);
        findViewById(R.id.btn_translate).setEnabled(enabled);
        findViewById(R.id.btn_confirm).setEnabled(enabled);
    }

    /**
     * 显示登录弹窗
     */
    private void showLoginDialog(Runnable onSuccess) {
        LoginBottomSheetDialogFragment dialog = new LoginBottomSheetDialogFragment();
        dialog.setOnLoginSuccess(() -> {
            if (onSuccess != null) {
                onSuccess.run();
            }
            return null;
        });
        dialog.show(getSupportFragmentManager(), "LoginBottomSheet");
    }

    /**
     * 登录成功后保存文档
     */
    private void saveDocumentAfterLogin() {
        String text = getCurrentOutputText();
        if (text.isEmpty()) {
            navigateToHome();
            return;
        }

        if (documentId != null && !documentId.isEmpty()) {
            // 已有文档，更新 OCR 内容
            TextExtractRepository repository = TextExtractRepository.Companion.getInstance(this);
            new Thread(() -> {
                try {
                    if (isCloudDocument(documentId)) {
                        repository.updateCloudDocumentOcrContentSync(documentId, text);
                        documentService.saveOcrContentToLocalFile(documentId, text);
                        documentService.syncOcrContentToCloudFormatJava(
                                documentId,
                                text,
                                result -> {
                                    Log.d(TAG, "OCR 文本已同步到云端 formats.text: " + documentId);
                                },
                                error -> {
                                    Log.w(TAG, "同步 OCR 文本到云端失败: " + error.getMessage());
                                }
                        );
                    } else {
                        repository.updateOcrContentSync(documentId, text);
                    }
                    runOnUiThread(() -> {
                        Toast.makeText(this, "保存成功", Toast.LENGTH_SHORT).show();
                        sendBroadcast(new Intent("com.example.lumiscan.DOCUMENT_SAVED"));
                        navigateToHome();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        Toast.makeText(this, "保存失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    });
                }
            }).start();
            return;
        }

        if (imagePath == null || imagePath.isEmpty()) {
            Toast.makeText(this, "保存失败：缺少图片路径", Toast.LENGTH_SHORT).show();
            return;
        }

        // 上传到云端创建新文档
        documentService.createTextExtractWithOcrContentJava(
                imagePath,
                (isPdfOcrMode ? PDF_TEXT_TITLE_PREFIX : "文字提取_") + System.currentTimeMillis(),
                text,
                null,
                cloudDoc -> {
                    Toast.makeText(this, "保存成功", Toast.LENGTH_SHORT).show();
                    sendBroadcast(new Intent("com.example.lumiscan.DOCUMENT_SAVED"));
                    navigateToHome();
                },
                e -> {
                    e.printStackTrace();
                    Toast.makeText(this, "保存失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
        );
    }

    /**
     * 跳转到首页
     */
    private void navigateToHome() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdown();
    }

    /**
     * 执行待处理的 OCR 识别（从相机直接进入时调用）
     * OCR 在后台进行，完成后更新 UI 并处理保存逻辑
     */
    private void performPendingOcr(String ocrImagePath) {
        showOcrLoading("正在识别文字...");

        executor.execute(() -> {
            try {
                // 验证图片文件存在
                File imageFile = new File(ocrImagePath);
                if (!imageFile.exists()) {
                    runOnUiThread(() -> {
                        hideOcrLoading();
                        etContent.setHint("图片文件不存在");
                        Toast.makeText(this, "图片文件不存在", Toast.LENGTH_SHORT).show();
                    });
                    return;
                }

                // 读取图片
                Bitmap bitmap = BitmapFactory.decodeFile(ocrImagePath);
                if (bitmap == null) {
                    runOnUiThread(() -> {
                        hideOcrLoading();
                        etContent.setHint("读取图片失败");
                        Toast.makeText(this, "读取图片失败", Toast.LENGTH_SHORT).show();
                    });
                    return;
                }

                // 使用云端 OCR 服务识别
                List<CloudOCRInfo> ocrInfos = null;
                try {
                    ocrInfos = kotlinx.coroutines.BuildersKt.runBlocking(
                            kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                            (scope, continuation) -> cloudOCRService.recognize(bitmap, continuation)
                    );
                } catch (Exception e) {
                    Log.e(TAG, "OCR 识别异常: " + e.getMessage(), e);
                }

                String resultText = ocrInfos != null ? cloudOCRService.extractText(ocrInfos) : null;

                // 安全释放 bitmap
                try {
                    if (!bitmap.isRecycled()) {
                        bitmap.recycle();
                    }
                } catch (Exception ignored) {}

                final String finalResultText = resultText;

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    hideOcrLoading();

                    if (finalResultText != null && !finalResultText.isEmpty()) {
                        etContent.setText(finalResultText);
                        etContent.setHint("轻触文字可编辑");
                        updateCharCount(finalResultText);

                        // OCR 成功后，处理保存逻辑
                        handlePendingOcrSuccess(ocrImagePath, finalResultText);
                    } else {
                        etContent.setHint("未识别到文字");
                        Toast.makeText(this, "未识别到文字", Toast.LENGTH_SHORT).show();
                    }
                });

            } catch (Exception e) {
                Log.e(TAG, "OCR 识别失败: " + e.getMessage(), e);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    hideOcrLoading();
                    etContent.setHint("识别失败");
                    Toast.makeText(this, "识别失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    /**
     * 对 PDF 按页渲染并 OCR，结果按页分段显示。
     */
    private void performPendingPdfOcr(String pdfPath, String pdfTitle) {
        performPendingPdfOcr(pdfPath, pdfTitle, null);
    }

    private void preparePdfRangeSelection(String pdfPath, String pdfTitle) {
        if (pdfTextRangeSelector != null) {
            pdfTextRangeSelector.prepare(pdfPath, pdfTitle);
        }
    }

    private void performPendingPdfOcr(String pdfPath, String pdfTitle, ArrayList<RectF> pageRanges) {
        showOcrLoading("正在识别PDF文字...");

        executor.execute(() -> {
            ParcelFileDescriptor descriptor = null;
            PdfRenderer renderer = null;
            try {
                File pdfFile = new File(pdfPath);
                if (!pdfFile.exists()) {
                    runOnUiThread(() -> {
                        hideOcrLoading();
                        etContent.setHint("PDF文件不存在");
                        Toast.makeText(this, "PDF文件不存在", Toast.LENGTH_SHORT).show();
                    });
                    return;
                }

                descriptor = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY);
                renderer = new PdfRenderer(descriptor);
                int pageCount = renderer.getPageCount();
                if (pageCount <= 0) {
                    runOnUiThread(() -> {
                        hideOcrLoading();
                        etContent.setHint("PDF没有可识别页面");
                        Toast.makeText(this, "PDF没有可识别页面", Toast.LENGTH_SHORT).show();
                    });
                    return;
                }

                ArrayList<String> pageTexts = new ArrayList<>();
                String firstPageImagePath = null;
                for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
                    final int currentPage = pageIndex + 1;
                    runOnUiThread(() -> showOcrLoading("正在识别第" + currentPage + "/" + pageCount + "页..."));

                    Bitmap pageBitmap = renderPdfPage(renderer, pageIndex);
                    if (pageBitmap == null) {
                        pageTexts.add("识别失败：页面渲染失败");
                        continue;
                    }

                    Bitmap ocrBitmap = cropPdfBitmap(pageBitmap, pageRanges, pageIndex);
                    if (firstPageImagePath == null && ocrBitmap != null) {
                        firstPageImagePath = savePdfPreviewImage(ocrBitmap, pdfTitle);
                    }

                    String pageText = recognizeTextFromBitmap(ocrBitmap == null ? pageBitmap : ocrBitmap);
                    if (pageText == null || pageText.trim().isEmpty()) {
                        pageText = "未识别到文字";
                    }
                    pageTexts.add(pageText);

                    try {
                        if (ocrBitmap != null && ocrBitmap != pageBitmap && !ocrBitmap.isRecycled()) {
                            ocrBitmap.recycle();
                        }
                        if (!pageBitmap.isRecycled()) {
                            pageBitmap.recycle();
                        }
                    } catch (Exception ignored) {}
                }

                final ArrayList<String> finalPageTexts = pageTexts;
                final String resultText = buildPdfOutputText(finalPageTexts);
                final String finalFirstPageImagePath = firstPageImagePath;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    hideOcrLoading();
                    if (!resultText.isEmpty()) {
                        showPdfPages(finalPageTexts);
                        etContent.setHint("轻触文字可编辑");
                        if (finalFirstPageImagePath != null) {
                            imagePath = finalFirstPageImagePath;
                            updateImageButtonVisibility();
                            handlePendingOcrSuccess(finalFirstPageImagePath, resultText);
                        }
                        Toast.makeText(this, "识别完成", Toast.LENGTH_SHORT).show();
                    } else {
                        etContent.setHint("未识别到文字");
                        Toast.makeText(this, "未识别到文字", Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "PDF OCR 识别失败: " + e.getMessage(), e);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    hideOcrLoading();
                    etContent.setHint("识别失败");
                    Toast.makeText(this, "识别失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
            } finally {
                try {
                    if (renderer != null) renderer.close();
                    if (descriptor != null) descriptor.close();
                } catch (Exception ignored) {}
            }
        });
    }

    private Bitmap cropPdfBitmap(Bitmap pageBitmap, ArrayList<RectF> pageRanges, int pageIndex) {
        if (pageBitmap == null || pageRanges == null || pageIndex < 0 || pageIndex >= pageRanges.size()) {
            return pageBitmap;
        }
        RectF ratio = pageRanges.get(pageIndex);
        if (ratio == null) return pageBitmap;

        float leftRatio = Math.max(0f, Math.min(1f, ratio.left));
        float topRatio = Math.max(0f, Math.min(1f, ratio.top));
        float rightRatio = Math.max(leftRatio, Math.min(1f, ratio.right));
        float bottomRatio = Math.max(topRatio, Math.min(1f, ratio.bottom));
        if (leftRatio <= 0.001f && topRatio <= 0.001f && rightRatio >= 0.999f && bottomRatio >= 0.999f) {
            return pageBitmap;
        }

        int left = Math.max(0, Math.round(pageBitmap.getWidth() * leftRatio));
        int top = Math.max(0, Math.round(pageBitmap.getHeight() * topRatio));
        int right = Math.min(pageBitmap.getWidth(), Math.round(pageBitmap.getWidth() * rightRatio));
        int bottom = Math.min(pageBitmap.getHeight(), Math.round(pageBitmap.getHeight() * bottomRatio));
        int width = Math.max(1, right - left);
        int height = Math.max(1, bottom - top);
        try {
            return Bitmap.createBitmap(pageBitmap, left, top, width, height);
        } catch (Exception e) {
            Log.w(TAG, "PDF裁剪识别范围失败，使用整页: " + e.getMessage());
            return pageBitmap;
        }
    }

    private Bitmap renderPdfPage(PdfRenderer renderer, int pageIndex) {
        PdfRenderer.Page page = null;
        try {
            page = renderer.openPage(pageIndex);
            int maxSide = 2200;
            float scale = 2f;
            int width = Math.max(1, Math.round(page.getWidth() * scale));
            int height = Math.max(1, Math.round(page.getHeight() * scale));
            float sideScale = Math.min(1f, maxSide / (float) Math.max(width, height));
            width = Math.max(1, Math.round(width * sideScale));
            height = Math.max(1, Math.round(height * sideScale));

            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.WHITE);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return bitmap;
        } catch (Exception e) {
            Log.e(TAG, "PDF页面渲染失败: page=" + (pageIndex + 1), e);
            return null;
        } finally {
            try {
                if (page != null) page.close();
            } catch (Exception ignored) {}
        }
    }

    private String recognizeTextFromBitmap(Bitmap bitmap) {
        try {
            List<CloudOCRInfo> ocrInfos = kotlinx.coroutines.BuildersKt.runBlocking(
                    kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                    (scope, continuation) -> cloudOCRService.recognize(bitmap, continuation)
            );
            return ocrInfos != null ? cloudOCRService.extractText(ocrInfos) : null;
        } catch (Exception e) {
            Log.e(TAG, "PDF页面 OCR 识别异常: " + e.getMessage(), e);
            return null;
        }
    }

    private String savePdfPreviewImage(Bitmap bitmap, String pdfTitle) {
        try {
            File dir = new File(getCacheDir(), "pdf_text_extract_preview");
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            String cleanTitle = pdfTitle == null ? "pdf" : pdfTitle.replaceAll("[^a-zA-Z0-9._-]", "_");
            File file = new File(dir, cleanTitle + "_" + System.currentTimeMillis() + ".png");
            try (FileOutputStream output = new FileOutputStream(file)) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
            }
            return file.exists() ? file.getAbsolutePath() : null;
        } catch (Exception e) {
            Log.w(TAG, "保存PDF预览图失败: " + e.getMessage(), e);
            return null;
        }
    }

    /**
     * OCR 成功后的处理逻辑
     * 如果已登录，自动保存到云端；否则等待用户操作
     */
    private void handlePendingOcrSuccess(String ocrImagePath, String ocrContent) {
        if (SessionManager.INSTANCE.isLoggedIn(this)) {
            // 已登录：自动上传到云端
            uploadToCloudAfterOcr(ocrImagePath, ocrContent);
        }
        // 未登录：不自动保存，等用户点击确认按钮时处理
    }

    /**
     * OCR 完成后上传到云端
     */
    private void uploadToCloudAfterOcr(String ocrImagePath, String ocrContent) {
        String titlePrefix = isPdfOcrMode ? PDF_TEXT_TITLE_PREFIX : "文字提取_";
        String title = titlePrefix + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault()).format(new java.util.Date());

        documentService.createTextExtractWithOcrContentJava(
                ocrImagePath,
                title,
                ocrContent,
                null,
                cloudDoc -> {
                    // 保存成功，更新 documentId
                    documentId = cloudDoc.getId();

                    // 更新图片路径（可能是云端路径）
                    if (!cloudDoc.getPages().isEmpty()) {
                        imagePath = cloudDoc.getPages().get(0).getImagePath();
                        updateImageButtonVisibility();
                    }

                    // 发送广播通知列表刷新
                    sendBroadcast(new Intent("com.example.lumiscan.DOCUMENT_SAVED"));

                    Log.d(TAG, "文字提取文档已保存到云端: " + documentId);
                },
                error -> {
                    Log.e(TAG, "保存到云端失败: " + error.getMessage());
                    // 保存失败不影响用户使用，可以稍后重试
                }
        );
    }

    /**
     * 从本地缓存加载 OCR 结果
     * 优先从本地数据库缓存读取，如果没有缓存才使用本地云端 OCR
     * 不再调用服务端 OCR API，减少后端调用
     */
    private void loadOcrFromCache() {
        if (documentId == null || documentId.isEmpty()) {
            return;
        }

        showLoading();
        etContent.setHint("正在加载...");

        // 在后台线程检查本地缓存
        executor.execute(() -> {
            try {
                // 先从本地数据库查询缓存的 OCR 结果
                String cachedOcrContent = loadCachedOcrContent();

                if (cachedOcrContent != null && !cachedOcrContent.isEmpty()) {
                    // 有缓存，直接使用
                    Log.d(TAG, "使用本地缓存的 OCR 结果");
                    runOnUiThread(() -> {
                        hideLoading();
                        if (isPdfTextExtractResult(null, cachedOcrContent)) {
                            showPdfPages(parsePdfOutputPages(cachedOcrContent));
                            etContent.setHint("轻触文字可编辑");
                        } else {
                            etContent.setText(cachedOcrContent);
                            updateCharCount(cachedOcrContent);
                        }
                    });
                } else {
                    // 没有缓存，使用本地云端 OCR
                    Log.d(TAG, "本地无缓存，使用云端 OCR 识别");
                    runOnUiThread(() -> {
                        etContent.setHint("正在识别文字...");
                        performLocalOcrFallback();
                    });
                }
            } catch (Exception e) {
                Log.e(TAG, "加载 OCR 结果失败: " + e.getMessage(), e);
                runOnUiThread(() -> {
                    // 出错时回退到本地 OCR
                    performLocalOcrFallback();
                });
            }
        });
    }

    /**
     * 从本地缓存加载 OCR 内容
     * 优先级：
     * 1. 对于云端文档：先查 DocumentEntity.ocrContent，再查本地 txt 备份文件
     * 2. 对于本地文档：从 TextExtractEntity 查询 ocrContent
     *
     * @return OCR 内容，如果没有缓存返回 null
     */
    private String loadCachedOcrContent() {
        Log.d(TAG, "loadCachedOcrContent: documentId=" + documentId + ", isCloud=" + isCloudDocument(documentId));
        try {
            if (isCloudDocument(documentId)) {
                // 云端文档，优先从 DocumentEntity 查询
                DocumentEntity doc = kotlinx.coroutines.BuildersKt.runBlocking(
                        kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                        (scope, continuation) -> documentDao.getDocumentById(documentId, continuation)
                );

                Log.d(TAG, "DocumentEntity查询结果: " + (doc != null ? "存在" : "不存在") +
                        ", ocrContent=" + (doc != null && doc.getOcrContent() != null ? doc.getOcrContent().length() + "字符" : "null"));

                if (doc != null && doc.getOcrContent() != null && !doc.getOcrContent().isEmpty()) {
                    Log.d(TAG, "从 DocumentEntity 加载 OCR 缓存");
                    return doc.getOcrContent();
                }

                // DocumentEntity 没有 ocrContent，尝试从本地 txt 备份文件读取
                Log.d(TAG, "DocumentEntity 无 ocrContent，尝试读取本地 txt 备份文件");
                String localFileContent = documentService.loadOcrContentFromLocalFile(documentId);
                if (localFileContent != null && !localFileContent.isEmpty()) {
                    Log.d(TAG, "从本地 txt 备份文件加载 OCR 内容成功，长度: " + localFileContent.length());
                    return localFileContent;
                }
                Log.w(TAG, "本地 txt 备份文件也没有找到 OCR 内容");

                Log.d(TAG, "从云端获取 OCR 内容（formats.text）...");
                String cloudText = kotlinx.coroutines.BuildersKt.runBlocking(
                        kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                        (scope, continuation) -> documentService.getTextExtractResult(documentId, 10, 2000, continuation)
                );
                if (cloudText != null && !cloudText.isEmpty()) {
                    Log.d(TAG, "从云端获取 OCR 内容成功，长度: " + cloudText.length());
                    // 写回本地缓存，便于后续快速访问
                    saveOcrContentToLocal(cloudText);
                    return cloudText;
                }
                Log.w(TAG, "从云端获取 OCR 内容失败或为空");
            } else {
                // 本地文档（UUID 格式），从 TextExtractEntity 查询
                TextExtractRepository repository = TextExtractRepository.Companion.getInstance(this);
                TextExtractEntity textExtract = kotlinx.coroutines.BuildersKt.runBlocking(
                        kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                        (scope, continuation) -> repository.getById(documentId, continuation)
                );
                if (textExtract != null && textExtract.getOcrContent() != null && !textExtract.getOcrContent().isEmpty()) {
                    Log.d(TAG, "从 TextExtractEntity 加载 OCR 缓存");
                    return textExtract.getOcrContent();
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "查询本地缓存失败: " + e.getMessage(), e);
        }
        Log.w(TAG, "未找到任何 OCR 缓存内容");
        return null;
    }

    /**
     * 检查是否为网络相关异常
     */
    private boolean isNetworkException(Exception e) {
        if (e == null) return false;

        String className = e.getClass().getName().toLowerCase();
        String message = e.getMessage() != null ? e.getMessage().toLowerCase() : "";

        return className.contains("socket")
                || className.contains("connect")
                || className.contains("timeout")
                || className.contains("network")
                || className.contains("unknownhost")
                || message.contains("unable to resolve host")
                || message.contains("failed to connect")
                || message.contains("connection refused")
                || message.contains("timeout")
                || message.contains("网络");
    }

    /**
     * OCR 回退方案（使用云端云端OCR）
     * 注意：云端OCR是云端付费服务，会产生费用
     * 只有在没有本地缓存时才调用
     */
    private void performLocalOcrFallback() {
        if (imagePath == null || imagePath.isEmpty()) {
            hideLoading();
            etContent.setHint("无法识别文字");
            Toast.makeText(this, "没有可用的图片进行识别", Toast.LENGTH_SHORT).show();
            return;
        }

        showLoading();
        etContent.setHint("正在识别文字...");

        // 如果是云端URL，先获取签名URL再下载
        if (imagePath.startsWith("http://") || imagePath.startsWith("https://")) {
            Log.d(TAG, "OCR缓存丢失，从云端下载图片重新识别: " + imagePath);
            ossManager.generateSignedUrlJava(
                    imagePath,
                    signedUrl -> {
                        // 成功获取签名URL，下载图片并OCR
                        downloadAndPerformOcr(signedUrl);
                        return kotlin.Unit.INSTANCE;
                    },
                    originalUrl -> {
                        // 签名失败，尝试使用原URL
                        Log.w(TAG, "URL签名失败，尝试使用原URL");
                        downloadAndPerformOcr(originalUrl);
                        return kotlin.Unit.INSTANCE;
                    }
            );
            return;
        }

        // 本地图片，直接进行OCR
        if (!new File(imagePath).exists()) {
            hideLoading();
            etContent.setHint("图片文件不存在");
            Toast.makeText(this, "原始图片已被删除，无法识别", Toast.LENGTH_SHORT).show();
            return;
        }

        performOcrOnBitmap(BitmapFactory.decodeFile(imagePath));
    }

    /**
     * 下载云端图片并进行OCR
     */
    private void downloadAndPerformOcr(String imageUrl) {
        // 检查 executor 是否已关闭
        if (executor.isShutdown()) {
            Log.w(TAG, "Executor 已关闭，跳过下载图片");
            return;
        }

        executor.execute(() -> {
            try {
                Log.d(TAG, "开始下载云端图片: " + imageUrl);
                Bitmap bitmap = downloadImageFromUrl(imageUrl);
                if (bitmap != null) {
                    Log.d(TAG, "云端图片下载成功");

                    // 保存图片到本地缓存（重要：避免下次重复下载）
                    String localPath = saveImageToLocalCache(bitmap);
                    if (localPath != null) {
                        Log.d(TAG, "图片已缓存到本地: " + localPath);
                        // 更新 imagePath 为本地路径
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            imagePath = localPath;
                            updateImageButtonVisibility();
                        });
                    }

                    Log.d(TAG, "开始OCR识别");
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        performOcrOnBitmap(bitmap);
                    });
                } else {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        hideLoading();
                        etContent.setHint("下载图片失败");
                        Toast.makeText(this, "无法从云端下载图片进行识别", Toast.LENGTH_SHORT).show();
                    });
                }
            } catch (Exception e) {
                Log.e(TAG, "下载云端图片失败: " + e.getMessage(), e);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    hideLoading();
                    etContent.setHint("下载图片失败");
                    Toast.makeText(this, "下载图片失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    /**
     * 保存图片到本地缓存
     * 缓存路径: documents/image_cache/{documentId}/image.jpg
     * @return 本地文件路径，失败返回 null
     */
    private String saveImageToLocalCache(Bitmap bitmap) {
        if (bitmap == null || documentId == null || documentId.isEmpty()) {
            return null;
        }

        try {
            File cacheDir = new File(getFilesDir(), "documents/image_cache/" + documentId);
            if (!cacheDir.exists()) {
                cacheDir.mkdirs();
            }

            File imageFile = new File(cacheDir, "image.jpg");
            FileOutputStream fos = new FileOutputStream(imageFile);
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos);
            fos.flush();
            fos.close();

            // 更新数据库中的本地路径
            updatePageLocalPath(imageFile.getAbsolutePath());

            return imageFile.getAbsolutePath();
        } catch (Exception e) {
            Log.e(TAG, "保存图片到本地缓存失败: " + e.getMessage(), e);
            return null;
        }
    }

    /**
     * 更新数据库中页面的本地图片路径
     */
    private void updatePageLocalPath(String localPath) {
        if (documentId == null || documentId.isEmpty()) {
            return;
        }

        // 检查 executor 是否已关闭
        if (executor.isShutdown()) {
            Log.w(TAG, "Executor 已关闭，跳过更新页面路径");
            return;
        }

        executor.execute(() -> {
            try {
                List<PageEntity> pages = kotlinx.coroutines.BuildersKt.runBlocking(
                        kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                        (scope, continuation) -> pageDao.getPagesByDocumentOnce(documentId, continuation)
                );

                if (pages != null && !pages.isEmpty()) {
                    PageEntity firstPage = pages.get(0);
                    // 使用命名参数方式 copy，只更新需要的字段
                    PageEntity updatedPage = new PageEntity(
                            firstPage.getId(),
                            firstPage.getDocumentId(),
                            localPath,  // imagePath 更新为本地路径
                            localPath,  // thumbPath 也更新
                            firstPage.getOrder(),
                            firstPage.getFilterMode(),
                            firstPage.getPolygon(),
                            firstPage.getCloudId(),
                            firstPage.getOssUrl(),  // 保留 ossUrl
                            firstPage.getOssThumbnailUrl(),
                            true,  // isDownloaded = true
                            firstPage.getSyncStatus(),
                            firstPage.isDirty(),
                            firstPage.getCloudUpdatedAt(),
                            firstPage.getOriginalImagePath()  // 保留原图路径
                    );

                    kotlinx.coroutines.BuildersKt.runBlocking(
                            kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                            (scope, continuation) -> pageDao.updatePage(updatedPage, continuation)
                    );
                    Log.d(TAG, "数据库页面本地路径已更新: " + localPath);
                }
            } catch (Exception e) {
                Log.e(TAG, "更新数据库页面路径失败: " + e.getMessage(), e);
            }
        });
    }

    /**
     * 对Bitmap进行OCR识别
     */
    private void performOcrOnBitmap(Bitmap bitmap) {
        if (bitmap == null) {
            hideLoading();
            etContent.setHint("读取图片失败");
            Toast.makeText(this, "无法读取图片进行识别", Toast.LENGTH_SHORT).show();
            return;
        }

        // 检查 executor 是否已关闭
        if (executor.isShutdown()) {
            Log.w(TAG, "Executor 已关闭，跳过 OCR 识别");
            return;
        }

        executor.execute(() -> {
            try {
                // 使用云端 OCR 服务（云端付费服务）
                List<CloudOCRInfo> ocrInfos = null;
                try {
                    ocrInfos = kotlinx.coroutines.BuildersKt.runBlocking(
                            kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                            (scope, continuation) -> cloudOCRService.recognize(bitmap, continuation)
                    );
                } catch (Exception e) {
                    Log.e(TAG, "OCR 识别异常: " + e.getMessage(), e);
                }

                String resultText = ocrInfos != null ? cloudOCRService.extractText(ocrInfos) : null;

                // 安全释放 bitmap
                try {
                    if (!bitmap.isRecycled()) {
                        bitmap.recycle();
                    }
                } catch (Exception ignored) {}

                final String finalResultText = resultText;
                runOnUiThread(() -> {
                    // 检查 Activity 是否还存活
                    if (isFinishing() || isDestroyed()) {
                        Log.w(TAG, "Activity 已销毁，跳过 OCR 结果处理");
                        return;
                    }
                    hideLoading();
                    if (finalResultText != null && !finalResultText.isEmpty()) {
                        etContent.setText(finalResultText);
                        updateCharCount(finalResultText);
                        Toast.makeText(this, "识别完成", Toast.LENGTH_SHORT).show();

                        // 缓存到本地数据库和文件（重要：避免下次重复调用OCR）
                        saveOcrContentToLocal(finalResultText);
                    } else {
                        etContent.setHint("未识别到文字");
                        Toast.makeText(this, "未识别到文字", Toast.LENGTH_SHORT).show();
                    }
                });

            } catch (Exception e) {
                Log.e(TAG, "本地 OCR 失败: " + e.getMessage(), e);

                // 安全释放 bitmap
                if (bitmap != null && !bitmap.isRecycled()) {
                    try {
                        bitmap.recycle();
                    } catch (Exception ignored) {}
                }

                runOnUiThread(() -> {
                    // 检查 Activity 是否还存活
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    hideLoading();
                    etContent.setHint("识别失败");
                    // 提供更友好的错误提示
                    String userMessage = "识别失败";
                    if (e.getMessage() != null && e.getMessage().contains("网络")) {
                        userMessage = "网络连接失败，请检查网络后重试";
                    }
                    Toast.makeText(this, userMessage, Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    /**
     * 从 URL 下载图片
     * @return Bitmap 或 null（如果下载失败）
     */
    private Bitmap downloadImageFromUrl(String imageUrl) {
        InputStream inputStream = null;
        try {
            // 设置超时时间
            java.net.HttpURLConnection connection = (java.net.HttpURLConnection) new URL(imageUrl).openConnection();
            connection.setConnectTimeout(15000); // 15秒连接超时
            connection.setReadTimeout(30000);    // 30秒读取超时
            connection.setRequestMethod("GET");
            connection.connect();

            int responseCode = connection.getResponseCode();
            if (responseCode != java.net.HttpURLConnection.HTTP_OK) {
                Log.e(TAG, "下载图片HTTP错误: " + responseCode);
                return null;
            }

            inputStream = connection.getInputStream();
            return BitmapFactory.decodeStream(inputStream);
        } catch (java.net.SocketTimeoutException e) {
            Log.e(TAG, "下载图片超时: " + e.getMessage());
        } catch (java.net.UnknownHostException e) {
            Log.e(TAG, "无法解析主机: " + e.getMessage());
        } catch (java.io.IOException e) {
            Log.e(TAG, "下载图片IO异常: " + e.getMessage());
        } catch (Exception e) {
            Log.e(TAG, "下载图片失败: " + e.getMessage(), e);
        } finally {
            if (inputStream != null) {
                try {
                    inputStream.close();
                } catch (Exception ignored) {}
            }
        }
        return null;
    }

    /**
     * 保存 OCR 内容到本地数据库和本地文件
     * 本地 txt 文件作为持久化备份，避免重复调用云端 OCR 接口
     */
    private void saveOcrContentToLocal(String content) {
        if (documentId == null || documentId.isEmpty() || content == null) {
            return;
        }

        // 检查 executor 是否已关闭，避免 RejectedExecutionException
        if (executor.isShutdown()) {
            Log.w(TAG, "Executor 已关闭，跳过保存 OCR 内容");
            return;
        }

        executor.execute(() -> {
            try {
                TextExtractRepository repository = TextExtractRepository.Companion.getInstance(this);
                if (isCloudDocument(documentId)) {
                    // 保存到数据库
                    repository.updateCloudDocumentOcrContentSync(documentId, content);
                    // 同时保存到本地 txt 文件（持久化备份）
                    documentService.saveOcrContentToLocalFile(documentId, content);
                    Log.d(TAG, "OCR 内容已保存到数据库和本地文件: " + documentId);
                }
            } catch (Exception e) {
                Log.e(TAG, "保存 OCR 内容到本地失败: " + e.getMessage());
            }
        });
    }

    /**
     * 显示加载动画
     */
    private void showLoading() {
        runOnUiThread(() -> {
            if (loadingContainer != null) {
                loadingContainer.setVisibility(View.VISIBLE);
            }
        });
    }

    /**
     * 隐藏加载动画
     */
    private void hideLoading() {
        runOnUiThread(() -> {
            if (loadingContainer != null) {
                loadingContainer.setVisibility(View.GONE);
            }
        });
    }

    /**
     * 显示 OCR 识别中状态（在内容区域显示，更友好的体验）
     */
    private void showOcrLoading(String hint) {
        runOnUiThread(() -> {
            if (layoutOcrLoading != null) {
                layoutOcrLoading.setVisibility(View.VISIBLE);
            }
            if (tvOcrLoadingHint != null && hint != null) {
                tvOcrLoadingHint.setText(hint);
            }
            if (etContent != null) {
                etContent.setVisibility(View.GONE);
            }
        });
    }

    /**
     * 隐藏 OCR 识别中状态
     */
    private void hideOcrLoading() {
        runOnUiThread(() -> {
            if (layoutOcrLoading != null) {
                layoutOcrLoading.setVisibility(View.GONE);
            }
            if (etContent != null) {
                etContent.setVisibility(View.VISIBLE);
            }
        });
    }

    /**
     * 处理翻译按钮点击
     */
    private void handleTranslate() {
        String textToTranslate;

        if (isSelectMode) {
            // 选字模式：翻译选中的文字
            if (selectableTextLayout == null) {
                Toast.makeText(this, "请先选择要翻译的文字", Toast.LENGTH_SHORT).show();
                return;
            }
            textToTranslate = selectableTextLayout.getSelectedText();
            if (textToTranslate == null || textToTranslate.isEmpty()) {
                Toast.makeText(this, "请先选择要翻译的文字", Toast.LENGTH_SHORT).show();
                return;
            }
        } else {
            // 全文模式：翻译全部文字
            textToTranslate = getCurrentOutputText();
            if (textToTranslate.isEmpty()) {
                Toast.makeText(this, "没有可翻译的内容", Toast.LENGTH_SHORT).show();
                return;
            }
        }

        // 显示加载中弹窗
        TranslationResultDialog dialog = TranslationResultDialog.Companion.newInstanceLoading();
        dialog.show(getSupportFragmentManager(), TranslationResultDialog.TAG);

        // 执行翻译
        performTranslation(textToTranslate, dialog);
    }

    /**
     * 处理返回操作
     * 如果未登录且有内容，显示确认弹窗
     */
    private void handleBackPressed() {
        String text = getCurrentOutputText();
        if (!SessionManager.INSTANCE.isLoggedIn(this) && !text.isEmpty()) {
            // 未登录且有内容，显示确认弹窗
            showUnsavedConfirmDialog();
        } else {
            // 已登录或无内容，直接返回
            finish();
        }
    }

    /**
     * 显示未保存确认弹窗
     */
    private void showUnsavedConfirmDialog() {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_unsaved_confirm, null);
        android.widget.Button btnConfirmBack = dialogView.findViewById(R.id.btn_confirm_back);
        android.widget.Button btnGoLogin = dialogView.findViewById(R.id.btn_go_login);

        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setView(dialogView)
                .setCancelable(true)
                .create();

        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        btnConfirmBack.setOnClickListener(v -> {
            dialog.dismiss();
            // 直接返回
            finish();
        });

        btnGoLogin.setOnClickListener(v -> {
            dialog.dismiss();
            // 显示登录弹窗
            showLoginDialog(() -> {
                // 登录成功后保存文档
                saveDocumentAfterLogin();
            });
        });

        dialog.show();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        handleBackPressed();
    }

    /**
     * 执行翻译
     */
    private void performTranslation(String text, TranslationResultDialog dialog) {
        // 检查 executor 是否已关闭
        if (executor.isShutdown()) {
            Log.w(TAG, "Executor 已关闭，跳过翻译");
            return;
        }

        executor.execute(() -> {
            try {
                // 检测语言方向
                TranslationManager.TranslationDirection direction =
                        translationManager.detectLanguageDirection(text);

                String directionLabel = translationManager.getDirectionLabel(direction);

                // 下载模型（如果需要）
                try {
                    kotlinx.coroutines.BuildersKt.runBlocking(
                            kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                            (scope, continuation) -> translationManager.downloadModel(direction, false, continuation)
                    );
                } catch (Exception e) {
                    Log.d(TAG, "Model already downloaded or download in progress: " + e.getMessage());
                }

                // 执行翻译
                String translatedText = kotlinx.coroutines.BuildersKt.runBlocking(
                        kotlin.coroutines.EmptyCoroutineContext.INSTANCE,
                        (scope, continuation) -> translationManager.translate(text, direction, continuation)
                );

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    dialog.updateResult(text, translatedText, directionLabel);
                });

            } catch (Exception e) {
                Log.e(TAG, "Translation failed: " + e.getMessage(), e);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    String errorMsg = "翻译失败";
                    if (e.getMessage() != null) {
                        if (e.getMessage().contains("model") || e.getMessage().contains("Model")) {
                            errorMsg = "翻译模型未下载，请检查网络后重试";
                        } else if (e.getMessage().contains("network") || e.getMessage().contains("Network")) {
                            errorMsg = "网络连接失败，请检查网络后重试";
                        }
                    }
                    dialog.showError(errorMsg);
                });
            }
        });
    }
}
