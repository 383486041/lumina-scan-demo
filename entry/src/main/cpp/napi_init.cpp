#include "document_detect.h"

#include <napi/native_api.h>
#include <hilog/log.h>

#include <cstdint>
#include <string>
#include <vector>

namespace {

std::string GetStringArg(napi_env env, napi_value value)
{
    size_t length = 0;
    napi_get_value_string_utf8(env, value, nullptr, 0, &length);
    std::vector<char> buffer(length + 1, '\0');
    napi_get_value_string_utf8(env, value, buffer.data(), buffer.size(), &length);
    return std::string(buffer.data(), length);
}

napi_value CreatePoint(napi_env env, const DetectPoint &point)
{
    napi_value object = nullptr;
    napi_create_object(env, &object);

    napi_value xValue = nullptr;
    napi_create_double(env, point.x, &xValue);
    napi_set_named_property(env, object, "x", xValue);

    napi_value yValue = nullptr;
    napi_create_double(env, point.y, &yValue);
    napi_set_named_property(env, object, "y", yValue);

    return object;
}

napi_value CreateQuad(napi_env env, const DetectQuad &quad)
{
    napi_value object = nullptr;
    napi_create_object(env, &object);

    napi_set_named_property(env, object, "leftTop", CreatePoint(env, quad.leftTop));
    napi_set_named_property(env, object, "rightTop", CreatePoint(env, quad.rightTop));
    napi_set_named_property(env, object, "rightBottom", CreatePoint(env, quad.rightBottom));
    napi_set_named_property(env, object, "leftBottom", CreatePoint(env, quad.leftBottom));

    napi_value confidenceValue = nullptr;
    napi_create_double(env, quad.confidence, &confidenceValue);
    napi_set_named_property(env, object, "confidence", confidenceValue);

    napi_value widthValue = nullptr;
    napi_create_int32(env, quad.sourceWidth, &widthValue);
    napi_set_named_property(env, object, "sourceWidth", widthValue);

    napi_value heightValue = nullptr;
    napi_create_int32(env, quad.sourceHeight, &heightValue);
    napi_set_named_property(env, object, "sourceHeight", heightValue);

    return object;
}

napi_value GetNamedProperty(napi_env env, napi_value object, const char *name)
{
    napi_value value = nullptr;
    napi_status status = napi_get_named_property(env, object, name, &value);
    if (status != napi_ok) {
        return nullptr;
    }
    return value;
}

double GetNamedDouble(napi_env env, napi_value object, const char *name)
{
    napi_value value = GetNamedProperty(env, object, name);
    if (value == nullptr) {
        return 0.0;
    }
    double result = 0.0;
    napi_get_value_double(env, value, &result);
    return result;
}

int32_t GetNamedInt32(napi_env env, napi_value object, const char *name)
{
    napi_value value = GetNamedProperty(env, object, name);
    if (value == nullptr) {
        return 0;
    }
    int32_t result = 0;
    napi_get_value_int32(env, value, &result);
    return result;
}

DetectPoint ReadPoint(napi_env env, napi_value object)
{
    DetectPoint point;
    point.x = GetNamedDouble(env, object, "x");
    point.y = GetNamedDouble(env, object, "y");
    return point;
}

DetectQuad ReadQuad(napi_env env, napi_value object)
{
    DetectQuad quad;
    napi_value leftTop = GetNamedProperty(env, object, "leftTop");
    napi_value rightTop = GetNamedProperty(env, object, "rightTop");
    napi_value rightBottom = GetNamedProperty(env, object, "rightBottom");
    napi_value leftBottom = GetNamedProperty(env, object, "leftBottom");
    if (leftTop != nullptr) {
        quad.leftTop = ReadPoint(env, leftTop);
    }
    if (rightTop != nullptr) {
        quad.rightTop = ReadPoint(env, rightTop);
    }
    if (rightBottom != nullptr) {
        quad.rightBottom = ReadPoint(env, rightBottom);
    }
    if (leftBottom != nullptr) {
        quad.leftBottom = ReadPoint(env, leftBottom);
    }
    quad.confidence = GetNamedDouble(env, object, "confidence");
    quad.sourceWidth = GetNamedInt32(env, object, "sourceWidth");
    quad.sourceHeight = GetNamedInt32(env, object, "sourceHeight");
    return quad;
}

napi_value DetectDocument(napi_env env, napi_callback_info info)
{
    size_t argc = 5;
    napi_value args[5] = { nullptr };
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    if (argc < 5) {
        napi_value nullValue = nullptr;
        napi_get_null(env, &nullValue);
        return nullValue;
    }

    void *bufferData = nullptr;
    size_t bufferLength = 0;
    napi_status status = napi_get_arraybuffer_info(env, args[0], &bufferData, &bufferLength);
    if (status != napi_ok || bufferData == nullptr || bufferLength == 0) {
        napi_value nullValue = nullptr;
        napi_get_null(env, &nullValue);
        return nullValue;
    }

    int32_t width = 0;
    int32_t height = 0;
    int32_t rotation = 0;
    napi_get_value_int32(env, args[1], &width);
    napi_get_value_int32(env, args[2], &height);
    napi_get_value_int32(env, args[3], &rotation);
    std::string scene = GetStringArg(env, args[4]);

    if (width <= 0 || height <= 0) {
        napi_value nullValue = nullptr;
        napi_get_null(env, &nullValue);
        return nullValue;
    }

    uint64_t pixelCount = static_cast<uint64_t>(width) * static_cast<uint64_t>(height);
    if (pixelCount > bufferLength) {
        napi_value nullValue = nullptr;
        napi_get_null(env, &nullValue);
        return nullValue;
    }

    DetectQuad quad;
    bool detected = DetectDocumentQuad(static_cast<const uint8_t *>(bufferData), width, height, scene, quad);
    if (!detected) {
        napi_value nullValue = nullptr;
        napi_get_null(env, &nullValue);
        return nullValue;
    }

    (void)rotation;
    return CreateQuad(env, quad);
}

napi_value WarpPerspective(napi_env env, napi_callback_info info)
{
    size_t argc = 4;
    napi_value args[4] = { nullptr };
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    if (argc < 4) {
        napi_value result = nullptr;
        napi_get_boolean(env, false, &result);
        return result;
    }

    std::string inputPath = GetStringArg(env, args[0]);
    std::string outputPath = GetStringArg(env, args[1]);
    DetectQuad quad = ReadQuad(env, args[2]);
    std::string scene = GetStringArg(env, args[3]);

    bool ok = WarpDocumentPerspective(inputPath, outputPath, quad, scene);
    if (!ok) {
        OH_LOG_WARN(LOG_APP, "OpenCV 透视变换未执行或失败，返回 false 交给 ArkTS 安全回退");
    }

    napi_value result = nullptr;
    napi_get_boolean(env, ok, &result);
    return result;
}

napi_value IsOpenCvEnabledNative(napi_env env, napi_callback_info info)
{
    (void)info;
    napi_value result = nullptr;
    napi_get_boolean(env, IsOpenCvEnabled(), &result);
    return result;
}

napi_value ProbeOpenCv(napi_env env, napi_callback_info info)
{
    size_t argc = 3;
    napi_value args[3] = { nullptr };
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    if (argc < 3) {
        napi_value result = nullptr;
        napi_create_int32(env, -1, &result);
        return result;
    }

    void *bufferData = nullptr;
    size_t bufferLength = 0;
    napi_status status = napi_get_arraybuffer_info(env, args[0], &bufferData, &bufferLength);
    if (status != napi_ok || bufferData == nullptr || bufferLength == 0) {
        napi_value result = nullptr;
        napi_create_int32(env, -1, &result);
        return result;
    }

    int32_t width = 0;
    int32_t height = 0;
    napi_get_value_int32(env, args[1], &width);
    napi_get_value_int32(env, args[2], &height);
    int edgeCount = ProbeOpenCvEdgeCount(static_cast<const uint8_t *>(bufferData), width, height);

    napi_value result = nullptr;
    napi_create_int32(env, edgeCount, &result);
    return result;
}

napi_value GetLastDetectDebugNative(napi_env env, napi_callback_info info)
{
    (void)info;
    std::string debug = GetLastDetectDebug();
    napi_value result = nullptr;
    napi_create_string_utf8(env, debug.c_str(), debug.size(), &result);
    return result;
}

napi_value Init(napi_env env, napi_value exports)
{
    napi_property_descriptor descriptors[] = {
        { "detectDocument", nullptr, DetectDocument, nullptr, nullptr, nullptr, napi_default, nullptr },
        { "warpPerspective", nullptr, WarpPerspective, nullptr, nullptr, nullptr, napi_default, nullptr },
        { "isOpenCvEnabled", nullptr, IsOpenCvEnabledNative, nullptr, nullptr, nullptr, napi_default, nullptr },
        { "probeOpenCv", nullptr, ProbeOpenCv, nullptr, nullptr, nullptr, napi_default, nullptr },
        { "getLastDetectDebug", nullptr, GetLastDetectDebugNative, nullptr, nullptr, nullptr, napi_default, nullptr },
    };
    napi_define_properties(env, exports, sizeof(descriptors) / sizeof(descriptors[0]), descriptors);
    return exports;
}

} // namespace

extern "C" __attribute__((constructor)) void RegisterDocumentDetectModule()
{
    napi_module module = {
        .nm_version = 1,
        .nm_flags = 0,
        .nm_filename = nullptr,
        .nm_register_func = Init,
        .nm_modname = "document_detect",
        .nm_priv = nullptr,
        .reserved = { 0 },
    };
    OH_LOG_WARN(LOG_APP, "[DocumentDetectNative][module] register document_detect");
    napi_module_register(&module);
}
