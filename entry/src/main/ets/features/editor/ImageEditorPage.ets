/**
 * 图片编辑页面
 * 顶部工具栏 → 图片预览区 → 工具选项区(动态) → 底部工具栏
 */
import { router, window } from '@kit.ArkUI'
import { image } from '@kit.ImageKit'
import { fileIo, fileUri } from '@kit.CoreFileKit'
import { http } from '@kit.NetworkKit'
import { ToastUtil } from '../../common/components/ToastUtil'
import { FilterProcessor } from '../scan/FilterProcessor'
import { EditorSnapshot, FilterMode, ImageEditorResult } from '../../models/index'
import { CropRegion, ImageUtil } from '../../utils/ImageUtil'
import { CropOverlayComponent, CropRect } from './CropOverlayComponent'
import { ThumbnailResolver } from '../../services/ThumbnailResolver'
import { uploadService } from '../../services/UploadService'
import { cloudDocumentService } from '../../services/CloudDocumentService'
import { DocumentService, documentService } from '../../services/DocumentService'
import { documentFormatsService } from '../../services/DocumentFormatsService'
import { featureQuotaManager } from '../../services/FeatureQuotaManager'

enum EditTool {
  NONE,
  ROTATE,
  CROP,
  BRIGHTNESS,
  ERASER,
  ENHANCE
}

interface EditorRouterParams {
  imagePath?: string
  displayImagePath?: string
  pageId?: string
  documentId?: string
  pageIndex?: number
  cloudId?: number
}

interface ImageSize {
  width: number
  height: number
}

const IMAGE_EDITOR_RESULT_STORAGE_KEY: string = 'imageEditorResult'
const MAX_BITMAP_SIZE: number = 4096

function cloneSnapshot(snapshot: EditorSnapshot): EditorSnapshot {
  return {
    previewLocalPath: snapshot.previewLocalPath,
    rotation: snapshot.rotation,
    brightness: snapshot.brightness,
    filterMode: snapshot.filterMode
  }
}

function createSnapshot(previewLocalPath: string = ''): EditorSnapshot {
  return {
    previewLocalPath: previewLocalPath,
    rotation: 0,
    brightness: 0,
    filterMode: FilterMode.NONE
  }
}

function isRemotePath(path: string): boolean {
  return path.startsWith('http://') || path.startsWith('https://')
}

function sanitizePathSegment(value: string, fallback: string): string {
  const normalized = (value || '').trim().replace(/[^a-zA-Z0-9_-]/g, '_')
  return normalized || fallback
}

function getParentDir(path: string): string {
  const index = path.lastIndexOf('/')
  return index >= 0 ? path.substring(0, index) : ''
}

function ensureDirSync(dirPath: string): void {
  if (!dirPath) {
    return
  }
  try {
    if (!fileIo.accessSync(dirPath)) {
      fileIo.mkdirSync(dirPath, true)
    }
  } catch (_err) {
    fileIo.mkdirSync(dirPath, true)
  }
}

