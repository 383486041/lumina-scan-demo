package com.example.lumiscan.ui.dialog

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.IdPhotoSpec
import com.example.lumiscan.ui.adapter.IdPhotoSpecExpandableAdapter
import kotlinx.coroutines.launch

/**
 * 规格选择底部弹窗
 */
class SpecSelectorDialog : BottomSheetDialogFragment() {

    companion object {
        const val TAG = "SpecSelectorDialog"

        fun newInstance(): SpecSelectorDialog {
            return SpecSelectorDialog()
        }
    }

    private var onSpecSelectedListener: ((IdPhotoSpec) -> Unit)? = null

    private lateinit var rvSpecs: RecyclerView
    private lateinit var tabCommon: TextView
    private lateinit var tabExam: TextView
    private lateinit var tabVisa: TextView
    private lateinit var tabStudent: TextView

    private lateinit var specAdapter: IdPhotoSpecExpandableAdapter

    private val idPhotoApi by lazy { RetrofitClient.getInstance().idPhotoApi }
    private var allSpecs = listOf<IdPhotoSpec>()
    private var currentCategory = "common"

    fun setOnSpecSelectedListener(listener: (IdPhotoSpec) -> Unit): SpecSelectorDialog {
        onSpecSelectedListener = listener
        return this
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.dialog_spec_selector, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        initViews(view)
        setupRecyclerView()
        setupCategoryTabs()
        loadSpecs()
    }

    private fun initViews(view: View) {
        rvSpecs = view.findViewById(R.id.rv_specs)
        tabCommon = view.findViewById(R.id.tab_common)
        tabExam = view.findViewById(R.id.tab_exam)
        tabVisa = view.findViewById(R.id.tab_visa)
        tabStudent = view.findViewById(R.id.tab_student)
    }

    private fun setupRecyclerView() {
        specAdapter = IdPhotoSpecExpandableAdapter(
            onTakePhotoClick = { spec ->
                onSpecSelectedListener?.invoke(spec)
                dismiss()
            }
        )

        rvSpecs.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = specAdapter
            itemAnimator = null
        }
    }

    private fun setupCategoryTabs() {
        tabCommon.setOnClickListener { selectCategory("common", tabCommon) }
        tabExam.setOnClickListener { selectCategory("exam", tabExam) }
        tabVisa.setOnClickListener { selectCategory("visa", tabVisa) }
        tabStudent.setOnClickListener { selectCategory("student", tabStudent) }
    }

    private fun selectCategory(category: String, selectedTab: TextView) {
        currentCategory = category

        // 重置所有Tab样式
        listOf(tabCommon, tabExam, tabVisa, tabStudent).forEach { tab ->
            tab.setTextColor(resources.getColor(R.color.text_secondary, null))
            tab.setBackgroundResource(R.drawable.bg_gray_rounded)
        }

        // 设置选中Tab样式
        selectedTab.setTextColor(resources.getColor(R.color.blue_primary, null))
        selectedTab.setBackgroundResource(R.drawable.bg_blue_outline_solid_alpha)

        // 过滤并显示规格
        filterSpecsByCategory(category)
    }

    private fun filterSpecsByCategory(category: String) {
        val filteredSpecs = allSpecs.filter { it.category == category }
        specAdapter.submitList(filteredSpecs)
    }

    private fun loadSpecs() {
        lifecycleScope.launch {
            try {
                val response = idPhotoApi.getSpecs()
                if (response.isSuccessful && response.body()?.code == 0) {
                    allSpecs = response.body()?.data?.list ?: emptyList()
                    filterSpecsByCategory(currentCategory)
                } else {
                    loadDefaultSpecs()
                }
            } catch (e: Exception) {
                loadDefaultSpecs()
            }
        }
    }

    private fun loadDefaultSpecs() {
        allSpecs = listOf(
            // 常用规格
            IdPhotoSpec(
                id = 1,
                name = "一寸照",
                category = "common",
                widthMm = 25f,
                heightMm = 35f,
                widthPx = 295,
                heightPx = 413,
                isHot = true
            ),
            IdPhotoSpec(
                id = 2,
                name = "二寸照",
                category = "common",
                widthMm = 35f,
                heightMm = 49f,
                widthPx = 413,
                heightPx = 579,
                isHot = true
            ),
            IdPhotoSpec(
                id = 3,
                name = "小二寸",
                category = "common",
                widthMm = 33f,
                heightMm = 48f,
                widthPx = 390,
                heightPx = 567,
                isHot = false
            ),
            // 考试类
            IdPhotoSpec(
                id = 4,
                name = "国家公务员考试",
                category = "exam",
                widthMm = 25f,
                heightMm = 35f,
                widthPx = 295,
                heightPx = 413,
                isHot = true
            ),
            IdPhotoSpec(
                id = 5,
                name = "教师资格证考试",
                category = "exam",
                widthMm = 33f,
                heightMm = 48f,
                widthPx = 390,
                heightPx = 567,
                isHot = true
            ),
            IdPhotoSpec(
                id = 6,
                name = "英语四六级考试",
                category = "exam",
                widthMm = 33f,
                heightMm = 48f,
                widthPx = 390,
                heightPx = 567,
                isHot = false
            ),
            // 签证类
            IdPhotoSpec(
                id = 7,
                name = "护照",
                category = "visa",
                widthMm = 33f,
                heightMm = 48f,
                widthPx = 390,
                heightPx = 567,
                isHot = false
            ),
            IdPhotoSpec(
                id = 8,
                name = "美国签证",
                category = "visa",
                widthMm = 51f,
                heightMm = 51f,
                widthPx = 600,
                heightPx = 600,
                isHot = false
            ),
            IdPhotoSpec(
                id = 9,
                name = "日本签证",
                category = "visa",
                widthMm = 45f,
                heightMm = 45f,
                widthPx = 531,
                heightPx = 531,
                isHot = false
            ),
            // 学生类
            IdPhotoSpec(
                id = 10,
                name = "学生证",
                category = "student",
                widthMm = 25f,
                heightMm = 35f,
                widthPx = 295,
                heightPx = 413,
                isHot = false
            ),
            IdPhotoSpec(
                id = 11,
                name = "毕业证",
                category = "student",
                widthMm = 33f,
                heightMm = 48f,
                widthPx = 390,
                heightPx = 567,
                isHot = false
            )
        )
        filterSpecsByCategory(currentCategory)
    }
}
