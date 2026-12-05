package com.example.lumiscan.ui.activity.idphoto

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.dto.IdPhotoClothes
import com.example.lumiscan.data.repository.IdPhotoRepository
import com.example.lumiscan.ui.adapter.IdPhotoClothesAdapter
import kotlinx.coroutines.launch
import java.io.File

/**
 * 效果选择界面
 * 在进入证件照编辑界面前，让用户选择背景颜色、是否去眼镜、是否换装
 */
class IdPhotoClothesSelectActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "ClothesSelect"
    }

    private lateinit var ivPreview: ImageView
    private lateinit var rvClothes: RecyclerView
    private lateinit var btnStart: TextView
    private lateinit var switchRemoveGlasses: SwitchCompat

    // 背景色选择相关
    private lateinit var colorWhite: LinearLayout
    private lateinit var colorBlue: LinearLayout
    private lateinit var colorRed: LinearLayout
    private lateinit var colorGray: LinearLayout
    private lateinit var colorCyan: LinearLayout

    private lateinit var clothesAdapter: IdPhotoClothesAdapter
    private lateinit var repository: IdPhotoRepository

    private var imagePath: String? = null
    private var specJson: String? = null
    private var editAction: String? = null  // 从首页快捷入口传入的操作类型
    private var selectedClothesId: Int = -1  // -1 表示不换装
    private var selectedBgColor: String = "#FFFFFF"  // 默认白色
    private var selectedRetouchLevel: String = "medium"  // 默认中度精修

    private lateinit var seekbarRetouch: SeekBar

    // 颜色映射
    private val colorMap = linkedMapOf(
        "white" to "#FFFFFF",
        "blue" to "#438EDB",
        "red" to "#E74C3C",
        "gray" to "#9AA0A6",
        "cyan" to "#96BCCB"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_id_photo_clothes_select)

        repository = IdPhotoRepository.getInstance(this)

        // 读取 Intent 参数
        imagePath = intent.getStringExtra("IMAGE_PATH")
        specJson = intent.getStringExtra("SPEC_JSON")
        editAction = intent.getStringExtra("EDIT_ACTION")

        if (imagePath.isNullOrEmpty()) {
            Toast.makeText(this, "图片路径无效", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        initViews()
        setupListeners()
        loadPreview()
        loadAllClothes()
    }

    private fun initViews() {
        ivPreview = findViewById(R.id.iv_preview)
        rvClothes = findViewById(R.id.rv_clothes)
        btnStart = findViewById(R.id.btn_start)
        switchRemoveGlasses = findViewById(R.id.switch_remove_glasses)

        // 背景色
        colorWhite = findViewById(R.id.color_white)
        colorBlue = findViewById(R.id.color_blue)
        colorRed = findViewById(R.id.color_red)
        colorGray = findViewById(R.id.color_gray)
        colorCyan = findViewById(R.id.color_cyan)

        // 精修程度
        seekbarRetouch = findViewById(R.id.seekbar_retouch)

        clothesAdapter = IdPhotoClothesAdapter { clothes ->
            selectedClothesId = clothes.id
            clothesAdapter.setSelectedId(clothes.id)
        }

        rvClothes.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvClothes.adapter = clothesAdapter

        // 默认选中"不换装"
        clothesAdapter.setSelectedId(-1)

        // 默认选中白色
        updateBgColorUI("white")
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btn_back).setOnClickListener { finish() }

        btnStart.setOnClickListener { navigateToEdit() }

        colorWhite.setOnClickListener { selectBgColor("white") }
        colorBlue.setOnClickListener { selectBgColor("blue") }
        colorRed.setOnClickListener { selectBgColor("red") }
        colorGray.setOnClickListener { selectBgColor("gray") }
        colorCyan.setOnClickListener { selectBgColor("cyan") }

        val retouchLevels = arrayOf("none", "light", "medium", "heavy")
        seekbarRetouch.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                selectedRetouchLevel = retouchLevels[progress]
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun loadPreview() {
        imagePath?.let { path ->
            Glide.with(this)
                .load(File(path))
                .into(ivPreview)
        }
    }

    private fun selectBgColor(colorKey: String) {
        selectedBgColor = colorMap[colorKey] ?: "#FFFFFF"
        updateBgColorUI(colorKey)
    }

    private fun updateBgColorUI(selectedKey: String) {
        data class ColorViews(val ring: View, val check: ImageView)

        val colorViews = mapOf(
            "white" to ColorViews(
                findViewById(R.id.color_white_ring),
                findViewById(R.id.color_white_check)
            ),
            "blue" to ColorViews(
                findViewById(R.id.color_blue_ring),
                findViewById(R.id.color_blue_check)
            ),
            "red" to ColorViews(
                findViewById(R.id.color_red_ring),
                findViewById(R.id.color_red_check)
            ),
            "gray" to ColorViews(
                findViewById(R.id.color_gray_ring),
                findViewById(R.id.color_gray_check)
            ),
            "cyan" to ColorViews(
                findViewById(R.id.color_cyan_ring),
                findViewById(R.id.color_cyan_check)
            )
        )

        colorViews.forEach { (key, views) ->
            val isSelected = key == selectedKey
            views.ring.visibility = if (isSelected) View.VISIBLE else View.GONE
            views.check.visibility = if (isSelected) View.VISIBLE else View.GONE
        }
    }

    private fun loadAllClothes() {
        lifecycleScope.launch {
            try {
                // 加载所有分类的换装模板
                val result = repository.getClothesList(null)
                result.onSuccess { list ->
                    showClothesList(list)
                }.onFailure { error ->
                    Log.e(TAG, "加载换装列表失败", error)
                    // 即使加载失败也显示"不换装"选项
                    showClothesList(emptyList())
                }
            } catch (e: Exception) {
                Log.e(TAG, "加载换装列表异常", e)
                showClothesList(emptyList())
            }
        }
    }

    private fun showClothesList(list: List<IdPhotoClothes>) {
        // 在列表头部插入"不换装"虚拟项
        val noClothesItem = IdPhotoClothes(
            id = -1,
            name = "不换装",
            category = "",
            templateUrl = ""
        )
        val fullList = listOf(noClothesItem) + list
        clothesAdapter.submitList(fullList)
        clothesAdapter.setSelectedId(selectedClothesId)
    }

    private fun navigateToEdit() {
        val removeGlasses = switchRemoveGlasses.isChecked
        val intent = Intent(this, IdPhotoEditActivity::class.java).apply {
            putExtra("IMAGE_PATH", imagePath)
            specJson?.let { putExtra("SPEC_JSON", it) }
            editAction?.let { putExtra("EDIT_ACTION", it) }
            if (selectedClothesId > 0) {
                putExtra("SELECTED_CLOTHES_ID", selectedClothesId)
            }
            putExtra("BACKGROUND_COLOR", selectedBgColor)
            putExtra("REMOVE_GLASSES", removeGlasses)
            putExtra("RETOUCH_LEVEL", selectedRetouchLevel)
        }
        startActivity(intent)
        finish()
    }
}
