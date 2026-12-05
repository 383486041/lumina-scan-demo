package com.example.lumiscan.analytics

/**
 * 埋点事件ID常量 (精简版 - 69个事件)
 * 命名规范: {模块}.{动作}.{对象}
 */
object EventIds {

    // ========== Scan 扫描模块 (10个) ==========
    /** 开始扫描 */
    const val SCAN_START = "scan_start"
    /** 拍摄照片 */
    const val SCAN_CAPTURE = "scan_capture"
    /** 相册导入 */
    const val SCAN_ALBUM_IMPORT = "scan_album_import"
    /** 文件导入 */
    const val SCAN_FILE_IMPORT = "scan_file_import"
    /** 边缘检测 */
    const val SCAN_EDGE_DETECT = "scan_edge_detect"
    /** 应用滤镜 */
    const val SCAN_FILTER_APPLY = "scan_filter_apply"
    /** 旋转图片 */
    const val SCAN_ROTATE = "scan_rotate"
    /** 扫描完成 */
    const val SCAN_COMPLETE = "scan_complete"
    /** 取消扫描 */
    const val SCAN_CANCEL = "scan_cancel"
    /** 重拍 */
    const val SCAN_RETAKE = "scan_retake"

    // ========== Doc 文档模块 (8个) ==========
    /** 创建文档 */
    const val DOC_CREATE = "doc_create"
    /** 打开文档 */
    const val DOC_OPEN = "doc_open"
    /** 重命名 */
    const val DOC_RENAME = "doc_rename"
    /** 删除文档 */
    const val DOC_DELETE = "doc_delete"
    /** 移动文档 */
    const val DOC_MOVE = "doc_move"
    /** 收藏切换 */
    const val DOC_FAVORITE_TOGGLE = "doc_favorite"
    /** 搜索文档 */
    const val DOC_SEARCH = "doc_search"
    /** 切换视图 */
    const val DOC_VIEW_SWITCH = "doc_view_switch"

    // ========== Export 导出模块 (4个) ==========
    /** 开始导出 */
    const val EXPORT_START = "export_start"
    /** 导出成功 */
    const val EXPORT_SUCCESS = "export_success"
    /** 导出失败 */
    const val EXPORT_FAIL = "export_fail"
    /** 配额超限 */
    const val EXPORT_QUOTA_EXCEEDED = "export_quota_exceeded"

    // ========== Share 分享模块 (3个) ==========
    /** 创建分享 */
    const val SHARE_CREATE = "share_create"
    /** 复制链接 */
    const val SHARE_COPY_LINK = "share_copy_link"
    /** 系统分享 */
    const val SHARE_SYSTEM = "share_system"

    // ========== Convert 格式转换模块 (3个) ==========
    /** 开始转换 */
    const val CONVERT_START = "convert_start"
    /** 转换成功 */
    const val CONVERT_SUCCESS = "convert_success"
    /** 转换失败 */
    const val CONVERT_FAIL = "convert_fail"

    // ========== OCR 模块 (4个) ==========
    /** 开始OCR */
    const val OCR_START = "ocr_start"
    /** OCR成功 */
    const val OCR_SUCCESS = "ocr_success"
    /** OCR失败 */
    const val OCR_FAIL = "ocr_fail"
    /** 复制文字 */
    const val OCR_TEXT_COPY = "ocr_text_copy"

    // ========== AI 增强模块 (3个) ==========
    /** 开始AI增强 */
    const val AI_ENHANCE_START = "ai_enhance_start"
    /** AI增强成功 */
    const val AI_ENHANCE_SUCCESS = "ai_enhance_success"
    /** AI增强失败 */
    const val AI_ENHANCE_FAIL = "ai_enhance_fail"

    // ========== Cert 证件扫描模块 (3个) ==========
    /** 开始证件扫描 */
    const val CERT_SCAN_START = "cert_scan_start"
    /** 拍摄证件面 */
    const val CERT_SIDE_CAPTURE = "cert_side_capture"
    /** 保存证件 */
    const val CERT_SAVE_COMPLETE = "cert_save_complete"

    // ========== Pay 付费模块 (12个) ⭐核心转化 ==========
    /** 查看订阅页 */
    const val PAY_PAYWALL_VIEW = "pay_paywall_view"
    /** 选择套餐 */
    const val PAY_PLAN_SELECT = "pay_plan_select"
    /** 点击支付 */
    const val PAY_PURCHASE_CLICK = "pay_purchase_click"
    /** 开始支付 */
    const val PAY_PURCHASE_START = "pay_purchase_start"
    /** 支付成功 */
    const val PAY_PURCHASE_SUCCESS = "pay_purchase_success"
    /** 支付失败 */
    const val PAY_PURCHASE_FAIL = "pay_purchase_fail"
    /** 取消支付 */
    const val PAY_PURCHASE_CANCEL = "pay_purchase_cancel"
    /** 开始验证收据 */
    const val PAY_RECEIPT_VERIFY_START = "pay_receipt_verify_start"
    /** 验证成功 */
    const val PAY_RECEIPT_VERIFY_SUCCESS = "pay_receipt_verify_success"
    /** 点击恢复购买 */
    const val PAY_RESTORE_CLICK = "pay_restore_click"
    /** 恢复成功 */
    const val PAY_RESTORE_SUCCESS = "pay_restore_success"
    /** VIP到期提醒 */
    const val PAY_VIP_EXPIRE_REMIND = "pay_vip_expire_remind"

