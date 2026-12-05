import { DetectPoint, DetectQuad } from './DocumentDetectService'

@Component
export struct DocumentDetectOverlay {
  @Prop quad: DetectQuad | null = null
  @Prop isStable: boolean = false
  @Prop statusText: string = '正在实时检测内容'
  @Prop previewX: number = 0
  @Prop previewY: number = 0
  @Prop previewWidth: number = 0
  @Prop previewHeight: number = 0
  @State areaWidth: number = 0
  @State areaHeight: number = 0

  private getPointX(point: DetectPoint): number {
    return this.getContentX() + point.x * this.getContentWidth()
  }

  private getPointY(point: DetectPoint): number {
    return this.getContentY() + point.y * this.getContentHeight()
  }

  private getContentX(): number {
    return Math.max(0, this.previewX)
  }

  private getContentY(): number {
    return Math.max(0, this.previewY)
  }

  private getContentWidth(): number {
    if (this.previewWidth > 0) {
      return Math.min(this.previewWidth, Math.max(0, this.areaWidth - this.getContentX()))
    }
    return this.areaWidth
  }

  private getContentHeight(): number {
    if (this.previewHeight > 0) {
      return Math.min(this.previewHeight, Math.max(0, this.areaHeight - this.getContentY()))
    }
    return this.areaHeight
  }

  private getLineLength(start: DetectPoint, end: DetectPoint): number {
    const dx = this.getPointX(end) - this.getPointX(start)
    const dy = this.getPointY(end) - this.getPointY(start)
    return Math.max(1, Math.sqrt(dx * dx + dy * dy))
  }

  private getLineAngle(start: DetectPoint, end: DetectPoint): number {
    const dx = this.getPointX(end) - this.getPointX(start)
    const dy = this.getPointY(end) - this.getPointY(start)
    return Math.atan2(dy, dx) * 180 / Math.PI
  }

  private getLineCenterX(start: DetectPoint, end: DetectPoint): number {
    return (this.getPointX(start) + this.getPointX(end)) / 2
  }

  private getLineCenterY(start: DetectPoint, end: DetectPoint): number {
    return (this.getPointY(start) + this.getPointY(end)) / 2
  }

  private getMinX(): number {
    if (!this.quad) {
      return 0
    }
    return Math.min(this.quad.leftTop.x, this.quad.leftBottom.x)
  }

  private getMaxX(): number {
    if (!this.quad) {
      return 0
    }
    return Math.max(this.quad.rightTop.x, this.quad.rightBottom.x)
  }

  private getMinY(): number {
    if (!this.quad) {
      return 0
    }
    return Math.min(this.quad.leftTop.y, this.quad.rightTop.y)
  }

  private getMaxY(): number {
    if (!this.quad) {
      return 0
    }
    return Math.max(this.quad.leftBottom.y, this.quad.rightBottom.y)
  }

  private getBoxX(): number {
    return this.getContentX() + this.getMinX() * this.getContentWidth()
  }

  private getBoxY(): number {
    return this.getContentY() + this.getMinY() * this.getContentHeight()
  }

  private getBoxWidth(): number {
    return Math.max(1, (this.getMaxX() - this.getMinX()) * this.getContentWidth())
  }

  private getBoxHeight(): number {
    return Math.max(1, (this.getMaxY() - this.getMinY()) * this.getContentHeight())
  }

  private getBorderColor(): string {
    return this.isStable ? '#32D46B' : '#FFD54A'
  }

  private getBackgroundColor(): string {
    return this.isStable ? '#1432D46B' : '#10FFD54A'
  }

  private getStatusBackgroundColor(): string {
    return this.isStable ? '#CC1FA653' : '#CC9B6A00'
  }

  @Builder
  private EdgeLine(start: DetectPoint, end: DetectPoint) {
    Row()
      .width(this.getLineLength(start, end))
      .height(3)
      .backgroundColor(this.getBorderColor())
      .borderRadius(1.5)
      .position({
        x: this.getLineCenterX(start, end) - this.getLineLength(start, end) / 2,
        y: this.getLineCenterY(start, end) - 1.5
      })
      .rotate({ angle: this.getLineAngle(start, end) })
  }

  @Builder
  private CornerPoint(point: DetectPoint) {
    Circle()
      .width(10)
      .height(10)
      .fill(this.getBorderColor())
      .position({
        x: this.getPointX(point) - 5,
        y: this.getPointY(point) - 5
      })
  }

  build() {
    Stack() {
      if (this.quad && this.areaWidth > 0 && this.areaHeight > 0) {
        Row()
          .width(this.getBoxWidth())
          .height(this.getBoxHeight())
          .backgroundColor(this.getBackgroundColor())
          .borderRadius(12)
          .position({ x: this.getBoxX(), y: this.getBoxY() })

        this.EdgeLine(this.quad.leftTop, this.quad.rightTop)
        this.EdgeLine(this.quad.rightTop, this.quad.rightBottom)
        this.EdgeLine(this.quad.rightBottom, this.quad.leftBottom)
        this.EdgeLine(this.quad.leftBottom, this.quad.leftTop)

        this.CornerPoint(this.quad.leftTop)
        this.CornerPoint(this.quad.rightTop)
        this.CornerPoint(this.quad.rightBottom)
        this.CornerPoint(this.quad.leftBottom)
      }

    }
    .width('100%')
    .height('100%')
    .hitTestBehavior(HitTestMode.None)
    .onAreaChange((_: Area, newArea: Area) => {
      this.areaWidth = newArea.width as number
      this.areaHeight = newArea.height as number
    })
  }
}