function toSandboxPath(path: string): string {
  if (!path) {
    return ''
  }
  if (path.startsWith('file://')) {
    try {
      return new fileUri.FileUri(path).path
    } catch (_e) {
      return path.replace(/^file:\/\//, '')
    }
  }
  return path
}

function toDisplayUri(path: string): string {
  if (!path) {
    return ''
  }
  if (path.startsWith('file://') || path.startsWith('http://') || path.startsWith('https://')) {
    return path
  }
  return ThumbnailResolver.toFileUri(path)
}

@Entry
@Component
struct ImageEditorPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State displayPath: string = ''
  sourcePath: string = ''
  sourceDisplayPath: string = ''
  pageId: string = ''
  documentId: string = ''
  pageIndex: number = 0
  cloudPageId: number = 0
  private sessionDir: string = ''
  private sessionFileIndex: number = 0

  @State activeTool: EditTool = EditTool.NONE
  @State editorState: EditorSnapshot = createSnapshot()
  @State isProcessing: boolean = false

  @State undoStack: EditorSnapshot[] = []
  @State redoStack: EditorSnapshot[] = []

  @State imageWidth: number = 300
  @State imageHeight: number = 400
  @State cropRect: CropRect = { left: 0, top: 0, right: 300, bottom: 400 }

  @State private containerWidth: number = 0
  @State private containerHeight: number = 0
  @State private naturalWidth: number = 0
  @State private naturalHeight: number = 0
  @State private imageDisplayWidth: number = 0
  @State private imageDisplayHeight: number = 0
  @State private imageOffsetX: number = 0
  @State private imageOffsetY: number = 0
  @State private imageLoaded: boolean = false

  @State selectedEnhance: FilterMode = FilterMode.NONE
  @State eraserSize: number = 50

  aboutToAppear(): void {
    const params = router.getParams() as EditorRouterParams
    if (params) {
      this.sourcePath = (params.imagePath || '') as string
      this.sourceDisplayPath = (params.displayImagePath || '') as string
      this.pageId = (params.pageId || '') as string
      this.documentId = (params.documentId || '') as string
      this.pageIndex = (params.pageIndex ?? 0) as number
      this.cloudPageId = (params.cloudId ?? 0) as number
    }
    featureQuotaManager.showVipInterceptPopup('image_editor', false).catch((err: Error) => {
      console.error(`[ImageEditorPage] showVipInterceptPopup failed: ${err.message}`)
    })
    this.setDarkSystemBar()
    void this.initializeEditorSession()
  }

  onPageShow(): void {
    this.setDarkSystemBar()
  }

  onPageHide(): void {
    this.restoreSystemBar()
  }

  private setDarkSystemBar(): void {
    try {
      window.getLastWindow(getContext(this)).then((win) => {
        win.setWindowSystemBarProperties({
          statusBarColor: '#00000000',
          navigationBarColor: '#00000000',
          statusBarContentColor: '#FFFFFF',
          navigationBarContentColor: '#FFFFFF'
        })
      })
    } catch (_e) {
    }
  }

  private restoreSystemBar(): void {
    try {
      window.getLastWindow(getContext(this)).then((win) => {
        win.setWindowSystemBarProperties({
          statusBarColor: '#00000000',
          navigationBarColor: '#00000000',
          statusBarContentColor: '#000000',
          navigationBarContentColor: '#000000'
        })
      })
    } catch (_e) {
    }
  }

  private getPageStorageKey(): string {
    return sanitizePathSegment(this.pageId, `page_${this.pageIndex}`)
  }

  private getDocumentStorageKey(): string {
    return sanitizePathSegment(this.documentId, 'document')
  }

  private buildSessionDir(): string {
    if (!this.sessionDir) {
      const context = getContext(this)
      this.sessionDir = `${context.cacheDir}/image_editor/${this.getDocumentStorageKey()}/${this.getPageStorageKey()}_${Date.now()}`
      ensureDirSync(this.sessionDir)
    }
    return this.sessionDir
  }

  private buildSessionFilePath(prefix: string): string {
    const dir = this.buildSessionDir()
    const fileName = `${prefix}_${Date.now()}_${this.sessionFileIndex++}.jpg`
    return `${dir}/${fileName}`
  }

  private buildEditedFilePath(): string {
    const context = getContext(this)
    const editedDir = `${context.filesDir}/documents/${this.getDocumentStorageKey()}/edits`
    ensureDirSync(editedDir)
    return `${editedDir}/${this.getPageStorageKey()}.jpg`
  }

  private isCloudDocument(): boolean {
    return DocumentService.isCloudDocumentId(this.documentId)
  }

  private sleep(ms: number): Promise<void> {
    return new Promise<void>((resolve) => {
      setTimeout(() => resolve(), ms)
    })
  }

  private sameSnapshot(left?: EditorSnapshot, right?: EditorSnapshot): boolean {
    if (!left || !right) {
      return false
    }
    return left.previewLocalPath === right.previewLocalPath &&
      left.rotation === right.rotation &&
      left.brightness === right.brightness &&
      left.filterMode === right.filterMode
  }

  private getLastCommittedSnapshot(): EditorSnapshot | undefined {
    return this.undoStack.length > 0 ? this.undoStack[this.undoStack.length - 1] : undefined
  }

  private hasPendingState(): boolean {
    return !this.sameSnapshot(this.editorState, this.getLastCommittedSnapshot())
  }

  private pushState(force: boolean = false): void {
    if (!this.editorState.previewLocalPath) {
      return
    }
    const next = cloneSnapshot(this.editorState)
    if (!force && this.sameSnapshot(next, this.getLastCommittedSnapshot())) {
      return
    }
    this.undoStack.push(next)
    this.redoStack = []
  }

  private applySnapshot(snapshot: EditorSnapshot): void {
    const next = cloneSnapshot(snapshot)
    this.editorState = next
    this.selectedEnhance = next.filterMode
    this.displayPath = toDisplayUri(next.previewLocalPath)
    this.imageLoaded = false
    this.resetCropRect(this.imageWidth, this.imageHeight)
    this.updateImageDisplaySize()
  }

  private restoreLastCommittedState(): void {
    const last = this.getLastCommittedSnapshot()
    if (last) {
      this.applySnapshot(last)
    }
  }

  private async initializeEditorSession(): Promise<void> {
    this.isProcessing = true
    this.imageLoaded = false
    try {
      let localPreviewPath = ''
      const localRawPath = toSandboxPath(this.sourcePath)
      const localDisplayPath = toSandboxPath(this.sourceDisplayPath)
      const downloadUrl = this.sourceDisplayPath || this.sourcePath

      if (localRawPath && !isRemotePath(localRawPath)) {
        localPreviewPath = localRawPath
      } else if (localDisplayPath && !isRemotePath(localDisplayPath)) {
        localPreviewPath = localDisplayPath
      } else if (downloadUrl) {
        localPreviewPath = this.buildSessionFilePath('source')
        const downloaded = await this.downloadToFile(downloadUrl, localPreviewPath)
        if (!downloaded) {
          throw new Error('下载图片失败')
        }
      }

      if (!localPreviewPath) {
        throw new Error('无可编辑图片路径')
      }

      this.editorState = createSnapshot(localPreviewPath)
      this.selectedEnhance = FilterMode.NONE
      this.displayPath = toDisplayUri(localPreviewPath)
      this.undoStack = [cloneSnapshot(this.editorState)]
      this.redoStack = []
      this.resetCropRect()
    } catch (err) {
      console.error(`[ImageEditor] initializeEditorSession failed: ${JSON.stringify(err)}`)
      this.displayPath = this.sourceDisplayPath || toDisplayUri(this.sourcePath)
      ToastUtil.error('图片加载失败')
    } finally {
      this.isProcessing = false
    }
  }

  private downloadToFile(url: string, destPath: string): Promise<boolean> {
    return new Promise<boolean>((resolve) => {
      const httpRequest = http.createHttp()
      let file: fileIo.File | null = null
      try {
        ensureDirSync(getParentDir(destPath))
        file = fileIo.openSync(destPath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC)
      } catch (err) {
        console.error(`[ImageEditor] downloadToFile create file failed: ${JSON.stringify(err)}`)
        httpRequest.destroy()
        resolve(false)
        return
      }
      const fd = file.fd

      httpRequest.on('dataReceive', (data: ArrayBuffer) => {
        try {
          fileIo.writeSync(fd, data)
        } catch (err) {
          console.error(`[ImageEditor] downloadToFile write chunk failed: ${JSON.stringify(err)}`)
        }
      })

      httpRequest.on('dataEnd', () => {
        try {
          fileIo.closeSync(fd)
        } catch (_e) {
        }
        httpRequest.off('dataReceive')
        httpRequest.off('dataEnd')
        httpRequest.destroy()
        resolve(true)
      })

      httpRequest.requestInStream(url, {
        method: http.RequestMethod.GET,
        connectTimeout: 15000,
        readTimeout: 60000
      }).then((code: number) => {
        if (code < 200 || code >= 300) {
          try {
            fileIo.closeSync(fd)
          } catch (_e) {
          }
          httpRequest.off('dataReceive')
          httpRequest.off('dataEnd')
          httpRequest.destroy()
          resolve(false)
        }
      }).catch((err: Error) => {
        console.error(`[ImageEditor] downloadToFile requestInStream error: ${JSON.stringify(err)}`)
        try {
          fileIo.closeSync(fd)
        } catch (_e) {
        }
        httpRequest.off('dataReceive')
        httpRequest.off('dataEnd')
        httpRequest.destroy()
        resolve(false)
      })
    })
  }

  private undo(): void {
    this.activeTool = EditTool.NONE
    if (this.hasPendingState()) {
      this.redoStack.push(cloneSnapshot(this.editorState))
      const lastCommitted = this.getLastCommittedSnapshot()
      if (lastCommitted) {
        this.applySnapshot(lastCommitted)
      }
      return
    }
    if (this.undoStack.length > 1) {
      const current = this.undoStack.pop()
      if (current) {
        this.redoStack.push(cloneSnapshot(current))
      }
      const previous = this.getLastCommittedSnapshot()
      if (previous) {
        this.applySnapshot(previous)
      }
    }
  }

  private redo(): void {
    if (this.redoStack.length === 0) {
      return
    }
    this.activeTool = EditTool.NONE
    const next = this.redoStack.pop()
    if (next) {
      this.undoStack.push(cloneSnapshot(next))
      this.applySnapshot(next)
    }
  }

  private hasChanges(): boolean {
    return this.undoStack.length > 1 || this.hasPendingState()
  }

  private rotateLeft(): void {
    this.editorState = {
      previewLocalPath: this.editorState.previewLocalPath,
      rotation: (this.editorState.rotation - 90 + 360) % 360,
      brightness: this.editorState.brightness,
      filterMode: this.editorState.filterMode
    }
    this.updateImageDisplaySize()
    this.pushState()
  }

  private rotateRight(): void {
    this.editorState = {
      previewLocalPath: this.editorState.previewLocalPath,
      rotation: (this.editorState.rotation + 90) % 360,
      brightness: this.editorState.brightness,
      filterMode: this.editorState.filterMode
    }
    this.updateImageDisplaySize()
    this.pushState()
  }

  private selectEnhance(mode: FilterMode): void {
    this.selectedEnhance = mode
    this.editorState = {
      previewLocalPath: this.editorState.previewLocalPath,
      rotation: this.editorState.rotation,
      brightness: this.editorState.brightness,
      filterMode: mode
    }
  }

  private commitBrightnessIfNeeded(): void {
    if (this.activeTool === EditTool.BRIGHTNESS && this.hasPendingState()) {
      this.pushState()
    }
  }

  private commitEnhanceIfNeeded(): void {
    if (this.activeTool === EditTool.ENHANCE && this.hasPendingState()) {
      this.pushState()
    }
  }

  private cancelToolOptions(): void {
    if (this.activeTool === EditTool.CROP) {
      this.resetCropRect()
    } else if (this.activeTool === EditTool.BRIGHTNESS || this.activeTool === EditTool.ENHANCE) {
      this.restoreLastCommittedState()
    }
    this.activeTool = EditTool.NONE
  }

  private handleToolSelection(tool: EditTool): void {
    if (tool === EditTool.ERASER) {
      ToastUtil.show('魔法擦除功能开发中')
      return
    }

    if (this.activeTool === tool) {
      if (tool === EditTool.CROP) {
        this.cancelToolOptions()
      } else if (tool === EditTool.BRIGHTNESS) {
        this.commitBrightnessIfNeeded()
        this.activeTool = EditTool.NONE
      } else if (tool === EditTool.ENHANCE) {
        this.commitEnhanceIfNeeded()
        this.activeTool = EditTool.NONE
      } else {
        this.activeTool = EditTool.NONE
      }
      return
    }

    if (this.activeTool === EditTool.BRIGHTNESS) {
      this.commitBrightnessIfNeeded()
    } else if (this.activeTool === EditTool.ENHANCE) {
      this.commitEnhanceIfNeeded()
    } else if (this.activeTool === EditTool.CROP) {
      this.resetCropRect()
    }

    this.activeTool = tool
    if (tool === EditTool.CROP) {
      this.resetCropRect(this.imageWidth, this.imageHeight)
    }
    if (tool === EditTool.ENHANCE) {
      this.selectedEnhance = this.editorState.filterMode
    }
  }

  private getEffectiveNaturalSize(): ImageSize {
    if (this.editorState.rotation % 180 === 0) {
      return { width: this.naturalWidth, height: this.naturalHeight }
    }
    return { width: this.naturalHeight, height: this.naturalWidth }
  }

  private updateImageDisplaySize(): void {
    if (this.containerWidth <= 0 || this.containerHeight <= 0 || this.naturalWidth <= 0 || this.naturalHeight <= 0) {
      return
    }

    const effectiveSize = this.getEffectiveNaturalSize()
    const aspectRatio = effectiveSize.width / effectiveSize.height
    let displayWidth: number
    let displayHeight: number

    if (this.containerWidth / this.containerHeight > aspectRatio) {
      displayHeight = this.containerHeight
      displayWidth = this.containerHeight * aspectRatio
    } else {
      displayWidth = this.containerWidth
      displayHeight = this.containerWidth / aspectRatio
    }

    this.imageDisplayWidth = displayWidth
    this.imageDisplayHeight = displayHeight
    this.imageOffsetX = (this.containerWidth - displayWidth) / 2
    this.imageOffsetY = (this.containerHeight - displayHeight) / 2
    this.imageWidth = this.containerWidth
    this.imageHeight = this.containerHeight

    if (this.activeTool !== EditTool.CROP ||
      this.cropRect.right <= this.cropRect.left ||
      this.cropRect.bottom <= this.cropRect.top ||
      this.cropRect.left < this.imageOffsetX ||
      this.cropRect.top < this.imageOffsetY ||
      this.cropRect.right > this.imageOffsetX + displayWidth ||
      this.cropRect.bottom > this.imageOffsetY + displayHeight) {
      this.resetCropRect()
    }
  }

  private resetCropRect(_width: number = this.imageWidth, _height: number = this.imageHeight): void {
    if (this.imageDisplayWidth > 0 && this.imageDisplayHeight > 0) {
      this.cropRect = {
        left: this.imageOffsetX,
        top: this.imageOffsetY,
        right: this.imageOffsetX + this.imageDisplayWidth,
        bottom: this.imageOffsetY + this.imageDisplayHeight
      }
      return
    }
    this.cropRect = { left: 0, top: 0, right: _width, bottom: _height }
  }

  private clamp(value: number, min: number, max: number): number {
    return Math.max(min, Math.min(max, value))
  }

  private async buildCropRegion(pixelMap: image.PixelMap): Promise<CropRegion | null> {
    const displayWidth = this.imageDisplayWidth
    const displayHeight = this.imageDisplayHeight
    if (displayWidth <= 0 || displayHeight <= 0) {
      return null
    }

    const info = await pixelMap.getImageInfo()
    const left = this.clamp(this.cropRect.left - this.imageOffsetX, 0, displayWidth)
    const top = this.clamp(this.cropRect.top - this.imageOffsetY, 0, displayHeight)
    const right = this.clamp(this.cropRect.right - this.imageOffsetX, left + 1, displayWidth)
    const bottom = this.clamp(this.cropRect.bottom - this.imageOffsetY, top + 1, displayHeight)
    const x = this.clamp(Math.round(left / displayWidth * info.size.width), 0, Math.max(0, info.size.width - 1))
    const y = this.clamp(Math.round(top / displayHeight * info.size.height), 0, Math.max(0, info.size.height - 1))
    const width = this.clamp(Math.round((right - left) / displayWidth * info.size.width), 1, info.size.width - x)
    const height = this.clamp(Math.round((bottom - top) / displayHeight * info.size.height), 1, info.size.height - y)

    if (x === 0 && y === 0 && width === info.size.width && height === info.size.height) {
      return null
    }
    return { x, y, width, height }
  }

  private async renderCurrentStateToPath(targetPath: string, applyCrop: boolean = false): Promise<boolean> {
    if (!this.editorState.previewLocalPath) {
      return false
    }

    ensureDirSync(getParentDir(targetPath))
    const pixelMap = await ImageUtil.loadFromFile(this.editorState.previewLocalPath, {
      maxWidth: MAX_BITMAP_SIZE,
      maxHeight: MAX_BITMAP_SIZE
    })
    if (!pixelMap) {
      return false
    }

    try {
      if (this.editorState.rotation !== 0) {
        await ImageUtil.rotate(pixelMap, this.editorState.rotation)
      }
      if (applyCrop) {
        const cropRegion = await this.buildCropRegion(pixelMap)
        if (cropRegion) {
          await ImageUtil.crop(pixelMap, cropRegion)
        }
      }
      if (this.editorState.brightness !== 0) {
        await ImageUtil.applyBrightness(pixelMap, this.editorState.brightness)
      }
      if (this.editorState.filterMode !== FilterMode.NONE) {
        await FilterProcessor.applyFilter(pixelMap, this.editorState.filterMode)
      }
      return await ImageUtil.saveToFile(pixelMap, targetPath, { quality: 95 })
    } finally {
      try {
        pixelMap.release()
      } catch (_e) {
      }
    }
  }

  private async confirmToolOptions(): Promise<void> {
    if (this.activeTool !== EditTool.CROP || this.isProcessing || !this.editorState.previewLocalPath) {
      return
    }

    this.isProcessing = true
    try {
      const previewPath = this.buildSessionFilePath('crop')
      const saved = await this.renderCurrentStateToPath(previewPath, true)
      if (!saved) {
        ToastUtil.error('裁剪失败')
        return
      }

      this.editorState = createSnapshot(previewPath)
      this.selectedEnhance = FilterMode.NONE
      this.displayPath = toDisplayUri(previewPath)
      this.pushState(true)
      this.activeTool = EditTool.NONE
      this.resetCropRect()
      ToastUtil.success('裁剪已应用')
    } catch (err) {
      console.error(`[ImageEditor] confirm crop failed: ${JSON.stringify(err)}`)
      ToastUtil.error('裁剪失败')
    } finally {
      this.isProcessing = false
    }
  }

  private async uploadEditedToCloud(localFilePath: string): Promise<number> {
    const remoteId = DocumentService.getRemoteId(this.documentId)
    if (!remoteId || !this.cloudPageId) {
      throw new Error('云端文档信息不完整')
    }

    const uploadResult = await uploadService.uploadFile({
      uri: fileUri.getUriFromPath(localFilePath),
      mimeType: 'image/jpeg'
    })
    if (!uploadResult?.url) {
      throw new Error('上传结果缺少 URL')
    }

    await cloudDocumentService.deletePage(remoteId, String(this.cloudPageId))
    await cloudDocumentService.addPage(remoteId, {
      url: uploadResult.url,
      originalUrl: uploadResult.url,
      processedUrl: uploadResult.url,
      thumbnailUrl: uploadResult.url,
      width: uploadResult.width,
      height: uploadResult.height,
      fileSize: uploadResult.fileSize,
      enhanceMode: 'none',
      mimeType: 'image/jpeg'
    }, this.pageIndex)

    for (let attempt = 0; attempt < 3; attempt++) {
      documentService.clearCloudCache(this.documentId)
      const freshPages = await documentService.getPagesByDocumentId(this.documentId)
      const freshPage = freshPages[this.pageIndex]
      if (freshPage?.cloudId) {
        await documentFormatsService.deleteAllServerFormats(this.documentId)
        return freshPage.cloudId
      }
      if (attempt < 2) {
        await this.sleep(300)
      }
    }

    throw new Error('获取最新云端页面失败')
  }

  private storeEditorResult(result: ImageEditorResult): void {
    AppStorage.setOrCreate(IMAGE_EDITOR_RESULT_STORAGE_KEY, JSON.stringify(result))
  }

  private async save(): Promise<void> {
    if (this.isProcessing) {
      return
    }
    if (!this.editorState.previewLocalPath) {
      ToastUtil.error('无法保存：文件路径无效')
      return
    }

    if (this.activeTool === EditTool.BRIGHTNESS) {
      this.commitBrightnessIfNeeded()
    }
    if (this.activeTool === EditTool.ENHANCE) {
      this.commitEnhanceIfNeeded()
    }

    this.isProcessing = true
    try {
      const targetPath = this.buildEditedFilePath()
      const saved = await this.renderCurrentStateToPath(targetPath, false)
      if (!saved) {
        ToastUtil.error('保存失败')
        return
      }

      let nextCloudPageId: number | undefined = this.cloudPageId || undefined
      if (this.isCloudDocument()) {
        nextCloudPageId = await this.uploadEditedToCloud(targetPath)
        if (nextCloudPageId) {
          this.cloudPageId = nextCloudPageId
        }
      }

      const savedAt = Date.now()
      this.storeEditorResult({
        documentId: this.documentId,
        pageId: this.pageId,
        pageIndex: this.pageIndex,
        editedLocalPath: targetPath,
        editedDisplayPath: toDisplayUri(targetPath),
        cloudPageId: nextCloudPageId,
        savedAt: savedAt
      })

      ToastUtil.success('保存成功')
      router.back()
    } catch (err) {
      console.error(`[ImageEditor] save failed: ${JSON.stringify(err)}`)
      ToastUtil.error('保存失败')
    } finally {
      this.isProcessing = false
    }
  }

  private goBack(): void {
    if (this.hasChanges()) {
      AlertDialog.show({
        title: '提示',
        message: '有未保存的编辑，确定要离开吗？',
        primaryButton: {
          value: '离开',
          fontColor: '#FF3B30',
          action: () => router.back()
        },
        secondaryButton: {
          value: '继续编辑',
          fontColor: '#007AFF',
          action: () => {
          }
        }
      })
      return
    }
    router.back()
  }

  build() {
    Column() {
      this.TopToolBar()

      Stack() {
        Image(this.displayPath)
          .width('100%')
          .height('100%')
          .objectFit(ImageFit.Contain)
          .rotate({ angle: this.editorState.rotation })
          .brightness(1 + this.editorState.brightness / 100)
          .onComplete((event) => {
            if (event) {
              this.naturalWidth = event.width
              this.naturalHeight = event.height
              this.imageLoaded = true
              this.updateImageDisplaySize()
            }
          })
          .onError(() => {
            const fallback = toDisplayUri(this.editorState.previewLocalPath)
            if (fallback && fallback !== this.displayPath) {
              this.displayPath = fallback
            }
          })

        if (this.activeTool === EditTool.CROP && this.imageLoaded && this.imageDisplayWidth > 0) {
          CropOverlayComponent({
            imageWidth: this.containerWidth,
            imageHeight: this.containerHeight,
            limitLeft: this.imageOffsetX,
            limitTop: this.imageOffsetY,
            limitRight: this.imageOffsetX + this.imageDisplayWidth,
            limitBottom: this.imageOffsetY + this.imageDisplayHeight,
            cropRect: $cropRect,
            onCropRectChanged: (rect: CropRect) => {
              this.cropRect = rect
            }
          })
            .width('100%')
            .height('100%')
        }
      }
      .width('100%')
      .layoutWeight(1)
      .backgroundColor('#000000')
      .onAreaChange((_oldVal: Area, newVal: Area) => {
        this.containerWidth = Number(newVal.width) || 300
        this.containerHeight = Number(newVal.height) || 400
        this.updateImageDisplaySize()
      })

      if (this.activeTool !== EditTool.NONE) {
        this.ToolOptionsArea()
      }

      this.BottomToolBar()

      if (this.isProcessing) {
        Column() {
          LoadingProgress().width(48).height(48).color(Color.White)
          Text('处理中...')
            .fontSize(14)
            .fontColor(Color.White)
            .margin({ top: 12 })
        }
        .width('100%')
        .height('100%')
        .backgroundColor('#CC000000')
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
        .position({ x: 0, y: 0 })
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#000000')
    .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])
  }

  @Builder
  TopToolBar() {
    Row() {
      Stack() {
        Image($r('app.media.ic_close')).width(24).height(24).fillColor(Color.White)
      }
      .width(40)
      .height(40)
      .alignContent(Alignment.Center)
      .onClick(() => this.goBack())

      Blank()

      Stack() {
        Image($r('app.media.ic_undo')).width(24).height(24).fillColor(Color.White)
          .opacity((this.undoStack.length > 1 || this.hasPendingState()) ? 1 : 0.3)
      }
      .width(40)
      .height(40)
      .alignContent(Alignment.Center)
      .margin({ right: 8 })
      .onClick(() => this.undo())

      Stack() {
        Image($r('app.media.ic_redo')).width(24).height(24).fillColor(Color.White)
          .opacity(this.redoStack.length > 0 ? 1 : 0.3)
      }
      .width(40)
      .height(40)
      .alignContent(Alignment.Center)
      .margin({ right: 16 })
      .onClick(() => this.redo())

      Text('保存')
        .fontSize(14)
        .fontColor(Color.White)
        .textAlign(TextAlign.Center)
        .height(36)
        .padding({ left: 16, right: 16 })
        .backgroundColor('#007AFF')
        .borderRadius(18)
        .onClick(() => {
          void this.save()
        })
    }
    .width('100%')
    .height(this.topSafeHeight + 56)
    .padding({ left: 16, right: 16, top: this.topSafeHeight })
    .backgroundColor('#000000')
    .alignItems(VerticalAlign.Center)
  }

  @Builder
  BottomToolBar() {
    Scroll() {
      Row() {
        this.BottomToolItem($r('app.media.ic_rotate_right'), '旋转', EditTool.ROTATE)
        this.BottomToolItem($r('app.media.ic_crop'), '裁剪', EditTool.CROP)
        this.BottomToolItem($r('app.media.ic_brightness'), '亮度', EditTool.BRIGHTNESS)
        this.BottomToolItem($r('app.media.ic_eraser'), '魔法擦除', EditTool.ERASER)
        this.BottomToolItem($r('app.media.ic_enhance'), '增强', EditTool.ENHANCE)
      }
      .padding({ top: 12, bottom: 12, left: 8, right: 8 })
    }
    .scrollable(ScrollDirection.Horizontal)
    .scrollBar(BarState.Off)
    .width('100%')
    .backgroundColor('#000000')
  }

  @Builder
  BottomToolItem(icon: Resource, label: string, tool: EditTool) {
    Column() {
      Image(icon)
        .width(28)
        .height(28)
        .fillColor(this.activeTool === tool ? '#007AFF' : '#FFFFFF')

      Text(label)
        .fontSize(12)
        .fontColor(this.activeTool === tool ? '#007AFF' : '#FFFFFF')
        .margin({ top: 4 })
    }
    .alignItems(HorizontalAlign.Center)
    .padding(12)
    .onClick(() => this.handleToolSelection(tool))
  }

  @Builder
  ToolOptionsArea() {
    Column() {
      if (this.activeTool === EditTool.ROTATE) {
        this.RotateOptions()
      } else if (this.activeTool === EditTool.CROP) {
        this.CropOptions()
      } else if (this.activeTool === EditTool.BRIGHTNESS) {
        this.BrightnessOptions()
      } else if (this.activeTool === EditTool.ENHANCE) {
        this.EnhanceOptions()
      }
    }
    .width('100%')
    .backgroundColor('#000000')
  }

  @Builder
  RotateOptions() {
    Row() {
      Stack() {
        Image($r('app.media.ic_rotate_left')).width(28).height(28).fillColor(Color.White)
      }
      .width(56)
      .height(56)
      .alignContent(Alignment.Center)
      .onClick(() => this.rotateLeft())

      Column().width(24)

      Stack() {
        Image($r('app.media.ic_rotate_right')).width(28).height(28).fillColor(Color.White)
      }
      .width(56)
      .height(56)
      .alignContent(Alignment.Center)
      .onClick(() => this.rotateRight())
    }
    .width('100%')
    .justifyContent(FlexAlign.Center)
    .padding(16)
  }

  @Builder
  CropOptions() {
    Row() {
      Text('取消')
        .fontSize(14)
        .fontColor(Color.White)
        .textAlign(TextAlign.Center)
        .height(44)
        .layoutWeight(1)
        .margin({ right: 8 })
        .borderRadius(8)
        .border({ width: 1, color: '#666666' })
        .onClick(() => this.cancelToolOptions())

      Text('重置')
        .fontSize(14)
        .fontColor(Color.White)
        .textAlign(TextAlign.Center)
        .height(44)
        .layoutWeight(1)
        .margin({ left: 8, right: 8 })
        .borderRadius(8)
        .border({ width: 1, color: '#666666' })
        .onClick(() => {
          this.resetCropRect()
        })

      Text('确认')
        .fontSize(14)
        .fontColor(Color.White)
        .textAlign(TextAlign.Center)
        .height(44)
        .layoutWeight(1)
        .margin({ left: 8 })
        .borderRadius(8)
        .backgroundColor('#007AFF')
        .onClick(() => {
          void this.confirmToolOptions()
        })
    }
    .width('100%')
    .padding(16)
  }

  @Builder
  BrightnessOptions() {
    Column() {
      Text('亮度')
        .fontSize(14)
        .fontColor(Color.White)

      Slider({ value: this.editorState.brightness + 100, min: 0, max: 200, step: 1 })
        .width('100%')
        .margin({ top: 8 })
        .blockColor('#007AFF')
        .trackColor('#333333')
        .selectedColor('#007AFF')
        .onChange((value: number) => {
          this.editorState = {
            previewLocalPath: this.editorState.previewLocalPath,
            rotation: this.editorState.rotation,
            brightness: value - 100,
            filterMode: this.editorState.filterMode
          }
        })
        .onTouch((event: TouchEvent) => {
          if (event.type === TouchType.Up || event.type === TouchType.Cancel) {
            this.commitBrightnessIfNeeded()
          }
        })
    }
    .width('100%')
    .padding(16)
  }

  @Builder
  EnhanceOptions() {
    Column() {
      Text('选择增强效果')
        .fontSize(14)
        .fontColor(Color.White)
        .margin({ bottom: 12 })

      Scroll() {
        Row() {
          this.EnhanceIconItem($r('app.media.ic_enhance'), '自动', FilterMode.AUTO)
          this.EnhanceColorItem('#888888', '灰度', FilterMode.COLOR)
          this.EnhanceColorItem('#444444', '黑白', FilterMode.BW)
          this.EnhanceIconItem($r('app.media.ic_sharpen'), '锐化', FilterMode.SHARPEN)
          this.EnhanceIconItem($r('app.media.ic_refresh'), '原图', FilterMode.NONE)
        }
      }
      .scrollable(ScrollDirection.Horizontal)
      .scrollBar(BarState.Off)
      .width('100%')
    }
    .width('100%')
    .padding(16)
    .alignItems(HorizontalAlign.Start)
  }

  @Builder
  EnhanceIconItem(icon: Resource, label: string, mode: FilterMode) {
    Column() {
      Stack() {
        Image(icon).width(24).height(24).fillColor(Color.White)
      }
      .width(40)
      .height(40)
      .borderRadius(20)
      .backgroundColor(this.selectedEnhance === mode ? '#007AFF' : '#333333')
      .alignContent(Alignment.Center)

      Text(label)
        .fontSize(11)
        .fontColor(this.selectedEnhance === mode ? '#007AFF' : '#FFFFFF')
        .margin({ top: 4 })
    }
    .alignItems(HorizontalAlign.Center)
    .padding(8)
    .onClick(() => this.selectEnhance(mode))
  }

  @Builder
  EnhanceColorItem(color: string, label: string, mode: FilterMode) {
    Column() {
      Column()
        .width(40)
        .height(40)
        .borderRadius(20)
        .backgroundColor(this.selectedEnhance === mode ? '#007AFF' : color)

      Text(label)
        .fontSize(11)
        .fontColor(this.selectedEnhance === mode ? '#007AFF' : '#FFFFFF')
        .margin({ top: 4 })
    }
    .alignItems(HorizontalAlign.Center)
    .padding(8)
    .onClick(() => this.selectEnhance(mode))
  }
}
