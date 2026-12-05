import { router } from '@kit.ArkUI';
import { idPhotoService } from '../../services/IdPhotoService'
import { IdPhotoSpec, IdPhoto, IdPhotoExportSize } from '../../models'
import { sessionManager } from '../../services/SessionManager'
import { RouterPath } from '../../common/router/RouterPath'
import { ToastUtil } from '../../common/components/ToastUtil'
import { ossService } from '../../services/OssService'
import { HttpError } from '../../common/http/HttpClient'
import { KVStore } from '../../common/storage/KVStore'
import { documentService } from '../../services/DocumentService'
import { LoginSheetController, LoginBottomSheet } from '../../features/auth/LoginBottomSheet'
import { requireLoginOrBack } from '../../common/auth/LoginGuard'
import { shareHelper, ShareType } from '../../services/ShareHelper'
import { pasteboard } from '@kit.BasicServicesKit'
import { common } from '@kit.AbilityKit'
import { http } from '@kit.NetworkKit'
import { fileIo } from '@kit.CoreFileKit'
import { image } from '@kit.ImageKit'
import { ImageUtil } from '../../utils/ImageUtil'
import { featureQuotaManager } from '../../services/FeatureQuotaManager'
import { VipUpgradeDialog } from '../../common/components/VipUpgradeDialog'

@Entry
@Component
struct IdPhotoExport {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State isLoading: boolean = false;
  @State loadingText: string = '处理中...';

  // 入参（对齐安卓端 Intent extras）
  @State idPhotoId: number = 0;
  @State specName: string = '一寸照';
  @State bgColor: string = '#FFFFFF';
  @State previewUrl: string = '';
  @State mattingUrl: string = '';
  @State processedUrl: string = '';
  @State clothesUrl: string = '';
  @State originalUrl: string = '';
  @State currentSpec: IdPhotoSpec | null = null;
  @State fourKExportSize: IdPhotoExportSize | null = null;
  // 对齐安卓端 isMattingBaseMode：由编辑页传入，表示是否处于抠图+背景色合成模式
  private isMattingBaseModeFlag: boolean = false;
  // 对齐安卓端 ID_PHOTO_JSON：完整 IdPhoto 对象
  private currentIdPhoto: IdPhoto | null = null;

  @State isVip: boolean = false;
  @State sizeInfoText: string = '';
  @State titleText: string = '';
  @State savedToGallery: boolean = false;
  @State photoTitle: string = '';
  @State showRenameDialog: boolean = false;
  @State renameInput: string = '';
  private hasShownEntryVipIntercept: boolean = false;

  private loginSheet: LoginSheetController = new LoginSheetController()
  private loginDialog: CustomDialogController = new CustomDialogController({
    builder: LoginBottomSheet({
      closeSheet: () => { this.loginDialog.close() },
      onSuccess: (userInfo) => {
        this.loginSheet.currentOptions.onSuccess?.(userInfo)
        this.loginDialog.close()
      },
      onDismiss: () => {
        this.loginSheet.currentOptions.onCancel?.()
      }
    }),
    alignment: DialogAlignment.Bottom,
    customStyle: true,
    autoCancel: true,
    maskColor: '#66000000'
  })

  aboutToAppear(): void {
    this.loginSheet.bindDialogOpener(() => { this.loginDialog.open() })
    requireLoginOrBack(this.loginSheet, async () => {
      this.parseParamsAndExport()
    })
  }

  /**
   * 解析参数（对齐安卓端 Intent extras 解析）
   * 新增：clothesUrl, originalUrl, isMattingBaseMode, idPhotoJson
   */
  private parseParamsAndExport(): void {
    const params = router.getParams() as Record<string, Object>
    if (params) {
      this.idPhotoId = (params['idPhotoId'] || 0) as number
      this.specName = (params['specName'] || '一寸照') as string
      this.bgColor = (params['backgroundColor'] || '#FFFFFF') as string
      this.previewUrl = (params['previewUrl'] || '') as string
      this.mattingUrl = (params['mattingUrl'] || '') as string
      this.processedUrl = (params['processedUrl'] || '') as string
      this.clothesUrl = (params['clothesUrl'] || '') as string
      this.originalUrl = (params['originalUrl'] || '') as string
      this.isMattingBaseModeFlag = (params['isMattingBaseMode'] || false) as boolean

      // 对齐安卓端 ID_PHOTO_JSON：解析完整 IdPhoto 对象
      const idPhotoJson = (params['idPhotoJson'] || '') as string
      if (idPhotoJson) {
        try {
          this.currentIdPhoto = JSON.parse(idPhotoJson) as IdPhoto
        } catch (_e) {
          // ignore
        }
      }

      const specJson = (params['spec'] || '') as string
      if (specJson) {
        try {
          const parsed = JSON.parse(specJson) as Record<string, Object>
          this.currentSpec = {
            id: (parsed['id'] || 0) as number,
            name: (parsed['name'] || '') as string,
            category: (parsed['category'] || '') as string,
            widthMm: (parsed['widthMm'] || 0) as number,
            heightMm: (parsed['heightMm'] || 0) as number,
            widthPx: (parsed['widthPx'] || 0) as number,
            heightPx: (parsed['heightPx'] || 0) as number,
            dpi: (parsed['dpi'] || 300) as number,
            backgroundColor: (parsed['backgroundColor'] || '#FFFFFF') as string,
            requirements: (parsed['requirements'] || '') as string,
            isHot: (parsed['isHot'] || false) as boolean,
            sortOrder: (parsed['sortOrder'] || 0) as number
          }
        } catch (_e) {
          // ignore
        }
      }
    }

    // 对传入的 OSS URL 进行签名，避免 Image 组件加载 403
    this.signOssUrls()

    this.updateDisplayInfo()
    // 只检查 VIP 状态用于 UI 显示，不自动调用 exportAll
    // 对齐安卓端：用户点击具体卡片时才触发对应质量的导出
    sessionManager.isVip().then((vip: boolean) => {
      this.isVip = vip
      if (!vip) {
        this.tryShowEntryVipIntercept()
      }
    })
    // 恢复"已保存到证件夹"状态
    if (this.idPhotoId > 0) {
      KVStore.getBoolean(`id_photo_saved_gallery_${this.idPhotoId}`, false).then((saved: boolean) => {
        this.savedToGallery = saved
      })
    }
  }

