/**
 * 裁剪覆盖层组件
 * 严格对标 ktt-android CropOverlayView.kt
 * 使用 onTouch 直接处理触摸事件（对标安卓 onTouchEvent），不使用 PanGesture
 */

/**
 * 裁剪区域
 */
export interface CropRect {
  left: number
  top: number
  right: number
  bottom: number
}

/**
 * 触摸模式
 */
enum TouchMode {
  NONE,
  DRAG,           // 拖动整个裁剪框
  RESIZE_LEFT,
  RESIZE_RIGHT,
  RESIZE_TOP,
  RESIZE_BOTTOM,
  RESIZE_TOP_LEFT,
  RESIZE_TOP_RIGHT,
  RESIZE_BOTTOM_LEFT,
  RESIZE_BOTTOM_RIGHT
}

@Component
export struct CropOverlayComponent {
  // 覆盖层尺寸（父组件会铺满预览容器）
  @Prop imageWidth: number = 0
  @Prop imageHeight: number = 0
  // 实际图片在覆盖层内的显示边界，裁剪框只能在这个范围内移动
  @Prop limitLeft: number = 0
  @Prop limitTop: number = 0
  @Prop limitRight: number = 0
  @Prop limitBottom: number = 0

  // 裁剪区域（相对于覆盖层的 vp 坐标）
  @Link cropRect: CropRect

  // 裁剪区域变化回调
  onCropRectChanged?: (rect: CropRect) => void

  // 最小裁剪尺寸
  private minCropSize: number = 50
  // 触摸检测阈值（对标安卓 48dp，vp 与 dp 1:1）
  private touchThreshold: number = 30
  // 角落线条长度
  private cornerLength: number = 20

  // 触摸状态
  @State private touchMode: TouchMode = TouchMode.NONE
  private lastTouchX: number = 0
  private lastTouchY: number = 0

  build() {
    Stack() {
      // ========== 视觉层：不响应触摸 ==========
      Stack() {
        this.OverlayMask()
        this.CropBorder()
        this.GridLines()
        this.CornerHandles()
      }
      .width('100%')
      .height('100%')
      .hitTestBehavior(HitTestMode.None)
    }
    .width('100%')
    .height('100%')
    .onTouch((event: TouchEvent) => {
      this.handleTouch(event)
      event.stopPropagation()
    })
  }

  /**
   * 触摸事件处理 — 对标安卓 CropOverlayView.onTouchEvent
   */
  private handleTouch(event: TouchEvent): void {
    switch (event.type) {
      case TouchType.Down: {
        if (event.touches.length === 0) {
          break
        }
        const touch = event.touches[0]
        this.touchMode = this.detectTouchMode(touch.x, touch.y)
        this.lastTouchX = touch.x
        this.lastTouchY = touch.y
        break
      }
      case TouchType.Move: {
        if (this.touchMode !== TouchMode.NONE && event.touches.length > 0) {
          const touch = event.touches[0]
          const dx = touch.x - this.lastTouchX
          const dy = touch.y - this.lastTouchY
          this.handleMove(dx, dy)
          this.lastTouchX = touch.x
          this.lastTouchY = touch.y
          if (this.onCropRectChanged) {
            this.onCropRectChanged(this.cropRect)
          }
        }
        break
      }
      case TouchType.Up:
      case TouchType.Cancel:
        this.touchMode = TouchMode.NONE
        break
    }
  }

  // ========== 视觉绘制 ==========

  @Builder
  OverlayMask() {
    // 上方遮罩
    Column()
      .width('100%')
      .height(Math.max(0, this.cropRect.top))
      .backgroundColor('#80000000')
      .position({ x: 0, y: 0 })

    // 下方遮罩
    Column()
      .width('100%')
      .height(Math.max(0, this.imageHeight - this.cropRect.bottom))
      .backgroundColor('#80000000')
      .position({ x: 0, y: this.cropRect.bottom })

    // 左侧遮罩
    Column()
      .width(Math.max(0, this.cropRect.left))
      .height(Math.max(0, this.cropRect.bottom - this.cropRect.top))
      .backgroundColor('#80000000')
      .position({ x: 0, y: this.cropRect.top })

    // 右侧遮罩
    Column()
      .width(Math.max(0, this.imageWidth - this.cropRect.right))
      .height(Math.max(0, this.cropRect.bottom - this.cropRect.top))
      .backgroundColor('#80000000')
      .position({ x: this.cropRect.right, y: this.cropRect.top })
  }

  @Builder
  CropBorder() {
    Column()
      .width(Math.max(0, this.cropRect.right - this.cropRect.left))
      .height(Math.max(0, this.cropRect.bottom - this.cropRect.top))
      .border({ width: 2, color: Color.White })
      .position({ x: this.cropRect.left, y: this.cropRect.top })
  }

