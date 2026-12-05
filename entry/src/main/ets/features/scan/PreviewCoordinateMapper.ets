import { DetectPoint, DetectQuad } from './DocumentDetectService'

export class PreviewViewport {
  x: number = 0
  y: number = 0
  width: number = 0
  height: number = 0

  constructor(x: number, y: number, width: number, height: number) {
    this.x = x
    this.y = y
    this.width = width
    this.height = height
  }
}

export class PreviewCoordinateMapper {
  static resolveViewport(
    offsetX: number,
    offsetY: number,
    previewWidth: number,
    previewHeight: number,
    fallbackWidth: number,
    fallbackHeight: number
  ): PreviewViewport {
    const width = previewWidth > 0 ? previewWidth : fallbackWidth
    const height = previewHeight > 0 ? previewHeight : fallbackHeight
    return new PreviewViewport(offsetX, offsetY, Math.max(0, width), Math.max(0, height))
  }

  static mapQuadToPreview(quad: DetectQuad | null, viewport: PreviewViewport): DetectQuad | null {
    if (!quad || viewport.width <= 0 || viewport.height <= 0) {
      return quad
    }

    const rotation = PreviewCoordinateMapper.resolveRotation(quad.sourceWidth, quad.sourceHeight, viewport.width, viewport.height)
    if (rotation === 90) {
      return new DetectQuad(
        PreviewCoordinateMapper.rotateClockwise(quad.leftBottom),
        PreviewCoordinateMapper.rotateClockwise(quad.leftTop),
        PreviewCoordinateMapper.rotateClockwise(quad.rightTop),
        PreviewCoordinateMapper.rotateClockwise(quad.rightBottom),
        quad.confidence,
        quad.sourceHeight,
        quad.sourceWidth,
        quad.timestamp
      )
    }

    if (rotation === 270) {
      return new DetectQuad(
        PreviewCoordinateMapper.rotateCounterClockwise(quad.rightTop),
        PreviewCoordinateMapper.rotateCounterClockwise(quad.rightBottom),
        PreviewCoordinateMapper.rotateCounterClockwise(quad.leftBottom),
        PreviewCoordinateMapper.rotateCounterClockwise(quad.leftTop),
        quad.confidence,
        quad.sourceHeight,
        quad.sourceWidth,
        quad.timestamp
      )
    }

    if (rotation === 180) {
      return new DetectQuad(
        PreviewCoordinateMapper.rotateHalfTurn(quad.rightBottom),
        PreviewCoordinateMapper.rotateHalfTurn(quad.leftBottom),
        PreviewCoordinateMapper.rotateHalfTurn(quad.leftTop),
        PreviewCoordinateMapper.rotateHalfTurn(quad.rightTop),
        quad.confidence,
        quad.sourceWidth,
        quad.sourceHeight,
        quad.timestamp
      )
    }

    return quad
  }

  private static resolveRotation(sourceWidth: number, sourceHeight: number, targetWidth: number, targetHeight: number): number {
    if (sourceWidth <= 0 || sourceHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) {
      return 0
    }

    const sourceLandscape = sourceWidth >= sourceHeight
    const targetLandscape = targetWidth >= targetHeight
    if (sourceLandscape === targetLandscape) {
      return 0
    }

    // 后置相机竖屏预览常见为横向检测帧旋转到竖向 Surface。
    if (sourceLandscape && !targetLandscape) {
      return 90
    }
    return 270
  }

  private static rotateClockwise(point: DetectPoint): DetectPoint {
    return new DetectPoint(PreviewCoordinateMapper.clamp01(1 - point.y), PreviewCoordinateMapper.clamp01(point.x))
  }

  private static rotateCounterClockwise(point: DetectPoint): DetectPoint {
    return new DetectPoint(PreviewCoordinateMapper.clamp01(point.y), PreviewCoordinateMapper.clamp01(1 - point.x))
  }

  private static rotateHalfTurn(point: DetectPoint): DetectPoint {
    return new DetectPoint(PreviewCoordinateMapper.clamp01(1 - point.x), PreviewCoordinateMapper.clamp01(1 - point.y))
  }

  private static clamp01(value: number): number {
    return Math.max(0, Math.min(1, value))
  }
}
