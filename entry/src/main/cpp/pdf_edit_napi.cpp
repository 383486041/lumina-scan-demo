#include <napi/native_api.h>
#include <hilog/log.h>

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dlfcn.h>
#include <mutex>
#include <string>
#include <vector>

#if defined(HAVE_KTT_PDFIUM)
#include "fpdf_edit.h"
#include "fpdf_save.h"
#include "fpdf_text.h"
#include "fpdfview.h"
#endif

namespace {

constexpr const char *ERROR_PDFIUM_MISSING = "pdfium_missing";
constexpr const char *ERROR_UNSUPPORTED = "unsupported";
constexpr const char *ERROR_LOAD_FAILED = "load_failed";
constexpr const char *ERROR_SAVE_FAILED = "save_failed";
constexpr const char *ERROR_OK = "";
constexpr const char *MESSAGE_PDFIUM_MISSING = "PDFium is not integrated";

#if !defined(HAVE_KTT_PDFIUM)
#define KTT_PDFIUM_DYNAMIC 1

typedef struct fpdf_document_t__ *FPDF_DOCUMENT;
typedef struct fpdf_page_t__ *FPDF_PAGE;
typedef struct fpdf_pageobject_t__ *FPDF_PAGEOBJECT;
typedef struct fpdf_textpage_t__ *FPDF_TEXTPAGE;
typedef struct fpdf_font_t__ *FPDF_FONT;
typedef int FPDF_BOOL;
typedef unsigned long FPDF_DWORD;
typedef unsigned short FPDF_WCHAR;
typedef const FPDF_WCHAR *FPDF_WIDESTRING;
typedef const char *FPDF_STRING;
typedef const char *FPDF_BYTESTRING;

typedef struct {
    unsigned long m_FileLen;
    int (*m_GetBlock)(void *param, unsigned long position, unsigned char *pBuf, unsigned long size);
    void *m_Param;
} FPDF_FILEACCESS;

typedef struct FPDF_FILEWRITE_ {
    int version;
    int (*WriteBlock)(struct FPDF_FILEWRITE_ *pThis, const void *pData, unsigned long size);
} FPDF_FILEWRITE;

#define FPDF_PAGEOBJ_TEXT 1
#define FPDF_NO_INCREMENTAL 2
#define FPDF_FONT_TRUETYPE 2

using FPDF_InitLibrary_Fn = void (*)();
using FPDF_LoadDocument_Fn = FPDF_DOCUMENT (*)(FPDF_STRING filePath, const char *password);
using FPDF_GetPageCount_Fn = int (*)(FPDF_DOCUMENT document);
using FPDF_LoadPage_Fn = FPDF_PAGE (*)(FPDF_DOCUMENT document, int pageIndex);
using FPDF_ClosePage_Fn = void (*)(FPDF_PAGE page);
using FPDF_CloseDocument_Fn = void (*)(FPDF_DOCUMENT document);
using FPDF_GetPageWidthF_Fn = float (*)(FPDF_PAGE page);
using FPDF_GetPageHeightF_Fn = float (*)(FPDF_PAGE page);
using FPDFText_LoadPage_Fn = FPDF_TEXTPAGE (*)(FPDF_PAGE page);
using FPDFText_ClosePage_Fn = void (*)(FPDF_TEXTPAGE textPage);
using FPDFText_CountChars_Fn = int (*)(FPDF_TEXTPAGE textPage);
using FPDFText_GetTextObject_Fn = FPDF_PAGEOBJECT (*)(FPDF_TEXTPAGE textPage, int index);
using FPDFText_GetUnicode_Fn = unsigned int (*)(FPDF_TEXTPAGE textPage, int index);
using FPDFText_GetCharBox_Fn = FPDF_BOOL (*)(FPDF_TEXTPAGE textPage, int index, double *left, double *right,
    double *bottom, double *top);
using FPDFTextObj_GetText_Fn = unsigned long (*)(FPDF_PAGEOBJECT textObject, FPDF_TEXTPAGE textPage,
    FPDF_WCHAR *buffer, unsigned long length);
using FPDFTextObj_GetFontSize_Fn = FPDF_BOOL (*)(FPDF_PAGEOBJECT textObject, float *size);
using FPDFTextObj_GetFont_Fn = FPDF_FONT (*)(FPDF_PAGEOBJECT textObject);
using FPDFTextObj_GetTextRenderMode_Fn = int (*)(FPDF_PAGEOBJECT textObject);
using FPDFTextObj_SetTextRenderMode_Fn = FPDF_BOOL (*)(FPDF_PAGEOBJECT textObject, int renderMode);
using FPDFFont_GetBaseFontName_Fn = size_t (*)(FPDF_FONT font, char *buffer, size_t length);
using FPDFFont_GetFamilyName_Fn = size_t (*)(FPDF_FONT font, char *buffer, size_t length);
using FPDFFont_GetIsEmbedded_Fn = int (*)(FPDF_FONT font);
using FPDFFont_GetFlags_Fn = int (*)(FPDF_FONT font);
using FPDFFont_GetWeight_Fn = int (*)(FPDF_FONT font);
using FPDFFont_GetItalicAngle_Fn = FPDF_BOOL (*)(FPDF_FONT font, int *angle);
using FPDFPage_CountObjects_Fn = int (*)(FPDF_PAGE page);
using FPDFPage_GetObject_Fn = FPDF_PAGEOBJECT (*)(FPDF_PAGE page, int index);
using FPDFPageObj_GetType_Fn = int (*)(FPDF_PAGEOBJECT pageObject);
using FPDFPageObj_GetBounds_Fn = FPDF_BOOL (*)(FPDF_PAGEOBJECT pageObject, float *left, float *bottom,
    float *right, float *top);
using FPDFPageObj_Transform_Fn = void (*)(FPDF_PAGEOBJECT pageObject, double a, double b, double c,
    double d, double e, double f);
using FPDFPageObj_GetFillColor_Fn = FPDF_BOOL (*)(FPDF_PAGEOBJECT pageObject, unsigned int *r, unsigned int *g,
    unsigned int *b, unsigned int *a);
using FPDFPageObj_SetFillColor_Fn = FPDF_BOOL (*)(FPDF_PAGEOBJECT pageObject, unsigned int r, unsigned int g,
    unsigned int b, unsigned int a);
using FPDFPage_RemoveObject_Fn = FPDF_BOOL (*)(FPDF_PAGE page, FPDF_PAGEOBJECT pageObject);
using FPDFPageObj_Destroy_Fn = void (*)(FPDF_PAGEOBJECT pageObject);
using FPDFText_SetText_Fn = FPDF_BOOL (*)(FPDF_PAGEOBJECT textObject, FPDF_WIDESTRING text);
using FPDFText_LoadFont_Fn = FPDF_FONT (*)(FPDF_DOCUMENT document, const uint8_t *data, uint32_t size,
    int fontType, FPDF_BOOL cid);
using FPDFFont_Close_Fn = void (*)(FPDF_FONT font);
using FPDFPageObj_CreateTextObj_Fn = FPDF_PAGEOBJECT (*)(FPDF_DOCUMENT document, FPDF_FONT font, float fontSize);
using FPDFPageObj_NewTextObj_Fn = FPDF_PAGEOBJECT (*)(FPDF_DOCUMENT document, FPDF_BYTESTRING font, float fontSize);
using FPDFPage_GenerateContent_Fn = FPDF_BOOL (*)(FPDF_PAGE page);
using FPDF_SaveAsCopy_Fn = FPDF_BOOL (*)(FPDF_DOCUMENT document, FPDF_FILEWRITE *fileWrite, FPDF_DWORD flags);
using FPDFPageObj_NewImageObj_Fn = FPDF_PAGEOBJECT (*)(FPDF_DOCUMENT document);
using FPDFImageObj_LoadJpegFileInline_Fn = FPDF_BOOL (*)(FPDF_PAGE *pages, int count, FPDF_PAGEOBJECT imageObject,
    FPDF_FILEACCESS *fileAccess);
using FPDFImageObj_SetMatrix_Fn = FPDF_BOOL (*)(FPDF_PAGEOBJECT imageObject, double a, double b, double c,
    double d, double e, double f);
using FPDFPage_InsertObject_Fn = void (*)(FPDF_PAGE page, FPDF_PAGEOBJECT pageObject);

static FPDF_InitLibrary_Fn FPDF_InitLibrary = nullptr;
static FPDF_LoadDocument_Fn FPDF_LoadDocument = nullptr;
static FPDF_GetPageCount_Fn FPDF_GetPageCount = nullptr;
static FPDF_LoadPage_Fn FPDF_LoadPage = nullptr;
static FPDF_ClosePage_Fn FPDF_ClosePage = nullptr;
static FPDF_CloseDocument_Fn FPDF_CloseDocument = nullptr;
static FPDF_GetPageWidthF_Fn FPDF_GetPageWidthF = nullptr;
static FPDF_GetPageHeightF_Fn FPDF_GetPageHeightF = nullptr;
static FPDFText_LoadPage_Fn FPDFText_LoadPage = nullptr;
static FPDFText_ClosePage_Fn FPDFText_ClosePage = nullptr;
static FPDFText_CountChars_Fn FPDFText_CountChars = nullptr;
static FPDFText_GetTextObject_Fn FPDFText_GetTextObject = nullptr;
static FPDFText_GetUnicode_Fn FPDFText_GetUnicode = nullptr;
static FPDFText_GetCharBox_Fn FPDFText_GetCharBox = nullptr;
static FPDFTextObj_GetText_Fn FPDFTextObj_GetText = nullptr;
static FPDFTextObj_GetFontSize_Fn FPDFTextObj_GetFontSize = nullptr;
static FPDFTextObj_GetFont_Fn FPDFTextObj_GetFont = nullptr;
static FPDFTextObj_GetTextRenderMode_Fn FPDFTextObj_GetTextRenderMode = nullptr;
static FPDFTextObj_SetTextRenderMode_Fn FPDFTextObj_SetTextRenderMode = nullptr;
static FPDFFont_GetBaseFontName_Fn FPDFFont_GetBaseFontName = nullptr;
static FPDFFont_GetFamilyName_Fn FPDFFont_GetFamilyName = nullptr;
static FPDFFont_GetIsEmbedded_Fn FPDFFont_GetIsEmbedded = nullptr;
static FPDFFont_GetFlags_Fn FPDFFont_GetFlags = nullptr;
static FPDFFont_GetWeight_Fn FPDFFont_GetWeight = nullptr;
static FPDFFont_GetItalicAngle_Fn FPDFFont_GetItalicAngle = nullptr;
static FPDFPage_CountObjects_Fn FPDFPage_CountObjects = nullptr;
static FPDFPage_GetObject_Fn FPDFPage_GetObject = nullptr;
static FPDFPageObj_GetType_Fn FPDFPageObj_GetType = nullptr;
static FPDFPageObj_GetBounds_Fn FPDFPageObj_GetBounds = nullptr;
static FPDFPageObj_Transform_Fn FPDFPageObj_Transform = nullptr;
static FPDFPageObj_GetFillColor_Fn FPDFPageObj_GetFillColor = nullptr;
static FPDFPageObj_SetFillColor_Fn FPDFPageObj_SetFillColor = nullptr;
static FPDFPage_RemoveObject_Fn FPDFPage_RemoveObject = nullptr;
static FPDFPageObj_Destroy_Fn FPDFPageObj_Destroy = nullptr;
static FPDFText_SetText_Fn FPDFText_SetText = nullptr;
static FPDFText_LoadFont_Fn FPDFText_LoadFont = nullptr;
static FPDFFont_Close_Fn FPDFFont_Close = nullptr;
static FPDFPageObj_CreateTextObj_Fn FPDFPageObj_CreateTextObj = nullptr;
static FPDFPageObj_NewTextObj_Fn FPDFPageObj_NewTextObj = nullptr;
static FPDFPage_GenerateContent_Fn FPDFPage_GenerateContent = nullptr;
static FPDF_SaveAsCopy_Fn FPDF_SaveAsCopy = nullptr;
static FPDFPageObj_NewImageObj_Fn FPDFPageObj_NewImageObj = nullptr;
static FPDFImageObj_LoadJpegFileInline_Fn FPDFImageObj_LoadJpegFileInline = nullptr;
static FPDFImageObj_SetMatrix_Fn FPDFImageObj_SetMatrix = nullptr;
static FPDFPage_InsertObject_Fn FPDFPage_InsertObject = nullptr;

#define HAVE_KTT_PDFIUM 1
#endif

using PdfFontNameGetter = size_t (*)(FPDF_FONT font, char *buffer, size_t length);

std::string g_pdfiumLastError = MESSAGE_PDFIUM_MISSING;

std::string GetStringArg(napi_env env, napi_value value)
{
    size_t length = 0;
    napi_get_value_string_utf8(env, value, nullptr, 0, &length);
    std::vector<char> buffer(length + 1, '\0');
    napi_get_value_string_utf8(env, value, buffer.data(), buffer.size(), &length);
    return std::string(buffer.data(), length);
}

napi_value CreateString(napi_env env, const std::string &text)
{
    napi_value value = nullptr;
    napi_create_string_utf8(env, text.c_str(), text.size(), &value);
    return value;
}

napi_value CreateBool(napi_env env, bool value)
{
    napi_value result = nullptr;
    napi_get_boolean(env, value, &result);
    return result;
}

napi_value CreateInt(napi_env env, int32_t value)
{
    napi_value result = nullptr;
    napi_create_int32(env, value, &result);
    return result;
}

napi_value CreateDouble(napi_env env, double value)
{
    napi_value result = nullptr;
    napi_create_double(env, value, &result);
    return result;
}

void SetString(napi_env env, napi_value object, const char *name, const std::string &value)
{
    napi_set_named_property(env, object, name, CreateString(env, value));
}

void SetBool(napi_env env, napi_value object, const char *name, bool value)
{
    napi_set_named_property(env, object, name, CreateBool(env, value));
}

void SetInt(napi_env env, napi_value object, const char *name, int32_t value)
{
    napi_set_named_property(env, object, name, CreateInt(env, value));
}

void SetDouble(napi_env env, napi_value object, const char *name, double value)
{
    napi_set_named_property(env, object, name, CreateDouble(env, value));
}

napi_value CreateDocumentInfo(napi_env env, bool ok, bool pdfiumEnabled, int32_t pageCount,
    const std::string &path, const std::string &errorCode, const std::string &message)
{
    napi_value object = nullptr;
    napi_create_object(env, &object);
    SetBool(env, object, "ok", ok);
    SetBool(env, object, "pdfiumEnabled", pdfiumEnabled);
    SetInt(env, object, "pageCount", pageCount);
    SetString(env, object, "path", path);
    SetString(env, object, "errorCode", errorCode);
    SetString(env, object, "message", message);
    return object;
}

napi_value CreateApplyResult(napi_env env, bool ok, bool pdfiumEnabled, const std::string &outputPath,
    int32_t changedPages, const std::string &errorCode, const std::string &message)
{
    napi_value object = nullptr;
    napi_create_object(env, &object);
    SetBool(env, object, "ok", ok);
    SetBool(env, object, "pdfiumEnabled", pdfiumEnabled);
    SetInt(env, object, "changedPages", changedPages);
    SetString(env, object, "outputPath", outputPath);
    SetString(env, object, "errorCode", errorCode);
    SetString(env, object, "message", message);
    return object;
}

napi_value CreatePageInfo(napi_env env, bool ok, bool pdfiumEnabled, int32_t pageIndex, double pageWidth,
    double pageHeight, const std::string &errorCode, const std::string &message)
{
    napi_value object = nullptr;
    napi_create_object(env, &object);
    SetBool(env, object, "ok", ok);
    SetBool(env, object, "pdfiumEnabled", pdfiumEnabled);
    SetInt(env, object, "pageIndex", pageIndex);
    SetDouble(env, object, "pageWidth", pageWidth);
    SetDouble(env, object, "pageHeight", pageHeight);
    SetString(env, object, "errorCode", errorCode);
    SetString(env, object, "message", message);
    return object;
}

#if defined(HAVE_KTT_PDFIUM)

struct PdfEditOperation {
    std::string type;
    std::string objectId;
    std::string text;
    std::string imagePath;
    int32_t pageIndex = -1;
    int32_t objectIndex = -1;
    double x = 0.0;
    double y = 0.0;
    double width = 0.0;
    double height = 0.0;
    double pageWidth = 0.0;
    double pageHeight = 0.0;
    double rotation = 0.0;
};

struct JpegFileAccess {
    std::vector<unsigned char> data;
    FPDF_FILEACCESS access;
};

struct PdfFileWriter {
    FPDF_FILEWRITE base;
    FILE *file = nullptr;
};

std::once_flag g_pdfiumInitFlag;
bool g_pdfiumReady = false;

#if defined(KTT_PDFIUM_DYNAMIC)
void *g_pdfiumHandle = nullptr;

template<typename T>
bool LoadPdfiumSymbol(void *handle, const char *name, T &target)
{
    target = reinterpret_cast<T>(dlsym(handle, name));
    if (target == nullptr) {
        g_pdfiumLastError = std::string("PDFium symbol missing: ") + name;
        return false;
    }
    return true;
}

template<typename T>
void LoadOptionalPdfiumSymbol(void *handle, const char *name, T &target)
{
    target = reinterpret_cast<T>(dlsym(handle, name));
}

bool BindPdfiumSymbols(void *handle)
{
    if (!LoadPdfiumSymbol(handle, "FPDF_InitLibrary", FPDF_InitLibrary)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDF_LoadDocument", FPDF_LoadDocument)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDF_GetPageCount", FPDF_GetPageCount)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDF_LoadPage", FPDF_LoadPage)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDF_ClosePage", FPDF_ClosePage)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDF_CloseDocument", FPDF_CloseDocument)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDF_GetPageWidthF", FPDF_GetPageWidthF)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDF_GetPageHeightF", FPDF_GetPageHeightF)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFText_LoadPage", FPDFText_LoadPage)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFText_ClosePage", FPDFText_ClosePage)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFText_CountChars", FPDFText_CountChars)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFText_GetTextObject", FPDFText_GetTextObject)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFText_GetUnicode", FPDFText_GetUnicode)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFText_GetCharBox", FPDFText_GetCharBox)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFPage_CountObjects", FPDFPage_CountObjects)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFPage_GetObject", FPDFPage_GetObject)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFPageObj_GetType", FPDFPageObj_GetType)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFPageObj_GetBounds", FPDFPageObj_GetBounds)) {
        return false;
    }
    LoadOptionalPdfiumSymbol(handle, "FPDFPageObj_Transform", FPDFPageObj_Transform);
    if (!LoadPdfiumSymbol(handle, "FPDFPage_RemoveObject", FPDFPage_RemoveObject)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFPageObj_Destroy", FPDFPageObj_Destroy)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFText_SetText", FPDFText_SetText)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDFPage_GenerateContent", FPDFPage_GenerateContent)) {
        return false;
    }
    if (!LoadPdfiumSymbol(handle, "FPDF_SaveAsCopy", FPDF_SaveAsCopy)) {
        return false;
    }
    LoadOptionalPdfiumSymbol(handle, "FPDFTextObj_GetText", FPDFTextObj_GetText);
    LoadOptionalPdfiumSymbol(handle, "FPDFTextObj_GetFontSize", FPDFTextObj_GetFontSize);
    LoadOptionalPdfiumSymbol(handle, "FPDFTextObj_GetFont", FPDFTextObj_GetFont);
    LoadOptionalPdfiumSymbol(handle, "FPDFTextObj_GetTextRenderMode", FPDFTextObj_GetTextRenderMode);
    LoadOptionalPdfiumSymbol(handle, "FPDFTextObj_SetTextRenderMode", FPDFTextObj_SetTextRenderMode);
    LoadOptionalPdfiumSymbol(handle, "FPDFFont_GetBaseFontName", FPDFFont_GetBaseFontName);
    LoadOptionalPdfiumSymbol(handle, "FPDFFont_GetFamilyName", FPDFFont_GetFamilyName);
    LoadOptionalPdfiumSymbol(handle, "FPDFFont_GetIsEmbedded", FPDFFont_GetIsEmbedded);
    LoadOptionalPdfiumSymbol(handle, "FPDFFont_GetFlags", FPDFFont_GetFlags);
    LoadOptionalPdfiumSymbol(handle, "FPDFFont_GetWeight", FPDFFont_GetWeight);
    LoadOptionalPdfiumSymbol(handle, "FPDFFont_GetItalicAngle", FPDFFont_GetItalicAngle);
    LoadOptionalPdfiumSymbol(handle, "FPDFPageObj_GetFillColor", FPDFPageObj_GetFillColor);
    LoadOptionalPdfiumSymbol(handle, "FPDFPageObj_SetFillColor", FPDFPageObj_SetFillColor);
    LoadOptionalPdfiumSymbol(handle, "FPDFText_LoadFont", FPDFText_LoadFont);
    LoadOptionalPdfiumSymbol(handle, "FPDFFont_Close", FPDFFont_Close);
    LoadOptionalPdfiumSymbol(handle, "FPDFPageObj_CreateTextObj", FPDFPageObj_CreateTextObj);
    LoadOptionalPdfiumSymbol(handle, "FPDFPageObj_NewTextObj", FPDFPageObj_NewTextObj);
    LoadOptionalPdfiumSymbol(handle, "FPDFPageObj_NewImageObj", FPDFPageObj_NewImageObj);
    LoadOptionalPdfiumSymbol(handle, "FPDFImageObj_LoadJpegFileInline", FPDFImageObj_LoadJpegFileInline);
    LoadOptionalPdfiumSymbol(handle, "FPDFImageObj_SetMatrix", FPDFImageObj_SetMatrix);
    LoadOptionalPdfiumSymbol(handle, "FPDFPage_InsertObject", FPDFPage_InsertObject);
    return true;
}