  @Builder
  GridLines() {
    // 垂直线1
    Column().width(1).height(this.cropRect.bottom - this.cropRect.top).backgroundColor('#80FFFFFF')
      .position({
        x: this.cropRect.left + (this.cropRect.right - this.cropRect.left) / 3,
        y: this.cropRect.top
      })
    // 垂直线2
    Column().width(1).height(this.cropRect.bottom - this.cropRect.top).backgroundColor('#80FFFFFF')
      .position({
        x: this.cropRect.left + (this.cropRect.right - this.cropRect.left) * 2 / 3,
        y: this.cropRect.top
      })
    // 水平线1
    Column().width(this.cropRect.right - this.cropRect.left).height(1).backgroundColor('#80FFFFFF')
      .position({
        x: this.cropRect.left,
        y: this.cropRect.top + (this.cropRect.bottom - this.cropRect.top) / 3
      })
    // 水平线2
    Column().width(this.cropRect.right - this.cropRect.left).height(1).backgroundColor('#80FFFFFF')
      .position({
        x: this.cropRect.left,
        y: this.cropRect.top + (this.cropRect.bottom - this.cropRect.top) * 2 / 3
      })
  }

  @Builder
  CornerHandles() {
    this.CornerHandle(this.cropRect.left, this.cropRect.top, 'topLeft')
    this.CornerHandle(this.cropRect.right, this.cropRect.top, 'topRight')
    this.CornerHandle(this.cropRect.left, this.cropRect.bottom, 'bottomLeft')
    this.CornerHandle(this.cropRect.right, this.cropRect.bottom, 'bottomRight')
  }

  @Builder
  CornerHandle(x: number, y: number, corner: 'topLeft' | 'topRight' | 'bottomLeft' | 'bottomRight') {
    Stack() {
      Column().width(this.cornerLength).height(4).backgroundColor(Color.White).borderRadius(2)
      Column().width(4).height(this.cornerLength).backgroundColor(Color.White).borderRadius(2)
    }
    .alignContent(this.getCornerAlignment(corner))
    .width(this.cornerLength)
    .height(this.cornerLength)
    .position({ x: this.getCornerX(x, corner), y: this.getCornerY(y, corner) })
  }

  private getCornerAlignment(corner: string): Alignment {
    switch (corner) {
      case 'topLeft': return Alignment.TopStart
      case 'topRight': return Alignment.TopEnd
      case 'bottomLeft': return Alignment.BottomStart
      case 'bottomRight': return Alignment.BottomEnd
      default: return Alignment.TopStart
    }
  }

  private getCornerX(x: number, corner: string): number {
    return (corner === 'topLeft' || corner === 'bottomLeft') ? x - 2 : x - this.cornerLength + 2
  }

  private getCornerY(y: number, corner: string): number {
    return (corner === 'topLeft' || corner === 'topRight') ? y - 2 : y - this.cornerLength + 2
  }

  // ========== 触摸检测 ==========

  private detectTouchMode(x: number, y: number): TouchMode {
    // 检测四个角（优先）
    if (this.isNearPoint(x, y, this.cropRect.left, this.cropRect.top)) return TouchMode.RESIZE_TOP_LEFT
    if (this.isNearPoint(x, y, this.cropRect.right, this.cropRect.top)) return TouchMode.RESIZE_TOP_RIGHT
    if (this.isNearPoint(x, y, this.cropRect.left, this.cropRect.bottom)) return TouchMode.RESIZE_BOTTOM_LEFT
    if (this.isNearPoint(x, y, this.cropRect.right, this.cropRect.bottom)) return TouchMode.RESIZE_BOTTOM_RIGHT

    // 检测四条边
    if (this.isNearEdge(x, this.cropRect.left) && y > this.cropRect.top && y < this.cropRect.bottom)
      return TouchMode.RESIZE_LEFT
    if (this.isNearEdge(x, this.cropRect.right) && y > this.cropRect.top && y < this.cropRect.bottom)
      return TouchMode.RESIZE_RIGHT
    if (this.isNearEdge(y, this.cropRect.top) && x > this.cropRect.left && x < this.cropRect.right)
      return TouchMode.RESIZE_TOP
    if (this.isNearEdge(y, this.cropRect.bottom) && x > this.cropRect.left && x < this.cropRect.right)
      return TouchMode.RESIZE_BOTTOM

    // 裁剪区域内部 → 拖动
    if (x >= this.cropRect.left && x <= this.cropRect.right &&
      y >= this.cropRect.top && y <= this.cropRect.bottom) {
      return TouchMode.DRAG
    }

    return TouchMode.NONE
  }

  private isNearPoint(x: number, y: number, px: number, py: number): boolean {
    return Math.abs(x - px) < this.touchThreshold && Math.abs(y - py) < this.touchThreshold
  }

  private isNearEdge(value: number, edge: number): boolean {
    return Math.abs(value - edge) < this.touchThreshold
  }

  // ========== 移动处理（对标安卓 handleMove） ==========