  /** 对所有 OSS URL 签名，使 Image 组件可正常加载 */
  private tryShowEntryVipIntercept(): void {
    if (this.hasShownEntryVipIntercept) {
      return
    }
    this.hasShownEntryVipIntercept = true
    this.showVipInterceptPopup()
  }

  private signOssUrls(): void {
    const signIfNeeded = (url: string, setter: (signed: string) => void) => {
      if (url && ossService.isPrivateOssUrl(url)) {
        ossService.getAccessibleUrl(url).then((signed: string) => {
          setter(signed)
        }).catch((err: Error) => {
          console.warn(`[IdPhotoExport] sign URL failed: ${JSON.stringify(err)}`)
        })
      }
    }

    signIfNeeded(this.previewUrl, (s) => { this.previewUrl = s })
    signIfNeeded(this.processedUrl, (s) => { this.processedUrl = s })
    signIfNeeded(this.clothesUrl, (s) => { this.clothesUrl = s })
    signIfNeeded(this.mattingUrl, (s) => { this.mattingUrl = s })
    signIfNeeded(this.originalUrl, (s) => { this.originalUrl = s })
  }

  /**
   * 对齐安卓端 isMattingBaseMode：由编辑页传入标记
   * 安卓端通过 repository.getEditPreviewMode(idPhotoId) == MATTING 判断
   */
  private isMattingMode(): boolean {
    return this.isMattingBaseModeFlag && this.idPhotoId > 0
  }

  /**
   * 对齐安卓端 buildPreviewCandidates + loadPreviewWithCandidates：
   * - 抠图模式：使用 mattingUrl（透明 PNG），背景色由容器提供
   * - 非抠图模式：clothesUrl > processedUrl > mattingUrl > originalUrl > previewUrl
   */
  private getDisplayUrl(): string {
    if (this.isMattingMode()) {
      // 抠图模式：优先用编辑页传入的 mattingUrl，其次从 idPhoto 对象取
      return this.mattingUrl || (this.currentIdPhoto?.mattingUrl ?? '')
    }
    // 非抠图模式（对齐安卓 buildPreviewCandidates 优先级）
    return this.clothesUrl || this.processedUrl || this.mattingUrl ||
      this.originalUrl || this.previewUrl
  }

  /**
   * 对齐安卓端 loadPreview 中 grid 卡片预览 URL 选择：
   * - 抠图模式：使用 mattingUrl
   * - 非抠图模式：processedUrl > previewUrl（优先反映最新背景，避免 exportUrls 缓存旧背景）
   */
  private getGridPreviewUrl(): string {
    if (this.isMattingMode()) {
      return this.mattingUrl || (this.currentIdPhoto?.mattingUrl ?? '')
    }
    // 对齐安卓端：优先 processedUrl（反映最新背景），其次 previewUrl
    return this.processedUrl || this.previewUrl
  }

  /** 更新显示信息 */
  private updateDisplayInfo(): void {
    if (this.currentSpec) {
      this.sizeInfoText = `${this.currentSpec.widthPx}x${this.currentSpec.heightPx}px  |  ${this.getBgColorName(this.bgColor)}`
    } else {
      this.sizeInfoText = this.getBgColorName(this.bgColor)
    }
    this.titleText = `${this.specName}证件照-电子版`
    // 从 KVStore 恢复自定义名称
    if (this.idPhotoId > 0) {
      KVStore.getString(`id_photo_title_${this.idPhotoId}`, '').then((saved: string) => {
        if (saved) {
          this.photoTitle = saved
        }
      })
    }
  }