bool LoadPdfiumRuntime()
{
    const char *candidates[] = {
        "libpdfium.so",
        "/system/lib64/libpdfium.so",
        "/vendor/lib64/libpdfium.so"
    };
    for (size_t index = 0; index < sizeof(candidates) / sizeof(candidates[0]); index++) {
        const char *candidate = candidates[index];
        void *handle = dlopen(candidate, RTLD_NOW | RTLD_LOCAL);
        if (handle == nullptr) {
            const char *error = dlerror();
            g_pdfiumLastError = error == nullptr ? std::string("PDFium load failed: ") + candidate :
                std::string("PDFium load failed: ") + candidate + ", " + error;
            continue;
        }
        if (!BindPdfiumSymbols(handle)) {
            dlclose(handle);
            continue;
        }
        g_pdfiumHandle = handle;
        g_pdfiumLastError = "";
        OH_LOG_INFO(LOG_APP, "PDFium runtime loaded: %{public}s", candidate);
        return true;
    }
    OH_LOG_WARN(LOG_APP, "PDFium runtime unavailable: %{public}s", g_pdfiumLastError.c_str());
    return false;
}
#else
bool LoadPdfiumRuntime()
{
    g_pdfiumLastError = "";
    return true;
}
#endif

bool EnsurePdfiumInitialized()
{
    std::call_once(g_pdfiumInitFlag, []() {
        g_pdfiumReady = LoadPdfiumRuntime();
        if (g_pdfiumReady) {
            FPDF_InitLibrary();
        }
    });
    return g_pdfiumReady;
}

