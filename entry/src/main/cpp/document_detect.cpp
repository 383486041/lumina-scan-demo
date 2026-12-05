#include "document_detect.h"

#include <algorithm>
#include <cmath>
#include <vector>
#include <array>
#include <sstream>
#include <hilog/log.h>

#ifdef HAVE_KTT_OPENCV
#include <opencv2/core.hpp>
#include <opencv2/imgcodecs.hpp>
#include <opencv2/imgproc.hpp>
#endif

namespace {

struct SceneConfig {
    double minAreaRatio = 0.06;
    double maxAreaRatio = 0.94;
    double minAspectRatio = 0.45;
    double maxAspectRatio = 3.8;
    double minConfidence = 0.30;
    double minEdgeDensity = 0.006;
    double maxEdgeDensity = 0.30;
    double minRectangularity = 0.66;
    double minSideSupport = 0.38;
    double minContrast = 12.0;
    bool preferScreenAspect = false;
};

std::string g_lastDetectDebug = "未开始检测";

double ClampDouble(double value, double minValue, double maxValue)
{
    return std::max(minValue, std::min(maxValue, value));
}

int ClampInt(int value, int minValue, int maxValue)
{
    return std::max(minValue, std::min(maxValue, value));
}

void LogDetectMiss(const char *reason, double firstValue = 0.0, double secondValue = 0.0, double thirdValue = 0.0)
{
    std::ostringstream stream;
    stream << reason << " v1=" << firstValue << " v2=" << secondValue << " v3=" << thirdValue;
    g_lastDetectDebug = stream.str();

    static int logCount = 0;
    logCount++;
    if (logCount <= 30 || logCount % 80 == 0) {
        OH_LOG_INFO(LOG_APP,
            "[DocumentDetectNative] miss reason=%{public}s v1=%{public}.3f v2=%{public}.3f v3=%{public}.3f count=%{public}d",
            reason, firstValue, secondValue, thirdValue, logCount);
    }
}

bool IsPptScene(const std::string &scene)
{
    return scene == "ppt" || scene == "PPT";
}

SceneConfig ResolveSceneConfig(const std::string &scene)
{
    SceneConfig config;
    if (IsPptScene(scene)) {
        config.minAreaRatio = 0.035;
        config.maxAreaRatio = 0.92;
        config.minAspectRatio = 0.42;
        config.maxAspectRatio = 4.8;
        config.minConfidence = 0.42;
        config.minEdgeDensity = 0.004;
        config.maxEdgeDensity = 0.36;
        config.minRectangularity = 0.52;
        config.minSideSupport = 0.24;
        config.minContrast = 4.5;
        config.preferScreenAspect = true;
    }
    return config;
}

double PolygonArea(const DetectQuad &quad)
{
    double sum = 0.0;
    sum += quad.leftTop.x * quad.rightTop.y - quad.rightTop.x * quad.leftTop.y;
    sum += quad.rightTop.x * quad.rightBottom.y - quad.rightBottom.x * quad.rightTop.y;
    sum += quad.rightBottom.x * quad.leftBottom.y - quad.leftBottom.x * quad.rightBottom.y;
    sum += quad.leftBottom.x * quad.leftTop.y - quad.leftTop.x * quad.leftBottom.y;
    return std::abs(sum) * 0.5;
}

double PointDistance(const DetectPoint &left, const DetectPoint &right)
{
    double dx = left.x - right.x;
    double dy = left.y - right.y;
    return std::sqrt(dx * dx + dy * dy);
}

double Cross(const DetectPoint &a, const DetectPoint &b, const DetectPoint &c)
{
    double abX = b.x - a.x;
    double abY = b.y - a.y;
    double bcX = c.x - b.x;
    double bcY = c.y - b.y;
    return abX * bcY - abY * bcX;
}

bool IsConvexQuad(const DetectQuad &quad)
{
    double c1 = Cross(quad.leftTop, quad.rightTop, quad.rightBottom);
    double c2 = Cross(quad.rightTop, quad.rightBottom, quad.leftBottom);
    double c3 = Cross(quad.rightBottom, quad.leftBottom, quad.leftTop);
    double c4 = Cross(quad.leftBottom, quad.leftTop, quad.rightTop);
    bool positive = c1 > 0.0 && c2 > 0.0 && c3 > 0.0 && c4 > 0.0;
    bool negative = c1 < 0.0 && c2 < 0.0 && c3 < 0.0 && c4 < 0.0;
    return positive || negative;
}

bool NormalizeAndValidateQuad(DetectQuad &quad, int width, int height, const SceneConfig &config)
{
    quad.leftTop.x = ClampDouble(quad.leftTop.x, 0.0, static_cast<double>(width - 1));
    quad.leftTop.y = ClampDouble(quad.leftTop.y, 0.0, static_cast<double>(height - 1));
    quad.rightTop.x = ClampDouble(quad.rightTop.x, 0.0, static_cast<double>(width - 1));
    quad.rightTop.y = ClampDouble(quad.rightTop.y, 0.0, static_cast<double>(height - 1));
    quad.rightBottom.x = ClampDouble(quad.rightBottom.x, 0.0, static_cast<double>(width - 1));
    quad.rightBottom.y = ClampDouble(quad.rightBottom.y, 0.0, static_cast<double>(height - 1));
    quad.leftBottom.x = ClampDouble(quad.leftBottom.x, 0.0, static_cast<double>(width - 1));
    quad.leftBottom.y = ClampDouble(quad.leftBottom.y, 0.0, static_cast<double>(height - 1));

    if (!IsConvexQuad(quad)) {
        return false;
    }

    double areaRatio = PolygonArea(quad) / static_cast<double>(width * height);
    double topWidth = PointDistance(quad.leftTop, quad.rightTop);
    double bottomWidth = PointDistance(quad.leftBottom, quad.rightBottom);
    double leftHeight = PointDistance(quad.leftTop, quad.leftBottom);
    double rightHeight = PointDistance(quad.rightTop, quad.rightBottom);
    double avgWidth = (topWidth + bottomWidth) * 0.5;
    double avgHeight = std::max(1.0, (leftHeight + rightHeight) * 0.5);
    double aspectRatio = avgWidth / avgHeight;

    return areaRatio >= config.minAreaRatio &&
        areaRatio <= config.maxAreaRatio &&
        aspectRatio >= config.minAspectRatio &&
        aspectRatio <= config.maxAspectRatio;
}

void NormalizeOutput(DetectQuad &quad, int width, int height)
{
    quad.leftTop.x = quad.leftTop.x / static_cast<double>(width);
    quad.leftTop.y = quad.leftTop.y / static_cast<double>(height);
    quad.rightTop.x = quad.rightTop.x / static_cast<double>(width);
    quad.rightTop.y = quad.rightTop.y / static_cast<double>(height);
    quad.rightBottom.x = quad.rightBottom.x / static_cast<double>(width);
    quad.rightBottom.y = quad.rightBottom.y / static_cast<double>(height);
    quad.leftBottom.x = quad.leftBottom.x / static_cast<double>(width);
    quad.leftBottom.y = quad.leftBottom.y / static_cast<double>(height);
    quad.sourceWidth = width;
    quad.sourceHeight = height;
}

#ifdef HAVE_KTT_OPENCV
struct QuadCandidate {
    std::vector<cv::Point2f> points;
    double score = 0.0;
    double areaRatio = 0.0;
    double rectangularity = 0.0;
    double sideSupport = 0.0;
    double sideContinuity = 0.0;
    double contrast = 0.0;
    double bezelScore = 0.0;
    double interiorScore = 0.0;
    double clutterPenalty = 0.0;
    double centerPenalty = 0.0;
};

std::vector<cv::Point2f> OrderOpenCvFloatQuad(const std::vector<cv::Point2f> &floatPoints)
{
    std::vector<cv::Point2f> ordered(4);

    int leftTopIndex = 0;
    int rightBottomIndex = 0;
    int rightTopIndex = 0;
    int leftBottomIndex = 0;
    float minSum = floatPoints[0].x + floatPoints[0].y;
    float maxSum = minSum;
    float minDiff = floatPoints[0].y - floatPoints[0].x;
    float maxDiff = minDiff;

    for (int index = 1; index < 4; index++) {
        float sum = floatPoints[index].x + floatPoints[index].y;
        float diff = floatPoints[index].y - floatPoints[index].x;
        if (sum < minSum) {
            minSum = sum;
            leftTopIndex = index;
        }
        if (sum > maxSum) {
            maxSum = sum;
            rightBottomIndex = index;
        }
        if (diff < minDiff) {
            minDiff = diff;
            rightTopIndex = index;
        }
        if (diff > maxDiff) {
            maxDiff = diff;
            leftBottomIndex = index;
        }
    }

    ordered[0] = floatPoints[leftTopIndex];
    ordered[1] = floatPoints[rightTopIndex];
    ordered[2] = floatPoints[rightBottomIndex];
    ordered[3] = floatPoints[leftBottomIndex];
    return ordered;
}

bool BuildQuadFromOpenCvPoints(const std::vector<cv::Point2f> &points, int width, int height, const SceneConfig &config,
    DetectQuad &quad)
{
    if (points.size() != 4) {
        return false;
    }
    quad.leftTop.x = points[0].x;
    quad.leftTop.y = points[0].y;
    quad.rightTop.x = points[1].x;
    quad.rightTop.y = points[1].y;
    quad.rightBottom.x = points[2].x;
    quad.rightBottom.y = points[2].y;
    quad.leftBottom.x = points[3].x;
    quad.leftBottom.y = points[3].y;
    return NormalizeAndValidateQuad(quad, width, height, config);
}

double ResolveGrayStdDev(const cv::Mat &gray)
{
    cv::Scalar mean;
    cv::Scalar stddev;
    cv::meanStdDev(gray, mean, stddev);
    return stddev[0];
}

double ResolveEdgeDensity(const cv::Mat &edges)
{
    if (edges.empty()) {
        return 0.0;
    }
    return static_cast<double>(cv::countNonZero(edges)) / static_cast<double>(edges.cols * edges.rows);
}

double ResolveAngleCosine(const cv::Point2f &previous, const cv::Point2f &center, const cv::Point2f &next)
{
    cv::Point2f first = previous - center;
    cv::Point2f second = next - center;
    double firstLength = std::sqrt(first.x * first.x + first.y * first.y);
    double secondLength = std::sqrt(second.x * second.x + second.y * second.y);
    if (firstLength <= 1.0 || secondLength <= 1.0) {
        return 1.0;
    }
    return std::abs((first.x * second.x + first.y * second.y) / (firstLength * secondLength));
}

double ResolveMaxCornerCosine(const std::vector<cv::Point2f> &points)
{
    if (points.size() != 4) {
        return 1.0;
    }
    double maxCosine = 0.0;
    for (int index = 0; index < 4; index++) {
        const cv::Point2f &previous = points[(index + 3) % 4];
        const cv::Point2f &center = points[index];
        const cv::Point2f &next = points[(index + 1) % 4];
        maxCosine = std::max(maxCosine, ResolveAngleCosine(previous, center, next));
    }
    return maxCosine;
}

double ResolveLineSupport(const cv::Mat &edges, const cv::Point2f &start, const cv::Point2f &end)
{
    double length = cv::norm(end - start);
    if (length <= 1.0) {
        return 0.0;
    }
    int samples = std::max(12, static_cast<int>(length / 6.0));
    int hitCount = 0;
    for (int index = 0; index <= samples; index++) {
        double ratio = static_cast<double>(index) / static_cast<double>(samples);
        int x = ClampInt(static_cast<int>(std::round(start.x + (end.x - start.x) * ratio)), 1, edges.cols - 2);
        int y = ClampInt(static_cast<int>(std::round(start.y + (end.y - start.y) * ratio)), 1, edges.rows - 2);
        bool hit = false;
        
        // 优化：使用行指针加速邻域搜索
        for (int yy = y - 1; yy <= y + 1; yy++) {
            const uint8_t* row = edges.ptr<uint8_t>(yy);
            for (int xx = x - 1; xx <= x + 1; xx++) {
                if (row[xx] > 0) {
                    hit = true;
                    break;
                }
            }
            if (hit) break;
        }
        if (hit) hitCount++;
    }
    return static_cast<double>(hitCount) / static_cast<double>(samples + 1);
}

double ResolveLineContinuity(const cv::Mat &edges, const cv::Point2f &start, const cv::Point2f &end)
{
    double length = cv::norm(end - start);
    if (length <= 1.0) {
        return 0.0;
    }
    int samples = std::max(16, static_cast<int>(length / 4.0));
    int longestRun = 0;
    int currentRun = 0;
    for (int index = 0; index <= samples; index++) {
        double ratio = static_cast<double>(index) / static_cast<double>(samples);
        int x = ClampInt(static_cast<int>(std::round(start.x + (end.x - start.x) * ratio)), 1, edges.cols - 2);
        int y = ClampInt(static_cast<int>(std::round(start.y + (end.y - start.y) * ratio)), 1, edges.rows - 2);
        bool hit = false;
        
        for (int yy = y - 1; yy <= y + 1; yy++) {
            const uint8_t* row = edges.ptr<uint8_t>(yy);
            for (int xx = x - 1; xx <= x + 1; xx++) {
                if (row[xx] > 0) {
                    hit = true;
                    break;
                }
            }
            if(hit) break;
        }
        if (hit) {
            currentRun++;
            longestRun = std::max(longestRun, currentRun);
        } else {
            currentRun = 0;
        }
    }
    return ClampDouble(static_cast<double>(longestRun) / static_cast<double>(samples + 1), 0.0, 1.0);
}

double ResolveQuadSideSupport(const cv::Mat &edges, const std::vector<cv::Point2f> &points)
{
    if (points.size() != 4) return 0.0;
    double top = ResolveLineSupport(edges, points[0], points[1]);
    double right = ResolveLineSupport(edges, points[1], points[2]);
    double bottom = ResolveLineSupport(edges, points[2], points[3]);
    double left = ResolveLineSupport(edges, points[3], points[0]);
    return (top + right + bottom + left) * 0.25;
}

double ResolveQuadSideContinuity(const cv::Mat &edges, const std::vector<cv::Point2f> &points)
{
    if (points.size() != 4) return 0.0;
    double top = ResolveLineContinuity(edges, points[0], points[1]);
    double right = ResolveLineContinuity(edges, points[1], points[2]);
    double bottom = ResolveLineContinuity(edges, points[2], points[3]);
    double left = ResolveLineContinuity(edges, points[3], points[0]);
    return (top + right + bottom + left) * 0.25;
}

double ResolveBorderContrast(const cv::Mat &gray, const std::vector<cv::Point2f> &points)
{
    if (points.size() != 4) return 0.0;

    double innerSum = 0.0;
    double outerSum = 0.0;
    int count = 0;
    for (int side = 0; side < 4; side++) {
        const cv::Point2f &start = points[side];
        const cv::Point2f &end = points[(side + 1) % 4];
        cv::Point2f direction = end - start;
        double length = std::max(1.0, static_cast<double>(cv::norm(direction)));
        cv::Point2f normal(-direction.y / static_cast<float>(length), direction.x / static_cast<float>(length));
        int samples = std::max(8, static_cast<int>(length / 18.0));
        for (int index = 1; index < samples; index++) {
            float ratio = static_cast<float>(index) / static_cast<float>(samples);
            cv::Point2f base = start + direction * ratio;
            cv::Point2f inner = base - normal * 6.0f;
            cv::Point2f outer = base + normal * 6.0f;
            int innerX = ClampInt(static_cast<int>(std::round(inner.x)), 0, gray.cols - 1);
            int innerY = ClampInt(static_cast<int>(std::round(inner.y)), 0, gray.rows - 1);
            int outerX = ClampInt(static_cast<int>(std::round(outer.x)), 0, gray.cols - 1);
            int outerY = ClampInt(static_cast<int>(std::round(outer.y)), 0, gray.rows - 1);
            
            // 优化：指针获取
            innerSum += static_cast<double>(gray.ptr<uint8_t>(innerY)[innerX]);
            outerSum += static_cast<double>(gray.ptr<uint8_t>(outerY)[outerX]);
            count++;
        }
    }
    if (count <= 0) return 0.0;
    return std::abs(innerSum / static_cast<double>(count) - outerSum / static_cast<double>(count));
}

double ResolveBezelSemanticScore(const cv::Mat &gray, const std::vector<cv::Point2f> &points)
{
    if (points.size() != 4) return 0.0;

    cv::Point2f center(0.0f, 0.0f);
    for (const cv::Point2f &point : points) center += point;
    center *= 0.25f;

    double outerSum = 0.0;
    double outerSquareSum = 0.0;
    double innerSum = 0.0;
    int count = 0;
    for (int side = 0; side < 4; side++) {
        const cv::Point2f &start = points[side];
        const cv::Point2f &end = points[(side + 1) % 4];
        cv::Point2f direction = end - start;
        double length = std::max(1.0, static_cast<double>(cv::norm(direction)));
        cv::Point2f normal(-direction.y / static_cast<float>(length), direction.x / static_cast<float>(length));
        cv::Point2f midpoint = (start + end) * 0.5f;
        cv::Point2f toOutside = midpoint - center;
        if (normal.dot(toOutside) < 0.0f) normal *= -1.0f;

        int samples = std::max(8, static_cast<int>(length / 18.0));
        for (int index = 1; index < samples; index++) {
            float ratio = static_cast<float>(index) / static_cast<float>(samples);
            cv::Point2f base = start + direction * ratio;
            cv::Point2f outer = base + normal * 9.0f;
            cv::Point2f inner = base - normal * 9.0f;
            int outerX = ClampInt(static_cast<int>(std::round(outer.x)), 0, gray.cols - 1);
            int outerY = ClampInt(static_cast<int>(std::round(outer.y)), 0, gray.rows - 1);
            int innerX = ClampInt(static_cast<int>(std::round(inner.x)), 0, gray.cols - 1);
            int innerY = ClampInt(static_cast<int>(std::round(inner.y)), 0, gray.rows - 1);
            
            double outerValue = static_cast<double>(gray.ptr<uint8_t>(outerY)[outerX]);
            double innerValue = static_cast<double>(gray.ptr<uint8_t>(innerY)[innerX]);
            outerSum += outerValue;
            outerSquareSum += outerValue * outerValue;
            innerSum += innerValue;
            count++;
        }
    }
    if (count <= 0) return 0.0;

    double outerMean = outerSum / static_cast<double>(count);
    double innerMean = innerSum / static_cast<double>(count);
    double variance = outerSquareSum / static_cast<double>(count) - outerMean * outerMean;
    double outerStdDev = std::sqrt(std::max(0.0, variance));
    double darkScore = ClampDouble((150.0 - outerMean) / 115.0, 0.0, 1.0);
    double uniformScore = ClampDouble((34.0 - outerStdDev) / 34.0, 0.0, 1.0);
    double contrastScore = ClampDouble((innerMean - outerMean + 12.0) / 58.0, 0.0, 1.0);
    return ClampDouble(darkScore * 0.45 + uniformScore * 0.25 + contrastScore * 0.30, 0.0, 1.0);
}

void ResolveMeanStdDevInRect(const cv::Mat &mat, const cv::Rect &rect, double &meanValue, double &stdValue)
{
    cv::Scalar mean, stddev;
    cv::meanStdDev(mat(rect), mean, stddev);
    meanValue = mean[0];
    stdValue = stddev[0];
}

double ResolveEdgeDensityInRect(const cv::Mat &edges, const cv::Rect &rect)
{
    if (edges.empty() || rect.width <= 0 || rect.height <= 0) return 0.0;
    return static_cast<double>(cv::countNonZero(edges(rect))) / static_cast<double>(rect.width * rect.height);
}

void ResolveScreenInteriorMetrics(const cv::Mat &gray, const cv::Mat &edges, const std::vector<cv::Point2f> &points,
    double &interiorScore, double &clutterPenalty)
{
    interiorScore = 0.0;
    clutterPenalty = 0.0;
    if (points.size() != 4 || gray.empty() || edges.empty()) return;

    const int targetWidth = 112;
    const int targetHeight = 72;
    std::vector<cv::Point2f> destination = {
        {0.0f, 0.0f},
        {static_cast<float>(targetWidth - 1), 0.0f},
        {static_cast<float>(targetWidth - 1), static_cast<float>(targetHeight - 1)},
        {0.0f, static_cast<float>(targetHeight - 1)}
    };

    cv::Mat transform = cv::getPerspectiveTransform(points, destination);
    cv::Mat warpedGray, warpedEdges;
    cv::warpPerspective(gray, warpedGray, transform, cv::Size(targetWidth, targetHeight), cv::INTER_LINEAR, cv::BORDER_REPLICATE);
    cv::warpPerspective(edges, warpedEdges, transform, cv::Size(targetWidth, targetHeight), cv::INTER_NEAREST, cv::BORDER_CONSTANT);
    if (warpedGray.empty() || warpedEdges.empty()) return;

    cv::Rect innerRect(8, 7, targetWidth - 16, targetHeight - 14);
    double innerMean = 0.0, innerStdDev = 0.0;
    ResolveMeanStdDevInRect(warpedGray, innerRect, innerMean, innerStdDev);
    double innerEdgeDensity = ResolveEdgeDensityInRect(warpedEdges, innerRect);

    int activeCells = 0, cellCount = 0;
    const int gridColumns = 8, gridRows = 5;
    int cellWidth = innerRect.width / gridColumns;
    int cellHeight = innerRect.height / gridRows;
    for (int row = 0; row < gridRows; row++) {
        for (int column = 0; column < gridColumns; column++) {
            cv::Rect cell(innerRect.x + column * cellWidth, innerRect.y + row * cellHeight, cellWidth, cellHeight);
            double cellMean = 0.0, cellStdDev = 0.0;
            ResolveMeanStdDevInRect(warpedGray, cell, cellMean, cellStdDev);
            double cellEdgeDensity = ResolveEdgeDensityInRect(warpedEdges, cell);
            if (cellStdDev >= 7.0 || cellEdgeDensity >= 0.018) activeCells++;
            cellCount++;
        }
    }

    double activeRatio = cellCount > 0 ? static_cast<double>(activeCells) / static_cast<double>(cellCount) : 0.0;
    double activeScore = ClampDouble((activeRatio - 0.18) / 0.52, 0.0, 1.0);
    double edgeScore = ClampDouble((innerEdgeDensity - 0.012) / 0.085, 0.0, 1.0);
    double textureScore = ClampDouble((innerStdDev - 8.0) / 38.0, 0.0, 1.0);
    interiorScore = ClampDouble(activeScore * 0.48 + edgeScore * 0.30 + textureScore * 0.22, 0.0, 1.0);

    cv::Rect middleRect(10, targetHeight / 4, targetWidth - 20, targetHeight / 2);
    cv::Rect bottomRect(10, targetHeight * 3 / 4, targetWidth - 20, targetHeight / 5);
    double middleMean = 0.0, middleStdDev = 0.0, bottomMean = 0.0, bottomStdDev = 0.0;
    ResolveMeanStdDevInRect(warpedGray, middleRect, middleMean, middleStdDev);
    ResolveMeanStdDevInRect(warpedGray, bottomRect, bottomMean, bottomStdDev);
    double middleEdgeDensity = ResolveEdgeDensityInRect(warpedEdges, middleRect);
    double bottomEdgeDensity = ResolveEdgeDensityInRect(warpedEdges, bottomRect);

    double meanShiftPenalty = ClampDouble((std::abs(bottomMean - middleMean) - 24.0) / 52.0, 0.0, 1.0);
    double textureSpikePenalty = ClampDouble((bottomStdDev - middleStdDev - 10.0) / 36.0, 0.0, 1.0);
    double edgeSpikePenalty = 0.0;
    if (bottomEdgeDensity > middleEdgeDensity * 1.75 && bottomEdgeDensity > 0.055) {
        edgeSpikePenalty = ClampDouble((bottomEdgeDensity - middleEdgeDensity * 1.25) / 0.16, 0.0, 1.0);
    }
    double brightPaperPenalty = bottomMean > middleMean + 34.0 ? ClampDouble((bottomMean - middleMean - 34.0) / 70.0, 0.0, 1.0) : 0.0;
    clutterPenalty = ClampDouble(meanShiftPenalty * 0.32 + textureSpikePenalty * 0.24 + edgeSpikePenalty * 0.26 + brightPaperPenalty * 0.18, 0.0, 1.0);
}

double ResolveCenterScore(const std::vector<cv::Point2f> &points, int width, int height)
{
    double centerX = 0.0, centerY = 0.0;
    for (const cv::Point2f &point : points) {
        centerX += point.x;
        centerY += point.y;
    }
    centerX *= 0.25; centerY *= 0.25;

    double normalizedDx = centerX / static_cast<double>(width) - 0.5;
    double normalizedDy = centerY / static_cast<double>(height) - 0.5;
    double distance = std::sqrt(normalizedDx * normalizedDx + normalizedDy * normalizedDy);
    return ClampDouble(1.0 - distance / 0.55, 0.0, 1.0);
}

double ResolveAreaScore(double areaRatio)
{
    if (areaRatio < 0.025 || areaRatio > 0.94) return 0.0;
    if (areaRatio >= 0.12 && areaRatio <= 0.78) return 1.0;
    if (areaRatio < 0.12) return ClampDouble((areaRatio - 0.025) / 0.095, 0.0, 1.0);
    return ClampDouble((0.94 - areaRatio) / 0.16, 0.0, 1.0);
}

bool ContainsFrameCenter(const std::vector<cv::Point2f> &points, int width, int height)
{
    if (points.size() != 4) return false;
    cv::Point2f center(static_cast<float>(width) * 0.5f, static_cast<float>(height) * 0.5f);
    return cv::pointPolygonTest(points, center, false) >= 0.0;
}

double ResolveCenterCoverageScore(const std::vector<cv::Point2f> &points, int width, int height)
{
    if (points.size() != 4) return 0.0;
    cv::Rect2f bounds = cv::boundingRect(points);
    double centerX = static_cast<double>(width) * 0.5;
    double centerY = static_cast<double>(height) * 0.5;
    double halfWidth = std::max(1.0, static_cast<double>(bounds.width) * 0.5);
    double halfHeight = std::max(1.0, static_cast<double>(bounds.height) * 0.5);
    double normalizedDx = std::abs(centerX - (static_cast<double>(bounds.x) + halfWidth)) / halfWidth;
    double normalizedDy = std::abs(centerY - (static_cast<double>(bounds.y) + halfHeight)) / halfHeight;
    return ClampDouble(1.0 - (normalizedDx + normalizedDy) * 0.5, 0.0, 1.0);
}

double ResolveBoundsFillScore(const std::vector<cv::Point2f> &points)
{
    if (points.size() != 4) return 0.0;
    double polygonArea = std::abs(cv::contourArea(points));
    double boundsArea = std::max(1.0, static_cast<double>(cv::boundingRect(points).area()));
    return ClampDouble(polygonArea / boundsArea, 0.0, 1.0);
}

double ResolveAspectPriorScore(const std::vector<cv::Point2f> &points, const SceneConfig &config)
{
    if (points.size() != 4 || !config.preferScreenAspect) return 0.65;
    double topWidth = cv::norm(points[1] - points[0]);
    double bottomWidth = cv::norm(points[2] - points[3]);
    double leftHeight = cv::norm(points[3] - points[0]);
    double rightHeight = cv::norm(points[2] - points[1]);
    double width = std::max(1.0, (topWidth + bottomWidth) * 0.5);
    double height = std::max(1.0, (leftHeight + rightHeight) * 0.5);
    double ratio = width / height;
    const double targets[] = { 16.0 / 9.0, 9.0 / 16.0, 16.0 / 10.0, 10.0 / 16.0, 4.0 / 3.0, 3.0 / 4.0, 3.0 / 2.0, 2.0 / 3.0 };
    double best = 0.0;
    for (double target : targets) {
        double distance = std::abs(std::log(ratio / target));
        best = std::max(best, ClampDouble(1.0 - distance / 0.45, 0.0, 1.0));
    }
    return best;
}

double ResolveFrameBorderPenalty(const std::vector<cv::Point2f> &points, int width, int height)
{
    if (points.size() != 4) return 0.0;
    cv::Rect2f bounds = cv::boundingRect(points);
    double marginX = static_cast<double>(width) * 0.018;
    double marginY = static_cast<double>(height) * 0.018;
    double penalty = 0.0;
    if (bounds.x <= marginX) penalty += 0.35;
    if (bounds.y <= marginY) penalty += 0.35;
    if (bounds.x + bounds.width >= static_cast<double>(width) - marginX) penalty += 0.35;
    if (bounds.y + bounds.height >= static_cast<double>(height) - marginY) penalty += 0.35;
    return ClampDouble(penalty, 0.0, 1.2);
}

std::vector<cv::Point> ToIntContour(const std::vector<cv::Point2f> &points, int width, int height)
{
    std::vector<cv::Point> result;
    result.reserve(points.size());
    for (const cv::Point2f &point : points) {
        result.emplace_back(
            ClampInt(static_cast<int>(std::round(point.x)), 0, width - 1),
            ClampInt(static_cast<int>(std::round(point.y)), 0, height - 1));
    }
    return result;
}

bool BuildCandidateFromPoints(const std::vector<cv::Point2f> &rawPoints, const cv::Mat &gray, const cv::Mat &edges,
    double contourArea, double imageArea, const SceneConfig &config, QuadCandidate &candidate)
{
    if (rawPoints.size() != 4) return false;

    std::vector<cv::Point2f> ordered = OrderOpenCvFloatQuad(rawPoints);
    std::vector<cv::Point> intContour = ToIntContour(ordered, gray.cols, gray.rows);
    if (!cv::isContourConvex(intContour)) return false;

    DetectQuad quad;
    if (!BuildQuadFromOpenCvPoints(ordered, gray.cols, gray.rows, config, quad)) return false;

    double areaRatio = PolygonArea(quad) / imageArea;
    double areaScore = ResolveAreaScore(areaRatio);
    if (areaScore <= 0.0) return false;

    double centerScore = ResolveCenterScore(ordered, gray.cols, gray.rows);
    double centerCoverageScore = ResolveCenterCoverageScore(ordered, gray.cols, gray.rows);
    bool containsCenter = ContainsFrameCenter(ordered, gray.cols, gray.rows);
    double rectangularity = ResolveBoundsFillScore(ordered);
    double cornerScore = ClampDouble(1.0 - ResolveMaxCornerCosine(ordered) / 0.58, 0.0, 1.0);
    double aspectScore = ResolveAspectPriorScore(ordered, config);
    double borderPenalty = config.preferScreenAspect ? ResolveFrameBorderPenalty(ordered, gray.cols, gray.rows) : 0.0;
    double centerBonus = containsCenter ? 0.45 : 0.0;
    double contourFillScore = ClampDouble(contourArea / std::max(1.0, PolygonArea(quad)), 0.0, 1.0);

    if (!containsCenter && centerScore < 0.46 && !config.preferScreenAspect) return false;
    if (centerScore < 0.30 || centerCoverageScore < 0.20 || rectangularity < 0.42 || cornerScore < 0.12) return false;
    if (config.preferScreenAspect && aspectScore < 0.18) return false;

    double sideSupport = ResolveQuadSideSupport(edges, ordered);
    if (sideSupport < 0.08) return false;
    double sideContinuity = ResolveQuadSideContinuity(edges, ordered);
    double contrast = ResolveBorderContrast(gray, ordered);
    double bezelScore = config.preferScreenAspect ? ResolveBezelSemanticScore(gray, ordered) : 0.0;
    double interiorScore = 0.0;
    double clutterPenalty = 0.0;
    if (config.preferScreenAspect) {
        ResolveScreenInteriorMetrics(gray, edges, ordered, interiorScore, clutterPenalty);
    }

    candidate.points = ordered;
    candidate.areaRatio = areaRatio;
    candidate.rectangularity = rectangularity;
    candidate.sideSupport = sideSupport;
    candidate.sideContinuity = sideContinuity;
    candidate.contrast = contrast;
    candidate.bezelScore = bezelScore;
    candidate.interiorScore = interiorScore;
    candidate.clutterPenalty = clutterPenalty;
    candidate.centerPenalty = 1.0 - centerScore;
    
    candidate.score = aspectScore * 2.1 + sideSupport * 1.45 + sideContinuity * 1.20 +
        rectangularity * 1.30 + cornerScore * 1.05 + areaScore * 1.25 + contourFillScore * 0.85 + 
        centerScore * 0.85 + centerCoverageScore * 0.80 + centerBonus + 
        ClampDouble(contrast / 30.0, 0.0, 1.0) * 0.55 + bezelScore * 1.35 +
        interiorScore * 1.60 - clutterPenalty * 1.80 - borderPenalty;
        
    if (areaRatio >= 0.08 && areaRatio <= 0.86) candidate.score += 0.45;
    if (config.preferScreenAspect && areaRatio >= 0.10 && sideContinuity < 0.10 && bezelScore < 0.30) candidate.score -= 0.65;
    if (config.preferScreenAspect && areaRatio >= 0.32 && interiorScore < 0.26 && bezelScore < 0.45) candidate.score -= 1.20;
    if (config.preferScreenAspect && areaRatio >= 0.28 && clutterPenalty > 0.42) candidate.score -= clutterPenalty * 1.10;
    
    return true;
}

bool BuildCandidateFromApprox(const std::vector<cv::Point> &approx, const cv::Mat &gray, const cv::Mat &edges,
    double contourArea, double imageArea, const SceneConfig &config, QuadCandidate &candidate)
{
    if (approx.size() != 4 || !cv::isContourConvex(approx)) return false;
    std::vector<cv::Point2f> points;
    points.reserve(4);
    for (const cv::Point &point : approx) {
        points.emplace_back(static_cast<float>(point.x), static_cast<float>(point.y));
    }
    return BuildCandidateFromPoints(points, gray, edges, contourArea, imageArea, config, candidate);
}

bool BuildCenteredRectCandidate(const cv::Rect &rect, const cv::Mat &gray, const cv::Mat &edges, double imageArea,
    const SceneConfig &config, QuadCandidate &candidate)
{
    if (rect.width <= 24 || rect.height <= 24) return false;

    double areaRatio = static_cast<double>(rect.area()) / imageArea;
    if (areaRatio < config.minAreaRatio || areaRatio > config.maxAreaRatio) return false;

    std::vector<cv::Point2f> points = {
        {static_cast<float>(rect.x), static_cast<float>(rect.y)},
        {static_cast<float>(rect.x + rect.width), static_cast<float>(rect.y)},
        {static_cast<float>(rect.x + rect.width), static_cast<float>(rect.y + rect.height)},
        {static_cast<float>(rect.x), static_cast<float>(rect.y + rect.height)}
    };
    std::vector<cv::Point2f> ordered = OrderOpenCvFloatQuad(points);

    double centerScore = ResolveCenterScore(ordered, gray.cols, gray.rows);
    double centerCoverageScore = ResolveCenterCoverageScore(ordered, gray.cols, gray.rows);
    bool containsCenter = ContainsFrameCenter(ordered, gray.cols, gray.rows);
    if (!containsCenter && centerScore < 0.52 && !config.preferScreenAspect) return false;

    DetectQuad quad;
    if (!BuildQuadFromOpenCvPoints(ordered, gray.cols, gray.rows, config, quad)) return false;

    double sideSupport = ResolveQuadSideSupport(edges, ordered);
    double sideContinuity = ResolveQuadSideContinuity(edges, ordered);
    double contrast = ResolveBorderContrast(gray, ordered);
    double bezelScore = config.preferScreenAspect ? ResolveBezelSemanticScore(gray, ordered) : 0.0;
    double interiorScore = 0.0, clutterPenalty = 0.0;
    if (config.preferScreenAspect) {
        ResolveScreenInteriorMetrics(gray, edges, ordered, interiorScore, clutterPenalty);
    }
    double aspect = static_cast<double>(rect.width) / std::max(1.0, static_cast<double>(rect.height));
    double aspectRangeScore = aspect >= config.minAspectRatio && aspect <= config.maxAspectRatio ? 1.0 : 0.0;
    double aspectScore = ResolveAspectPriorScore(ordered, config);
    double borderPenalty = config.preferScreenAspect ? ResolveFrameBorderPenalty(ordered, gray.cols, gray.rows) : 0.0;
    if (aspectRangeScore <= 0.0 || centerCoverageScore < 0.24) return false;
    if (config.preferScreenAspect && aspectScore < 0.18) return false;

    candidate.points = ordered;
    candidate.areaRatio = areaRatio;
    candidate.rectangularity = 1.0;
    candidate.sideSupport = sideSupport;
    candidate.sideContinuity = sideContinuity;
    candidate.contrast = contrast;
    candidate.bezelScore = bezelScore;
    candidate.interiorScore = interiorScore;
    candidate.clutterPenalty = clutterPenalty;
    candidate.centerPenalty = 1.0 - centerScore;
    
    candidate.score = aspectScore * 1.8 + ResolveAreaScore(areaRatio) * 1.25 + centerScore * 0.75 +
        centerCoverageScore * 0.85 + sideSupport * 0.80 + sideContinuity * 0.85 +
        ClampDouble(contrast / 34.0, 0.0, 1.0) * 0.45 + bezelScore * 1.10 +
        interiorScore * 1.35 - clutterPenalty * 1.55 + 0.45 - borderPenalty;
        
    if (containsCenter) candidate.score += 0.35;
    if (config.preferScreenAspect && areaRatio >= 0.32 && interiorScore < 0.26 && bezelScore < 0.45) candidate.score -= 1.10;
    if (config.preferScreenAspect && areaRatio >= 0.28 && clutterPenalty > 0.42) candidate.score -= clutterPenalty * 1.00;
    return true;
}

bool BuildCandidateFromRotatedRect(const std::vector<cv::Point> &contour, const cv::Mat &gray, const cv::Mat &edges,
    double contourArea, double imageArea, const SceneConfig &config, QuadCandidate &candidate)
{
    if (contour.size() < 12) return false;
    cv::RotatedRect rect = cv::minAreaRect(contour);
    if (rect.size.width <= 16.0f || rect.size.height <= 16.0f) return false;
    std::vector<cv::Point2f> points(4);
    rect.points(points.data());
    if (!ContainsFrameCenter(OrderOpenCvFloatQuad(points), gray.cols, gray.rows)) return false;
    return BuildCandidateFromPoints(points, gray, edges, contourArea, imageArea, config, candidate);
}

bool BuildRayBoundaryCandidate(const cv::Mat &gray, const cv::Mat &edges, double imageArea, const SceneConfig &config,
    QuadCandidate &candidate)
{
    if (!config.preferScreenAspect || gray.empty() || edges.empty()) return false;

    cv::Mat gradX, gradY;
    cv::Sobel(gray, gradX, CV_16S, 1, 0, 3);
    cv::Sobel(gray, gradY, CV_16S, 0, 1, 3);

    const double pi = 3.14159265358979323846;
    cv::Point2f anchor(static_cast<float>(gray.cols) * 0.5f, static_cast<float>(gray.rows) * 0.5f);
    int maxRadius = static_cast<int>(std::sqrt(static_cast<double>(gray.cols * gray.cols + gray.rows * gray.rows)) * 0.55);
    int minRadius = std::max(18, std::min(gray.cols, gray.rows) / 8);
    int step = std::max(2, std::min(gray.cols, gray.rows) / 180);
    std::vector<cv::Point2f> boundaryPoints;
    boundaryPoints.reserve(72);

    for (int degree = 0; degree < 360; degree += 5) {
        double radian = static_cast<double>(degree) * pi / 180.0;
        double dirX = std::cos(radian);
        double dirY = std::sin(radian);
        cv::Point2f lastHit(-1.0f, -1.0f);
        int lastHitRadius = -1;

        for (int radius = minRadius; radius <= maxRadius; radius += step) {
            int x = static_cast<int>(std::round(anchor.x + static_cast<float>(dirX * radius)));
            int y = static_cast<int>(std::round(anchor.y + static_cast<float>(dirY * radius)));
            if (x <= 2 || y <= 2 || x >= gray.cols - 3 || y >= gray.rows - 3) break;

            int gx = static_cast<int>(gradX.at<int16_t>(y, x));
            int gy = static_cast<int>(gradY.at<int16_t>(y, x));
            double radialGradient = std::abs(static_cast<double>(gx) * dirX + static_cast<double>(gy) * dirY);
            
            // 优化访问
            bool edgeHit = edges.ptr<uint8_t>(y)[x] > 0;
            if (edgeHit || radialGradient >= 34.0) {
                int innerX = ClampInt(static_cast<int>(std::round(anchor.x + static_cast<float>(dirX * (radius - 6)))), 0, gray.cols - 1);
                int innerY = ClampInt(static_cast<int>(std::round(anchor.y + static_cast<float>(dirY * (radius - 6)))), 0, gray.rows - 1);
                int outerX = ClampInt(static_cast<int>(std::round(anchor.x + static_cast<float>(dirX * (radius + 6)))), 0, gray.cols - 1);
                int outerY = ClampInt(static_cast<int>(std::round(anchor.y + static_cast<float>(dirY * (radius + 6)))), 0, gray.rows - 1);
                
                int innerValue = static_cast<int>(gray.ptr<uint8_t>(innerY)[innerX]);
                int outerValue = static_cast<int>(gray.ptr<uint8_t>(outerY)[outerX]);
                if (std::abs(innerValue - outerValue) >= 8 || radialGradient >= 48.0) {
                    lastHit = cv::Point2f(static_cast<float>(x), static_cast<float>(y));
                    lastHitRadius = radius;
                }
            }
        }
        if (lastHitRadius > minRadius) boundaryPoints.push_back(lastHit);
    }

    if (boundaryPoints.size() < 18) return false;
    std::vector<cv::Point2f> hull;
    cv::convexHull(boundaryPoints, hull);
    if (hull.size() < 4) return false;

    cv::RotatedRect rect = cv::minAreaRect(hull);
    if (rect.size.width <= 28.0f || rect.size.height <= 28.0f) return false;
    
    std::vector<cv::Point2f> points(4);
    rect.points(points.data());
    std::vector<cv::Point2f> ordered = OrderOpenCvFloatQuad(points);
    if (!ContainsFrameCenter(ordered, gray.cols, gray.rows)) return false;

    double contourArea = std::abs(cv::contourArea(hull));
    if (!BuildCandidateFromPoints(ordered, gray, edges, contourArea, imageArea, config, candidate)) return false;

    if (candidate.interiorScore < 0.22 && candidate.bezelScore < 0.42) candidate.score -= 1.10;
    else candidate.score += 0.65 + candidate.bezelScore * 0.45 + candidate.sideContinuity * 0.35;
    if (candidate.clutterPenalty > 0.45) candidate.score -= candidate.clutterPenalty * 1.20;
    
    return true;
}

bool BuildProjectionCandidate(const cv::Mat &edges, const cv::Mat &gray, double imageArea, const SceneConfig &config,
    QuadCandidate &candidate)
{
    int marginX = std::max(8, edges.cols / 16);
    int marginY = std::max(8, edges.rows / 16);
    int centerLeft = edges.cols / 4;
    int centerRight = edges.cols * 3 / 4;
    int centerTop = edges.rows / 4;
    int centerBottom = edges.rows * 3 / 4;

    int left = -1, right = -1, top = -1, bottom = -1;
    int minVerticalHits = std::max(6, edges.rows / 42);
    int minHorizontalHits = std::max(6, edges.cols / 42);

    for (int x = centerLeft; x >= marginX; x--) {
        int hits = 0;
        for (int y = marginY; y < edges.rows - marginY; y++) {
            if (edges.ptr<uint8_t>(y)[x] > 0) hits++;
        }
        if (hits >= minVerticalHits) { left = x; break; }
    }
    for (int x = centerRight; x < edges.cols - marginX; x++) {
        int hits = 0;
        for (int y = marginY; y < edges.rows - marginY; y++) {
            if (edges.ptr<uint8_t>(y)[x] > 0) hits++;
        }
        if (hits >= minVerticalHits) { right = x; break; }
    }
    for (int y = centerTop; y >= marginY; y--) {
        int hits = 0;
        const uint8_t* row = edges.ptr<uint8_t>(y);
        for (int x = marginX; x < edges.cols - marginX; x++) {
            if (row[x] > 0) hits++;
        }
        if (hits >= minHorizontalHits) { top = y; break; }
    }
    for (int y = centerBottom; y < edges.rows - marginY; y++) {
        int hits = 0;
        const uint8_t* row = edges.ptr<uint8_t>(y);
        for (int x = marginX; x < edges.cols - marginX; x++) {
            if (row[x] > 0) hits++;
        }
        if (hits >= minHorizontalHits) { bottom = y; break; }
    }

    if (left < 0 || right < 0 || top < 0 || bottom < 0 || right - left < 40 || bottom - top < 40) return false;

    cv::Rect rect(left, top, right - left, bottom - top);
    if (!BuildCenteredRectCandidate(rect, gray, edges, imageArea, config, candidate)) return false;
    candidate.score -= 0.1;
    return true;
}

void AppendContours(const cv::Mat &mask, std::vector<std::vector<cv::Point>> &contours, int retrieveMode)
{
    std::vector<std::vector<cv::Point>> found;
    cv::findContours(mask, found, retrieveMode, cv::CHAIN_APPROX_SIMPLE);
    for (const std::vector<cv::Point> &contour : found) {
        contours.push_back(contour);
    }
}

void NormalizeBinaryMask(cv::Mat &mask)
{
    cv::Mat closeKernel = cv::getStructuringElement(cv::MORPH_RECT, cv::Size(7, 7));
    cv::Mat openKernel = cv::getStructuringElement(cv::MORPH_RECT, cv::Size(3, 3));
    cv::morphologyEx(mask, mask, cv::MORPH_CLOSE, closeKernel);
    cv::morphologyEx(mask, mask, cv::MORPH_OPEN, openKernel);
}

// 注意：此函数已修改为不需要传入 scale，它将直接输出亚像素对齐后的坐标
bool DetectDocumentQuadOpenCv(const uint8_t *buffer, int width, int height, const std::string &scene, DetectQuad &quad)
{
    if (buffer == nullptr || width < 80 || height < 80) {
        LogDetectMiss("invalid_input", static_cast<double>(width), static_cast<double>(height), 0.0);
        return false;
    }

    SceneConfig config = ResolveSceneConfig(scene);
    cv::Mat originalGray(height, width, CV_8UC1, const_cast<uint8_t *>(buffer));
    double scale = 1.0;
    int longSide = std::max(width, height);
    cv::Mat working = originalGray;
    
    // 优化：提高检测的最大边长阈值，减少缩放导致的特征丢失，有利于提高边缘精度
    const double detectMaxSide = 800.0; 
    if (longSide > static_cast<int>(detectMaxSide)) {
        scale = detectMaxSide / static_cast<double>(longSide);
        cv::resize(originalGray, working, cv::Size(), scale, scale, cv::INTER_AREA);
    }

    double grayStdDev = ResolveGrayStdDev(working);
    if (grayStdDev < 4.0) {
        LogDetectMiss("gray_stddev_low", grayStdDev, static_cast<double>(working.cols), static_cast<double>(working.rows));
        return false;
    }

    cv::Mat blurred;
    cv::GaussianBlur(working, blurred, cv::Size(5, 5), 0);

    cv::Mat edges;
    cv::Scalar meanValue = cv::mean(blurred);
    double lowerThreshold = ClampDouble(meanValue[0] * 0.52, 24.0, 92.0);
    double upperThreshold = ClampDouble(meanValue[0] * 1.35, 72.0, 190.0);
    cv::Canny(blurred, edges, lowerThreshold, upperThreshold);

    // 优化：只保留自适应阈值，移除了冗余的 Otsu 二值化，节省大量时间
    cv::Mat adaptiveBinary;
    cv::adaptiveThreshold(blurred, adaptiveBinary, 255, cv::ADAPTIVE_THRESH_MEAN_C, cv::THRESH_BINARY, 31, 5);

    cv::Mat kernel = cv::getStructuringElement(cv::MORPH_RECT, cv::Size(7, 7));
    cv::morphologyEx(edges, edges, cv::MORPH_CLOSE, kernel);
    cv::dilate(edges, edges, cv::getStructuringElement(cv::MORPH_RECT, cv::Size(3, 3)));

    NormalizeBinaryMask(adaptiveBinary);

    double edgeDensity = ResolveEdgeDensity(edges);
    if (edgeDensity < config.minEdgeDensity) {
        LogDetectMiss("edge_density_low", edgeDensity, config.minEdgeDensity, grayStdDev);
        return false;
    }

    double imageArea = static_cast<double>(working.cols * working.rows);
    std::vector<QuadCandidate> candidates;
    QuadCandidate rayCandidate;
    if (BuildRayBoundaryCandidate(working, edges, imageArea, config, rayCandidate)) {
        candidates.push_back(rayCandidate);
    }
    QuadCandidate projectionCandidate;
    if (BuildProjectionCandidate(edges, working, imageArea, config, projectionCandidate)) {
        projectionCandidate.score -= 2.0;
        candidates.push_back(projectionCandidate);
    }

    std::vector<std::vector<cv::Point>> contours;
    // 优化：修改为 RETR_EXTERNAL，只检测外层轮廓，忽略文档上的大量内部文字噪点
    AppendContours(edges, contours, cv::RETR_EXTERNAL);
    AppendContours(adaptiveBinary, contours, cv::RETR_EXTERNAL);

    if (!contours.empty()) {
        std::sort(contours.begin(), contours.end(), [&working, imageArea](const std::vector<cv::Point> &left,
            const std::vector<cv::Point> &right) {
            cv::Rect leftBounds = cv::boundingRect(left);
            cv::Rect rightBounds = cv::boundingRect(right);
            double centerX = static_cast<double>(working.cols) * 0.5;
            double centerY = static_cast<double>(working.rows) * 0.5;
            double leftDx = (static_cast<double>(leftBounds.x) + static_cast<double>(leftBounds.width) * 0.5) / centerX - 1.0;
            double leftDy = (static_cast<double>(leftBounds.y) + static_cast<double>(leftBounds.height) * 0.5) / centerY - 1.0;
            double rightDx = (static_cast<double>(rightBounds.x) + static_cast<double>(rightBounds.width) * 0.5) / centerX - 1.0;
            double rightDy = (static_cast<double>(rightBounds.y) + static_cast<double>(rightBounds.height) * 0.5) / centerY - 1.0;
            double leftCenterScore = ClampDouble(1.0 - std::sqrt(leftDx * leftDx + leftDy * leftDy), 0.0, 1.0);
            double rightCenterScore = ClampDouble(1.0 - std::sqrt(rightDx * rightDx + rightDy * rightDy), 0.0, 1.0);
            double leftAreaScore = ResolveAreaScore(std::abs(cv::contourArea(left)) / imageArea);
            double rightAreaScore = ResolveAreaScore(std::abs(cv::contourArea(right)) / imageArea);
            return (leftAreaScore * 1.3 + leftCenterScore) > (rightAreaScore * 1.3 + rightCenterScore);
        });
        
        if (contours.size() > 48) contours.resize(48);

        // 优化：移除了 epsilons vector 的重分配，使用固定 array
        const std::array<double, 3> epsilons = {0.012, 0.024, 0.044};
        
        for (const std::vector<cv::Point> &contour : contours) {
            double contourArea = std::abs(cv::contourArea(contour));
            if (contourArea < imageArea * 0.012 || contourArea > imageArea * config.maxAreaRatio) continue;
            double perimeter = cv::arcLength(contour, true);
            if (perimeter <= 80.0) continue;

            for (double epsilon : epsilons) {
                std::vector<cv::Point> approx;
                cv::approxPolyDP(contour, approx, perimeter * epsilon, true);
                
                QuadCandidate candidate;
                if (BuildCandidateFromApprox(approx, working, edges, contourArea, imageArea, config, candidate)) {
                    candidates.push_back(candidate);
                }
                
                // 优化：提前退出逻辑。如果已经找到完美的四边形，不继续使用更大的 epsilon
                if (approx.size() == 4 && cv::isContourConvex(approx)) break; 
                // 如果顶点数已经太少，更大的 epsilon 也没意义
                if (approx.size() < 4) break; 
            }

            std::vector<cv::Point> hull;
            cv::convexHull(contour, hull);
            if (hull.size() >= 4) {
                double hullPerimeter = cv::arcLength(hull, true);
                std::vector<cv::Point> hullApprox;
                cv::approxPolyDP(hull, hullApprox, hullPerimeter * 0.024, true);
                QuadCandidate hullCandidate;
                if (BuildCandidateFromApprox(hullApprox, working, edges, std::abs(cv::contourArea(hull)), imageArea, config, hullCandidate)) {
                    hullCandidate.score += 0.45;
                    candidates.push_back(hullCandidate);
                }
            }

            QuadCandidate rectCandidate;
            if (BuildCandidateFromRotatedRect(contour, working, edges, contourArea, imageArea, config, rectCandidate)) {
                rectCandidate.score -= 0.35;
                candidates.push_back(rectCandidate);
            }

            cv::Rect bounds = cv::boundingRect(contour);
            QuadCandidate boundsCandidate;
            if (BuildCenteredRectCandidate(bounds, working, edges, imageArea, config, boundsCandidate)) {
                boundsCandidate.score -= 1.0;
                candidates.push_back(boundsCandidate);
            }
            if (candidates.size() >= 18) break;
        }
    }

    if (candidates.empty()) {
        LogDetectMiss("candidates_empty", edgeDensity, static_cast<double>(contours.size()), grayStdDev);
        return false;
    }

    std::sort(candidates.begin(), candidates.end(), [](const QuadCandidate &left, const QuadCandidate &right) {
        return left.score > right.score;
    });

    // --- 核心精度优化：还原真实比例并进行亚像素级角点精细化定位 ---
    const QuadCandidate &bestCandidate = candidates[0];
    
    // 1. 将在缩略图中找到的角点还原到高清原图坐标系
    double inverseScale = 1.0 / scale;
    std::vector<cv::Point2f> preciseCorners;
    preciseCorners.reserve(4);
    for (const auto &pt : bestCandidate.points) {
        preciseCorners.emplace_back(static_cast<float>(pt.x * inverseScale), static_cast<float>(pt.y * inverseScale));
    }

    // 2. 利用 cv::cornerSubPix 在没有模糊、没有降采样的原图 (originalGray) 上需找极度精准的物理边缘交点
    // 动态搜索窗口：如果缩放比例越大，初始误差可能越大，搜索框相应放大
    int winHalfSize = std::max(5, static_cast<int>(4.0 / scale)); 
    cv::Size winSize(winHalfSize, winHalfSize);
    cv::Size zeroZone(-1, -1);
    cv::TermCriteria criteria(cv::TermCriteria::EPS + cv::TermCriteria::MAX_ITER, 40, 0.001);
    
    // 该函数会自动将 preciseCorners 数组内部的坐标移动到最精确的角点位置
    cv::cornerSubPix(originalGray, preciseCorners, winSize, zeroZone, criteria);

    // 3. 构建并输出最终的四边形
    DetectQuad resultQuad;
    if (!BuildQuadFromOpenCvPoints(preciseCorners, width, height, config, resultQuad)) {
        LogDetectMiss("final_quad_invalid", bestCandidate.score, bestCandidate.areaRatio, bestCandidate.sideSupport);
        return false;
    }
    
    resultQuad.confidence = ClampDouble(0.28 + bestCandidate.score * 0.13, 0.0, 0.98);
    if (resultQuad.confidence < config.minConfidence) {
        LogDetectMiss("confidence_low", resultQuad.confidence, config.minConfidence, bestCandidate.score);
        return false;
    }

    // 归一化为 0~1 的输出格式
    NormalizeOutput(resultQuad, width, height);
    quad = resultQuad;
    
    return true;
}
#endif

} // namespace