  /** 获取背景色中文名 */
  private getBgColorName(color: string): string {
    const upper = color.toUpperCase()
    if (upper === '#FFFFFF' || upper === 'WHITE') return '白底'
    if (upper === '#FF0000' || upper === '#E74C3C' || upper === 'RED') return '红底'
    if (upper === '#1E90FF' || upper === '#438EDB' || upper === 'BLUE') return '蓝底'
    if (upper === '#808080' || upper === '#9AA0A6' || upper === 'GRAY') return '灰底'
    if (upper === '#96BCCB') return '浅蓝底'
    return `${color}底`
  }

  /**
   * 根据规格宽高比计算卡片图片宽度（对齐安卓端 updateSpecInfo）
   * 高度固定，宽度 = height × (widthPx / heightPx)
   */
  private getCardImageWidth(height: number): number {
    const w = this.currentSpec?.widthPx || 295
    const h = this.currentSpec?.heightPx || 413
    return Math.round(height * w / h)
  }

  /** 照片宽高比 */
  private getPhotoAspectRatio(): number {
    const w = this.currentSpec?.widthPx || 295
    const h = this.currentSpec?.heightPx || 413
    return w / h
  }

  /** 估算文件大小（对齐安卓端算法） */
  private estimateFileSize(widthPx: number, heightPx: number, quality: number = 1.0): string {
    const pixels = widthPx * heightPx
    const bytesPerPixel = 0.4 * quality
    const bytes = Math.round(pixels * bytesPerPixel)
    if (bytes >= 1024 * 1024) {
      return `${Math.round(bytes / (1024 * 1024))}MB`
    } else if (bytes >= 1024) {
      return `${Math.round(bytes / 1024)}KB`
    }
    return `${bytes}B`
  }

  /**
   * 下载指定质量的导出（对齐安卓端：点击卡片时才触发导出）
   */
  private async doDownload(quality: string): Promise<void> {
    if (!this.idPhotoId) return
    console.info(`[IdPhotoExport] doDownload start quality=${quality}`)
    if (quality === 'standard') {
      await this.doDownloadLegacy(quality)
      return
    }
    if (!this.isVip) {
      this.showVipUpgradeSheet()
      return
    }
    await this.doDownloadLegacy(quality)
  }

  private async doDownloadLegacy(quality: string): Promise<void> {
    if (!this.idPhotoId) return
    try {
      this.isLoading = true

      if (quality === 'layout') {
        // 排版照：本地合成（对齐安卓端 LayoutComposer）
        this.loadingText = '正在生成排版照...'
        const localPath = await this.composeAndSaveLayout()
        if (localPath) {
          shareHelper.init(getContext(this) as common.UIAbilityContext)
          await shareHelper.shareImage(localPath, `${this.specName}证件照-排版照`)
        } else {
          ToastUtil.showShort('排版照生成失败')
        }
      } else {
        // 标清/高清：走服务端 export-all；4K：走单张 export
        this.loadingText = '正在导出...'
        let downloadUrl = ''
        if (quality === '4k') {
          const exportResult = await idPhotoService.exportPhoto(this.idPhotoId, '4k')
          this.fourKExportSize = exportResult.size
          downloadUrl = exportResult.exportUrl
        } else {
          const exportAll = await idPhotoService.exportAll(this.idPhotoId)
          if (quality === 'hd') {
            downloadUrl = exportAll.hdExport || exportAll.standardExport
          } else {
            downloadUrl = exportAll.standardExport
          }
        }

        if (downloadUrl) {
          downloadUrl = await ossService.getAccessibleUrl(downloadUrl)
          this.loadingText = '准备中...'
          const localPath = await this.downloadToLocal(downloadUrl)
          shareHelper.init(getContext(this) as common.UIAbilityContext)
          await shareHelper.shareImage(localPath, `${this.specName}证件照-${quality}`)
        } else {
          ToastUtil.showShort('下载链接获取失败')
        }
      }
    } catch (err) {
      console.error(`[IdPhotoExport] download failed: ${JSON.stringify(err)}`)
      if (err instanceof HttpError && err.code === 402) {
        this.showVipUpgradeSheet()
      } else {
        ToastUtil.showShort('导出失败')
      }
    } finally {
      this.isLoading = false
    }
  }

