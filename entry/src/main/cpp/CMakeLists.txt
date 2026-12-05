cmake_minimum_required(VERSION 3.5.0)
project(ktt_harmony_native)

set(NATIVERENDER_ROOT_PATH ${CMAKE_CURRENT_SOURCE_DIR})
set(OPENCV_ABI "arm64-v8a")
set(OPENCV_ROOT ${NATIVERENDER_ROOT_PATH}/thirdparty/opencv/${OPENCV_ABI})
set(PDFIUM_ROOT ${NATIVERENDER_ROOT_PATH}/thirdparty/pdfium/${OPENCV_ABI})
option(KTT_REQUIRE_PDFIUM "Fail native build when PDFium artifacts are missing" OFF)

include_directories(${NATIVERENDER_ROOT_PATH})

add_library(document_detect SHARED
    document_detect.cpp
    napi_init.cpp
)

add_library(pdf_edit SHARED
    pdf_edit_napi.cpp
)
target_compile_definitions(document_detect PRIVATE
    LOG_DOMAIN=0xD0D1
    LOG_TAG=\"DocumentDetectNative\"
)
target_compile_definitions(pdf_edit PRIVATE
    LOG_DOMAIN=0xD0D2
    LOG_TAG=\"PdfEditNative\"
)
set_target_properties(pdf_edit PROPERTIES
    SKIP_BUILD_RPATH TRUE
    BUILD_WITH_INSTALL_RPATH FALSE
    INSTALL_RPATH ""
)

if(EXISTS ${OPENCV_ROOT}/include/opencv2/core.hpp)
    target_compile_definitions(document_detect PRIVATE HAVE_KTT_OPENCV=1)
    target_include_directories(document_detect PRIVATE ${OPENCV_ROOT}/include)

    add_library(opencv_core SHARED IMPORTED)
    set_target_properties(opencv_core PROPERTIES
        IMPORTED_LOCATION ${OPENCV_ROOT}/lib/libopencv_core.so
    )

    add_library(opencv_imgproc SHARED IMPORTED)
    set_target_properties(opencv_imgproc PROPERTIES
        IMPORTED_LOCATION ${OPENCV_ROOT}/lib/libopencv_imgproc.so
    )

    add_library(opencv_imgcodecs SHARED IMPORTED)
    set_target_properties(opencv_imgcodecs PROPERTIES
        IMPORTED_LOCATION ${OPENCV_ROOT}/lib/libopencv_imgcodecs.so
    )
else()
    message(WARNING "OpenCV not found: ${OPENCV_ROOT}")
endif()

if(EXISTS ${PDFIUM_ROOT}/include/fpdfview.h AND EXISTS ${PDFIUM_ROOT}/lib/libpdfium.so)
    target_compile_definitions(pdf_edit PRIVATE HAVE_KTT_PDFIUM=1)
    target_include_directories(pdf_edit PRIVATE ${PDFIUM_ROOT}/include)

    add_library(pdfium SHARED IMPORTED)
    set_target_properties(pdfium PROPERTIES
        IMPORTED_LOCATION ${PDFIUM_ROOT}/lib/libpdfium.so
    )
else()
    message(WARNING "PDFium not found: ${PDFIUM_ROOT}. Native PDF direct editing will report pdfium_missing at runtime.")
    if(KTT_REQUIRE_PDFIUM)
        message(FATAL_ERROR "PDFium artifacts are required. Put headers and libpdfium.so under ${PDFIUM_ROOT}.")
    endif()
endif()

target_link_libraries(document_detect PUBLIC
    libace_napi.z.so
    libhilog_ndk.z.so
)

target_link_libraries(pdf_edit PUBLIC
    libace_napi.z.so
    libhilog_ndk.z.so
)

if(TARGET pdfium)
    target_link_libraries(pdf_edit PUBLIC
        pdfium
    )

    add_custom_command(TARGET pdf_edit POST_BUILD
        COMMAND ${CMAKE_COMMAND} -E copy_if_different
            ${PDFIUM_ROOT}/lib/libpdfium.so
            $<TARGET_FILE_DIR:pdf_edit>/libpdfium.so
        COMMENT "Copy PDFium runtime next to libpdf_edit.so"
    )
endif()

if(TARGET opencv_core)
    target_link_libraries(document_detect PUBLIC
        opencv_core
        opencv_imgproc
        opencv_imgcodecs
    )
endif()
