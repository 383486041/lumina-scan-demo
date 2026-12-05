import { onEventObject } from '@umeng/analytics'

const MAX_EVENT_LOGS = 10

class MenuPoint {
  x: number = 0
  y: number = 0
}

interface DebugMenuItem {
  label: string
  action: () => void
}

@Component
export struct DebugFloatingBall {
  @Prop panelBottomOffset: number = 0
  @State private isExpanded: boolean = false
  @State private isLogPanel: boolean = false
  @State private logText: string = ''
  @State private eventLogs: string[] = []
  @State private testCount: number = 0
  @State private ballX: number = 16
  @State private ballY: number = 220
  @State private rootWidth: number = 360
  @State private rootHeight: number = 760
  @State private suppressClick: boolean = false
  private isDragging: boolean = false
  private panStartX: number = 0
  private panStartY: number = 0

  private readonly BALL_SIZE: number = 44
  private readonly BALL_WIDTH: number = 230
  private readonly EDGE_MARGIN: number = 12
  private readonly MENU_TOP: number = 56
  private readonly MENU_BOTTOM_GAP: number = 32
  private readonly DRAG_THRESHOLD: number = 6

  private clamp(value: number, min: number, max: number): number {
    return Math.min(Math.max(value, min), max)
  }

  private resolveLength(value: Length): number {
    if (typeof value === 'number') {
      return value
    }
    if (typeof value === 'string') {
      const parsed = Number(value.replace('px', '').replace('vp', '').trim())
      return Number.isFinite(parsed) ? parsed : 0
    }
    return 0
  }

  private getMaxBallX(): number {
    return Math.max(this.EDGE_MARGIN, this.rootWidth - this.BALL_SIZE - this.EDGE_MARGIN)
  }

  private getMaxBallY(): number {
    const reservedBottom = Math.max(this.MENU_BOTTOM_GAP + this.panelBottomOffset, this.panelBottomOffset)
    return Math.max(this.MENU_TOP, this.rootHeight - this.BALL_SIZE - reservedBottom)
  }

  private keepBallInBounds(): void {
    this.ballX = this.clamp(this.ballX, this.EDGE_MARGIN, this.getMaxBallX())
    this.ballY = this.clamp(this.ballY, this.MENU_TOP, this.getMaxBallY())
  }

  private closePanels(): void {
    this.isExpanded = false
    this.isLogPanel = false
    this.logText = ''
    this.isDragging = false
    this.suppressClick = false
  }

  private snapToEdge(): void {
    const left = this.EDGE_MARGIN
    const right = this.getMaxBallX()
    const center = this.ballX + this.BALL_SIZE / 2
    this.ballX = center < this.rootWidth / 2 ? left : right
  }

  private getMenuPosition(): MenuPoint {
    const openToRight = this.ballX + this.BALL_SIZE + this.BALL_WIDTH + this.EDGE_MARGIN <= this.rootWidth
    const x = openToRight ? this.ballX + this.BALL_SIZE + 10 : this.ballX - this.BALL_WIDTH - 10
    const safeX = this.clamp(x, this.EDGE_MARGIN, Math.max(this.EDGE_MARGIN, this.rootWidth - this.BALL_WIDTH - this.EDGE_MARGIN))
    const y = this.clamp(this.ballY - 10, this.MENU_TOP, this.getMaxBallY())
    const point = new MenuPoint()
    point.x = safeX
    point.y = y
    return point
  }

  private getMenuItems(): DebugMenuItem[] {
    const eventItem: DebugMenuItem = {
      label: '触发自定义事件',
      action: () => {
        this.fireDebugEvent()
        this.closePanels()
      }
    }

    const viewLogItem: DebugMenuItem = {
      label: '查看事件日志',
      action: () => {
        this.isLogPanel = true
        this.logText = this.eventLogs.length > 0 ? this.eventLogs.join('\n') : '暂无日志'
        this.isExpanded = false
      }
    }

    const clearLogItem: DebugMenuItem = {
      label: '清空事件日志',
      action: () => {
        this.eventLogs = []
        this.closePanels()
      }
    }

    return [eventItem, viewLogItem, clearLogItem]
  }

  private fireDebugEvent(): void {
    this.testCount++
    const eventId = `debug_event_${this.testCount}`
    const payload: Record<string, string | number> = {}
    payload.event_seq = this.testCount
    payload.source = 'debug_ball'

    try {
      onEventObject(eventId, payload)
      this.recordLog(`已发送: ${eventId}`)
    } catch (_err) {
      this.recordLog(`发送失败: ${eventId}`)
    }
  }

  private recordLog(message: string): void {
    const now = new Date().toLocaleTimeString()
    this.eventLogs = [`${now} ${message}`, ...this.eventLogs].slice(0, MAX_EVENT_LOGS)
    if (this.isLogPanel) {
      this.logText = this.eventLogs.length > 0 ? this.eventLogs.join('\n') : '暂无日志'
    }
  }

