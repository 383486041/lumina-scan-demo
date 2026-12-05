package com.example.lumiscan.ui.word.compose

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.lumiscan.ui.word.compose.common.TypographyScaling
import com.example.lumiscan.ui.word.compose.toolbar.AlignmentSheet
import com.example.lumiscan.ui.word.compose.toolbar.EditingFloatingToolbar
import com.example.lumiscan.ui.word.compose.toolbar.EditorToolbar
import com.example.lumiscan.ui.word.compose.toolbar.FontStyleSheet
import com.example.lumiscan.ui.word.model.WordPaginatedParagraph
import com.example.lumiscan.ui.word.viewmodel.WordPaginatedDocumentViewModel

/**
 * Word 分页编辑器主页面
 * @param documentId 文档ID
 * @param documentTitle 文档标题（用于顶部栏显示）
 * @param showTopBar 是否显示顶部导航栏
 * @param viewModel ViewModel
 * @param onExitEditor 退出编辑器回调
 * @param onSaveSuccess 保存成功回调
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WordPaginatedEditorScreen(
    documentId: String,
    documentTitle: String = "Word 编辑",
    forceParse: Boolean = false,
    showTopBar: Boolean = true,
    viewModel: WordPaginatedDocumentViewModel = viewModel(),
    onExitEditor: () -> Unit = {},
    onSaveSuccess: () -> Unit = {}
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val screenWidthValue = configuration.screenWidthDp
    var baselinePageAreaHeight by remember { mutableStateOf<Dp?>(null) }

    // 收集状态
    val document by viewModel.document.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val isSaving by viewModel.isSaving.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val successMessage by viewModel.successMessage.collectAsState()
    val currentPageIndex by viewModel.currentPageIndex.collectAsState()
    val activeParagraphBlockId by viewModel.activeParagraphBlockId.collectAsState()
    val activeCellId by viewModel.activeCellId.collectAsState()
    val hasUnsavedChanges by viewModel.hasUnsavedChanges.collectAsState()

    // 弹窗状态
    var showAlignmentSheet by remember { mutableStateOf(false) }
    var showFontStyleSheet by remember { mutableStateOf(false) }

    // 加载文档
    LaunchedEffect(documentId, forceParse) {
        viewModel.loadDocument(documentId, forceParse)
    }

    // 显示消息
    LaunchedEffect(errorMessage) {
        errorMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.clearError()
        }
    }

    LaunchedEffect(successMessage) {
        successMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            if (it.contains("保存成功")) {
                onSaveSuccess()
            }
            viewModel.clearSuccess()
        }
    }

    val maxPageScale = when {
        screenWidthValue >= 900 -> 0.75f
        screenWidthValue >= 600 -> 0.65f
        else -> 0.50f
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF5F5F5))
    ) {
        // 顶部导航栏
        if (showTopBar) {
            EditorTopBar(
                title = documentTitle,
                isSaving = isSaving,
                hasUnsavedChanges = hasUnsavedChanges,
                onBackClick = onExitEditor,
                onSaveClick = { viewModel.saveDocument(documentId) }
            )
        }

        // 主内容区域
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                isLoading && document == null -> {
                    // 加载中
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(
                            color = Color(0xFF2979FF)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "正在加载文档...",
                            color = Color(0xFF666666)
                        )
                    }
                }

                document == null -> {
                    // 加载失败
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = errorMessage ?: "加载失败",
                            color = Color(0xFFE53935)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = { viewModel.loadDocument(documentId, forceParse) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF2979FF)
                            )
                        ) {
                            Text("重试")
                        }
                    }
                }

                else -> {
                    val doc = document!!
                    val pagerState = rememberPagerState(
                        initialPage = currentPageIndex,
                        pageCount = { doc.pages.size }
                    )

                    // 同步页码
                    LaunchedEffect(pagerState.currentPage) {
                        viewModel.setCurrentPage(pagerState.currentPage)
                    }

                    // 判断是否正在编辑
                    val isEditing = activeParagraphBlockId != null || activeCellId != null

                    // 获取当前编辑段落的样式信息
                    val currentParagraph = activeParagraphBlockId?.let { blockId ->
                        doc.blocks[blockId] as? WordPaginatedParagraph
                    }
                    val firstRunIndex = currentParagraph?.runs?.indexOfFirst { !it.isImage }?.takeIf { it >= 0 } ?: 0
                    val firstRun = currentParagraph?.runs?.getOrNull(firstRunIndex)

                    Column(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        // 页面内容
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(8.dp),
                            pageSpacing = 8.dp
                        ) { pageIndex ->
                            val page = doc.pages[pageIndex]

                            BoxWithConstraints(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!isEditing) {
                                    SideEffect {
                                        baselinePageAreaHeight = maxHeight
                                    }
                                }
                                val pageAreaHeight = baselinePageAreaHeight ?: maxHeight
                                val pageWidth = calculatePageWidthToFit(
                                    maxWidth = maxWidth,
                                    maxHeight = pageAreaHeight,
                                    meta = doc.meta
                                )
                                val pageHeight = TypographyScaling.pageHeight(doc.meta, pageWidth)
                                val topPadding = maxOf((maxHeight - pageHeight) / 2, 0.dp)
                                val scrollState = remember(pageIndex) { androidx.compose.foundation.ScrollState(0) }
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(scrollState),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Spacer(modifier = Modifier.height(topPadding))
                                    WordPaginatedPageView(
                                        document = doc,
                                        page = page,
                                        pageWidth = pageWidth,
                                        maxScale = maxPageScale,
                                        activeParagraphBlockId = activeParagraphBlockId,
                                        activeCellId = activeCellId,
                                        onParagraphClick = { blockId ->
                                            viewModel.startParagraphEdit(blockId)
                                        },
                                        onCellClick = { blockId, rowIndex, cellIndex ->
                                            viewModel.startCellEdit(blockId, rowIndex, cellIndex)
                                        },
                                        onParagraphTextChange = { text ->
                                            viewModel.updateParagraphDraftText(text)
                                        },
                                        onCellTextChange = { text ->
                                            viewModel.updateCellDraftText(text)
                                        },
                                        onBackgroundClick = {
                                            viewModel.endAllEditing()
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(topPadding))
                                }
                            }
                        }

                        // 页码指示器
                        if (doc.pages.size > 1) {
                            PageIndicator(
                                currentPage = pagerState.currentPage,
                                totalPages = doc.pages.size,
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .padding(bottom = 8.dp)
                            )
                        }

                        // 编辑时显示浮动工具栏
                        if (isEditing) {
                            EditingFloatingToolbar(
                                isVisible = true,
                                isBold = firstRun?.bold == true,
                                isItalic = firstRun?.italic == true,
                                isUnderline = firstRun?.underline == true,
                                currentAlignment = currentParagraph?.alignment,
                                onBoldClick = {
                                    activeParagraphBlockId?.let { blockId ->
                                        viewModel.updateRunStyle(blockId, firstRunIndex, bold = !(firstRun?.bold == true))
                                    }
                                },
                                onItalicClick = {
                                    activeParagraphBlockId?.let { blockId ->
                                        viewModel.updateRunStyle(blockId, firstRunIndex, italic = !(firstRun?.italic == true))
                                    }
                                },
                                onUnderlineClick = {
                                    activeParagraphBlockId?.let { blockId ->
                                        viewModel.updateRunStyle(blockId, firstRunIndex, underline = !(firstRun?.underline == true))
                                    }
                                },
                                onAlignmentClick = {
                                    showAlignmentSheet = true
                                },
                                onDoneClick = {
                                    viewModel.endAllEditing()
                                }
                            )
                        } else {
                            // 非编辑状态：显示提示
                            EditorHintBar()
                        }
                    }

                    // 对齐方式弹窗
                    if (showAlignmentSheet) {
                        val currentAlignment = activeParagraphBlockId?.let { blockId ->
                            (doc.blocks[blockId] as? WordPaginatedParagraph)?.alignment
                        }

                        AlignmentSheet(
                            currentAlignment = currentAlignment,
                            onSelect = { alignment ->
                                activeParagraphBlockId?.let { blockId ->
                                    viewModel.updateParagraphAlignment(blockId, alignment)
                                }
                            },
                            onDismiss = { showAlignmentSheet = false }
                        )
                    }

                    // 字体样式弹窗
                    if (showFontStyleSheet) {
                        val paragraph = activeParagraphBlockId?.let { blockId ->
                            doc.blocks[blockId] as? WordPaginatedParagraph
                        }
                        val firstRunStyle = paragraph?.runs?.firstOrNull { !it.isImage }

                        FontStyleSheet(
                            isBold = firstRunStyle?.bold == true,
                            isItalic = firstRunStyle?.italic == true,
                            isUnderline = firstRunStyle?.underline == true,
                            onBoldChange = { bold ->
                                activeParagraphBlockId?.let { blockId ->
                                    viewModel.updateRunStyle(blockId, firstRunIndex, bold = bold)
                                }
                            },
                            onItalicChange = { italic ->
                                activeParagraphBlockId?.let { blockId ->
                                    viewModel.updateRunStyle(blockId, firstRunIndex, italic = italic)
                                }
                            },
                            onUnderlineChange = { underline ->
                                activeParagraphBlockId?.let { blockId ->
                                    viewModel.updateRunStyle(blockId, firstRunIndex, underline = underline)
                                }
                            },
                            onDismiss = { showFontStyleSheet = false }
                        )
                    }
                }
            }

            // 保存中遮罩
            if (isSaving) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.3f)),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White)
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = Color(0xFF2979FF)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("正在保存...")
                        }
                    }
                }
            }
        }
    }
}

private fun calculatePageWidthToFit(
    maxWidth: Dp,
    maxHeight: Dp,
    meta: com.example.lumiscan.ui.word.model.WordPaginatedMeta
): Dp {
    val aspectRatio = meta.effectivePageHeight / meta.effectivePageWidth
    if (aspectRatio <= 0.0) return maxWidth
    val widthByHeight = maxHeight / aspectRatio.toFloat()
    return minOf(maxWidth, widthByHeight)
}

/**
 * 顶部导航栏
 */
