package com.example.lumiscan.analytics.enums

/**
 * 扫描模式枚举
 */
enum class ScanMode(val value: String) {
    DOCUMENT("document"),
    CERTIFICATE("certificate"),
    ID_CARD("id_card"),
    TEXT("text"),
    HANDWRITING_REMOVAL("handwriting_removal"),
    WATERMARK_REMOVAL("watermark_removal"),
    QR("qr")
}

/**
 * 入口来源枚举
 */
enum class EntrySource(val value: String) {
    HOME_GRID("home_grid"),
    HOME_LIST("home_list"),
    HOME_FAB("home_fab"),
    DOC_TAB("doc_tab"),
    DOC_LIST("doc_list"),
    TOOLS_PAGE("tools_page"),
    TOOL_PAGE("tool_page"),
    SHORTCUT("shortcut"),
    DOC_DETAIL("doc_detail"),
    HOME_VIP_CARD("home_vip_card"),
    MY_VIP_CARD("my_vip_card"),
    EXPORT_QUOTA("export_quota"),
    FEATURE_LOCK("feature_lock"),
    BANNER("banner"),
    PUSH("push")
}

/**
 * 导出格式枚举
 */
enum class ExportFormat(val value: String) {
    PDF("pdf"),
    JPG("jpg"),
    PNG("png"),
    WORD("word"),
    EXCEL("excel"),
    TXT("txt")
}

/**
 * 分享渠道枚举
 */
enum class ShareChannel(val value: String) {
    WECHAT("wechat"),
    WECHAT_TIMELINE("wechat_timeline"),
    QQ("qq"),
    EMAIL("email"),
    SAVE_PHOTO("save_photo"),
    COPY_LINK("copy_link"),
    OTHER("other")
}

/**
 * 支付方式枚举
 */
enum class PaymentMethod(val value: String) {
    WECHAT("wechat"),
    ALIPAY("alipay"),
    GOOGLE_PLAY("google_play")
}

/**
 * 套餐类型枚举
 */
enum class PlanType(val value: String) {
    MONTHLY("monthly"),
    QUARTERLY("quarterly"),
    YEARLY("yearly"),
    LIFETIME("lifetime")
}

/**
 * 登录方式枚举
 */
enum class LoginMethod(val value: String) {
    PHONE_PASSWORD("phone_password"),
    SMS_CODE("sms_code"),
    SMS("sms"),
    ONE_CLICK("one_click"),
    APPLE("apple"),
    WECHAT("wechat"),
    GUEST("guest")
}

/**
 * 权限类型枚举
 */
enum class PermissionType(val value: String) {
    CAMERA("camera"),
    PHOTO_LIBRARY("photo_library"),
    NOTIFICATION("notification"),
    STORAGE("storage")
}

/**
 * 付费墙触发原因枚举
 */
enum class TriggerReason(val value: String) {
    MANUAL_CLICK("manual_click"),
    QUOTA_EXCEEDED("quota_exceeded"),
    FEATURE_LOCKED("feature_locked"),
    EXPIRE_REMIND("expire_remind")
}

/**
 * 证件类型枚举
 */
enum class CertType(val value: String) {
    ID_CARD("idcard"),
    DRIVER_LICENSE("driver_license"),
    PASSPORT("passport"),
    BUSINESS_LICENSE("business_license"),
    BANK_CARD("bank_card")
}

/**
 * 证件面枚举
 */
enum class CertSide(val value: String) {
    FRONT("front"),
    BACK("back")
}

/**
 * 文档类型枚举
 */
enum class DocType(val value: String) {
    GENERAL("general"),
    IDCARD("idcard"),
    TEXT("text"),
    WORD("word"),
    PDF("pdf"),
    EXCEL("excel"),
    IMAGE("image")
}

/**
 * 文档来源枚举
 */
enum class DocSource(val value: String) {
    SCAN("scan"),
    ALBUM("album"),
    FILE_IMPORT("file_import")
}

/**
 * 视图类型枚举
 */
enum class ViewType(val value: String) {
    LIST("list"),
    GRID("grid")
}

/**
 * 滤镜类型枚举
 */
enum class FilterType(val value: String) {
    ORIGINAL("original"),
    ENHANCE("enhance"),
    GRAYSCALE("grayscale"),
    HIGH_CONTRAST("high_contrast"),
    AUTO("auto"),
    MAGIC_COLOR("magic_color")
}

/**
 * 配额类型枚举
 */
enum class QuotaType(val value: String) {
    EXPORT("export"),
    CONVERT("convert"),
    OCR("ocr"),
    AI_ENHANCE("ai_enhance"),
    STORAGE("storage")
}