bool DetectDocumentQuad(const uint8_t *buffer, int width, int height, const std::string &scene, DetectQuad &quad)
{
    (void)buffer;
    (void)width;
    (void)height;
    (void)scene;
    (void)quad;
#ifdef HAVE_KTT_OPENCV
    bool detected = DetectDocumentQuadOpenCv(buffer, width, height, scene, quad);
    if (detected) {
        g_lastDetectDebug = "detected";
    }
    return detected;
#else
    g_lastDetectDebug = "opencv_disabled";
    return false;
#endif
}

std::string GetLastDetectDebug()
{
    return g_lastDetectDebug;
}

bool WarpDocumentPerspective(const std::string &inputPath, const std::string &outputPath, const DetectQuad &quad,
    const std::string &scene)
{
    (void)scene;
#ifndef HAVE_KTT_OPENCV
    (void)inputPath;
    (void)outputPath;
    (void)quad;
    return false;
#else
    cv::Mat source = cv::imread(inputPath, cv::IMREAD_COLOR);
    if (source.empty()) return false;

    std::vector<cv::Point2f> srcPoints = {
        {static_cast<float>(quad.leftTop.x * source.cols), static_cast<float>(quad.leftTop.y * source.rows)},
        {static_cast<float>(quad.rightTop.x * source.cols), static_cast<float>(quad.rightTop.y * source.rows)},
        {static_cast<float>(quad.rightBottom.x * source.cols), static_cast<float>(quad.rightBottom.y * source.rows)},
        {static_cast<float>(quad.leftBottom.x * source.cols), static_cast<float>(quad.leftBottom.y * source.rows)}
    };

    double topWidth = cv::norm(srcPoints[1] - srcPoints[0]);
    double bottomWidth = cv::norm(srcPoints[2] - srcPoints[3]);
    double leftHeight = cv::norm(srcPoints[3] - srcPoints[0]);
    double rightHeight = cv::norm(srcPoints[2] - srcPoints[1]);
    int targetWidth = ClampInt(static_cast<int>(std::round(std::max(topWidth, bottomWidth))), 160, 2400);
    int targetHeight = ClampInt(static_cast<int>(std::round(std::max(leftHeight, rightHeight))), 120, 1800);

    std::vector<cv::Point2f> dstPoints = {
        {0.0f, 0.0f},
        {static_cast<float>(targetWidth - 1), 0.0f},
        {static_cast<float>(targetWidth - 1), static_cast<float>(targetHeight - 1)},
        {0.0f, static_cast<float>(targetHeight - 1)}
    };

    cv::Mat transform = cv::getPerspectiveTransform(srcPoints, dstPoints);
    cv::Mat output;
    cv::warpPerspective(source, output, transform, cv::Size(targetWidth, targetHeight), cv::INTER_LINEAR, cv::BORDER_REPLICATE);
    if (output.empty()) return false;

    std::vector<int> params = {cv::IMWRITE_JPEG_QUALITY, 92};
    return cv::imwrite(outputPath, output, params);
#endif
}

bool IsOpenCvEnabled()
{
#ifdef HAVE_KTT_OPENCV
    return true;
#else
    return false;
#endif
}

int ProbeOpenCvEdgeCount(const uint8_t *buffer, int width, int height)
{
#ifndef HAVE_KTT_OPENCV
    (void)buffer;
    (void)width;
    (void)height;
    return -1;
#else
    if (buffer == nullptr || width <= 0 || height <= 0) return -1;
    cv::Mat gray(height, width, CV_8UC1, const_cast<uint8_t *>(buffer));
    cv::Mat blurred;
    cv::GaussianBlur(gray, blurred, cv::Size(5, 5), 0);
    cv::Mat edges;
    cv::Canny(blurred, edges, 50, 150);
    return cv::countNonZero(edges);
#endif
}