  private handleMove(dx: number, dy: number): void {
    const boundLeft = this.getBoundLeft()
    const boundTop = this.getBoundTop()
    const boundRight = this.getBoundRight()
    const boundBottom = this.getBoundBottom()
    switch (this.touchMode) {
      case TouchMode.DRAG:
        this.handleDrag(dx, dy)
        break
      case TouchMode.RESIZE_LEFT:
        this.cropRect.left = this.clamp(this.cropRect.left + dx, boundLeft, this.cropRect.right - this.minCropSize)
        break
      case TouchMode.RESIZE_RIGHT:
        this.cropRect.right = this.clamp(this.cropRect.right + dx, this.cropRect.left + this.minCropSize, boundRight)
        break
      case TouchMode.RESIZE_TOP:
        this.cropRect.top = this.clamp(this.cropRect.top + dy, boundTop, this.cropRect.bottom - this.minCropSize)
        break
      case TouchMode.RESIZE_BOTTOM:
        this.cropRect.bottom = this.clamp(this.cropRect.bottom + dy, this.cropRect.top + this.minCropSize, boundBottom)
        break
      case TouchMode.RESIZE_TOP_LEFT:
        this.cropRect.left = this.clamp(this.cropRect.left + dx, boundLeft, this.cropRect.right - this.minCropSize)
        this.cropRect.top = this.clamp(this.cropRect.top + dy, boundTop, this.cropRect.bottom - this.minCropSize)
        break
      case TouchMode.RESIZE_TOP_RIGHT:
        this.cropRect.right = this.clamp(this.cropRect.right + dx, this.cropRect.left + this.minCropSize, boundRight)
        this.cropRect.top = this.clamp(this.cropRect.top + dy, boundTop, this.cropRect.bottom - this.minCropSize)
        break
      case TouchMode.RESIZE_BOTTOM_LEFT:
        this.cropRect.left = this.clamp(this.cropRect.left + dx, boundLeft, this.cropRect.right - this.minCropSize)
        this.cropRect.bottom = this.clamp(this.cropRect.bottom + dy, this.cropRect.top + this.minCropSize, boundBottom)
        break
      case TouchMode.RESIZE_BOTTOM_RIGHT:
        this.cropRect.right = this.clamp(this.cropRect.right + dx, this.cropRect.left + this.minCropSize, boundRight)
        this.cropRect.bottom = this.clamp(this.cropRect.bottom + dy, this.cropRect.top + this.minCropSize, boundBottom)
        break
      default:
        break
    }

    // 触发 @Link 更新
    this.cropRect = {
      left: this.cropRect.left,
      top: this.cropRect.top,
      right: this.cropRect.right,
      bottom: this.cropRect.bottom
    }
  }

  private handleDrag(dx: number, dy: number): void {
    const boundLeft = this.getBoundLeft()
    const boundTop = this.getBoundTop()
    const boundRight = this.getBoundRight()
    const boundBottom = this.getBoundBottom()

    let newLeft = this.cropRect.left + dx
    let newTop = this.cropRect.top + dy
    let newRight = this.cropRect.right + dx
    let newBottom = this.cropRect.bottom + dy

    if (newLeft < boundLeft) { newRight += boundLeft - newLeft; newLeft = boundLeft }
    if (newRight > boundRight) { newLeft -= (newRight - boundRight); newRight = boundRight }
    if (newTop < boundTop) { newBottom += boundTop - newTop; newTop = boundTop }
    if (newBottom > boundBottom) { newTop -= (newBottom - boundBottom); newBottom = boundBottom }

    this.cropRect.left = newLeft
    this.cropRect.top = newTop
    this.cropRect.right = newRight
    this.cropRect.bottom = newBottom
  }

  private clamp(value: number, min: number, max: number): number {
    return Math.max(min, Math.min(max, value))
  }

  private getBoundLeft(): number {
    return this.limitRight > this.limitLeft ? this.limitLeft : 0
  }

  private getBoundTop(): number {
    return this.limitBottom > this.limitTop ? this.limitTop : 0
  }

  private getBoundRight(): number {
    return this.limitRight > this.limitLeft ? this.limitRight : this.imageWidth
  }

  private getBoundBottom(): number {
    return this.limitBottom > this.limitTop ? this.limitBottom : this.imageHeight
  }

  // ========== 公共方法 ==========

  getCropRectRatio(): CropRect {
    if (this.imageWidth === 0 || this.imageHeight === 0) {
      return { left: 0, top: 0, right: 1, bottom: 1 }
    }
    return {
      left: this.cropRect.left / this.imageWidth,
      top: this.cropRect.top / this.imageHeight,
      right: this.cropRect.right / this.imageWidth,
      bottom: this.cropRect.bottom / this.imageHeight
    }
  }

  resetCropRect(): void {
    this.cropRect = { left: 0, top: 0, right: this.imageWidth, bottom: this.imageHeight }
    if (this.onCropRectChanged) {
      this.onCropRectChanged(this.cropRect)
    }
  }
}