  private hasPopupOpen(): boolean {
    return this.isExpanded || this.isLogPanel
  }

  @Builder
  private DebugMenu(): void {
    Column() {
      Row() {
        Text('调试菜单')
          .fontSize(14)
          .fontWeight(FontWeight.Bold)
          .fontColor('#222222')

        Blank()

        Text('关闭')
          .fontSize(12)
          .fontColor('#2F7BFF')
          .onClick(() => {
            this.closePanels()
          })
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 12, bottom: 8 })

      Divider().color('#E5E5E5')

      Scroll() {
        Column() {
          ForEach(this.getMenuItems(), (item: DebugMenuItem) => {
            Text(item.label)
              .fontSize(14)
              .fontColor('#333333')
              .padding({ left: 16, right: 16, top: 12, bottom: 12 })
              .width('100%')
              .onClick(() => {
                item.action()
              })
            Divider().color('#F0F0F0').margin({ left: 16, right: 16 })
          })
        }
      }
      .width('100%')
      .scrollBar(BarState.Off)
      .constraintSize({ maxHeight: 260 })
    }
    .width(this.BALL_WIDTH)
    .position(this.getMenuPosition())
    .backgroundColor(Color.White)
    .borderRadius(12)
    .shadow({ radius: 18, color: '#38000000', offsetY: 6 })
  }

  @Builder
  private LogPanel(): void {
    Column() {
      Row() {
        Text('调试日志')
          .fontSize(14)
          .fontWeight(FontWeight.Bold)
          .fontColor('#222222')

        Blank()

        Text('关闭')
          .fontSize(12)
          .fontColor('#2F7BFF')
          .onClick(() => {
            this.closePanels()
          })
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 12, bottom: 8 })

      Divider().color('#E5E5E5')

      Text(this.logText)
        .width('100%')
        .fontSize(13)
        .fontColor('#333333')
        .lineHeight(20)
        .wordBreak(WordBreak.BREAK_ALL)
        .padding({ left: 16, right: 16, top: 12, bottom: 16 })
        .copyOption(CopyOptions.LocalDevice)
    }
    .width('85%')
    .backgroundColor(Color.White)
    .borderRadius(12)
    .shadow({ radius: 18, color: '#38000000', offsetY: 6 })
    .position({ x: '7.5%', y: '30%' })
  }

  @Builder
  private FloatingBall(): void {
    Text('调')
      .width(this.BALL_SIZE)
      .height(this.BALL_SIZE)
      .fontSize(14)
      .fontWeight(FontWeight.Bold)
      .fontColor(Color.White)
      .textAlign(TextAlign.Center)
      .textOverflow({ overflow: TextOverflow.Ellipsis })
      .backgroundColor('#CC2F7BFF')
      .borderRadius(this.BALL_SIZE / 2)
      .shadow({ radius: 10, color: '#402F7BFF', offsetY: 2 })
      .position({ x: this.ballX, y: this.ballY })
      .hitTestBehavior(HitTestMode.Default)
      .zIndex(99999)
      .gesture(
        PanGesture()
          .onActionStart(() => {
            this.panStartX = this.ballX
            this.panStartY = this.ballY
            this.isDragging = false
            this.suppressClick = false
          })
          .onActionUpdate((event: GestureEvent) => {
            const nextX = this.panStartX + event.offsetX
            const nextY = this.panStartY + event.offsetY
            this.ballX = this.clamp(nextX, this.EDGE_MARGIN, this.getMaxBallX())
            this.ballY = this.clamp(nextY, this.MENU_TOP, this.getMaxBallY())
            if (Math.abs(event.offsetX) > this.DRAG_THRESHOLD || Math.abs(event.offsetY) > this.DRAG_THRESHOLD) {
              this.isDragging = true
              this.suppressClick = true
            }
          })
          .onActionEnd(() => {
            this.snapToEdge()
            this.isDragging = false
            setTimeout(() => {
              this.suppressClick = false
            }, 70)
          })
      )
      .onClick(() => {
        if (this.suppressClick || this.isDragging) {
          return
        }
        if (this.isLogPanel) {
          this.logText = ''
          this.closePanels()
          return
        }
        this.isExpanded = !this.isExpanded
      })
  }

  build(): void {
    Stack({ alignContent: Alignment.TopStart }) {
      if (this.hasPopupOpen()) {
        Column()
          .width('100%')
          .height('100%')
          .backgroundColor('#40000000')
          .onClick(() => {
            this.closePanels()
          })

        if (this.isExpanded) {
          this.DebugMenu()
        }
      }

      if (this.isLogPanel) {
        this.LogPanel()
      }

      this.FloatingBall()
    }
    .width('100%')
    .height('100%')
    .onAreaChange((_prevArea: Area, value: Area) => {
      this.rootWidth = this.resolveLength(value.width)
      this.rootHeight = this.resolveLength(value.height)
      this.keepBallInBounds()
    })
    .hitTestBehavior(this.hasPopupOpen() ? HitTestMode.Default : HitTestMode.Transparent)
  }
}