bool HasPdfiumImageApi()
{
#if defined(KTT_PDFIUM_DYNAMIC)
    return FPDFPageObj_NewImageObj != nullptr && FPDFImageObj_LoadJpegFileInline != nullptr &&
        FPDFImageObj_SetMatrix != nullptr && FPDFPage_InsertObject != nullptr;
#else
    return true;
#endif
}

bool HasPdfiumTextCreateApi()
{
    return FPDFPage_InsertObject != nullptr && FPDFText_SetText != nullptr &&
        ((FPDFText_LoadFont != nullptr && FPDFPageObj_CreateTextObj != nullptr) ||
        FPDFPageObj_NewTextObj != nullptr);
}

std::string Trim(const std::string &value)
{
    size_t start = 0;
    while (start < value.size() && std::isspace(static_cast<unsigned char>(value[start])) != 0) {
        start++;
    }
    size_t end = value.size();
    while (end > start && std::isspace(static_cast<unsigned char>(value[end - 1])) != 0) {
        end--;
    }
    return value.substr(start, end - start);
}

std::string Utf16CodePointToUtf8(uint32_t codePoint)
{
    std::string out;
    if (codePoint <= 0x7F) {
        out.push_back(static_cast<char>(codePoint));
    } else if (codePoint <= 0x7FF) {
        out.push_back(static_cast<char>(0xC0 | ((codePoint >> 6) & 0x1F)));
        out.push_back(static_cast<char>(0x80 | (codePoint & 0x3F)));
    } else if (codePoint <= 0xFFFF) {
        out.push_back(static_cast<char>(0xE0 | ((codePoint >> 12) & 0x0F)));
        out.push_back(static_cast<char>(0x80 | ((codePoint >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (codePoint & 0x3F)));
    } else {
        out.push_back(static_cast<char>(0xF0 | ((codePoint >> 18) & 0x07)));
        out.push_back(static_cast<char>(0x80 | ((codePoint >> 12) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | ((codePoint >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (codePoint & 0x3F)));
    }
    return out;
}

std::string PdfWideStringToUtf8(const std::vector<FPDF_WCHAR> &buffer)
{
    std::string result;
    for (size_t index = 0; index < buffer.size(); index++) {
        uint32_t current = static_cast<uint32_t>(buffer[index]);
        if (current == 0) {
            break;
        }
        if (current >= 0xD800 && current <= 0xDBFF && index + 1 < buffer.size()) {
            uint32_t next = static_cast<uint32_t>(buffer[index + 1]);
            if (next >= 0xDC00 && next <= 0xDFFF) {
                uint32_t codePoint = 0x10000 + ((current - 0xD800) << 10) + (next - 0xDC00);
                result += Utf16CodePointToUtf8(codePoint);
                index++;
                continue;
            }
        }
        result += Utf16CodePointToUtf8(current);
    }
    return result;
}

bool AppendTextObjectChars(FPDF_TEXTPAGE textPage, FPDF_PAGEOBJECT targetObject, std::string &text,
    float &left, float &bottom, float &right, float &top)
{
    if (textPage == nullptr || targetObject == nullptr) {
        return false;
    }
    int charCount = FPDFText_CountChars(textPage);
    if (charCount <= 0) {
        return false;
    }
    bool hasBounds = false;
    double aggLeft = 0.0;
    double aggRight = 0.0;
    double aggBottom = 0.0;
    double aggTop = 0.0;
    std::string nextText;
    for (int charIndex = 0; charIndex < charCount; charIndex++) {
        FPDF_PAGEOBJECT charObject = FPDFText_GetTextObject(textPage, charIndex);
        if (charObject != targetObject) {
            continue;
        }
        unsigned int unicode = FPDFText_GetUnicode(textPage, charIndex);
        if (unicode == 0) {
            continue;
        }
        nextText += Utf16CodePointToUtf8(unicode);
        double charLeft = 0.0;
        double charRight = 0.0;
        double charBottom = 0.0;
        double charTop = 0.0;
        if (FPDFText_GetCharBox(textPage, charIndex, &charLeft, &charRight, &charBottom, &charTop) == 0) {
            continue;
        }
        if (!hasBounds) {
            aggLeft = charLeft;
            aggRight = charRight;
            aggBottom = charBottom;
            aggTop = charTop;
            hasBounds = true;
        } else {
            aggLeft = std::min(aggLeft, charLeft);
            aggRight = std::max(aggRight, charRight);
            aggBottom = std::min(aggBottom, charBottom);
            aggTop = std::max(aggTop, charTop);
        }
    }
    text = Trim(nextText);
    if (hasBounds) {
        left = static_cast<float>(aggLeft);
        right = static_cast<float>(aggRight);
        bottom = static_cast<float>(aggBottom);
        top = static_cast<float>(aggTop);
    }
    return !text.empty();
}

std::vector<uint16_t> Utf8ToUtf16(const std::string &text)
{
    std::vector<uint16_t> out;
    size_t index = 0;
    while (index < text.size()) {
        unsigned char first = static_cast<unsigned char>(text[index]);
        uint32_t codePoint = 0;
        if ((first & 0x80) == 0) {
            codePoint = first;
            index += 1;
        } else if ((first & 0xE0) == 0xC0 && index + 1 < text.size()) {
            codePoint = ((first & 0x1F) << 6) | (static_cast<unsigned char>(text[index + 1]) & 0x3F);
            index += 2;
        } else if ((first & 0xF0) == 0xE0 && index + 2 < text.size()) {
            codePoint = ((first & 0x0F) << 12) |
                ((static_cast<unsigned char>(text[index + 1]) & 0x3F) << 6) |
                (static_cast<unsigned char>(text[index + 2]) & 0x3F);
            index += 3;
        } else if ((first & 0xF8) == 0xF0 && index + 3 < text.size()) {
            codePoint = ((first & 0x07) << 18) |
                ((static_cast<unsigned char>(text[index + 1]) & 0x3F) << 12) |
                ((static_cast<unsigned char>(text[index + 2]) & 0x3F) << 6) |
                (static_cast<unsigned char>(text[index + 3]) & 0x3F);
            index += 4;
        } else {
            codePoint = 0xFFFD;
            index += 1;
        }

        if (codePoint <= 0xFFFF) {
            out.push_back(static_cast<uint16_t>(codePoint));
        } else {
            codePoint -= 0x10000;
            out.push_back(static_cast<uint16_t>(0xD800 + ((codePoint >> 10) & 0x3FF)));
            out.push_back(static_cast<uint16_t>(0xDC00 + (codePoint & 0x3FF)));
        }
    }
    out.push_back(0);
    return out;
}

std::string UnescapeJsonString(const std::string &value)
{
    std::string out;
    for (size_t index = 0; index < value.size(); index++) {
        char current = value[index];
        if (current != '\\' || index + 1 >= value.size()) {
            out.push_back(current);
            continue;
        }
        char next = value[index + 1];
        index++;
        if (next == '"' || next == '\\' || next == '/') {
            out.push_back(next);
        } else if (next == 'n') {
            out.push_back('\n');
        } else if (next == 'r') {
            out.push_back('\r');
        } else if (next == 't') {
            out.push_back('\t');
        } else if (next == 'u' && index + 4 < value.size()) {
            std::string hex = value.substr(index + 1, 4);
            char *end = nullptr;
            uint32_t codePoint = static_cast<uint32_t>(std::strtoul(hex.c_str(), &end, 16));
            if (end != nullptr && *end == '\0') {
                out += Utf16CodePointToUtf8(codePoint);
                index += 4;
            }
        }
    }
    return out;
}

std::string ExtractJsonStringField(const std::string &object, const std::string &key)
{
    std::string marker = "\"" + key + "\"";
    size_t keyPos = object.find(marker);
    if (keyPos == std::string::npos) {
        return "";
    }
    size_t colon = object.find(':', keyPos + marker.size());
    if (colon == std::string::npos) {
        return "";
    }
    size_t quote = object.find('"', colon + 1);
    if (quote == std::string::npos) {
        return "";
    }
    std::string raw;
    bool escaped = false;
    for (size_t index = quote + 1; index < object.size(); index++) {
        char current = object[index];
        if (escaped) {
            raw.push_back('\\');
            raw.push_back(current);
            escaped = false;
            continue;
        }
        if (current == '\\') {
            escaped = true;
            continue;
        }
        if (current == '"') {
            return UnescapeJsonString(raw);
        }
        raw.push_back(current);
    }
    return "";
}

double ExtractJsonNumberField(const std::string &object, const std::string &key)
{
    std::string marker = "\"" + key + "\"";
    size_t keyPos = object.find(marker);
    if (keyPos == std::string::npos) {
        return 0.0;
    }
    size_t colon = object.find(':', keyPos + marker.size());
    if (colon == std::string::npos) {
        return 0.0;
    }
    size_t start = colon + 1;
    while (start < object.size() && std::isspace(static_cast<unsigned char>(object[start])) != 0) {
        start++;
    }
    size_t end = start;
    while (end < object.size()) {
        char current = object[end];
        if ((current >= '0' && current <= '9') || current == '-' || current == '+' || current == '.' ||
            current == 'e' || current == 'E') {
            end++;
            continue;
        }
        break;
    }
    return std::strtod(object.substr(start, end - start).c_str(), nullptr);
}

int32_t ResolveObjectIndex(const std::string &objectId)
{
    size_t last = objectId.find_last_of('_');
    if (last == std::string::npos || last + 1 >= objectId.size()) {
        return -1;
    }
    return static_cast<int32_t>(std::strtol(objectId.substr(last + 1).c_str(), nullptr, 10));
}

std::vector<std::string> SplitJsonObjects(const std::string &json)
{
    std::vector<std::string> result;
    int depth = 0;
    bool inString = false;
    bool escaped = false;
    size_t objectStart = std::string::npos;
    for (size_t index = 0; index < json.size(); index++) {
        char current = json[index];
        if (inString) {
            if (escaped) {
                escaped = false;
            } else if (current == '\\') {
                escaped = true;
            } else if (current == '"') {
                inString = false;
            }
            continue;
        }
        if (current == '"') {
            inString = true;
            continue;
        }
        if (current == '{') {
            if (depth == 0) {
                objectStart = index;
            }
            depth++;
        } else if (current == '}') {
            depth--;
            if (depth == 0 && objectStart != std::string::npos) {
                result.push_back(json.substr(objectStart, index - objectStart + 1));
                objectStart = std::string::npos;
            }
        }
    }
    return result;
}

std::vector<PdfEditOperation> ParseOperations(const std::string &json)
{
    std::vector<PdfEditOperation> operations;
    std::vector<std::string> objects = SplitJsonObjects(json);
    for (size_t index = 0; index < objects.size(); index++) {
        const std::string &object = objects[index];
        PdfEditOperation operation;
        operation.type = ExtractJsonStringField(object, "type");
        operation.objectId = ExtractJsonStringField(object, "objectId");
        operation.text = ExtractJsonStringField(object, "text");
        operation.imagePath = ExtractJsonStringField(object, "imagePath");
        operation.pageIndex = static_cast<int32_t>(ExtractJsonNumberField(object, "pageIndex"));
        operation.x = ExtractJsonNumberField(object, "x");
        operation.y = ExtractJsonNumberField(object, "y");
        operation.width = ExtractJsonNumberField(object, "width");
        operation.height = ExtractJsonNumberField(object, "height");
        operation.pageWidth = ExtractJsonNumberField(object, "pageWidth");
        operation.pageHeight = ExtractJsonNumberField(object, "pageHeight");
        operation.rotation = ExtractJsonNumberField(object, "rotation");
        operation.objectIndex = ResolveObjectIndex(operation.objectId);
        if (!operation.type.empty() && operation.pageIndex >= 0) {
            operations.push_back(operation);
        }
    }
    return operations;
}

std::vector<unsigned char> ReadFileBytes(const std::string &path)
{
    FILE *file = std::fopen(path.c_str(), "rb");
    if (file == nullptr) {
        return {};
    }
    std::fseek(file, 0, SEEK_END);
    long size = std::ftell(file);
    std::fseek(file, 0, SEEK_SET);
    if (size <= 0) {
        std::fclose(file);
        return {};
    }
    std::vector<unsigned char> data(static_cast<size_t>(size));
    size_t readSize = std::fread(data.data(), 1, data.size(), file);
    std::fclose(file);
    if (readSize != data.size()) {
        return {};
    }
    return data;
}

std::vector<unsigned char> ReadFirstAvailableFontBytes(std::string &fontPath)
{
    const char *candidates[] = {
        "/system/fonts/NotoSerifCJK-Regular.ttc",
        "/system/fonts/HarmonyOS_Sans_SC.ttf",
        "/system/fonts/NotoSansCJK-Regular.ttc",
        "/system/fonts/HarmonyOS_Sans.ttf",
        "/system/fonts/HYQiHeiL3.ttf"
    };
    for (size_t index = 0; index < sizeof(candidates) / sizeof(candidates[0]); index++) {
        std::vector<unsigned char> data = ReadFileBytes(candidates[index]);
        if (!data.empty()) {
            fontPath = candidates[index];
            return data;
        }
    }
    fontPath = "";
    return {};
}

int GetBlockCallback(void *param, unsigned long position, unsigned char *buffer, unsigned long size)
{
    JpegFileAccess *access = static_cast<JpegFileAccess *>(param);
    if (access == nullptr || position + size > access->data.size()) {
        return 0;
    }
    std::memcpy(buffer, access->data.data() + position, size);
    return 1;
}

int WriteBlockCallback(FPDF_FILEWRITE *self, const void *data, unsigned long size)
{
    PdfFileWriter *writer = reinterpret_cast<PdfFileWriter *>(self);
    if (writer == nullptr || writer->file == nullptr || data == nullptr) {
        return 0;
    }
    return std::fwrite(data, 1, size, writer->file) == size ? 1 : 0;
}

bool SaveDocument(FPDF_DOCUMENT document, const std::string &outputPath)
{
    FILE *file = std::fopen(outputPath.c_str(), "wb");
    if (file == nullptr) {
        return false;
    }
    PdfFileWriter writer;
    writer.base.version = 1;
    writer.base.WriteBlock = WriteBlockCallback;
    writer.file = file;
    FPDF_BOOL ok = FPDF_SaveAsCopy(document, &writer.base, FPDF_NO_INCREMENTAL);
    std::fclose(file);
    return ok != 0;
}

FPDF_PAGEOBJECT GetTextObjectByIndex(FPDF_PAGE page, int32_t objectIndex)
{
    if (page == nullptr || objectIndex < 0 || objectIndex >= FPDFPage_CountObjects(page)) {
        return nullptr;
    }
    FPDF_PAGEOBJECT object = FPDFPage_GetObject(page, objectIndex);
    if (object == nullptr || FPDFPageObj_GetType(object) != FPDF_PAGEOBJ_TEXT) {
        return nullptr;
    }
    return object;
}

bool ApplyDeleteText(FPDF_PAGE page, const PdfEditOperation &operation)
{
    FPDF_PAGEOBJECT object = GetTextObjectByIndex(page, operation.objectIndex);
    if (object == nullptr) {
        return false;
    }
    if (FPDFPage_RemoveObject(page, object) == 0) {
        return false;
    }
    FPDFPageObj_Destroy(object);
    return true;
}

bool IsValidTextBounds(float left, float bottom, float right, float top)
{
    return std::isfinite(left) && std::isfinite(bottom) && std::isfinite(right) && std::isfinite(top) &&
        right > left && top > bottom;
}

void ResolveReplaceTargetBounds(FPDF_PAGE page, const PdfEditOperation &operation, float fallbackLeft,
    float fallbackBottom, float fallbackRight, float fallbackTop, float &targetLeft, float &targetBottom,
    float &targetRight, float &targetTop)
{
    targetLeft = fallbackLeft;
    targetBottom = fallbackBottom;
    targetRight = fallbackRight;
    targetTop = fallbackTop;
    float pageHeight = FPDF_GetPageHeightF(page);
    if (pageHeight <= 0 || operation.width <= 0 || operation.height <= 0) {
        return;
    }
    float nextLeft = static_cast<float>(operation.x);
    float nextTop = static_cast<float>(pageHeight - operation.y);
    float nextRight = static_cast<float>(operation.x + operation.width);
    float nextBottom = static_cast<float>(pageHeight - operation.y - operation.height);
    if (!IsValidTextBounds(nextLeft, nextBottom, nextRight, nextTop)) {
        return;
    }
    targetLeft = nextLeft;
    targetBottom = nextBottom;
    targetRight = nextRight;
    targetTop = nextTop;
}

void FitReplacedTextToOriginalBox(FPDF_PAGEOBJECT object, float targetLeft, float targetBottom,
    float targetRight, float targetTop)
{
    if (object == nullptr || FPDFPageObj_Transform == nullptr ||
        !IsValidTextBounds(targetLeft, targetBottom, targetRight, targetTop)) {
        return;
    }
    float newLeft = 0.0f;
    float newBottom = 0.0f;
    float newRight = 0.0f;
    float newTop = 0.0f;
    if (FPDFPageObj_GetBounds(object, &newLeft, &newBottom, &newRight, &newTop) == 0 ||
        !IsValidTextBounds(newLeft, newBottom, newRight, newTop)) {
        return;
    }

    double targetWidth = static_cast<double>(targetRight - targetLeft);
    double targetHeight = static_cast<double>(targetTop - targetBottom);
    double newWidth = static_cast<double>(newRight - newLeft);
    double newHeight = static_cast<double>(newTop - newBottom);
    if (targetWidth <= 0.01 || targetHeight <= 0.01 || newWidth <= 0.01 || newHeight <= 0.01) {
        return;
    }

    // 直接替换 PDF 文本时，PDFium 会保留原对象字体和基线，但新文字宽高可能溢出表格。
    // 这里只做“缩小适配”，不主动放大，避免替换后破坏原版式。
    double scaleX = 1.0;
    double scaleY = 1.0;
    if (newWidth > targetWidth * 0.96) {
        scaleX = (targetWidth * 0.94) / newWidth;
    }
    if (newHeight > targetHeight * 1.04) {
        scaleY = (targetHeight * 0.92) / newHeight;
    }
    scaleX = std::max(0.20, std::min(1.0, scaleX));
    scaleY = std::max(0.55, std::min(1.0, scaleY));

    double scaledWidth = newWidth * scaleX;
    double scaledHeight = newHeight * scaleY;
    double desiredLeft = static_cast<double>(targetLeft);
    double desiredBottom = static_cast<double>(targetBottom);
    if (scaledHeight < targetHeight) {
        desiredBottom += (targetHeight - scaledHeight) * 0.45;
    }

    double translateX = desiredLeft - static_cast<double>(newLeft) * scaleX;
    double translateY = desiredBottom - static_cast<double>(newBottom) * scaleY;
    OH_LOG_WARN(LOG_APP,
        "[PdfEditNative][text-fit] target100=%{public}d,%{public}d,%{public}d,%{public}d before100=%{public}d,%{public}d,%{public}d,%{public}d scale1000=%{public}d,%{public}d move100=%{public}d,%{public}d",
        static_cast<int>(std::round(targetLeft * 100.0f)), static_cast<int>(std::round(targetBottom * 100.0f)),
        static_cast<int>(std::round(targetRight * 100.0f)), static_cast<int>(std::round(targetTop * 100.0f)),
        static_cast<int>(std::round(newLeft * 100.0f)), static_cast<int>(std::round(newBottom * 100.0f)),
        static_cast<int>(std::round(newRight * 100.0f)), static_cast<int>(std::round(newTop * 100.0f)),
        static_cast<int>(std::round(scaleX * 1000.0)), static_cast<int>(std::round(scaleY * 1000.0)),
        static_cast<int>(std::round(translateX * 100.0)), static_cast<int>(std::round(translateY * 100.0)));
    OH_LOG_INFO(LOG_APP,
        "[PdfEditNative][文字拟合] target=%{public}.2f,%{public}.2f,%{public}.2f,%{public}.2f before=%{public}.2f,%{public}.2f,%{public}.2f,%{public}.2f scale=%{public}.3f,%{public}.3f move=%{public}.2f,%{public}.2f",
        targetLeft, targetBottom, targetRight, targetTop, newLeft, newBottom, newRight, newTop, scaleX, scaleY,
        translateX, translateY);
    FPDFPageObj_Transform(object, scaleX, 0.0, 0.0, scaleY, translateX, translateY);
    float fittedLeft = 0.0f;
    float fittedBottom = 0.0f;
    float fittedRight = 0.0f;
    float fittedTop = 0.0f;
    if (FPDFPageObj_GetBounds(object, &fittedLeft, &fittedBottom, &fittedRight, &fittedTop) != 0) {
        OH_LOG_WARN(LOG_APP,
            "[PdfEditNative][text-fit] after100=%{public}d,%{public}d,%{public}d,%{public}d",
            static_cast<int>(std::round(fittedLeft * 100.0f)),
            static_cast<int>(std::round(fittedBottom * 100.0f)),
            static_cast<int>(std::round(fittedRight * 100.0f)),
            static_cast<int>(std::round(fittedTop * 100.0f)));
        OH_LOG_INFO(LOG_APP,
            "[PdfEditNative][文字拟合] after=%{public}.2f,%{public}.2f,%{public}.2f,%{public}.2f",
            fittedLeft, fittedBottom, fittedRight, fittedTop);
    }
}

float ResolveReplacementFontSize(FPDF_PAGEOBJECT originalObject, float targetBottom, float targetTop)
{
    float targetHeight = std::max(1.0f, targetTop - targetBottom);
    if (FPDFTextObj_GetFontSize != nullptr && originalObject != nullptr) {
        float originalFontSize = 0.0f;
        if (FPDFTextObj_GetFontSize(originalObject, &originalFontSize) != 0 && originalFontSize > 0.1f) {
            OH_LOG_WARN(LOG_APP,
                "[PdfEditNative][font-size] useOriginal original100=%{public}d targetHeight100=%{public}d",
                static_cast<int>(std::round(originalFontSize * 100.0f)),
                static_cast<int>(std::round(targetHeight * 100.0f)));
            return originalFontSize;
        }
    }
    float fallbackSize = std::max(3.0f, targetHeight * 0.56f);
    OH_LOG_WARN(LOG_APP,
        "[PdfEditNative][font-size] fallback fallback100=%{public}d targetHeight100=%{public}d",
        static_cast<int>(std::round(fallbackSize * 100.0f)),
        static_cast<int>(std::round(targetHeight * 100.0f)));
    return fallbackSize;
}

std::string ReadPdfFontName(FPDF_FONT font, bool familyName)
{
    if (font == nullptr) {
        return "";
    }
    PdfFontNameGetter getter = familyName ? FPDFFont_GetFamilyName : FPDFFont_GetBaseFontName;
    if (getter == nullptr) {
        return "";
    }
    size_t length = getter(font, nullptr, 0);
    if (length == 0) {
        return "";
    }
    std::vector<char> buffer(length + 1, '\0');
    size_t written = getter(font, buffer.data(), buffer.size());
    if (written == 0) {
        return "";
    }
    return std::string(buffer.data());
}

FPDF_BOOL SetTextRenderModeCompat(FPDF_PAGEOBJECT textObject, int renderMode)
{
#if defined(KTT_PDFIUM_DYNAMIC)
    return FPDFTextObj_SetTextRenderMode(textObject, renderMode);
#else
    return FPDFTextObj_SetTextRenderMode(textObject, static_cast<FPDF_TEXT_RENDERMODE>(renderMode));
#endif
}

std::string DescribePdfFont(FPDF_FONT font)
{
    if (font == nullptr) {
        return "font=null";
    }
    std::string baseName = ReadPdfFontName(font, false);
    std::string familyName = ReadPdfFontName(font, true);
    int embedded = FPDFFont_GetIsEmbedded != nullptr ? FPDFFont_GetIsEmbedded(font) : -1;
    int flags = FPDFFont_GetFlags != nullptr ? FPDFFont_GetFlags(font) : -1;
    int weight = FPDFFont_GetWeight != nullptr ? FPDFFont_GetWeight(font) : -1;
    int italicAngle = 0;
    int hasItalicAngle = 0;
    if (FPDFFont_GetItalicAngle != nullptr) {
        hasItalicAngle = FPDFFont_GetItalicAngle(font, &italicAngle) != 0 ? 1 : 0;
    }
    char buffer[512] = {0};
    std::snprintf(buffer, sizeof(buffer), "base=%s family=%s embedded=%d flags=%d weight=%d italic=%d/%d",
        baseName.empty() ? "-" : baseName.c_str(), familyName.empty() ? "-" : familyName.c_str(), embedded,
        flags, weight, hasItalicAngle, italicAngle);
    return std::string(buffer);
}

void CopyTextVisualStyle(FPDF_PAGEOBJECT source, FPDF_PAGEOBJECT target)
{
    if (source == nullptr || target == nullptr) {
        return;
    }
    if (FPDFPageObj_GetFillColor != nullptr && FPDFPageObj_SetFillColor != nullptr) {
        unsigned int red = 0;
        unsigned int green = 0;
        unsigned int blue = 0;
        unsigned int alpha = 255;
        if (FPDFPageObj_GetFillColor(source, &red, &green, &blue, &alpha) != 0) {
            FPDF_BOOL setOk = FPDFPageObj_SetFillColor(target, red, green, blue, alpha);
            OH_LOG_WARN(LOG_APP,
                "[PdfEditNative][text-style] fill rgba=%{public}u,%{public}u,%{public}u,%{public}u ok=%{public}d",
                red, green, blue, alpha, static_cast<int>(setOk));
            OH_LOG_INFO(LOG_APP,
                "[PdfEditNative][文字样式] 复制填充色 rgba=%{public}u,%{public}u,%{public}u,%{public}u, ok=%{public}d",
                red, green, blue, alpha, static_cast<int>(setOk));
        } else {
            OH_LOG_WARN(LOG_APP, "[PdfEditNative][文字样式] 读取原填充色失败");
        }
    } else {
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][文字样式] 填充色 API 不完整，跳过复制");
    }
    if (FPDFTextObj_GetTextRenderMode != nullptr && FPDFTextObj_SetTextRenderMode != nullptr) {
        int renderMode = FPDFTextObj_GetTextRenderMode(source);
        FPDF_BOOL setOk = SetTextRenderModeCompat(target, renderMode);
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][text-style] renderMode=%{public}d ok=%{public}d",
            renderMode, static_cast<int>(setOk));
        OH_LOG_INFO(LOG_APP, "[PdfEditNative][文字样式] 复制渲染模式 mode=%{public}d, ok=%{public}d",
            renderMode, static_cast<int>(setOk));
    } else {
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][文字样式] 渲染模式 API 不完整，跳过复制");
    }
}

FPDF_PAGEOBJECT CreateReplacementTextObjectWithFont(FPDF_DOCUMENT document, FPDF_FONT font, const std::string &text,
    float fontSize, const std::string &fontLabel, std::string &usedFontSource)
{
    if (document == nullptr || font == nullptr || FPDFPageObj_CreateTextObj == nullptr || FPDFText_SetText == nullptr) {
        OH_LOG_WARN(LOG_APP,
            "[PdfEditNative][文字替换] 创建文字对象失败，字体入口无效 source=%{public}s textLen=%{public}d",
            fontLabel.c_str(), static_cast<int>(text.size()));
        return nullptr;
    }
    std::vector<uint16_t> utf16 = Utf8ToUtf16(text);
    FPDF_PAGEOBJECT textObject = FPDFPageObj_CreateTextObj(document, font, fontSize);
    if (textObject != nullptr && FPDFText_SetText(textObject, reinterpret_cast<FPDF_WIDESTRING>(utf16.data())) != 0) {
        usedFontSource = fontLabel;
        OH_LOG_WARN(LOG_APP,
            "[PdfEditNative][text-create] ok source=%{public}s fontSize100=%{public}d textLen=%{public}d",
            fontLabel.c_str(), static_cast<int>(std::round(fontSize * 100.0f)), static_cast<int>(text.size()));
        OH_LOG_INFO(LOG_APP,
            "[PdfEditNative][文字替换] 创建文字对象成功 source=%{public}s fontSize=%{public}.2f textLen=%{public}d",
            fontLabel.c_str(), fontSize, static_cast<int>(text.size()));
        return textObject;
    }
    OH_LOG_WARN(LOG_APP,
        "[PdfEditNative][文字替换] 创建文字对象失败 source=%{public}s fontSize=%{public}.2f textLen=%{public}d",
        fontLabel.c_str(), fontSize, static_cast<int>(text.size()));
    if (textObject != nullptr) {
        FPDFPageObj_Destroy(textObject);
    }
    return nullptr;
}

FPDF_PAGEOBJECT CreateReplacementTextObject(FPDF_DOCUMENT document, FPDF_PAGEOBJECT originalObject,
    const std::string &text, float fontSize, std::string &usedFontSource)
{
    if (!HasPdfiumTextCreateApi()) {
        usedFontSource = "文字创建 API 不可用";
        return nullptr;
    }
    FPDF_PAGEOBJECT textObject = nullptr;
    std::vector<uint16_t> utf16 = Utf8ToUtf16(text);
    if (FPDFTextObj_GetFont != nullptr && FPDFPageObj_CreateTextObj != nullptr && originalObject != nullptr) {
        FPDF_FONT originalFont = FPDFTextObj_GetFont(originalObject);
        std::string fontInfo = std::string("原字体 ") + DescribePdfFont(originalFont);
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][text-font] tryOriginal %{public}s", fontInfo.c_str());
        OH_LOG_INFO(LOG_APP, "[PdfEditNative][文字替换] 尝试复用原字体: %{public}s", fontInfo.c_str());
        textObject = CreateReplacementTextObjectWithFont(document, originalFont, text, fontSize, fontInfo,
            usedFontSource);
        if (textObject != nullptr) {
            return textObject;
        }
    } else {
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][文字替换] 原字体 API 不可用，准备回退系统字体");
    }
    if (FPDFText_LoadFont != nullptr && FPDFPageObj_CreateTextObj != nullptr) {
        const char *fontCandidates[] = {
            "/system/fonts/NotoSerifCJK-Regular.ttc",
            "/system/fonts/HarmonyOS_Sans_SC.ttf",
            "/system/fonts/NotoSansCJK-Regular.ttc",
            "/system/fonts/HarmonyOS_Sans.ttf",
            "/system/fonts/HYQiHeiL3.ttf"
        };
        for (size_t index = 0; index < sizeof(fontCandidates) / sizeof(fontCandidates[0]); index++) {
            std::vector<unsigned char> fontBytes = ReadFileBytes(fontCandidates[index]);
            if (fontBytes.empty()) {
                continue;
            }
            FPDF_FONT font = FPDFText_LoadFont(document, fontBytes.data(), static_cast<uint32_t>(fontBytes.size()),
                FPDF_FONT_TRUETYPE, 1);
            if (font != nullptr) {
                std::string fontInfo = std::string("系统字体 path=") + fontCandidates[index];
                textObject = FPDFPageObj_CreateTextObj(document, font, fontSize);
                if (textObject != nullptr && FPDFText_SetText(textObject,
                    reinterpret_cast<FPDF_WIDESTRING>(utf16.data())) != 0) {
                    usedFontSource = fontInfo;
                    OH_LOG_WARN(LOG_APP,
                        "[PdfEditNative][text-font] fallbackSystem ok source=%{public}s fontSize100=%{public}d",
                        fontInfo.c_str(), static_cast<int>(std::round(fontSize * 100.0f)));
                    OH_LOG_INFO(LOG_APP,
                        "[PdfEditNative][文字替换] 回退系统字体成功 source=%{public}s fontSize=%{public}.2f",
                        fontInfo.c_str(), fontSize);
                    if (FPDFFont_Close != nullptr) {
                        FPDFFont_Close(font);
                    }
                    return textObject;
                }
                OH_LOG_WARN(LOG_APP,
                    "[PdfEditNative][文字替换] 回退系统字体失败 source=%{public}s fontSize=%{public}.2f",
                    fontInfo.c_str(), fontSize);
                if (textObject != nullptr) {
                    FPDFPageObj_Destroy(textObject);
                    textObject = nullptr;
                }
                if (FPDFFont_Close != nullptr) {
                    FPDFFont_Close(font);
                }
            }
        }
    }
    if (FPDFPageObj_NewTextObj != nullptr) {
        textObject = FPDFPageObj_NewTextObj(document, "Helvetica", fontSize);
        if (textObject != nullptr && FPDFText_SetText(textObject,
            reinterpret_cast<FPDF_WIDESTRING>(utf16.data())) != 0) {
            usedFontSource = "内置 Helvetica";
            OH_LOG_WARN(LOG_APP, "[PdfEditNative][text-font] fallbackHelvetica ok fontSize100=%{public}d",
                static_cast<int>(std::round(fontSize * 100.0f)));
            OH_LOG_INFO(LOG_APP, "[PdfEditNative][文字替换] 回退 Helvetica 成功 fontSize=%{public}.2f", fontSize);
            return textObject;
        }
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][文字替换] 回退 Helvetica 失败 fontSize=%{public}.2f", fontSize);
        if (textObject != nullptr) {
            FPDFPageObj_Destroy(textObject);
        }
    }
    usedFontSource = "全部字体创建失败";
    return nullptr;
}

