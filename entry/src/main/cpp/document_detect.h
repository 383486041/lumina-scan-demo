#ifndef KTT_DOCUMENT_DETECT_H
#define KTT_DOCUMENT_DETECT_H

#include <cstdint>
#include <string>
#include <vector>

struct DetectPoint {
    double x = 0.0;
    double y = 0.0;
};

struct DetectQuad {
    DetectPoint leftTop;
    DetectPoint rightTop;
    DetectPoint rightBottom;
    DetectPoint leftBottom;
    double confidence = 0.0;
    int sourceWidth = 0;
    int sourceHeight = 0;
};

bool DetectDocumentQuad(const uint8_t *buffer, int width, int height, const std::string &scene, DetectQuad &quad);
bool WarpDocumentPerspective(const std::string &inputPath, const std::string &outputPath, const DetectQuad &quad,
    const std::string &scene);
bool IsOpenCvEnabled();
int ProbeOpenCvEdgeCount(const uint8_t *buffer, int width, int height);
std::string GetLastDetectDebug();

#endif
