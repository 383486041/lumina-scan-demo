package com.example.lumiscan.ui.activity;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.example.lumiscan.R;
import com.example.lumiscan.core.manager.OSSManager;

import java.io.File;

public class FullScreenImagePreviewActivity extends AppCompatActivity {

    private static final String TAG = "FullScreenImagePreview";

    public static final String EXTRA_IMAGE_PATH = "image_path";

    private ImageView ivPreview;
    private ProgressBar progressBar;
    private OSSManager ossManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 隐藏 ActionBar
        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }

        // 设置全屏黑色
        setupFullScreenBlack();

        setContentView(R.layout.activity_fullscreen_image_preview);

        ossManager = OSSManager.Companion.getInstance(this);

        String imagePath = getIntent().getStringExtra(EXTRA_IMAGE_PATH);
        if (imagePath == null || imagePath.isEmpty()) {
            Toast.makeText(this, "没有可预览的图片", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        ivPreview = findViewById(R.id.iv_preview);
        progressBar = findViewById(R.id.progress_bar);
        ImageView btnClose = findViewById(R.id.btn_close);

        // 判断是网络URL还是本地路径
        if (isNetworkUrl(imagePath)) {
            // 网络图片使用 Glide 加载
            loadNetworkImage(imagePath);
        } else {
            // 本地图片
            String actualImagePath = getOriginalImagePath(imagePath);
            File imageFile = new File(actualImagePath);
            if (!imageFile.exists()) {
                Toast.makeText(this, "图片文件不存在", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            loadLocalImage(actualImagePath);
        }

        // 点击关闭
        btnClose.setOnClickListener(v -> finish());

        // 点击图片也关闭
        ivPreview.setOnClickListener(v -> finish());
    }

    /**
     * 判断是否为网络 URL
     */
    private boolean isNetworkUrl(String path) {
        return path != null && (path.startsWith("http://") || path.startsWith("https://"));
    }

    /**
     * 加载网络图片
     * 对于私有 OSS URL 先进行签名，然后使用 Glide 加载
     */
    private void loadNetworkImage(String imageUrl) {
        showLoading();

        // 对私有 OSS URL 进行签名
        ossManager.generateSignedUrlJava(
                imageUrl,
                signedUrl -> {
                    // 成功获取签名 URL，使用 Glide 加载
                    loadImageWithGlide(signedUrl);
                    return kotlin.Unit.INSTANCE;
                },
                originalUrl -> {
                    // 签名失败，尝试使用原 URL
                    Log.w(TAG, "URL 签名失败，尝试使用原 URL");
                    loadImageWithGlide(originalUrl);
                    return kotlin.Unit.INSTANCE;
                }
        );
    }

    /**
     * 使用 Glide 加载图片
     */
    private void loadImageWithGlide(String imageUrl) {
        try {
            Glide.with(this)
                    .load(imageUrl)
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .listener(new RequestListener<Drawable>() {
                        @Override
                        public boolean onLoadFailed(@Nullable GlideException e, Object model,
                                                    @NonNull Target<Drawable> target, boolean isFirstResource) {
                            hideLoading();
                            Log.e(TAG, "网络图片加载失败: " + (e != null ? e.getMessage() : "unknown"));
                            runOnUiThread(() -> {
                                Toast.makeText(FullScreenImagePreviewActivity.this,
                                        "网络图片加载失败，请检查网络连接", Toast.LENGTH_SHORT).show();
                            });
                            return false;
                        }

                        @Override
                        public boolean onResourceReady(@NonNull Drawable resource, @NonNull Object model,
                                                       Target<Drawable> target, @NonNull DataSource dataSource,
                                                       boolean isFirstResource) {
                            hideLoading();
                            return false;
                        }
                    })
                    .into(ivPreview);
        } catch (Exception e) {
            hideLoading();
            Log.e(TAG, "加载网络图片异常: " + e.getMessage(), e);
            Toast.makeText(this, "图片加载失败", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * 加载本地图片
     * 使用 Glide 加载，自动处理高分辨率图片的采样，避免 Canvas 绘制超大 Bitmap 导致崩溃
     */
    private void loadLocalImage(String imagePath) {
        try {
            Log.d(TAG, "加载本地图片: " + imagePath);

            // 使用 Glide 加载本地图片，Glide 会自动根据 ImageView 尺寸进行采样
            Glide.with(this)
                    .load(new File(imagePath))
                    .diskCacheStrategy(DiskCacheStrategy.NONE) // 本地文件不需要磁盘缓存
                    .listener(new RequestListener<Drawable>() {
                        @Override
                        public boolean onLoadFailed(@Nullable GlideException e, Object model,
                                                    @NonNull Target<Drawable> target, boolean isFirstResource) {
                            Log.e(TAG, "本地图片加载失败: " + (e != null ? e.getMessage() : "unknown"));
                            Toast.makeText(FullScreenImagePreviewActivity.this,
                                    "图片加载失败", Toast.LENGTH_SHORT).show();
                            return false;
                        }

                        @Override
                        public boolean onResourceReady(@NonNull Drawable resource, @NonNull Object model,
                                                       Target<Drawable> target, @NonNull DataSource dataSource,
                                                       boolean isFirstResource) {
                            Log.d(TAG, "本地图片加载成功");
                            return false;
                        }
                    })
                    .into(ivPreview);

        } catch (Exception e) {
            Log.e(TAG, "加载本地图片失败: " + e.getMessage(), e);
            Toast.makeText(this, "图片加载失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void showLoading() {
        if (progressBar != null) {
            progressBar.setVisibility(View.VISIBLE);
        }
    }

    private void hideLoading() {
        runOnUiThread(() -> {
            if (progressBar != null) {
                progressBar.setVisibility(View.GONE);
            }
        });
    }

    private void setupFullScreenBlack() {
        Window window = getWindow();

        // 全屏沉浸式
        WindowCompat.setDecorFitsSystemWindows(window, false);

        // 状态栏和导航栏透明
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);

        // 隐藏系统栏图标为浅色（因为背景黑色）
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, window.getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(false);
            controller.setAppearanceLightNavigationBars(false);
        }
    }

    private String getOriginalImagePath(String path) {
        if (path == null || path.isEmpty()) {
            return path;
        }

        File file = new File(path);
        String fileName = file.getName();

        // 如果是缩略图，尝试找原图
        if (fileName.equals("thumb.jpg") || fileName.contains("_thumb")) {
            File parentDir = file.getParentFile();
            if (parentDir != null) {
                File originalFile = new File(parentDir, "image.jpg");
                if (originalFile.exists()) {
                    return originalFile.getAbsolutePath();
                }
            }
        }

        return path;
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, R.anim.slide_out_bottom);
    }
}