  /** 确认重命名（对齐安卓端 renameIdPhotoTitle：本地保存 + 关联文档同步） */
  private confirmRename(): void {
    const safeName = this.renameInput.trim()
    if (!safeName) {
      ToastUtil.showShort('名称不能为空')
      return
    }
    this.photoTitle = safeName
    this.showRenameDialog = false

    // 1. 调用服务端重命名接口
    idPhotoService.rename(this.idPhotoId, safeName).then(() => {
      ToastUtil.showShort('名称已修改')
    }).catch((err: Error) => {
      console.warn(`[IdPhotoExport] rename API failed: ${err.message}`)
      ToastUtil.showShort('名称已修改（稍后同步）')
    })

    // 2. 持久化到本地
    KVStore.put(`id_photo_title_${this.idPhotoId}`, safeName).catch(() => {})

    // 3. 同步关联的本地文档标题
    const docId = `id_photo_${this.idPhotoId}`
    documentService.renameDocument(docId, safeName).catch(() => {})
  }

  /** 保存到证件夹（对齐安卓端 saveToGallery：本地标记 + 更新按钮状态） */
  private saveToGallery(): void {
    if (!this.idPhotoId || this.idPhotoId <= 0) {
      ToastUtil.showShort('无效的证件照')
      return
    }
    KVStore.put(`id_photo_saved_gallery_${this.idPhotoId}`, true).catch(() => {})
    this.savedToGallery = true
    ToastUtil.showShort('已保存到证件夹')
  }

  /** 再拍一次 */
  private retake(): void {
    router.back()
  }

  /** 回到首页 */
  private goHome(): void {
    router.clear()
    router.pushUrl({ url: RouterPath.MAIN })
  }

  /**
   * 获取可分享的图片 URL（对齐安卓端优先级）
   * clothesUrl > processedUrl > mattingUrl > originalUrl > previewUrl
   */
  private async getShareableUrl(): Promise<string> {
    const url = this.clothesUrl || this.processedUrl || this.mattingUrl ||
      this.originalUrl || this.previewUrl
    if (!url) {
      return ''
    }
    return await ossService.getAccessibleUrl(url)
  }

  /**
   * 本地合成排版照（对齐安卓端 LayoutComposer）
   * 6寸相纸 1800×1200，4列×2行，浅灰底
   */
  private async composeAndSaveLayout(): Promise<string> {
    // 1. 下载单张照片
    const photoUrl = this.getGridPreviewUrl()
    if (!photoUrl) throw new Error('无可用照片')
    const signedUrl = await ossService.getAccessibleUrl(photoUrl)

    const httpRequest = http.createHttp()
    const resp = await httpRequest.request(signedUrl, {
      method: http.RequestMethod.GET,
      expectDataType: http.HttpDataType.ARRAY_BUFFER
    })
    httpRequest.destroy()
    const photoBuffer = resp.result as ArrayBuffer

    const photoPixelMap = await ImageUtil.loadFromBuffer(photoBuffer, { maxWidth: 1800, maxHeight: 1800 })
    if (!photoPixelMap) throw new Error('解码照片失败')
    const photoInfo = await photoPixelMap.getImageInfo()
    const photoW = photoInfo.size.width
    const photoH = photoInfo.size.height

    // 2. 计算排版参数（对齐安卓端 LayoutComposer）
    const PAPER_W = 1800, PAPER_H = 1200
    const COLS = 4, ROWS = 2, SPACING = 12, MARGIN = 20
    const availW = PAPER_W - 2 * MARGIN
    const availH = PAPER_H - 2 * MARGIN
    const photoRatio = photoW / photoH
    const maxCellW = Math.floor((availW - (COLS - 1) * SPACING) / COLS)
    const maxCellH = Math.floor((availH - (ROWS - 1) * SPACING) / ROWS)
    const cellW = Math.min(maxCellW, Math.floor(maxCellH * photoRatio))
    const cellH = Math.floor(cellW / photoRatio)
    const gridW = COLS * cellW + (COLS - 1) * SPACING
    const gridH = ROWS * cellH + (ROWS - 1) * SPACING
    const offsetX = Math.floor((PAPER_W - gridW) / 2)
    const offsetY = Math.floor((PAPER_H - gridH) / 2)

    // 3. 读取照片像素
    const photoPixelBuf = new ArrayBuffer(photoW * photoH * 4)
    await photoPixelMap.readPixelsToBuffer(photoPixelBuf)
    const srcPixels = new Uint8Array(photoPixelBuf)

    // 4. 创建输出画布，填充浅灰底 (#F0F0F0，BGRA 字节序)
    const outputBuf = new ArrayBuffer(PAPER_W * PAPER_H * 4)
    const dstPixels = new Uint8Array(outputBuf)
    for (let i = 0; i < dstPixels.length; i += 4) {
      dstPixels[i] = 0xF0     // B
      dstPixels[i + 1] = 0xF0 // G
      dstPixels[i + 2] = 0xF0 // R
      dstPixels[i + 3] = 0xFF // A
    }

    // 5. 绘制 bgColor 底色 + 缩放照片到每个格子
    // 注意：readPixelsToBuffer 返回 BGRA 字节序，输出也用 BGRA
    const bgRgb = this.parseColorToRgb(this.bgColor) // [R, G, B]
    const bgB = bgRgb[2], bgG = bgRgb[1], bgR = bgRgb[0]
    for (let r = 0; r < ROWS; r++) {
      for (let c = 0; c < COLS; c++) {
        const cellX = offsetX + c * (cellW + SPACING)
        const cellY = offsetY + r * (cellH + SPACING)

        for (let py = 0; py < cellH; py++) {
          for (let px = 0; px < cellW; px++) {
            const dstIdx = ((cellY + py) * PAPER_W + (cellX + px)) * 4
            // 先画背景色（BGRA）
            dstPixels[dstIdx] = bgB
            dstPixels[dstIdx + 1] = bgG
            dstPixels[dstIdx + 2] = bgR
            dstPixels[dstIdx + 3] = 0xFF
            // 采样源像素（最近邻，源也是 BGRA，直接拷贝）
            const srcX = Math.min(Math.floor(px * photoW / cellW), photoW - 1)
            const srcY = Math.min(Math.floor(py * photoH / cellH), photoH - 1)
            const srcIdx = (srcY * photoW + srcX) * 4
            // 源 RGBA → 目标 BGRA：交换 R(0)↔B(2)
            const srcR = srcPixels[srcIdx]
            const srcG = srcPixels[srcIdx + 1]
            const srcB = srcPixels[srcIdx + 2]
            const alpha = srcPixels[srcIdx + 3]
            if (alpha === 255) {
              dstPixels[dstIdx] = srcB       // B
              dstPixels[dstIdx + 1] = srcG   // G
              dstPixels[dstIdx + 2] = srcR   // R
            } else if (alpha > 0) {
              const a = alpha / 255
              dstPixels[dstIdx] = Math.round(srcB * a + bgB * (1 - a))
              dstPixels[dstIdx + 1] = Math.round(srcG * a + bgG * (1 - a))
              dstPixels[dstIdx + 2] = Math.round(srcR * a + bgR * (1 - a))
            }
          }
        }
      }
    }
    photoPixelMap.release()

    // 6. 创建输出 PixelMap 并保存（BGRA 格式匹配源数据）
    const outputPixelMap = await image.createPixelMap(outputBuf, {
      size: { width: PAPER_W, height: PAPER_H },
      pixelFormat: image.PixelMapFormat.BGRA_8888,
      editable: false
    })

    const context = getContext(this) as common.UIAbilityContext
    const filePath = `${context.tempDir}/id_photo_layout_${Date.now()}.jpg`
    await ImageUtil.saveToFile(outputPixelMap, filePath, { quality: 95 })
    outputPixelMap.release()

    return filePath
  }

