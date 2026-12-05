package com.example.lumiscan.ui.dialog

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.example.lumiscan.R
import com.example.lumiscan.domain.model.Folder
import com.example.lumiscan.ui.adapter.MoveToFolderAdapter

/**
 * 移动到文件夹弹窗
 * 使用云端文件夹列表
 */
class MoveToFolderDialog : BottomSheetDialogFragment() {

    private var onFolderSelected: ((Folder) -> Unit)? = null
    private var folders: List<Folder> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.dialog_move_to_folder, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val tvCancel = view.findViewById<TextView>(R.id.tv_cancel)
        val rvFolders = view.findViewById<RecyclerView>(R.id.rv_folders)

        // 取消按钮
        tvCancel.setOnClickListener {
            dismiss()
        }

        // 设置文件夹列表
        val adapter = MoveToFolderAdapter { folder ->
            onFolderSelected?.invoke(folder)
            dismiss()
        }

        rvFolders.layoutManager = LinearLayoutManager(context)
        rvFolders.adapter = adapter

        // 提交文件夹列表
        adapter.submitList(folders)
    }

    fun setOnFolderSelectedListener(listener: (Folder) -> Unit) {
        onFolderSelected = listener
    }

    /**
     * 设置文件夹列表（云端获取的文件夹）
     */
    fun setFolders(folderList: List<Folder>) {
        folders = folderList
    }

    companion object {
        const val TAG = "MoveToFolderDialog"

        fun newInstance(): MoveToFolderDialog {
            return MoveToFolderDialog()
        }
    }
}