bool ApplyReplaceText(FPDF_DOCUMENT document, FPDF_PAGE page, const PdfEditOperation &operation)
{
    FPDF_PAGEOBJECT object = GetTextObjectByIndex(page, operation.objectIndex);
    if (object == nullptr) {
        return false;
    }
    if (operation.text.empty()) {
        if (FPDFPage_RemoveObject(page, object) == 0) {
            OH_LOG_WARN(LOG_APP, "[PdfEditNative][replace-empty] remove failed page=%{public}d object=%{public}d",
                operation.pageIndex, operation.objectIndex);
            return false;
        }
        FPDFPageObj_Destroy(object);
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][replace-empty] done page=%{public}d object=%{public}d",
            operation.pageIndex, operation.objectIndex);
        return true;
    }
    float originalLeft = 0.0f;
    float originalBottom = 0.0f;
    float originalRight = 0.0f;
    float originalTop = 0.0f;
    if (FPDFPageObj_GetBounds(object, &originalLeft, &originalBottom, &originalRight, &originalTop) == 0 ||
        !IsValidTextBounds(originalLeft, originalBottom, originalRight, originalTop)) {
        return false;
    }
    float targetLeft = originalLeft;
    float targetBottom = originalBottom;
    float targetRight = originalRight;
    float targetTop = originalTop;
    ResolveReplaceTargetBounds(page, operation, originalLeft, originalBottom, originalRight, originalTop,
        targetLeft, targetBottom, targetRight, targetTop);
    float fontSize = ResolveReplacementFontSize(object, targetBottom, targetTop);
    OH_LOG_WARN(LOG_APP,
        "[PdfEditNative][replace] start page=%{public}d object=%{public}d textLen=%{public}d original100=%{public}d,%{public}d,%{public}d,%{public}d target100=%{public}d,%{public}d,%{public}d,%{public}d fontSize100=%{public}d",
        operation.pageIndex, operation.objectIndex, static_cast<int>(operation.text.size()),
        static_cast<int>(std::round(originalLeft * 100.0f)),
        static_cast<int>(std::round(originalBottom * 100.0f)),
        static_cast<int>(std::round(originalRight * 100.0f)),
        static_cast<int>(std::round(originalTop * 100.0f)),
        static_cast<int>(std::round(targetLeft * 100.0f)),
        static_cast<int>(std::round(targetBottom * 100.0f)),
        static_cast<int>(std::round(targetRight * 100.0f)),
        static_cast<int>(std::round(targetTop * 100.0f)),
        static_cast<int>(std::round(fontSize * 100.0f)));
    OH_LOG_INFO(LOG_APP,
        "[PdfEditNative][文字替换] 开始 page=%{public}d object=%{public}d text=%{public}s textLen=%{public}d original=%{public}.2f,%{public}.2f,%{public}.2f,%{public}.2f target=%{public}.2f,%{public}.2f,%{public}.2f,%{public}.2f fontSize=%{public}.2f",
        operation.pageIndex, operation.objectIndex, operation.text.c_str(), static_cast<int>(operation.text.size()),
        originalLeft, originalBottom, originalRight, originalTop, targetLeft, targetBottom, targetRight, targetTop,
        fontSize);
    std::string usedFontSource = "未创建";
    FPDF_PAGEOBJECT newTextObject = CreateReplacementTextObject(document, object, operation.text, fontSize,
        usedFontSource);
    if (newTextObject == nullptr) {
        std::vector<uint16_t> utf16 = Utf8ToUtf16(operation.text);
        if (FPDFText_SetText(object, reinterpret_cast<FPDF_WIDESTRING>(utf16.data())) == 0) {
            OH_LOG_WARN(LOG_APP,
                "[PdfEditNative][文字替换] 原对象直接 SetText 失败 page=%{public}d object=%{public}d source=%{public}s",
                operation.pageIndex, operation.objectIndex, usedFontSource.c_str());
            return false;
        }
        OH_LOG_WARN(LOG_APP,
            "[PdfEditNative][文字替换] 新对象创建失败，已改用原对象 SetText page=%{public}d object=%{public}d source=%{public}s",
            operation.pageIndex, operation.objectIndex, usedFontSource.c_str());
        FitReplacedTextToOriginalBox(object, targetLeft, targetBottom, targetRight, targetTop);
        return true;
    }
    OH_LOG_INFO(LOG_APP,
        "[PdfEditNative][文字替换] 新对象创建完成 page=%{public}d object=%{public}d source=%{public}s",
        operation.pageIndex, operation.objectIndex, usedFontSource.c_str());
    CopyTextVisualStyle(object, newTextObject);
    FitReplacedTextToOriginalBox(newTextObject, targetLeft, targetBottom, targetRight, targetTop);
    if (FPDFPage_RemoveObject(page, object) == 0) {
        OH_LOG_WARN(LOG_APP,
            "[PdfEditNative][文字替换] 移除原对象失败 page=%{public}d object=%{public}d",
            operation.pageIndex, operation.objectIndex);
        FPDFPageObj_Destroy(newTextObject);
        return false;
    }
    FPDFPageObj_Destroy(object);
    FPDFPage_InsertObject(page, newTextObject);
    OH_LOG_WARN(LOG_APP, "[PdfEditNative][replace] done page=%{public}d object=%{public}d source=%{public}s",
        operation.pageIndex, operation.objectIndex, usedFontSource.c_str());
    OH_LOG_INFO(LOG_APP,
        "[PdfEditNative][文字替换] 完成 page=%{public}d object=%{public}d source=%{public}s",
        operation.pageIndex, operation.objectIndex, usedFontSource.c_str());
    return true;
}

