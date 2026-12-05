package com.example.lumiscan.ui.word.compose

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.lumiscan.ui.word.viewmodel.WordPaginatedDocumentViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect

enum class WordPageCommand {
    Prev,
    Next
}

/**
 * Word 分页预览页面（只读模式）
 * 支持文本选择复制，但不能编辑
 * @param documentId 文档ID
 * @param onPageChanged 页码变化回调
 * @param pageCommandFlow 外部翻页命令
 * @param showPageIndicator 是否显示内置页码指示器
 * @param viewModel ViewModel
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WordPaginatedPreviewScreen(
    documentId: String,
    onPageChanged: ((currentPage: Int, totalPages: Int) -> Unit)? = null,
    pageCommandFlow: Flow<WordPageCommand>? = null,
    showPageIndicator: Boolean = true,
    viewModel: WordPaginatedDocumentViewModel = viewModel()
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val screenWidthValue = configuration.screenWidthDp

    // 收集状态
    val document by viewModel.document.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()

    // 加载文档
    LaunchedEffect(documentId) {
        viewModel.loadDocument(documentId, forceParse = false)
    }

    // 显示错误消息
    LaunchedEffect(errorMessage) {
        errorMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.clearError()
        }
    }

    val maxPageScale = when {
        screenWidthValue >= 900 -> 0.75f
        screenWidthValue >= 600 -> 0.65f
        else -> 0.50f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF5F5F5))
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
                        onClick = { viewModel.loadDocument(documentId, forceParse = false) },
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
                    initialPage = 0,
                    pageCount = { doc.pages.size }
                )

                pageCommandFlow?.let { commands ->
                    LaunchedEffect(commands, pagerState, doc.pages.size) {
                        commands.collect { command ->
                            val targetPage = when (command) {
                                WordPageCommand.Prev -> pagerState.currentPage - 1
                                WordPageCommand.Next -> pagerState.currentPage + 1
                            }
                            if (targetPage in 0 until doc.pages.size) {
                                pagerState.animateScrollToPage(targetPage)
                            }
                        }
                    }
                }

                // 页码变化通知：进入页面时先回调一次，之后随着 currentPage 变化持续回调
                LaunchedEffect(pagerState, doc.pages.size, onPageChanged) {
                    snapshotFlow { pagerState.currentPage }
                        .collect { pageIndex ->
                            onPageChanged?.invoke(pageIndex + 1, doc.pages.size)
                        }
                }

                Column(
                    modifier = Modifier.fillMaxSize()
                ) {
                    // 页面内容
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        pageSpacing = 8.dp
                    ) { pageIndex ->
                        val page = doc.pages[pageIndex]

                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 4.dp),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            val pageWidth = calculatePageWidthToFit(
                                maxWidth = maxWidth,
                                maxHeight = maxHeight,
                                meta = doc.meta
                            )
                            // 使用只读模式的 PageView，所有编辑回调为空
                            WordPaginatedPageView(
                                document = doc,
                                page = page,
                                pageWidth = pageWidth,
                                maxScale = maxPageScale,
                                activeParagraphBlockId = null,  // 无激活编辑
                                activeCellId = null,  // 无激活编辑
                                onParagraphClick = { },  // 不响应点击编辑
                                onCellClick = { _, _, _ -> },  // 不响应单元格编辑
                                onParagraphTextChange = { },  // 不响应文本变化
                                onCellTextChange = { },  // 不响应文本变化
                                onBackgroundClick = { }  // 不响应背景点击
                            )
                        }
                    }

                    // 页码指示器（底部）
                    if (showPageIndicator && doc.pages.size > 1) {
                        PreviewPageIndicator(
                            currentPage = pagerState.currentPage + 1,
                            totalPages = doc.pages.size,
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(bottom = 16.dp)
                        )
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
 * 预览页码指示器
 */
@Composable
private fun PreviewPageIndicator(
    currentPage: Int,
    totalPages: Int,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color.Black.copy(alpha = 0.6f)
        )
    ) {
        Text(
            text = "$currentPage / $totalPages",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center
        )
    }
}