@Composable
private fun EditorTopBar(
    title: String,
    isSaving: Boolean,
    hasUnsavedChanges: Boolean,
    onBackClick: () -> Unit,
    onSaveClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shadowElevation = 2.dp,
        color = Color.White
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 返回按钮
            IconButton(onClick = onBackClick) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = Color.Black
                )
            }

            // 标题
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Color.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )

            // 保存按钮
            IconButton(
                onClick = onSaveClick,
                enabled = !isSaving && hasUnsavedChanges
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = Color(0xFF2979FF),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "保存",
                        tint = if (hasUnsavedChanges) Color(0xFF2979FF) else Color(0xFFCCCCCC)
                    )
                }
            }
        }
    }
}

/**
 * 非编辑状态提示栏
 */
@Composable
private fun EditorHintBar() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shadowElevation = 8.dp,
        color = Color.White,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = null,
                tint = Color(0xFF999999),
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "点击文字开始编辑",
                fontSize = 14.sp,
                color = Color(0xFF999999)
            )
        }
    }
}

/**
 * 页码指示器
 */
@Composable
fun PageIndicator(
    currentPage: Int,
    totalPages: Int,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = Color.White.copy(alpha = 0.9f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Text(
            text = "${currentPage + 1} / $totalPages",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            fontSize = 14.sp,
            color = Color(0xFF333333)
        )
    }
}