bool ApplyInsertText(FPDF_DOCUMENT document, FPDF_PAGE page, const PdfEditOperation &operation)
{
    if (!HasPdfiumTextCreateApi() || FPDFPageObj_Transform == nullptr) {
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][insert-text] text create API unavailable");
        return false;
    }
    if (operation.text.empty() || operation.width <= 0 || operation.height <= 0) {
        OH_LOG_WARN(LOG_APP,
            "[PdfEditNative][insert-text] invalid operation textLen=%{public}d w10000=%{public}d h10000=%{public}d",
            static_cast<int>(operation.text.size()), static_cast<int>(std::round(operation.width * 10000.0)),
            static_cast<int>(std::round(operation.height * 10000.0)));
        return false;
    }
    float pageWidth = FPDF_GetPageWidthF(page);
    float pageHeight = FPDF_GetPageHeightF(page);
    if (pageWidth <= 0 || pageHeight <= 0) {
        return false;
    }
    float left = static_cast<float>(operation.x * pageWidth);
    float top = static_cast<float>(pageHeight - operation.y * pageHeight);
    float right = static_cast<float>(left + operation.width * pageWidth);
    float bottom = static_cast<float>(top - operation.height * pageHeight);
    if (!IsValidTextBounds(left, bottom, right, top)) {
        OH_LOG_WARN(LOG_APP,
            "[PdfEditNative][insert-text] invalid bounds100=%{public}d,%{public}d,%{public}d,%{public}d",
            static_cast<int>(std::round(left * 100.0f)), static_cast<int>(std::round(bottom * 100.0f)),
            static_cast<int>(std::round(right * 100.0f)), static_cast<int>(std::round(top * 100.0f)));
        return false;
    }
    float fontSize = std::max(4.0f, (top - bottom) * 0.62f);
    std::string usedFontSource = "insertText";
    FPDF_PAGEOBJECT textObject = CreateReplacementTextObject(document, nullptr, operation.text, fontSize,
        usedFontSource);
    if (textObject == nullptr) {
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][insert-text] create text object failed source=%{public}s",
            usedFontSource.c_str());
        return false;
    }
    if (FPDFPageObj_SetFillColor != nullptr) {
        FPDFPageObj_SetFillColor(textObject, 17, 24, 39, 255);
    }
    FitReplacedTextToOriginalBox(textObject, left, bottom, right, top);
    FPDFPage_InsertObject(page, textObject);
    OH_LOG_WARN(LOG_APP,
        "[PdfEditNative][insert-text] done page=%{public}d textLen=%{public}d bounds100=%{public}d,%{public}d,%{public}d,%{public}d source=%{public}s",
        operation.pageIndex, static_cast<int>(operation.text.size()), static_cast<int>(std::round(left * 100.0f)),
        static_cast<int>(std::round(bottom * 100.0f)), static_cast<int>(std::round(right * 100.0f)),
        static_cast<int>(std::round(top * 100.0f)), usedFontSource.c_str());
    return true;
}

