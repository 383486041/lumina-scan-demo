package com.example.lumiscan.ui.activity

import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.data.repository.FolderRepository
import com.example.lumiscan.domain.model.Folder
import com.example.lumiscan.ui.adapter.FolderAdapter
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import com.scwang.smart.refresh.layout.SmartRefreshLayout
import kotlinx.coroutines.launch

/**
 * 文件夹列表管理界面
 * 从云端获取文件夹列表（包含系统文件夹和用户创建的文件夹）
 */
class FolderListActivity : AppCompatActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyView: View
    private lateinit var btnAddFolder: View
    private lateinit var btnDelete: View
    private lateinit var btnRename: View
    private lateinit var tvBack: View
    private lateinit var etSearch: EditText
    
    // 下拉刷新相关
    private lateinit var refreshLayout: SmartRefreshLayout

    private lateinit var folderAdapter: FolderAdapter
    private lateinit var folderRepository: FolderRepository
    private val folders = mutableListOf<Folder>()
    private var currentSearchQuery = ""

    // 用于跟踪当前的加载任务，避免竞态条件
    private var loadFoldersJob: kotlinx.coroutines.Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_folder_list)

        folderRepository = FolderRepository(this)

        initViews()
        setupListeners()
        setupRefreshLayout()
    }

    override fun onResume() {
        super.onResume()
        // 每次返回时刷新文件夹列表
        loadFolders()
    }

    private fun initViews() {
        recyclerView = findViewById(R.id.rv_folders)
        emptyView = findViewById(R.id.empty_view)
        btnAddFolder = findViewById(R.id.btn_add_folder)
        btnDelete = findViewById(R.id.btn_delete)
        btnRename = findViewById(R.id.btn_rename)
        tvBack = findViewById(R.id.tv_back)
        etSearch = findViewById(R.id.et_search)

        // 下拉刷新相关
        refreshLayout = findViewById(R.id.refresh_layout)

        // 设置RecyclerView
        folderAdapter = FolderAdapter(
            onFolderClick = { folder -> openFolder(folder) },
            onFolderLongClick = { folder -> showFolderOptions(folder) },
            onSelectionChanged = { count -> updateBottomBarState(count) }
        )
        recyclerView.layoutManager = androidx.recyclerview.widget.GridLayoutManager(this, 3)
        recyclerView.adapter = folderAdapter

        // 添加间距装饰器
        recyclerView.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(
                outRect: android.graphics.Rect,
                view: View,
                parent: RecyclerView,
                state: RecyclerView.State
            ) {
                val position = parent.getChildAdapterPosition(view)
                val column = position % 3
                val spacing = 20

                outRect.left = spacing - column * spacing / 3
                outRect.right = (column + 1) * spacing / 3
                if (position < 3) {
                    outRect.top = spacing
                }
                outRect.bottom = spacing
            }
        })
        
        // 初始化底部按钮状态
        updateBottomBarState(0)
    }

    private fun updateBottomBarState(selectionCount: Int) {
        // 设置按钮的启用状态和视觉效果（这里简单改变透明度）
        val enableAlpha = 1.0f
        val disableAlpha = 0.3f

        if (selectionCount > 0) {
            btnDelete.alpha = enableAlpha
            btnDelete.isEnabled = true
            
            if (selectionCount == 1) {
                btnRename.alpha = enableAlpha
                btnRename.isEnabled = true
            } else {
                btnRename.alpha = disableAlpha
                btnRename.isEnabled = false
            }
        } else {
            btnDelete.alpha = disableAlpha
            btnDelete.isEnabled = false
            btnRename.alpha = disableAlpha
            btnRename.isEnabled = false
        }
    }

    private fun setupListeners() {
        tvBack.setOnClickListener { 
            if (folderAdapter.isSelectionMode()) {
                folderAdapter.clearSelection()
            } else {
                finish() 
            }
        }

        btnAddFolder.setOnClickListener {
            showCreateFolderDialog()
        }
        
        btnDelete.setOnClickListener {
            val selectedFolders = folderAdapter.getSelectedFolders()
            if (selectedFolders.isNotEmpty()) {
                showBatchDeleteDialog(selectedFolders)
            }
        }

        btnRename.setOnClickListener {
            val selectedFolders = folderAdapter.getSelectedFolders()
            if (selectedFolders.size == 1) {
                showRenameFolderDialog(selectedFolders[0])
            }
        }

        // 搜索框实时筛选
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                currentSearchQuery = s?.toString()?.trim() ?: ""
                filterFolders()
            }
        })
    }
    
    override fun onBackPressed() {
        if (folderAdapter.isSelectionMode()) {
            folderAdapter.clearSelection()
        } else {
            super.onBackPressed()
        }
    }

    /**
     * 根据搜索关键字筛选文件夹
     */
    private fun filterFolders() {
        val filteredList = if (currentSearchQuery.isEmpty()) {
            folders.toList()
        } else {
            folders.filter { folder ->
                folder.name.contains(currentSearchQuery, ignoreCase = true)
            }
        }
        folderAdapter.submitList(filteredList)
        updateEmptyState(filteredList.isEmpty())
    }

    private fun loadFolders(forceRefresh: Boolean = false, isRefresh: Boolean = false) {
        // 取消之前未完成的加载任务，避免竞态条件
        loadFoldersJob?.cancel()

        loadFoldersJob = lifecycleScope.launch {
            try {
                // 从云端获取文件夹列表
                val result = folderRepository.getFolders(forceRefresh)

                result.onSuccess { folderList ->
                    folders.clear()
                    folders.addAll(folderList)
                    // 应用当前搜索筛选
                    filterFolders()
                    android.util.Log.d("FolderList", "加载了 ${folderList.size} 个文件夹")
                }.onFailure { e ->
                    android.util.Log.e("FolderList", "加载文件夹失败: ${e.message}", e)
                    Toast.makeText(this@FolderListActivity, "加载文件夹失败: ${e.message}", Toast.LENGTH_SHORT).show()
                    updateEmptyState()
                }
            } catch (e: Exception) {
                android.util.Log.e("FolderList", "加载文件夹异常", e)
                Toast.makeText(this@FolderListActivity, "加载失败: ${e.message}", Toast.LENGTH_SHORT).show()
                updateEmptyState()
            } finally {
                if (isRefresh) {
                    refreshLayout.finishRefresh()
                }
            }
        }
    }

    /**
     * 配置下拉刷新
     */
    private fun setupRefreshLayout() {
        refreshLayout.setOnRefreshListener {
            loadFolders(forceRefresh = true, isRefresh = true)
        }
        // 确保可以越界回弹 (iOS 风格)
        refreshLayout.setEnableOverScrollBounce(true)
        refreshLayout.setEnableOverScrollDrag(true)
    }

    private fun updateEmptyState(isEmpty: Boolean = folders.isEmpty()) {
        if (isEmpty) {
            emptyView.visibility = View.VISIBLE
            recyclerView.visibility = View.GONE
        } else {
            emptyView.visibility = View.GONE
            recyclerView.visibility = View.VISIBLE
        }
    }

    private fun showCreateFolderDialog() {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_create_folder)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (resources.displayMetrics.widthPixels * 0.85).toInt(),
                WindowManager.LayoutParams.WRAP_CONTENT
            )
        }

        val etFolderName = dialog.findViewById<EditText>(R.id.et_folder_name)
        val btnCancel = dialog.findViewById<TextView>(R.id.btn_cancel)
        val btnConfirm = dialog.findViewById<TextView>(R.id.btn_confirm)

        // 颜色选择相关
        val colorViews = listOf(
            dialog.findViewById<FrameLayout>(R.id.color_gray),
            dialog.findViewById<FrameLayout>(R.id.color_blue),
            dialog.findViewById<FrameLayout>(R.id.color_orange),
            dialog.findViewById<FrameLayout>(R.id.color_green),
            dialog.findViewById<FrameLayout>(R.id.color_purple)
        )
        val checkViews = listOf(
            dialog.findViewById<ImageView>(R.id.check_gray),
            dialog.findViewById<ImageView>(R.id.check_blue),
            dialog.findViewById<ImageView>(R.id.check_orange),
            dialog.findViewById<ImageView>(R.id.check_green),
            dialog.findViewById<ImageView>(R.id.check_purple)
        )

        // 颜色值数组，与云端保持一致
        val colorValues = listOf(
            "#666666",  // 灰
            "#2196F3",  // 蓝
            "#FF6B35",  // 橙
            "#34C759",  // 绿
            "#AF52DE"   // 紫
        )
        var selectedColor = colorValues[0]

        // 设置颜色点击事件
        colorViews.forEachIndexed { index, frameLayout ->
            frameLayout.setOnClickListener {
                // 清除所有选中状态
                checkViews.forEach { it.visibility = View.GONE }
                // 设置当前选中
                checkViews[index].visibility = View.VISIBLE
                selectedColor = colorValues[index]
            }
        }

        // 默认选中第一个颜色
        checkViews[0].visibility = View.VISIBLE

        btnCancel.setOnClickListener {
            dialog.dismiss()
        }

        btnConfirm.setOnClickListener {
            val name = etFolderName.text.toString().trim()
            if (name.isNotEmpty()) {
                dialog.dismiss()
                createFolder(name, selectedColor)
            } else {
                Toast.makeText(this, "文件夹名称不能为空", Toast.LENGTH_SHORT).show()
            }
        }

        dialog.show()
    }

    private fun createFolder(name: String, color: String = "#666666") {
        lifecycleScope.launch {
            try {
                val result = folderRepository.createFolder(name, color = color)

                result.onSuccess { folder ->
                    Toast.makeText(this@FolderListActivity, "文件夹创建成功", Toast.LENGTH_SHORT).show()
                    // 重新加载文件夹列表
                    loadFolders()
                }.onFailure { e ->
                    android.util.Log.e("FolderList", "创建文件夹失败: ${e.message}", e)
                    Toast.makeText(this@FolderListActivity, "创建文件夹失败: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                android.util.Log.e("FolderList", "创建文件夹异常", e)
                Toast.makeText(this@FolderListActivity, "创建文件夹失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openFolder(folder: Folder) {
        val intent = Intent(this, FolderDetailActivity::class.java).apply {
            putExtra(FolderDetailActivity.EXTRA_FOLDER_ID, folder.id)
            putExtra(FolderDetailActivity.EXTRA_FOLDER_NAME, folder.name)
        }
        startActivity(intent)
    }

    private fun showFolderOptions(folder: Folder) {
        // 系统文件夹只能重命名，不能删除
        val isSystemFolder = folder.isSystemFolder
        val options = if (isSystemFolder) {
            arrayOf("重命名")
        } else {
            arrayOf("重命名", "删除")
        }

        AlertDialog.Builder(this)
            .setTitle(folder.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showRenameFolderDialog(folder)
                    1 -> if (!isSystemFolder) showDeleteFolderDialog(folder)
                }
            }
            .show()
    }

    private fun showRenameFolderDialog(folder: Folder) {
        val editText = EditText(this).apply {
            setText(folder.name)
            hint = "请输入新名称"
            setPadding(50, 30, 50, 30)
            selectAll()
        }

        AlertDialog.Builder(this)
            .setTitle("重命名文件夹")
            .setView(editText)
            .setPositiveButton("确定") { _, _ ->
                val newName = editText.text.toString().trim()
                if (newName.isNotEmpty()) {
                    renameFolder(folder, newName)
                    // 重命名后退出选择模式
                    folderAdapter.clearSelection()
                } else {
                    Toast.makeText(this, "文件夹名称不能为空", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showDeleteFolderDialog(folder: Folder) {
        ConfirmDialogs.showDelete(
            context = this,
            message = "确定要删除文件夹“${folder.name}”吗？"
        ) {
            deleteFolder(folder)
        }
    }

    private fun showBatchDeleteDialog(selectedFolders: List<Folder>) {
        val count = selectedFolders.size
        // 过滤系统文件夹
        val deletableFolders = selectedFolders.filter { !it.isSystemFolder }
        val systemFolderCount = count - deletableFolders.size
        
        var message = "确定要删除选中的 $count 个文件夹吗？"
        if (systemFolderCount > 0) {
            message += "\n(其中 $systemFolderCount 个系统文件夹将不会被删除)"
        }

        ConfirmDialogs.showDelete(
            context = this,
            message = message
        ) {
            if (deletableFolders.isNotEmpty()) {
                batchDeleteFolders(deletableFolders)
            } else {
                Toast.makeText(this, "没有可删除的文件夹", Toast.LENGTH_SHORT).show()
                folderAdapter.clearSelection()
            }
        }
    }

    private fun renameFolder(folder: Folder, newName: String) {
        lifecycleScope.launch {
            try {
                val result = folderRepository.renameFolder(folder.id, newName)

                result.onSuccess {
                    Toast.makeText(this@FolderListActivity, "重命名成功", Toast.LENGTH_SHORT).show()
                    // 更新本地列表
                    val index = folders.indexOfFirst { it.id == folder.id }
                    if (index != -1) {
                        folders[index] = folder.copy(name = newName)
                        folderAdapter.submitList(folders.toList())
                    }
                }.onFailure { e ->
                    android.util.Log.e("FolderList", "重命名文件夹失败: ${e.message}", e)
                    Toast.makeText(this@FolderListActivity, "重命名失败: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                android.util.Log.e("FolderList", "重命名文件夹异常", e)
                Toast.makeText(this@FolderListActivity, "重命名失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun deleteFolder(folder: Folder) {
        // 系统预设文件夹不能删除
        if (folder.isSystemFolder) {
            Toast.makeText(this, "系统文件夹不能删除", Toast.LENGTH_SHORT).show()
            return
        }

        lifecycleScope.launch {
            try {
                val result = folderRepository.deleteFolder(folder.id)

                result.onSuccess {
                    Toast.makeText(this@FolderListActivity, "文件夹已删除", Toast.LENGTH_SHORT).show()
                    // 从本地列表删除
                    folders.removeIf { it.id == folder.id }
                    folderAdapter.submitList(folders.toList())
                    updateEmptyState()
                }.onFailure { e ->
                    android.util.Log.e("FolderList", "删除文件夹失败: ${e.message}", e)
                    Toast.makeText(this@FolderListActivity, "删除失败: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                android.util.Log.e("FolderList", "删除文件夹异常", e)
                Toast.makeText(this@FolderListActivity, "删除失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun batchDeleteFolders(foldersToDelete: List<Folder>) {
        lifecycleScope.launch {
            var successCount = 0
            var failCount = 0
            
            // 简单循环删除，实际项目中应使用批量API或并发
            foldersToDelete.forEach { folder ->
                try {
                    val result = folderRepository.deleteFolder(folder.id)
                    if (result.isSuccess) {
                        successCount++
                        folders.removeIf { it.id == folder.id }
                    } else {
                        failCount++
                    }
                } catch (e: Exception) {
                    failCount++
                }
            }
            
            // 更新UI
            folderAdapter.submitList(folders.toList())
            updateEmptyState()
            folderAdapter.clearSelection()
            
            val msg = if (failCount == 0) "成功删除 $successCount 个文件夹" else "成功删除 $successCount 个，失败 $failCount 个"
            Toast.makeText(this@FolderListActivity, msg, Toast.LENGTH_SHORT).show()
        }
    }
}
