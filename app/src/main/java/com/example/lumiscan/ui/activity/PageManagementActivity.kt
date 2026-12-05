package com.example.lumiscan.ui.activity

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.CloudOcrService
import android.graphics.BitmapFactory
import com.example.lumiscan.domain.model.PageUpdateItem
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors

class PageManagementActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PAGES = "extra_pages"
        const val RESULT_PAGES = "result_pages"

        fun createIntent(context: Context, pages: ArrayList<PageUpdateItem>): Intent {
            return Intent(context, PageManagementActivity::class.java).apply {
                putParcelableArrayListExtra(EXTRA_PAGES, pages)
            }
        }
    }

    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: PageAdapter
    private lateinit var tvSelectAll: TextView
    private lateinit var btnDelete: TextView
    private lateinit var btnExtract: TextView
    private lateinit var btnDone: TextView

    private val pages = mutableListOf<PageUpdateItem>()
    // 使用 PageUpdateItem 的引用来跟踪选中状态，避免位置索引在拖拽时错乱
    private val selectedItems = mutableSetOf<PageUpdateItem>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_page_management)

        // Get data
        intent.getParcelableArrayListExtra<PageUpdateItem>(EXTRA_PAGES)?.let {
            pages.addAll(it)
        }

        initViews()
        setupRecyclerView()
        setupListeners()
        updateBottomBarState()
    }

    private fun initViews() {
        recyclerView = findViewById(R.id.recycler_view)
        tvSelectAll = findViewById(R.id.tv_select_all)
        btnDelete = findViewById(R.id.btn_delete)
        btnExtract = findViewById(R.id.btn_extract)
        btnDone = findViewById(R.id.btn_done)

        findViewById<View>(R.id.btn_back).setOnClickListener {
            finish()
        }
    }

    private fun setupRecyclerView() {
        adapter = PageAdapter(pages, selectedItems) { position ->
            if (position != RecyclerView.NO_POSITION && position in pages.indices) {
                toggleSelection(position)
            }
        }
        recyclerView.layoutManager = GridLayoutManager(this, 3)
        recyclerView.adapter = adapter

        // Drag and Drop
        val itemTouchHelper = ItemTouchHelper(object : ItemTouchHelper.Callback() {
            override fun getMovementFlags(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int {
                val dragFlags = ItemTouchHelper.UP or ItemTouchHelper.DOWN or
                        ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
                return makeMovementFlags(dragFlags, 0)
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val fromPos = viewHolder.bindingAdapterPosition
                val toPos = target.bindingAdapterPosition
                if (fromPos == RecyclerView.NO_POSITION || toPos == RecyclerView.NO_POSITION) {
                    return false
                }
                // 只需交换数据，选中状态跟随 item 对象，无需手动更新
                Collections.swap(pages, fromPos, toPos)
                adapter.notifyItemMoved(fromPos, toPos)
                return true
            }

            override fun clearView(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ) {
                super.clearView(recyclerView, viewHolder)
                // Rebind all items after drag ends to update page numbers
                adapter.notifyDataSetChanged()
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                // No swipe to delete
            }
        })
        itemTouchHelper.attachToRecyclerView(recyclerView)
    }

    private fun setupListeners() {
        tvSelectAll.setOnClickListener {
            if (selectedItems.size == pages.size) {
                // Deselect all
                selectedItems.clear()
                tvSelectAll.text = "全选"
            } else {
                // Select all
                selectedItems.clear()
                selectedItems.addAll(pages)
                tvSelectAll.text = "取消全选"
            }
            adapter.notifyDataSetChanged()
            updateBottomBarState()
        }

        btnDelete.setOnClickListener {
            deleteSelected()
        }

        btnExtract.setOnClickListener {
            extractTextFromSelected()
        }

        btnDone.setOnClickListener {
            // Return result
            val resultIntent = Intent().apply {
                putParcelableArrayListExtra(RESULT_PAGES, ArrayList(pages))
            }
            setResult(Activity.RESULT_OK, resultIntent)
            finish()
        }
    }

    private fun toggleSelection(position: Int) {
        val item = pages[position]
        if (selectedItems.contains(item)) {
            selectedItems.remove(item)
        } else {
            selectedItems.add(item)
        }
        adapter.notifyItemChanged(position)
        updateBottomBarState()
    }

    private fun updateBottomBarState() {
        val hasSelection = selectedItems.isNotEmpty()
        btnDelete.isEnabled = hasSelection
        btnDelete.alpha = if (hasSelection) 1.0f else 0.5f

        btnExtract.isEnabled = hasSelection
        btnExtract.alpha = if (hasSelection) 1.0f else 0.5f

        tvSelectAll.text = if (selectedItems.size == pages.size && pages.isNotEmpty()) "取消全选" else "全选"
    }

    private fun deleteSelected() {
        if (selectedItems.isEmpty()) return
        if (selectedItems.size == pages.size) {
            Toast.makeText(this, "至少保留一页", Toast.LENGTH_SHORT).show()
            return
        }

        ConfirmDialogs.showDelete(
            context = this,
            message = "确定要删除选中的 ${selectedItems.size} 页吗？"
        ) {
            pages.removeAll(selectedItems)
            selectedItems.clear()
            val resultIntent = Intent().apply {
                putParcelableArrayListExtra(RESULT_PAGES, ArrayList(pages))
            }
            setResult(Activity.RESULT_OK, resultIntent)
            finish()
        }
    }

    private fun extractTextFromSelected() {
        if (selectedItems.isEmpty()) return

        // 按在 pages 中的顺序收集选中页面的图片路径
        val selectedImages = pages.filter { it in selectedItems }.map { it.imagePath }

        // Show loading
        Toast.makeText(this, "正在提取文字...", Toast.LENGTH_SHORT).show()

        // Use the first image for the result activity reference
        val firstImagePath = selectedImages.firstOrNull()

        // 使用协程处理OCR
        CoroutineScope(Dispatchers.Main).launch {
            try {
                val resultText = withContext(Dispatchers.IO) {
                    val sb = StringBuilder()
                    val ocrService = CloudOcrService.getInstance(this@PageManagementActivity)

                    for (path in selectedImages) {
                        try {
                            val file = File(path)
                            if (!file.exists()) continue

                            val bitmap = BitmapFactory.decodeFile(path) ?: continue

                            // 使用云端OCR服务
                            val ocrInfos = ocrService.recognize(bitmap)
                            val text = ocrService.extractText(ocrInfos)

                            bitmap.recycle()

                            if (text.isNotBlank()) {
                                sb.append(text).append("\n\n")
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }

                    sb.toString().trim()
                }

                if (resultText.isNotEmpty()) {
                    TextSelectionActivity.start(this@PageManagementActivity, resultText, firstImagePath)
                } else {
                    Toast.makeText(this@PageManagementActivity, "未能识别到文字", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                Toast.makeText(this@PageManagementActivity, "文字识别失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Adapter Class
    inner class PageAdapter(
        private val items: List<PageUpdateItem>,
        private val selected: Set<PageUpdateItem>,
        private val onItemClick: (Int) -> Unit
    ) : RecyclerView.Adapter<PageAdapter.PageViewHolder>() {

        inner class PageViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val ivPage: ImageView = view.findViewById(R.id.iv_page)
            val tvPageNumber: TextView = view.findViewById(R.id.tv_page_number)
            val ivCheckbox: ImageView = view.findViewById(R.id.iv_checkbox)
            val ivUnchecked: ImageView = view.findViewById(R.id.iv_checkbox_unchecked)

            init {
                view.setOnClickListener { onItemClick(bindingAdapterPosition) }
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_page_grid, parent, false)
            return PageViewHolder(view)
        }

        override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
            val item = items[position]
            val displayPath = item.thumbPath ?: item.imagePath

            Glide.with(holder.itemView)
                .load(displayPath)
                .centerCrop()
                .into(holder.ivPage)

            holder.tvPageNumber.text = "${position + 1}"

            val isSelected = selected.contains(item)
            holder.ivCheckbox.isVisible = isSelected
            holder.ivUnchecked.isVisible = !isSelected
        }

        override fun getItemCount(): Int = items.size
    }
}