bool IsJpegPath(const std::string &path)
{
    std::string lower = path;
    std::transform(lower.begin(), lower.end(), lower.begin(), [](unsigned char c) {
        return static_cast<char>(std::tolower(c));
    });
    return lower.size() >= 4 && (lower.rfind(".jpg") == lower.size() - 4 ||
        lower.rfind(".jpeg") == lower.size() - 5);
}

bool ApplyInsertImage(FPDF_DOCUMENT document, FPDF_PAGE page, const PdfEditOperation &operation)
{
    if (!HasPdfiumImageApi()) {
        OH_LOG_WARN(LOG_APP, "PDFium image object API unavailable, skip image insert");
        return false;
    }
    if (operation.imagePath.empty() || operation.width <= 0 || operation.height <= 0 || !IsJpegPath(operation.imagePath)) {
        return false;
    }
    float pageWidth = FPDF_GetPageWidthF(page);
    float pageHeight = FPDF_GetPageHeightF(page);
    if (pageWidth <= 0 || pageHeight <= 0) {
        return false;
    }
    JpegFileAccess fileAccess;
    fileAccess.data = ReadFileBytes(operation.imagePath);
    if (fileAccess.data.empty()) {
        return false;
    }
    fileAccess.access.m_FileLen = static_cast<unsigned long>(fileAccess.data.size());
    fileAccess.access.m_GetBlock = GetBlockCallback;
    fileAccess.access.m_Param = &fileAccess;

    FPDF_PAGEOBJECT imageObject = FPDFPageObj_NewImageObj(document);
    if (imageObject == nullptr) {
        return false;
    }
    FPDF_PAGE pages[1] = { page };
    if (FPDFImageObj_LoadJpegFileInline(pages, 1, imageObject, &fileAccess.access) == 0) {
        FPDFPageObj_Destroy(imageObject);
        return false;
    }

    double width = operation.width * pageWidth;
    double height = operation.height * pageHeight;
    double left = operation.x * pageWidth;
    double top = operation.y * pageHeight;
    double centerX = left + width / 2.0;
    double centerY = pageHeight - top - height / 2.0;
    double radians = operation.rotation * 3.14159265358979323846 / 180.0;
    double cosValue = std::cos(radians);
    double sinValue = std::sin(radians);
    double a = width * cosValue;
    double b = width * sinValue;
    double c = -height * sinValue;
    double d = height * cosValue;
    double e = centerX - (a + c) / 2.0;
    double f = centerY - (b + d) / 2.0;
    if (FPDFImageObj_SetMatrix(imageObject, a, b, c, d, e, f) == 0) {
        FPDFPageObj_Destroy(imageObject);
        return false;
    }
    FPDFPage_InsertObject(page, imageObject);
    return true;
}