  /** 解析颜色字符串为 RGB 数组 */
  private parseColorToRgb(color: string): number[] {
    try {
      const hex = color.replace('#', '')
      return [
        parseInt(hex.substring(0, 2), 16),
        parseInt(hex.substring(2, 4), 16),
        parseInt(hex.substring(4, 6), 16)
      ]
    } catch (_e) {
      return [255, 255, 255]
    }
  }

  /**
   * 下载远程图片到本地临时文件，用于系统分享
   */
  private async downloadToLocal(url: string): Promise<string> {
    const context = getContext(this) as common.UIAbilityContext
    const tempDir = context.tempDir
    const fileName = `id_photo_share_${Date.now()}.jpg`
    const filePath = `${tempDir}/${fileName}`

    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(url, { method: http.RequestMethod.GET, expectDataType: http.HttpDataType.ARRAY_BUFFER })
      const data = response.result as ArrayBuffer
      const file = fileIo.openSync(filePath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY)
      fileIo.writeSync(file.fd, data)
      fileIo.closeSync(file.fd)
      return filePath
    } finally {
      httpRequest.destroy()
    }
  }

  /** 分享到微信（调用系统分享面板，用户可选择微信） */
  private async shareToWechat(): Promise<void> {
    try {
      this.isLoading = true
      this.loadingText = '准备分享...'
      const url = await this.getShareableUrl()
      if (!url) {
        ToastUtil.showShort('获取图片失败')
        return
      }
      const localPath = await this.downloadToLocal(url)
      shareHelper.init(getContext(this) as common.UIAbilityContext)
      await shareHelper.shareImage(localPath, `${this.specName}证件照`)
    } catch (err) {
      console.error(`[IdPhotoExport] shareToWechat failed: ${JSON.stringify(err)}`)
      ToastUtil.showShort('分享失败')
    } finally {
      this.isLoading = false
    }
  }

  /** 复制链接到剪贴板 */
  private async copyLink(): Promise<void> {
    try {
      const url = await this.getShareableUrl()
      if (!url) {
        ToastUtil.showShort('获取链接失败')
        return
      }
      const pasteData = pasteboard.createData(pasteboard.MIMETYPE_TEXT_PLAIN, url)
      const systemPasteboard = pasteboard.getSystemPasteboard()
      await systemPasteboard.setData(pasteData)
      ToastUtil.success('链接已复制到剪贴板')
    } catch (err) {
      console.error(`[IdPhotoExport] copyLink failed: ${JSON.stringify(err)}`)
      ToastUtil.showShort('复制失败')
    }
  }

  /** 分享图片给好友（调用系统分享面板） */
  private async shareImage(): Promise<void> {
    try {
      this.isLoading = true
      this.loadingText = '准备分享...'
      const url = await this.getShareableUrl()
      if (!url) {
        ToastUtil.showShort('获取图片失败')
        return
      }
      const localPath = await this.downloadToLocal(url)
      shareHelper.init(getContext(this) as common.UIAbilityContext)
      await shareHelper.shareImage(localPath, `${this.specName}证件照`)
    } catch (err) {
      console.error(`[IdPhotoExport] shareImage failed: ${JSON.stringify(err)}`)
      ToastUtil.showShort('分享失败')
    } finally {
      this.isLoading = false
    }
  }

  build() {
    Stack() {
      Column() {
        // Top Bar
        Row() {
          Stack() {
            Image($r('sys.media.ohos_ic_public_arrow_left'))
              .width(24).height(24)
              .fillColor('#000000')
          }
          .width(40).height(40)
          .backgroundColor('#FFFFFF')
          .borderRadius(20)
          .onClick(() => router.back())

          Text('证件照已保存至扫描记录')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor('#333333')
            .margin({ left: 12 })
        }
        .width('100%')
        .height(this.topSafeHeight + 56)
        .padding({ left: 16, right: 16, top: this.topSafeHeight })
        .alignItems(VerticalAlign.Center)

        // Scrollable Content
        Scroll() {
          Column() {
            // Preview Area（对齐安卓端 CardView + ImageView 叠加方式）
            Column() {
              if (this.getDisplayUrl()) {
                if (this.isMattingMode()) {
                  // 抠图模式：容器提供背景色，透明 PNG 底部对齐
                  Stack({ alignContent: Alignment.Bottom }) {
                    Image(this.getDisplayUrl())
                      .width('100%')
                      .objectFit(ImageFit.Contain)
                  }
                  .width(180).height(250)
                  .backgroundColor(this.bgColor)
                  .borderRadius(13)
                  .clip(true)
                } else {
                  // 已合成模式：processedUrl 已包含背景色，浅灰底衬托
                  Stack() {
                    Image(this.getDisplayUrl())
                      .width('100%')
                      .height('100%')
                      .objectFit(ImageFit.Contain)
                  }
                  .width(180).height(250)
                  .backgroundColor('#FFFFFF')
                  .borderRadius(13)
                  .clip(true)
                }
              } else {
                Column()
                  .width(180).height(250)
                  .backgroundColor('#FFFFFF')
                  .borderRadius(13)
              }
            }
            .margin({ top: 24 })

            // Size Info
            Text(this.sizeInfoText)
              .fontSize(14)
              .fontColor('#999999')
              .margin({ top: 16 })

            // Spec Name（点击可重命名）
            Row() {
              Text(this.photoTitle || this.titleText)
                .fontSize(16)
                .fontWeight(FontWeight.Bold)
                .fontColor('#333333')
              Image($r('sys.media.ohos_ic_public_edit'))
                .width(20).height(20)
                .margin({ left: 6 })
                .fillColor('#666666')
            }
            .margin({ top: 8 })
            .onClick(() => {
              this.renameInput = this.photoTitle || this.titleText
              this.showRenameDialog = true
            })

            // 4 Cards Grid（对齐安卓端：所有卡片预览使用同一个 previewUrl）
            Column() {
              Row() {
                this.ExportCard('4K版', this.getFourKDesc(), '4k', false)
                Blank().width(12)
                this.ExportCard('高清版', this.getHdDesc(), 'hd', false)
              }
              .width('100%')

              Row() {
                this.ExportCard('标清版', this.getSdDesc(), 'standard', false)
                Blank().width(12)
                this.LayoutCard()
              }
              .width('100%')
              .margin({ top: 12 })
            }
            .margin({ top: 20 })
            .width('100%')

            // Add to Folder（对齐安卓端：点击标记已保存，不跳转）
            Row() {
              Image($r('app.media.ic_folder'))
                .width(40).height(40)
                .fillColor(this.savedToGallery ? '#999999' : '#1E90FF')
              Text(this.savedToGallery ? '已保存到证件夹' : '添加证件照至证件夹')
                .fontSize(16)
                .fontColor(this.savedToGallery ? '#999999' : '#333333')
                .layoutWeight(1)
                .margin({ left: 12 })
              if (!this.savedToGallery) {
                Image($r('sys.media.ohos_ic_public_arrow_right'))
                  .width(16).height(16)
                  .fillColor('#999999')
              }
            }
            .width('100%')
            .backgroundColor('#FFFFFF')
            .borderRadius(8)
            .padding(16)
            .margin({ top: 24 })
            .opacity(this.savedToGallery ? 0.7 : 1)
            .enabled(!this.savedToGallery)
            .onClick(() => {
              this.saveToGallery()
            })

            // Action Items
            Column() {
              this.ActionItem($r('sys.media.ohos_ic_public_share'), '分享到微信', '', () => this.shareToWechat())
              this.ActionItem($r('sys.media.ohos_ic_public_copy'), '复制链接', '生成链接对方可直接下载', () => this.copyLink())
              this.ActionItem($r('sys.media.ohos_ic_public_more'), '分享图片给好友', '', () => this.shareImage())
            }
            .width('100%')
            .backgroundColor('#FFFFFF')
            .borderRadius(8)
            .padding({ top: 8, bottom: 8 })
            .margin({ top: 12 })

            // Bottom Buttons
            Row() {
              Text('再拍一次')
                .layoutWeight(1)
                .height(48)
                .backgroundColor('#FFFFFF')
                .borderRadius(12)
                .textAlign(TextAlign.Center)
                .fontSize(16)
                .fontColor('#333333')
                .margin({ right: 8 })
                .onClick(() => this.retake())

              Text('回到首页')
                .layoutWeight(1)
                .height(48)
                .backgroundColor('#FFFFFF')
                .borderRadius(12)
                .textAlign(TextAlign.Center)
                .fontSize(16)
                .fontColor('#333333')
                .margin({ left: 8 })
                .onClick(() => this.goHome())
            }
            .width('100%')
            .margin({ top: 24, bottom: 32 })

          }
          .padding({ left: 16, right: 16 })
          .width('100%')
        }
        .layoutWeight(1)
        .width('100%')

      }
      .width('100%')
      .height('100%')
      .backgroundColor('#F7F7F7')

      if (this.isLoading) {
        Stack() {
          Column() {
            LoadingProgress().width(48).height(48)
            Text(this.loadingText)
              .fontSize(14)
              .fontColor('#333333')
              .margin({ top: 12 })
          }
          .backgroundColor('#FFFFFF')
          .borderRadius(12)
          .padding(24)
        }
        .width('100%')
        .height('100%')
        .backgroundColor('rgba(0,0,0,0.5)')
        .alignContent(Alignment.Center)
        .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])
      }

      // 重命名弹窗
      if (this.showRenameDialog) {
        Column() {
          Column() {
            Text('重命名')
              .fontSize(18)
              .fontWeight(FontWeight.Bold)
              .fontColor('#333333')
              .margin({ bottom: 16 })

            TextInput({ text: this.renameInput, placeholder: '请输入名称' })
              .width('100%')
              .height(44)
              .fontSize(15)
              .borderRadius(8)
              .backgroundColor('#F5F5F5')
              .onChange((value: string) => { this.renameInput = value })

            Row() {
              Button('取消')
                .fontSize(15)
                .fontColor('#666666')
                .backgroundColor(Color.White)
                .border({ width: 1, color: '#E0E0E0' })
                .borderRadius(8)
                .layoutWeight(1)
                .height(40)
                .onClick(() => { this.showRenameDialog = false })

              Blank().width(12)

              Button('确定')
                .fontSize(15)
                .fontColor(Color.White)
                .backgroundColor('#1E90FF')
                .borderRadius(8)
                .layoutWeight(1)
                .height(40)
                .onClick(() => this.confirmRename())
            }
            .width('100%')
            .margin({ top: 20 })
          }
          .width('80%')
          .padding(24)
          .backgroundColor(Color.White)
          .borderRadius(16)
        }
        .width('100%')
        .height('100%')
        .backgroundColor('rgba(0,0,0,0.5)')
        .justifyContent(FlexAlign.Center)
        .onClick(() => { this.showRenameDialog = false })
      }
    }
  }

  // ===== 尺寸描述（对齐安卓端：包含文件大小估算） =====

  private getFourKDesc(): string {
    const size = this.fourKExportSize
    const w = size && size.width > 0 ? size.width : (this.currentSpec?.widthPx || 295) * 4
    const h = size && size.height > 0 ? size.height : (this.currentSpec?.heightPx || 413) * 4
    const fileSize = size && size.kb > 0 ? this.formatFileSizeFromKb(size.kb) : this.estimateFileSize(w, h)
    return `${w}x${h}px  |  ${fileSize}`
  }

  private formatFileSizeFromKb(kb: number): string {
    if (kb >= 1024) {
      return `${Math.floor(kb / 1024)}MB`
    }
    return `${kb}KB`
  }

  private async showVipInterceptPopup(): Promise<void> {
    try {
      await featureQuotaManager.showVipInterceptPopup('IdPhotoExport', false)
    } catch (err) {
      console.error(`[IdPhotoExport] showVipInterceptPopup failed: ${JSON.stringify(err)}`)
      // 兜底逻辑交由 featureQuotaManager 内部兜底，这里仅记录错误日志
    }
  }

  private showVipUpgradeSheet(): void {
    VipUpgradeDialog.show()
  }

  private getHdDesc(): string {
    const w = (this.currentSpec?.widthPx || 295) * 2
    const h = (this.currentSpec?.heightPx || 413) * 2
    return `${w}x${h}px  |  ${this.estimateFileSize(w, h)}`
  }

  private getSdDesc(): string {
    const w = this.currentSpec?.widthPx || 295
    const h = this.currentSpec?.heightPx || 413
    return `${w}x${h}px  |  ${this.estimateFileSize(w, h, 0.6)}`
  }

  // ===== 导出卡片（对齐安卓端 loadPreview：grid 使用 getGridPreviewUrl） =====

  @Builder ExportCard(title: string, desc: string, quality: string, isLayout: boolean) {
    Column() {
      Stack({ alignContent: Alignment.TopStart }) {
        // 图片居中，宽度按规格宽高比适配
        Column() {
          if (this.getGridPreviewUrl()) {
            Image(this.getGridPreviewUrl())
              .width(this.getCardImageWidth(140))
              .height(140)
              .objectFit(ImageFit.Fill)
              .backgroundColor(this.bgColor)
              .borderRadius(4)
          } else {
            Column()
              .width(this.getCardImageWidth(140))
              .height(140)
              .backgroundColor(this.bgColor)
              .borderRadius(4)
          }
        }
        .width('100%')
        .alignItems(HorizontalAlign.Center)

        Image($r('app.media.ic_download_card'))
          .width(20).height(20)
          .margin(4)
          .fillColor('#666666')

        // 非标清版且非VIP时显示VIP标识
        if (!this.isVip && quality !== 'standard') {
          Image($r('app.media.ic_vip_crown'))
            .width(16).height(16)
            .position({ right: 12, top: 12 })
        }
      }
      .width('100%')
      .padding(8)

      Text(title)
        .fontSize(14)
        .fontWeight(FontWeight.Bold)
        .fontColor('#333333')
      Text(desc)
        .fontSize(12)
        .fontColor('#999999')
        .margin({ top: 4 })
    }
    .layoutWeight(1)
    .backgroundColor('#FFFFFF')
    .borderRadius(8)
    .padding({ bottom: 12 })
    .onClick(() => this.doDownload(quality))
  }

  /** 排版照卡片（对齐安卓端：2行4列网格，每格保持照片宽高比） */
  @Builder LayoutCard() {
    Column() {
      Stack({ alignContent: Alignment.TopStart }) {
        // 浅灰底模拟6寸相纸，两行四列，行间紧凑
        Column({ space: 1 }) {
          ForEach([0, 1], () => {
            Row({ space: 2 }) {
              ForEach([0, 1, 2, 3], () => {
                if (this.getGridPreviewUrl()) {
                  Image(this.getGridPreviewUrl())
                    .layoutWeight(1)
                    .aspectRatio(this.getPhotoAspectRatio())
                    .objectFit(ImageFit.Fill)
                    .backgroundColor(this.bgColor)
                }
              })
            }
            .width('100%')
          })
        }
        .width('100%')
        .height(140)
        .backgroundColor('#F0F0F0')
        .borderRadius(4)
        .clip(true)
        .padding(4)
        .justifyContent(FlexAlign.Center)

        Image($r('app.media.ic_download_card'))
          .width(20).height(20)
          .margin(4)
          .fillColor('#666666')

        if (!this.isVip) {
          Image($r('app.media.ic_vip_crown'))
            .width(16).height(16)
            .position({ right: 12, top: 12 })
        }
      }
      .width('100%')
      .padding(8)

      Text('排版照')
        .fontSize(14)
        .fontWeight(FontWeight.Bold)
        .fontColor('#333333')
      Text('6寸  |  2排4列')
        .fontSize(12)
        .fontColor('#999999')
        .margin({ top: 4 })
    }
    .layoutWeight(1)
    .backgroundColor('#FFFFFF')
    .borderRadius(8)
    .padding({ bottom: 12 })
    .onClick(() => this.doDownload('layout'))
  }

  @Builder ActionItem(icon: Resource, title: string, subtitle: string, action: () => void) {
    Row() {
      Image(icon)
        .width(40).height(40)
        .fillColor('#666666')
        .backgroundColor('#F5F5F5')
        .borderRadius(20)
        .padding(8)

      Column() {
        Text(title)
          .fontSize(16)
          .fontColor('#333333')
        if (subtitle) {
          Text(subtitle)
            .fontSize(12)
            .fontColor('#999999')
            .margin({ top: 2 })
        }
      }
      .layoutWeight(1)
      .alignItems(HorizontalAlign.Start)
      .margin({ left: 12 })

      Image($r('sys.media.ohos_ic_public_arrow_right'))
        .width(16).height(16)
        .fillColor('#CCCCCC')
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 12, bottom: 12 })
    .onClick(() => action())
  }
}
