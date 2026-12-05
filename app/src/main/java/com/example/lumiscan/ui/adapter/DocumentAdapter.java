package com.example.lumiscan.ui.adapter;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.example.lumiscan.domain.model.Document;
import com.example.lumiscan.domain.model.Page;
import com.example.lumiscan.R;
import com.example.lumiscan.databinding.ItemDocumentBinding;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 文档列表适配器（用于 DocumentListActivity）
 */
public class DocumentAdapter extends ListAdapter<Document, DocumentAdapter.ViewHolder> {

    public interface OnDocumentClickListener {
        void onDocumentClick(@NonNull Document document);
    }

    private static final DiffUtil.ItemCallback<Document> DIFF_CALLBACK = new DiffUtil.ItemCallback<Document>() {
        @Override
        public boolean areItemsTheSame(@NonNull Document oldItem, @NonNull Document newItem) {
            return oldItem.getId().equals(newItem.getId());
        }

        @Override
        public boolean areContentsTheSame(@NonNull Document oldItem, @NonNull Document newItem) {
            return oldItem.equals(newItem);
        }
    };

    private final OnDocumentClickListener onDocumentClickListener;

    public DocumentAdapter(@NonNull OnDocumentClickListener listener) {
        super(DIFF_CALLBACK);
        this.onDocumentClickListener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemDocumentBinding binding = ItemDocumentBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false);
        return new ViewHolder(binding, onDocumentClickListener);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Document document = getItem(position);
        holder.bind(document);
    }

    static class ViewHolder extends RecyclerView.ViewHolder {

        private final ItemDocumentBinding binding;
        private final OnDocumentClickListener listener;
        private final SimpleDateFormat dateFormat = new SimpleDateFormat("MM-dd", Locale.getDefault());

        ViewHolder(@NonNull ItemDocumentBinding binding,
                @NonNull OnDocumentClickListener listener) {
            super(binding.getRoot());
            this.binding = binding;
            this.listener = listener;
        }

        void bind(@NonNull Document document) {
            binding.tvTitle.setText(document.getTitle());

            binding.tvPageCount.setText(document.getPageCount() + "页");

            binding.tvDate.setText(formatDate(document.getUpdatedAt()));

            loadThumbnail(binding.ivThumbnail, document.getPages());

            binding.getRoot().setOnClickListener(v -> listener.onDocumentClick(document));
        }

        private void loadThumbnail(@NonNull ImageView imageView, List<Page> pages) {
            if (pages != null && !pages.isEmpty()) {
                Page firstPage = pages.get(0);
                String thumbPath = firstPage.getThumbPath() != null
                        ? firstPage.getThumbPath()
                        : firstPage.getImagePath();

                Glide.with(imageView.getContext())
                        .load(thumbPath)
                        .placeholder(R.drawable.ic_arrow_right)
                        .error(R.drawable.ic_arrow_right)
                        .centerCrop()
                        .into(imageView);
            } else {
                imageView.setImageResource(R.drawable.ic_arrow_right);
            }
        }

        private String formatDate(long timestamp) {
            long now = System.currentTimeMillis();
            long diff = now - timestamp;

            if (diff < 60 * 1000) {
                return "刚刚";
            } else if (diff < 60 * 60 * 1000) {
                long minutes = diff / (60 * 1000);
                return minutes + "分钟";
            } else if (diff < 24 * 60 * 60 * 1000) {
                return "今天";
            } else if (diff < 2 * 24 * 60 * 60 * 1000) {
                return "昨天";
            } else {
                return dateFormat.format(new Date(timestamp));
            }
        }
    }
}