bool ApplyPageOperations(FPDF_DOCUMENT document, FPDF_PAGE page, const std::vector<PdfEditOperation> &operations)
{
    bool changed = false;
    std::vector<PdfEditOperation> ordered = operations;
    std::sort(ordered.begin(), ordered.end(), [](const PdfEditOperation &left, const PdfEditOperation &right) {
        bool leftText = left.type == "deleteTextObject" || left.type == "replaceTextObject";
        bool rightText = right.type == "deleteTextObject" || right.type == "replaceTextObject";
        if (leftText && rightText) {
            return left.objectIndex > right.objectIndex;
        }
        if (leftText != rightText) {
            return leftText;
        }
        return false;
    });
    for (size_t index = 0; index < ordered.size(); index++) {
        const PdfEditOperation &operation = ordered[index];
        bool ok = false;
        OH_LOG_WARN(LOG_APP,
            "[PdfEditNative][page-op] index=%{public}d type=%{public}s page=%{public}d object=%{public}d textLen=%{public}d image=%{public}d",
            static_cast<int>(index), operation.type.c_str(), operation.pageIndex, operation.objectIndex,
            static_cast<int>(operation.text.size()), operation.imagePath.empty() ? 0 : 1);
        if (operation.type == "deleteTextObject") {
            ok = ApplyDeleteText(page, operation);
        } else if (operation.type == "replaceTextObject") {
            ok = ApplyReplaceText(document, page, operation);
        } else if (operation.type == "insertTextObject") {
            ok = ApplyInsertText(document, page, operation);
        } else if (operation.type == "insertImageObject") {
            ok = ApplyInsertImage(document, page, operation);
        }
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][page-op] result index=%{public}d ok=%{public}d",
            static_cast<int>(index), ok ? 1 : 0);
        changed = changed || ok;
    }
    return changed;
}

napi_value CreateTextObject(napi_env env, int32_t pageIndex, int32_t objectIndex, const std::string &text,
    float left, float bottom, float right, float top, float pageWidth, float pageHeight)
{
    napi_value object = nullptr;
    napi_create_object(env, &object);
    std::string id = "text_" + std::to_string(pageIndex) + "_" + std::to_string(objectIndex);
    SetString(env, object, "id", id);
    SetInt(env, object, "pageIndex", pageIndex);
    SetString(env, object, "text", text);
    SetDouble(env, object, "x", left);
    SetDouble(env, object, "y", pageHeight - top);
    SetDouble(env, object, "width", std::max(0.0f, right - left));
    SetDouble(env, object, "height", std::max(0.0f, top - bottom));
    SetDouble(env, object, "pageWidth", pageWidth);
    SetDouble(env, object, "pageHeight", pageHeight);
    SetDouble(env, object, "fontSize", std::max(0.0f, top - bottom));
    SetDouble(env, object, "confidence", 1.0);
    SetString(env, object, "source", "pdfiumTextObject");
    return object;
}

#endif

napi_value IsPdfiumEnabled(napi_env env, napi_callback_info info)
{
    (void)info;
#if defined(HAVE_KTT_PDFIUM)
    return CreateBool(env, EnsurePdfiumInitialized());
#else
    return CreateBool(env, false);
#endif
}

napi_value GetLastError(napi_env env, napi_callback_info info)
{
    (void)info;
#if defined(HAVE_KTT_PDFIUM)
    return CreateString(env, EnsurePdfiumInitialized() ? ERROR_OK : g_pdfiumLastError);
#else
    return CreateString(env, MESSAGE_PDFIUM_MISSING);
#endif
}

napi_value OpenDocument(napi_env env, napi_callback_info info)
{
    size_t argc = 1;
    napi_value args[1] = { nullptr };
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::string path = "";
    if (argc >= 1 && args[0] != nullptr) {
        path = GetStringArg(env, args[0]);
    }
#if defined(HAVE_KTT_PDFIUM)
    if (!EnsurePdfiumInitialized()) {
        OH_LOG_WARN(LOG_APP, "PDFium unavailable, openDocument rejected: %{public}s, reason=%{public}s",
            path.c_str(), g_pdfiumLastError.c_str());
        return CreateDocumentInfo(env, false, false, 0, path, ERROR_PDFIUM_MISSING, g_pdfiumLastError);
    }
    FPDF_DOCUMENT document = FPDF_LoadDocument(path.c_str(), nullptr);
    if (document == nullptr) {
        return CreateDocumentInfo(env, false, true, 0, path, ERROR_LOAD_FAILED, "PDF load failed");
    }
    int32_t pageCount = FPDF_GetPageCount(document);
    FPDF_CloseDocument(document);
    return CreateDocumentInfo(env, true, true, pageCount, path, ERROR_OK, "");
#else
    OH_LOG_WARN(LOG_APP, "PDFium missing, openDocument unavailable: %{public}s", path.c_str());
    return CreateDocumentInfo(env, false, false, 0, path, ERROR_PDFIUM_MISSING, MESSAGE_PDFIUM_MISSING);
#endif
}

napi_value GetPageTextObjects(napi_env env, napi_callback_info info)
{
    size_t argc = 2;
    napi_value args[2] = { nullptr };
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    napi_value result = nullptr;
    napi_create_array(env, &result);
#if defined(HAVE_KTT_PDFIUM)
    if (argc < 2) {
        return result;
    }
    std::string path = GetStringArg(env, args[0]);
    int32_t pageIndex = 0;
    napi_get_value_int32(env, args[1], &pageIndex);
    if (!EnsurePdfiumInitialized()) {
        OH_LOG_WARN(LOG_APP, "PDFium unavailable, getPageTextObjects returns empty list: %{public}s",
            g_pdfiumLastError.c_str());
        return result;
    }
    FPDF_DOCUMENT document = FPDF_LoadDocument(path.c_str(), nullptr);
    if (document == nullptr) {
        return result;
    }
    FPDF_PAGE page = FPDF_LoadPage(document, pageIndex);
    if (page == nullptr) {
        FPDF_CloseDocument(document);
        return result;
    }
    FPDF_TEXTPAGE textPage = FPDFText_LoadPage(page);
    float pageWidth = FPDF_GetPageWidthF(page);
    float pageHeight = FPDF_GetPageHeightF(page);
    uint32_t outputIndex = 0;
    int objectCount = FPDFPage_CountObjects(page);
    for (int index = 0; index < objectCount; index++) {
        FPDF_PAGEOBJECT object = FPDFPage_GetObject(page, index);
        if (object == nullptr || FPDFPageObj_GetType(object) != FPDF_PAGEOBJ_TEXT) {
            continue;
        }
        float left = 0.0f;
        float bottom = 0.0f;
        float right = 0.0f;
        float top = 0.0f;
        if (FPDFPageObj_GetBounds(object, &left, &bottom, &right, &top) == 0) {
            continue;
        }
        std::string text;
        if (textPage != nullptr) {
            std::string charText;
            if (AppendTextObjectChars(textPage, object, charText, left, bottom, right, top)) {
                text = charText;
            }
            if (FPDFTextObj_GetText != nullptr) {
                unsigned long length = FPDFTextObj_GetText(object, textPage, nullptr, 0);
                if (text.empty() && length > 0) {
                    std::vector<FPDF_WCHAR> buffer(length + 1, 0);
                    FPDFTextObj_GetText(object, textPage, buffer.data(), static_cast<unsigned long>(buffer.size()));
                    text = Trim(PdfWideStringToUtf8(buffer));
                }
            }
        }
        if (text.empty() || right <= left || top <= bottom) {
            continue;
        }
        napi_set_element(env, result, outputIndex, CreateTextObject(env, pageIndex, index, text, left, bottom, right, top,
            pageWidth, pageHeight));
        outputIndex++;
    }
    if (textPage != nullptr) {
        FPDFText_ClosePage(textPage);
    }
    FPDF_ClosePage(page);
    FPDF_CloseDocument(document);
    return result;
#else
    (void)argc;
    (void)args;
    OH_LOG_WARN(LOG_APP, "PDFium missing, getPageTextObjects returns empty list");
    return result;
#endif
}

napi_value GetPageInfo(napi_env env, napi_callback_info info)
{
    size_t argc = 2;
    napi_value args[2] = { nullptr };
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::string path = "";
    int32_t pageIndex = 0;
    if (argc >= 1 && args[0] != nullptr) {
        path = GetStringArg(env, args[0]);
    }
    if (argc >= 2 && args[1] != nullptr) {
        napi_get_value_int32(env, args[1], &pageIndex);
    }
#if defined(HAVE_KTT_PDFIUM)
    if (!EnsurePdfiumInitialized()) {
        OH_LOG_WARN(LOG_APP, "PDFium unavailable, getPageInfo rejected: %{public}s, reason=%{public}s",
            path.c_str(), g_pdfiumLastError.c_str());
        return CreatePageInfo(env, false, false, pageIndex, 0, 0, ERROR_PDFIUM_MISSING, g_pdfiumLastError);
    }
    FPDF_DOCUMENT document = FPDF_LoadDocument(path.c_str(), nullptr);
    if (document == nullptr) {
        return CreatePageInfo(env, false, true, pageIndex, 0, 0, ERROR_LOAD_FAILED, "PDF load failed");
    }
    FPDF_PAGE page = FPDF_LoadPage(document, pageIndex);
    if (page == nullptr) {
        FPDF_CloseDocument(document);
        return CreatePageInfo(env, false, true, pageIndex, 0, 0, ERROR_LOAD_FAILED, "PDF page load failed");
    }
    double pageWidth = static_cast<double>(FPDF_GetPageWidthF(page));
    double pageHeight = static_cast<double>(FPDF_GetPageHeightF(page));
    FPDF_ClosePage(page);
    FPDF_CloseDocument(document);
    return CreatePageInfo(env, true, true, pageIndex, pageWidth, pageHeight, ERROR_OK, "");
#else
    OH_LOG_WARN(LOG_APP, "PDFium missing, getPageInfo unavailable: %{public}s", path.c_str());
    return CreatePageInfo(env, false, false, pageIndex, 0, 0, ERROR_PDFIUM_MISSING, MESSAGE_PDFIUM_MISSING);
#endif
}