    // ========== User 用户模块 (6个) ==========
    /** 用户注册 */
    const val USER_REGISTER = "user_register"
    /** 用户登录 */
    const val USER_LOGIN = "user_login"
    /** 用户登出 */
    const val USER_LOGOUT = "user_logout"
    /** 更新资料 */
    const val USER_PROFILE_UPDATE = "user_profile_update"
    /** 提交反馈 */
    const val USER_FEEDBACK_SUBMIT = "user_feedback_submit"
    /** 授权权限 */
    const val USER_PERMISSION_GRANT = "user_permission_grant"

    // ========== Folder 文件夹模块 (3个) ==========
    /** 创建文件夹 */
    const val FOLDER_CREATE = "folder_create"
    /** 删除文件夹 */
    const val FOLDER_DELETE = "folder_delete"
    /** 打开文件夹 */
    const val FOLDER_OPEN = "folder_open"

    // ========== Page 页面浏览模块 (10个) ==========
    /** 首页浏览 */
    const val PAGE_HOME = "page_home"
    /** 文档页浏览 */
    const val PAGE_DOC = "page_doc"
    /** 工具页浏览 */
    const val PAGE_TOOLS = "page_tools"
    /** 我的页浏览 */
    const val PAGE_MY = "page_my"
    /** 扫描页浏览 */
    const val PAGE_SCAN_CAPTURE = "page_scan_capture"
    /** 编辑页浏览 */
    const val PAGE_SCAN_EDIT = "page_scan_edit"
    /** 文档详情浏览 */
    const val PAGE_DOC_DETAIL = "page_doc_detail"
    /** 订阅页浏览 */
    const val PAGE_PAYWALL = "page_paywall"
    /** 登录页浏览 */
    const val PAGE_LOGIN = "page_login"
    /** 格式转换页浏览 */
    const val PAGE_CONVERT = "page_convert"
}

/**
 * 事件参数Key常量 (精简版 - 37个参数)
 */
object ParamKeys {

    // ========== 通用参数 (6个) ==========
    /** 文档ID */
    const val DOC_ID = "doc_id"
    /** 页数 */
    const val PAGE_COUNT = "page_count"
    /** 耗时(毫秒) */
    const val DURATION_MS = "duration_ms"
    /** 文件大小(字节) */
    const val FILE_SIZE = "file_size"
    /** 错误码 */
    const val ERROR_CODE = "error_code"
    /** 错误信息 */
    const val ERROR_MSG = "error_msg"

    // ========== Scan 扫描参数 (3个) ==========
    /** 扫描模式 */
    const val SCAN_MODE = "scan_mode"
    /** 入口来源 */
    const val ENTRY_SOURCE = "entry_source"
    /** 滤镜类型 */
    const val FILTER_TYPE = "filter_type"

    // ========== Doc 文档参数 (7个) ==========
    /** 文档类型 */
    const val DOC_TYPE = "doc_type"
    /** 来源 */
    const val SOURCE = "source"
    /** 是否批量 */
    const val IS_BATCH = "is_batch"
    /** 视图类型 */
    const val VIEW_TYPE = "view_type"
    /** 是否收藏 */
    const val IS_FAVORITE = "is_favorite"
    /** 搜索关键词 */
    const val KEYWORD = "keyword"
    /** 结果数量 */
    const val RESULT_COUNT = "result_count"

    // ========== Export/Share 参数 (3个) ==========
    /** 导出格式 */
    const val FORMAT = "format"
    /** 分享渠道 */
    const val SHARE_CHANNEL = "share_channel"
    /** 配额类型 */
    const val QUOTA_TYPE = "quota_type"

    // ========== Convert 转换参数 (2个) ==========
    /** 源格式 */
    const val SOURCE_FORMAT = "source_format"
    /** 目标格式 */
    const val TARGET_FORMAT = "target_format"

    // ========== OCR 参数 (1个) ==========
    /** 字符数 */
    const val CHAR_COUNT = "char_count"

    // ========== Cert 证件参数 (2个) ==========
    /** 证件类型 */
    const val CERT_TYPE = "cert_type"
    /** 证件面 */
    const val SIDE = "side"

    // ========== Pay 支付参数 (7个) ==========
    /** 产品ID */
    const val PRODUCT_ID = "product_id"
    /** 套餐类型 */
    const val PLAN_TYPE = "plan_type"
    /** 价格(分) */
    const val PRICE = "price"
    /** 交易ID */
    const val TRANSACTION_ID = "transaction_id"
    /** 触发原因 */
    const val TRIGGER_REASON = "trigger_reason"
    /** 支付方式 */
    const val PAYMENT_METHOD = "payment_method"
    /** 订单ID */
    const val ORDER_ID = "order_id"

    // ========== User 用户参数 (4个) ==========
    /** 登录方式 */
    const val LOGIN_METHOD = "login_method"
    /** 注册方式 */
    const val REGISTER_METHOD = "register_method"
    /** 权限类型 */
    const val PERMISSION_TYPE = "permission_type"
    /** 反馈类型 */
    const val FEEDBACK_TYPE = "feedback_type"

    // ========== Folder 文件夹参数 (2个) ==========
    /** 文件夹ID */
    const val FOLDER_ID = "folder_id"
    /** 文件夹名称 */
    const val FOLDER_NAME = "folder_name"
}
