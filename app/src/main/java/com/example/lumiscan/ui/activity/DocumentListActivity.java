package com.example.lumiscan.ui.activity;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;

import com.example.lumiscan.core.camera.CameraMode;
import com.example.lumiscan.domain.model.Document;
import com.example.lumiscan.ui.adapter.DocumentAdapter;
import com.example.lumiscan.databinding.ActivityDocumentListBinding;

/**
 * 文档列表页面
 */
public class DocumentListActivity extends AppCompatActivity {

    private ActivityDocumentListBinding binding;
    private DocumentAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityDocumentListBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        setupViews();
        loadDocuments();
    }

    private void setupViews() {
        binding.toolbar.setNavigationOnClickListener(v -> finish());

        adapter = new DocumentAdapter(this::openDocumentDetail);
        binding.recyclerView.setLayoutManager(new GridLayoutManager(this, 2));
        binding.recyclerView.setAdapter(adapter);

        binding.fabScan.setOnClickListener(v -> startScan());
    }

    private void loadDocuments() {
        // TODO: 数据仓储尚未实现，当前暂时展示空状态
        showEmptyState(true);
    }

    private void showEmptyState(boolean show) {
        binding.emptyState.setVisibility(show ? View.VISIBLE : View.GONE);
        binding.recyclerView.setVisibility(show ? View.GONE : View.VISIBLE);
    }

    private void startScan() {
        UnifiedCameraActivity.Companion.start(this, CameraMode.DOCUMENT_SCAN);
    }

    private void openDocumentDetail(Document document) {
        Intent intent = new Intent(this, DocumentDetailActivity.class);
        intent.putExtra("document_id", document.getId());
        startActivity(intent);
    }
}