napi_value HitTestText(napi_env env, napi_callback_info info)
{
#if defined(HAVE_KTT_PDFIUM)
    size_t argc = 4;
    napi_value args[4] = { nullptr };
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::string path = "";
    int32_t pageIndex = 0;
    double hitX = 0;
    double hitY = 0;
    if (argc >= 1 && args[0] != nullptr) {
        path = GetStringArg(env, args[0]);
    }
    if (argc >= 2 && args[1] != nullptr) {
        napi_get_value_int32(env, args[1], &pageIndex);
    }
    if (argc >= 3 && args[2] != nullptr) {
        napi_get_value_double(env, args[2], &hitX);
    }
    if (argc >= 4 && args[3] != nullptr) {
        napi_get_value_double(env, args[3], &hitY);
    }
    if (!EnsurePdfiumInitialized()) {
        napi_value result = nullptr;
        napi_get_null(env, &result);
        OH_LOG_WARN(LOG_APP, "PDFium unavailable, hitTestText returns null: %{public}s", g_pdfiumLastError.c_str());
        return result;
    }
    FPDF_DOCUMENT document = FPDF_LoadDocument(path.c_str(), nullptr);
    if (document == nullptr) {
        napi_value result = nullptr;
        napi_get_null(env, &result);
        return result;
    }
    FPDF_PAGE page = FPDF_LoadPage(document, pageIndex);
    if (page == nullptr) {
        FPDF_CloseDocument(document);
        napi_value result = nullptr;
        napi_get_null(env, &result);
        return result;
    }
    FPDF_TEXTPAGE textPage = FPDFText_LoadPage(page);
    float pageWidth = FPDF_GetPageWidthF(page);
    float pageHeight = FPDF_GetPageHeightF(page);
    int objectCount = FPDFPage_CountObjects(page);
    for (int index = objectCount - 1; index >= 0; index--) {
        FPDF_PAGEOBJECT object = FPDFPage_GetObject(page, index);
        if (object == nullptr || FPDFPageObj_GetType(object) != FPDF_PAGEOBJ_TEXT) {
            continue;
        }
        float left = 0;
        float bottom = 0;
        float right = 0;
        float top = 0;
        if (FPDFPageObj_GetBounds(object, &left, &bottom, &right, &top) == 0) {
            continue;
        }
        std::string text = "";
        if (textPage != nullptr) {
            std::string charText;
            if (AppendTextObjectChars(textPage, object, charText, left, bottom, right, top)) {
                text = charText;
            }
            if (FPDFTextObj_GetText != nullptr) {
                unsigned long length = FPDFTextObj_GetText(object, textPage, nullptr, 0);
                if (text.empty() && length > 0) {
                    std::vector<FPDF_WCHAR> buffer(length + 1, 0);
                    FPDFTextObj_GetText(object, textPage, buffer.data(), static_cast<unsigned long>(buffer.size()));
                    text = Trim(PdfWideStringToUtf8(buffer));
                }
            }
        }
        if (text.empty() || right <= left || top <= bottom) {
            continue;
        }
        double topY = pageHeight - top;
        double bottomY = pageHeight - bottom;
        if (hitX < left || hitX > right || hitY < topY || hitY > bottomY) {
            continue;
        }
        if (textPage != nullptr) {
            FPDFText_ClosePage(textPage);
        }
        FPDF_ClosePage(page);
        FPDF_CloseDocument(document);
        return CreateTextObject(env, pageIndex, index, text, left, bottom, right, top, pageWidth, pageHeight);
    }
    if (textPage != nullptr) {
        FPDFText_ClosePage(textPage);
    }
    FPDF_ClosePage(page);
    FPDF_CloseDocument(document);
#else
    (void)info;
#endif
    napi_value result = nullptr;
    napi_get_null(env, &result);
    return result;
}

napi_value ApplyOperations(napi_env env, napi_callback_info info)
{
    size_t argc = 3;
    napi_value args[3] = { nullptr };
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::string inputPath = "";
    std::string outputPath = "";
    std::string operationsJson = "";
    if (argc >= 1 && args[0] != nullptr) {
        inputPath = GetStringArg(env, args[0]);
    }
    if (argc >= 2 && args[1] != nullptr) {
        outputPath = GetStringArg(env, args[1]);
    }
    if (argc >= 3 && args[2] != nullptr) {
        operationsJson = GetStringArg(env, args[2]);
    }
    OH_LOG_WARN(LOG_APP,
        "[PdfEditNative][apply-entry] input=%{public}s output=%{public}s jsonLen=%{public}d",
        inputPath.c_str(), outputPath.c_str(), static_cast<int>(operationsJson.size()));
#if defined(HAVE_KTT_PDFIUM)
    if (!EnsurePdfiumInitialized()) {
        OH_LOG_WARN(LOG_APP, "PDFium unavailable, applyOperations rejected: %{public}s", g_pdfiumLastError.c_str());
        return CreateApplyResult(env, false, false, outputPath, 0, ERROR_PDFIUM_MISSING, g_pdfiumLastError);
    }
    std::vector<PdfEditOperation> operations = ParseOperations(operationsJson);
    OH_LOG_WARN(LOG_APP, "[PdfEditNative][apply-entry] parsedOps=%{public}d",
        static_cast<int>(operations.size()));
    if (operations.empty()) {
        std::string preview = operationsJson.substr(0, std::min<size_t>(operationsJson.size(), 320));
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][apply-entry] noSupportedOps jsonPreview=%{public}s", preview.c_str());
        return CreateApplyResult(env, false, true, outputPath, 0, ERROR_UNSUPPORTED, "No supported operations");
    }
    FPDF_DOCUMENT document = FPDF_LoadDocument(inputPath.c_str(), nullptr);
    if (document == nullptr) {
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][apply-entry] loadFailed input=%{public}s", inputPath.c_str());
        return CreateApplyResult(env, false, true, outputPath, 0, ERROR_LOAD_FAILED, "PDF load failed");
    }
    int pageCount = FPDF_GetPageCount(document);
    OH_LOG_WARN(LOG_APP, "[PdfEditNative][apply-entry] pageCount=%{public}d", pageCount);
    int32_t changedPages = 0;
    for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
        std::vector<PdfEditOperation> pageOperations;
        for (size_t opIndex = 0; opIndex < operations.size(); opIndex++) {
            if (operations[opIndex].pageIndex == pageIndex) {
                pageOperations.push_back(operations[opIndex]);
            }
        }
        if (pageOperations.empty()) {
            continue;
        }
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][page] start page=%{public}d ops=%{public}d",
            pageIndex, static_cast<int>(pageOperations.size()));
        FPDF_PAGE page = FPDF_LoadPage(document, pageIndex);
        if (page == nullptr) {
            OH_LOG_WARN(LOG_APP, "[PdfEditNative][page] loadFailed page=%{public}d", pageIndex);
            continue;
        }
        bool changed = ApplyPageOperations(document, page, pageOperations);
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][page] changed page=%{public}d changed=%{public}d",
            pageIndex, changed ? 1 : 0);
        if (changed) {
            if (FPDFPage_GenerateContent(page) != 0) {
                changedPages++;
                OH_LOG_WARN(LOG_APP, "[PdfEditNative][page] generateContent ok page=%{public}d", pageIndex);
            } else {
                OH_LOG_WARN(LOG_APP, "[PdfEditNative][page] generateContent failed page=%{public}d", pageIndex);
            }
        }
        FPDF_ClosePage(page);
    }
    if (changedPages <= 0) {
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][save] noChangedPages output=%{public}s", outputPath.c_str());
        FPDF_CloseDocument(document);
        return CreateApplyResult(env, false, true, outputPath, 0, ERROR_UNSUPPORTED, "No PDF object changed");
    }
    bool saved = SaveDocument(document, outputPath);
    FPDF_CloseDocument(document);
    if (!saved) {
        OH_LOG_WARN(LOG_APP, "[PdfEditNative][save] failed changedPages=%{public}d output=%{public}s",
            changedPages, outputPath.c_str());
        return CreateApplyResult(env, false, true, outputPath, changedPages, ERROR_SAVE_FAILED, "PDF save failed");
    }
    OH_LOG_WARN(LOG_APP, "[PdfEditNative][save] ok changedPages=%{public}d output=%{public}s",
        changedPages, outputPath.c_str());
    return CreateApplyResult(env, true, true, outputPath, changedPages, ERROR_OK, "");
#else
    (void)inputPath;
    (void)operationsJson;
    OH_LOG_WARN(LOG_APP, "PDFium missing, applyOperations rejected");
    return CreateApplyResult(env, false, false, outputPath, 0, ERROR_PDFIUM_MISSING, MESSAGE_PDFIUM_MISSING);
#endif
}

napi_value Init(napi_env env, napi_value exports)
{
    napi_property_descriptor descriptors[] = {
        { "isPdfiumEnabled", nullptr, IsPdfiumEnabled, nullptr, nullptr, nullptr, napi_default, nullptr },
        { "getLastError", nullptr, GetLastError, nullptr, nullptr, nullptr, napi_default, nullptr },
        { "openDocument", nullptr, OpenDocument, nullptr, nullptr, nullptr, napi_default, nullptr },
        { "getPageInfo", nullptr, GetPageInfo, nullptr, nullptr, nullptr, napi_default, nullptr },
        { "getPageTextObjects", nullptr, GetPageTextObjects, nullptr, nullptr, nullptr, napi_default, nullptr },
        { "hitTestText", nullptr, HitTestText, nullptr, nullptr, nullptr, napi_default, nullptr },
        { "applyOperations", nullptr, ApplyOperations, nullptr, nullptr, nullptr, napi_default, nullptr },
    };
    napi_define_properties(env, exports, sizeof(descriptors) / sizeof(descriptors[0]), descriptors);
    return exports;
}

} // namespace

extern "C" __attribute__((constructor)) void RegisterPdfEditModule()
{
    napi_module module = {
        .nm_version = 1,
        .nm_flags = 0,
        .nm_filename = nullptr,
        .nm_register_func = Init,
        .nm_modname = "pdf_edit",
        .nm_priv = nullptr,
        .reserved = { 0 },
    };
    OH_LOG_WARN(LOG_APP, "[PdfEditNative][module] register pdf_edit");
    napi_module_register(&module);
}
