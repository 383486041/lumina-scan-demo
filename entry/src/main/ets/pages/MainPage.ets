/**
 * 主页面
 * 底部 4 Tab 导航：首页、文档、工具、我的
 */
import { common } from '@kit.AbilityKit'
import { router, window } from '@kit.ArkUI'
import { http } from '@kit.NetworkKit'
import { fileIo, fileUri } from '@kit.CoreFileKit'
import { util } from '@kit.ArkTS'
import { EmptyType, EmptyView } from '../common/components/EmptyView'
import { ToastUtil } from '../common/components/ToastUtil'
import { FileHelper } from '../common/storage/FileHelper'
import { RouterPath } from '../common/router/RouterPath'
import { DocumentModel, DocType, isCertificateDocType, BannerItem } from '../models/index'
import { documentService, DocumentStats } from '../services/DocumentService'
import { featureQuotaManager } from '../services/FeatureQuotaManager'
import { sessionManager, UserInfo } from '../services/SessionManager'
import { userService } from '../services/UserService'
import { LoginSheetController, LoginBottomSheet } from '../features/auth/LoginBottomSheet'
import { AuthEvent, authEventBus } from '../common/auth/AuthEventBus'
import { ConfirmDialogUtil } from '../common/components/ConfirmDialog'
import { ossService } from '../services/OssService'
import { ThumbnailResolver } from '../services/ThumbnailResolver'
import { DateUtil } from '../utils/index'
import { KVStore } from '../common/storage/KVStore'
import { STORAGE_KEYS, APP_LINKS } from '../common/Constants'
import { phoneAuthManager } from '../services/PhoneAuthManager'
import { AppBootstrap } from '../common/AppBootstrap'
import { bannerService } from '../services/BannerService'
import { ImagePicker } from '../utils/ImagePicker'
import { uploadService } from '../services/UploadService'
import { cloudDocumentService, CloudFilePayload } from '../services/CloudDocumentService'
import { scanDocumentService, ScanSavePageInput } from '../features/scan/ScanDocumentService'
import { FilterMode } from '../models/index'
import { FeatureKey } from '../services/FeatureQuotaService'
import { initAnalyticsAfterPrivacyConsent } from '../abilityStage/MyAbilityStage'
import { LumiColor, LumiFont, LumiRadius, LumiSpace } from '../common/theme/LumiTheme'

interface TabItem {
  title: string
  icon: Resource
  iconSelected: Resource
}

interface MenuActionConfig {
  icon: Resource
  title: string
  subtitle?: string
}

class ToolItemData {
  title: string;
  icon: Resource;

  constructor(title: string, icon: Resource) {
    this.title = title;
    this.icon = icon;
  }
}

interface DocumentDetailRouteParams {
  documentId: string
}

interface IdCardPreviewRouteParams {
  docId: string
  title: string
}

@Entry
@Component
struct MainPage {
  @StorageProp('bottomSafeHeight') bottomSafeHeight: number = 0
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State currentIndex: number = 0
  @State documentList: DocumentModel[] = []
  @State documentStats: DocumentStats = {
    documentCount: 0,
    pageCount: 0,
    totalSize: 0
  }
  @State isLoadingDocuments: boolean = true
  @State userInfo: UserInfo | null = null
  @State isLoggedIn: boolean = false
  @State avatarUrl: string = ''
  @State showPrivacyDialog: boolean = false
  @State bannerList: BannerItem[] = []
  @State bannerCurrentIndex: number = 0
  @State isGridMode: boolean = false
  @State isSortAscending: boolean = false
  @State isImporting: boolean = false
  @State categoryMode: string = 'none' // 'none' | 'file_type' | 'purpose'
  private hasTriedShowActivityPopup: boolean = false

  private tabList: TabItem[] = [
    {
      title: '首页',
      icon: $r('app.media.home_unselected'),
      iconSelected: $r('app.media.home_selected')
    },
    {
      title: '文档',
      icon: $r('app.media.document_unselected'),
      iconSelected: $r('app.media.document_selected')
    },
    {
      title: '工具',
      icon: $r('app.media.tool_unselected'),
      iconSelected: $r('app.media.tool_selected')
    },
    {
      title: '我的',
      icon: $r('app.media.my_unselected'),
      iconSelected: $r('app.media.my_selected')
    }
  ]

  private tabController: TabsController = new TabsController()
  private loginSheetController: LoginSheetController = new LoginSheetController()
  private loginDialog: CustomDialogController = new CustomDialogController({
    builder: LoginBottomSheet({
      closeSheet: () => { this.loginDialog.close() },
      onSuccess: (userInfo) => {
        this.loginSheetController.currentOptions.onSuccess?.(userInfo)
        this.loginDialog.close()
      },
      onDismiss: () => {
        this.loginSheetController.currentOptions.onCancel?.()
      }
    }),
    alignment: DialogAlignment.Bottom,
    customStyle: true,
    autoCancel: true,
    maskColor: '#66000000'
  })
  private authEventListener: (event: AuthEvent) => void = (event: AuthEvent) => {
    this.handleAuthEvent(event)
  }

  aboutToAppear(): void {
    this.loginSheetController.bindDialogOpener(() => { this.loginDialog.open() })
    authEventBus.on(this.authEventListener)
    this.initializePage()
  }

  private async initializePage(): Promise<void> {
    await this.checkPrivacyConsent()
    await this.refreshMainData()
    await this.tryShowHomeActivityPopup()
  }

  private async checkPrivacyConsent(): Promise<void> {
    try {
      const accepted = await KVStore.getBoolean(STORAGE_KEYS.PRIVACY_ACCEPTED, false)
      if (!accepted) {
        this.showPrivacyDialog = true
      } else {
        initAnalyticsAfterPrivacyConsent()
      }
    } catch (_e) {
      this.showPrivacyDialog = true
    }
  }

  private async acceptPrivacy(): Promise<void> {
    this.showPrivacyDialog = false
    try {
      await KVStore.put(STORAGE_KEYS.PRIVACY_ACCEPTED, true)
      initAnalyticsAfterPrivacyConsent()
      // 初始化一键登录 SDK
      const context = AppBootstrap.getContext()
      phoneAuthManager.init(context)
      await this.tryShowHomeActivityPopup()
    } catch (e) {
      console.error(`[MainPage] acceptPrivacy failed: ${JSON.stringify(e)}`)
    }
  }

  private rejectPrivacy(): void {
    this.showPrivacyDialog = false
    // 退出应用
    const context = getContext(this) as common.UIAbilityContext
    context.terminateSelf()
  }

  aboutToDisappear(): void {
    authEventBus.off(this.authEventListener)
  }

  private handleAuthEvent(event: AuthEvent): void {
    if (event === AuthEvent.TOKEN_EXPIRED) {
      this.isLoggedIn = false
      this.userInfo = null
      this.avatarUrl = ''
      this.hideSignedOutIdPhotoDocuments()
      ConfirmDialogUtil.show({
        title: '登录已失效',
        message: '您的登录状态已过期，请重新登录',
        confirmText: '重新登录',
        cancelText: '稍后',
        onConfirm: () => {
          this.loginSheetController.show({
            onSuccess: () => {
              this.refreshMainData()
            }
          })
        }
      })
    } else if (event === AuthEvent.DEVICE_KICKED) {
      this.isLoggedIn = false
      this.userInfo = null
      this.avatarUrl = ''
      this.hideSignedOutIdPhotoDocuments()
      ConfirmDialogUtil.show({
        title: '账号已下线',
        message: '您的账号已在其他设备登录，请重新登录',
        confirmText: '重新登录',
        cancelText: '稍后',
        onConfirm: () => {
          this.loginSheetController.show({
            onSuccess: () => {
              this.refreshMainData()
            }
          })
        }
      })
    } else if (event === AuthEvent.LOGOUT) {
      this.isLoggedIn = false
      this.userInfo = null
      this.avatarUrl = ''
      this.hideSignedOutIdPhotoDocuments()
      // 先清除本地证件照记录，完成后再刷新列表
      documentService.deleteIdPhotoDocuments().then(() => {
        this.refreshMainData()
      })
    }
  }

  onPageShow(): void {
    this.refreshMainData()
    // 从隐私政策/用户协议页面返回时，若尚未同意则重新显示弹窗
    this.restorePrivacyDialogIfNeeded()
  }

  private async restorePrivacyDialogIfNeeded(): Promise<void> {
    if (this.showPrivacyDialog) {
      return
    }
    try {
      const accepted = await KVStore.getBoolean(STORAGE_KEYS.PRIVACY_ACCEPTED, false)
      if (!accepted) {
        this.showPrivacyDialog = true
      }
    } catch (_e) {
      // ignore
    }
  }

  private async refreshMainData(): Promise<void> {
    await Promise.all([
      this.loadDocuments(),
      this.loadUserInfo(),
      this.loadBanners()
    ])
  }

  private async loadDocuments(): Promise<void> {
    this.isLoadingDocuments = true
    try {
      const allDocs = await documentService.getAllDocuments()
      const context = getContext(this)
      const cacheDir = context.cacheDir

      // 解析本地文档缩略图路径（Image 组件需要 file:// URI，不能用原始沙箱路径）
      // 注意：必须在赋值给 @State 之前完成转换，否则 ArkUI 不会触发重渲染
      ThumbnailResolver.resolveLocalPaths(allDocs)
      ThumbnailResolver.hydrateCachedCloudThumbnails(allDocs, cacheDir)

      // 排序：默认降序（最新在前），可切换升序
      if (this.isSortAscending) {
        allDocs.sort((a, b) => a.updatedAt - b.updatedAt)
      } else {
        allDocs.sort((a, b) => b.updatedAt - a.updatedAt)
      }

      this.documentList = allDocs
      this.documentStats = await documentService.getDocumentStats()

      // 异步解析云端文档缩略图（签名 + 下载到本地缓存）
      this.resolveCloudThumbnails()
    } catch (err) {
      console.error(`[MainPage] Load documents failed: ${JSON.stringify(err)}`)
      // ToastUtil.error('加载文档失败')
    } finally {
      this.isLoadingDocuments = false
    }
  }

  private refreshDocumentsAfterImport(): void {
    this.loadDocuments()
    setTimeout(() => {
      this.loadDocuments()
    }, 300)
    setTimeout(() => {
      this.loadDocuments()
    }, 900)
  }

  private hideSignedOutIdPhotoDocuments(): void {
    const filteredDocuments = this.documentList.filter((doc: DocumentModel) => doc.docType !== DocType.ID_PHOTO)
    if (filteredDocuments.length === this.documentList.length) {
      return
    }

    this.documentList = filteredDocuments
    this.documentStats = {
      documentCount: filteredDocuments.length,
      pageCount: filteredDocuments.reduce((total: number, doc: DocumentModel) => total + (doc.pageCount || 0), 0),
      totalSize: filteredDocuments.reduce((total: number, doc: DocumentModel) => total + (doc.fileSize || 0), 0)
    }
  }

  private async resolveCloudThumbnails(): Promise<void> {
    const context = getContext(this)
    const cacheDir = context.cacheDir

    const allUpdated = await ThumbnailResolver.resolveCloudThumbnails(this.documentList, cacheDir)
    if (allUpdated) {
      this.documentList = [...this.documentList]
    }
  }

  private async loadUserInfo(): Promise<void> {
    try {
      const cachedUserInfo = await sessionManager.getUserInfo()
      this.userInfo = cachedUserInfo
      this.isLoggedIn = cachedUserInfo !== null
      if (!cachedUserInfo) {
        this.avatarUrl = ''
        return
      }

      let avatarToResolve = cachedUserInfo.avatar
      try {
        const latestUserInfo = await userService.getUserDetail()
        await sessionManager.saveUserInfo(latestUserInfo)
        this.userInfo = latestUserInfo
        this.isLoggedIn = true
        avatarToResolve = latestUserInfo.avatar
      } catch (refreshErr) {
        console.error(`[MainPage] Refresh user info failed: ${JSON.stringify(refreshErr)}`)
      }
      await this.resolveAvatarUrl(avatarToResolve)
    } catch (err) {
      console.error(`[MainPage] Load user info failed: ${JSON.stringify(err)}`)
      this.userInfo = null
      this.isLoggedIn = false
      this.avatarUrl = ''
    }
  }

  private async loadBanners(): Promise<void> {
    try {
      this.bannerList = await bannerService.getBanners()
    } catch (err) {
      console.error(`[MainPage] Load banners failed: ${JSON.stringify(err)}`)
    }
  }

  private handleBannerTap(banner: BannerItem): void {
    if (banner.linkType === 'none' || !banner.linkValue) {
      return
    }
    if (banner.linkType === 'url') {
      router.pushUrl({
        url: RouterPath.WEB_BROWSER,
        params: { url: banner.linkValue, title: banner.title }
      })
      return
    }
    if (banner.linkType === 'internal') {
      switch (banner.linkValue) {
        case 'subscription':
          this.openVipPage()
          break
        case 'scan':
          this.requireLogin(() => this.openScan())
          break
        case 'certificate':
          this.requireLogin(() => {
            router.pushUrl({ url: RouterPath.SCAN_CAMERA, params: { mode: 'idcard', source: 'camera' } })
          })
          break
        case 'idPhotoHome':
          this.requireLogin(() => {
            router.pushUrl({ url: RouterPath.ID_PHOTO_HOME })
          })
          break
        case 'ocr':
          this.requireLogin(() => {
            this.openTextExtractPicker()
          })
          break
        case 'convertWord':
          this.requireLogin(() => {
            this.openDocumentConvert('word')
          })
          break
        case 'convertExcel':
          this.requireLogin(() => {
            this.openDocumentConvert('excel')
          })
          break
        case 'convertPdf':
          this.requireLogin(() => {
            this.openDocumentConvert('pdf')
          })
          break
        case 'handwritingRemoval':
          this.requireLogin(() => {
            router.pushUrl({ url: RouterPath.SCAN_CAMERA, params: { mode: 'exam_erase', source: 'camera' } })
          })
          break
        case 'watermarkRemoval':
          this.requireLogin(() => {
            router.pushUrl({ url: RouterPath.SCAN_CAMERA, params: { mode: 'watermark_remove', source: 'camera' } })
          })
          break
        case 'tools':
          this.tabController.changeIndex(2)
          this.currentIndex = 2
          break
        case 'documents':
          this.tabController.changeIndex(1)
          this.currentIndex = 1
          break
        default:
          break
      }
    }
  }

  private async tryShowHomeActivityPopup(): Promise<void> {
    if (this.hasTriedShowActivityPopup || this.showPrivacyDialog) {
      return
    }

    this.hasTriedShowActivityPopup = true
    try {
      await featureQuotaManager.showVipInterceptPopup('home', false)
    } catch (err) {
      console.error(`[MainPage] tryShowHomeActivityPopup failed: ${JSON.stringify(err)}`)
    }
  }

  /**
   * 解析头像 URL（对私有 OSS URL 进行签名）
   */
  private async resolveAvatarUrl(avatar: string): Promise<void> {
    if (!avatar) {
      this.avatarUrl = ''
      return
    }
    console.info(`[MainPage] resolveAvatarUrl input: ${avatar}`)
    try {
      const signedUrl = await ossService.getAccessibleUrl(avatar)
      const isSigned = signedUrl.includes('?')
      console.info(`[MainPage] resolveAvatarUrl: signed=${isSigned}, length=${signedUrl.length}`)

      if (isSigned) {
        // Image 组件可能无法处理超长签名 URL，下载到本地再显示
        const localPath = await this.downloadImageToLocal(signedUrl)
        if (localPath) {
          this.avatarUrl = localPath
        }
      } else {
        this.avatarUrl = signedUrl
      }
    } catch (err) {
      console.error(`[MainPage] Resolve avatar URL failed: ${JSON.stringify(err)}`)
      this.avatarUrl = avatar
    }
  }

  private async downloadImageToLocal(url: string): Promise<string> {
    const httpRequest = http.createHttp()
    try {
      console.info(`[MainPage] Downloading avatar image...`)
      const response = await httpRequest.request(url, {
        method: http.RequestMethod.GET,
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 10000,
        readTimeout: 15000
      })
      console.info(`[MainPage] Download response: ${response.responseCode}`)

      if (response.responseCode === 200 && response.result) {
        const context = getContext(this)
        const filePath = `${context.cacheDir}/avatar_cache_${Date.now()}.jpg`
        const file = fileIo.openSync(filePath,
          fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC)
        fileIo.writeSync(file.fd, response.result as ArrayBuffer)
        fileIo.closeSync(file)
        // Image 组件需要 file:// URI 格式，不能用原始文件系统路径
        const uri = fileUri.getUriFromPath(filePath)
        console.info(`[MainPage] Avatar saved to local: ${uri}`)
        return uri
      }
      // 记录错误响应体（OSS 返回 XML 格式的错误信息）
      if (response.result instanceof ArrayBuffer) {
        const decoder = new util.TextDecoder()
        const errorBody = decoder.decodeWithStream(new Uint8Array(response.result as ArrayBuffer))
        console.error(`[MainPage] OSS error body: ${errorBody.substring(0, 500)}`)
      }
      console.warn(`[MainPage] Download failed with status: ${response.responseCode}`)
    } catch (err) {
      console.error(`[MainPage] Download avatar failed: ${JSON.stringify(err)}`)
    } finally {
      httpRequest.destroy()
    }
    return ''
  }

  /**
   * 同步登录守卫：已登录直接执行，未登录弹出登录弹窗
   * 使用组件内已维护的 isLoggedIn 状态，避免异步 KVStore 访问
   */
  private requireLogin(action: () => void): void {
    if (this.isLoggedIn) {
      action()
    } else {
      this.loginSheetController.show({
        onSuccess: () => {
          this.isLoggedIn = true
          this.refreshMainData()
          action()
        }
      })
    }
  }

  private handleTabChange(index: number): void {
    this.currentIndex = index
    if (index === 0 || index === 1) {
      this.loadDocuments()
    }
    if (index === 3) {
      this.loadUserInfo()
    }
  }

  private getFilteredDocuments(): DocumentModel[] {
    return this.documentList
  }

  // ===== 文档分类相关 =====

  private getCategoryTitle(): string {
    switch (this.categoryMode) {
      case 'file_type': return '文件类型'
      case 'purpose': return '用途分类'
      default: return '最近文档'
    }
  }

  private toggleCategoryMode(mode: string): void {
    if (this.categoryMode !== mode) {
      this.categoryMode = mode
    } else {
      this.categoryMode = 'none'
    }
  }

  private countDocsByType(type: string): number {
    return this.documentList.filter((doc: DocumentModel) => {
      switch (type) {
        case 'recent':
          return doc.docType !== DocType.PDF && doc.docType !== DocType.WORD && doc.docType !== DocType.EXCEL
        case 'pdf':
          return doc.docType === DocType.PDF || (doc.title && doc.title.toLowerCase().endsWith('.pdf'))
        case 'word':
          return doc.docType === DocType.WORD || (doc.title && (doc.title.toLowerCase().endsWith('.doc') || doc.title.toLowerCase().endsWith('.docx')))
        case 'excel':
          return doc.docType === DocType.EXCEL || (doc.title && (doc.title.toLowerCase().endsWith('.xls') || doc.title.toLowerCase().endsWith('.xlsx')))
        case 'id_card':
          return isCertificateDocType(doc.docType) || doc.docType === DocType.ID_PHOTO
        case 'contract':
          return (doc.title && (doc.title.includes('合同') || doc.title.includes('协议')))
        case 'invoice':
          return (doc.title && (doc.title.includes('发票') || doc.title.includes('报销') || doc.title.includes('票据')))
        case 'homework':
          return (doc.title && (doc.title.includes('作业') || doc.title.includes('试卷') || doc.title.includes('练习')))
        default: return true
      }
    }).length
  }

  private openCategoryDocList(category: string): void {
    router.pushUrl({
      url: RouterPath.DOCUMENT_MANAGEMENT,
      params: { filterMode: category }
    })
  }

  private openScan(): void {
    router.pushUrl({
      url: RouterPath.SCAN_CAMERA,
      params: {
        mode: 'document',
        source: 'camera'
      }
    })
  }

  private openTextExtractPicker(): void {
    router.pushUrl({
      url: RouterPath.SCAN_CAMERA,
      params: {
        mode: 'text',
        source: 'camera'
      }
    })
  }

  private openDocumentConvert(format: string, source: string = ''): void {
    if (source.length > 0) {
      router.pushUrl({ url: RouterPath.DOCUMENT_CONVERT, params: { format: format, source: source } })
      return
    }
    router.pushUrl({ url: RouterPath.DOCUMENT_CONVERT, params: { format: format } })
  }

  private async openAlbumImport(): Promise<void> {
    try {
      const context = getContext(this) as common.UIAbilityContext
      const picker = new ImagePicker(context)
      const result = await picker.pickFromGallery({
        maxSelectNumber: 20,
        imageOnly: true
      })
      if (!result.success || result.uris.length === 0) {
        return
      }
      this.isImporting = true
      ToastUtil.showShort('正在导入并增强...')
      const pages: ScanSavePageInput[] = result.uris.map((uri: string): ScanSavePageInput => {
        const page: ScanSavePageInput = { sourcePath: uri, filterMode: FilterMode.AUTO, rotation: 0 }
        return page
      })
      const saveResult = await scanDocumentService.save({ pages })
      this.isImporting = false
      this.refreshDocumentsAfterImport()
      router.pushUrl({
        url: RouterPath.DOCUMENT_DETAIL,
        params: { documentId: saveResult.documentId }
      })
    } catch (err) {
      this.isImporting = false
      console.error(`[MainPage] openAlbumImport failed: ${JSON.stringify(err)}`)
      ToastUtil.error('导入失败')
    }
  }

  private async importDocument(): Promise<void> {
    if (this.isImporting) {
      return
    }
    try {
      const context = getContext(this) as common.UIAbilityContext
      const picker = new ImagePicker(context)
      const result = await picker.pickDocumentsBySuffix(
        ['.pdf', '.doc', '.docx', '.xls', '.xlsx', '.txt', '.jpg', '.jpeg', '.png'], 1
      )
      if (!result.success || result.uris.length === 0) {
        return
      }
      this.isImporting = true
      const uri = result.uris[0]
      const ext = uri.substring(uri.lastIndexOf('.')).toLowerCase()
      const docType = this.getDocType(ext)

      // 图片文件走扫描处理路径
      if (docType === DocType.IMAGE) {
        ToastUtil.showShort('正在导入并增强...')
        const pages: ScanSavePageInput[] = [{ sourcePath: uri, filterMode: FilterMode.AUTO, rotation: 0 }]
        const saveResult = await scanDocumentService.save({ pages })
        this.refreshDocumentsAfterImport()
        router.pushUrl({
          url: RouterPath.DOCUMENT_DETAIL,
          params: { documentId: saveResult.documentId }
        })
        return
      }

      const mimeType = this.getDocMimeType(ext)
      const title = this.formatImportTitle(uri, ext)

      ToastUtil.showShort('正在导入文档...')
      const uploaded = await uploadService.uploadFile({ uri, mimeType })

      const isAttachment = docType === DocType.WORD || docType === DocType.EXCEL || docType === DocType.TEXT
      const filePayload: CloudFilePayload = {
        url: uploaded.url,
        fileSize: uploaded.fileSize,
        mimeType: uploaded.mimeType,
        type: isAttachment ? 'attachment' : 'page'
      }

      const detail = await cloudDocumentService.createDocumentFromFiles(
        title,
        docType,
        [filePayload],
        undefined,
        docType === DocType.PDF
      )
      ToastUtil.success('文档导入成功')
      this.refreshDocumentsAfterImport()
      router.pushUrl({
        url: RouterPath.DOCUMENT_DETAIL,
        params: { documentId: detail.document.id }
      })
    } catch (err) {
      console.error(`[MainPage] importDocument failed: ${JSON.stringify(err)}`)
      ToastUtil.error('导入失败')
    } finally {
      this.isImporting = false
    }
  }

  private getDocMimeType(ext: string): string {
    switch (ext) {
      case '.pdf': return 'application/pdf'
      case '.doc': return 'application/msword'
      case '.docx': return 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
      case '.xls': return 'application/vnd.ms-excel'
      case '.xlsx': return 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
      case '.txt': return 'text/plain'
      default: return 'application/octet-stream'
    }
  }

  private getDocType(ext: string): DocType {
    switch (ext) {
      case '.pdf': return DocType.PDF
      case '.doc':
      case '.docx': return DocType.WORD
      case '.xls':
      case '.xlsx': return DocType.EXCEL
      case '.txt': return DocType.TEXT
      default: return DocType.IMAGE
    }
  }

  private getExtLabel(ext: string): string {
    switch (ext) {
      case '.doc':
      case '.docx': return 'Word'
      case '.xls':
      case '.xlsx': return 'Excel'
      case '.pdf': return 'PDF'
      case '.txt': return 'TXT'
      default: return ext.replace('.', '').toUpperCase()
    }
  }

  private formatImportTitle(uri: string, ext: string): string {
    const cleanUri = uri.split('?')[0].split('#')[0]
    const slashIndex = cleanUri.lastIndexOf('/')
    let fileName = slashIndex >= 0 ? cleanUri.substring(slashIndex + 1) : cleanUri
    if (fileName.length > ext.length && fileName.toLowerCase().endsWith(ext)) {
      fileName = fileName.substring(0, fileName.length - ext.length)
    }
    if (fileName.length > 0 && fileName.indexOf('%') < 0) {
      return fileName
    }
    const now = new Date()
    const pad = (n: number): string => n.toString().padStart(2, '0')
    const dateStr = `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}_${pad(now.getHours())}${pad(now.getMinutes())}`
    const label = this.getExtLabel(ext)
    return `导入（${label}）${dateStr}`
  }

  private openDocumentDetail(doc: DocumentModel): void {
    console.info(`[MainPage] openDocumentDetail: id=${doc.id}, title=${doc.title}, docType=${doc.docType}`)
    if (isCertificateDocType(doc.docType)) {
      const params: IdCardPreviewRouteParams = {
        docId: doc.id,
        title: doc.title
      }
      router.pushUrl({
        url: RouterPath.ID_CARD_PREVIEW,
        params: params
      })
      return
    }

    if (doc.docType === DocType.TEXT) {
      router.pushUrl({
        url: RouterPath.TEXT_EXTRACT,
        params: {
          documentId: doc.id,
          text: doc.ocrContent || '',
          imagePath: doc.coverUrl || doc.previewUrl || doc.thumbnailPath || '',
          title: doc.title
        }
      })
      return
    }

    if (doc.docType === DocType.WATERMARK) {
      router.pushUrl({
        url: RouterPath.WATERMARK_RESULT,
        params: {
          documentId: doc.id,
          imagePath: doc.coverUrl || doc.previewUrl || doc.thumbnailPath || '',
          title: doc.title
        }
      })
      return
    }

    if (doc.docType === DocType.ID_PHOTO) {
      const idPhotoId = doc.idPhotoId || 0
      if (idPhotoId > 0) {
        router.pushUrl({
          url: RouterPath.ID_PHOTO_EDIT,
          params: { idPhotoId: idPhotoId, mode: 'edit' }
        })
        return
      }
    }

    const params: DocumentDetailRouteParams = {
      documentId: doc.id
    }
    router.pushUrl({
      url: RouterPath.DOCUMENT_DETAIL,
      params: params
    })
  }

  private openDocumentList(): void {
    router.pushUrl({ url: RouterPath.DOCUMENT_MANAGEMENT })
  }

  private openLoginOrProfile(): void {
    if (this.isLoggedIn) {
      router.pushUrl({ url: RouterPath.ACCOUNT_SECURITY })
      return
    }
    router.pushUrl({ url: RouterPath.LOGIN })
  }

  private openVipPage(): void {
    this.requireLogin(() => {
      router.pushUrl({
        url: this.isLoggedIn && this.userInfo && this.userInfo.vipLevel > 0
          ? RouterPath.MEMBER_CENTER
          : RouterPath.VIP_SUBSCRIBE
      })
    })
  }

  private openMenuAction(title: string): void {
    switch (title) {
      case '账号信息':
        this.requireLogin(() => {
          router.pushUrl({ url: RouterPath.ACCOUNT_SECURITY })
        })
        break
      case '会员中心':
        this.requireLogin(() => {
          router.pushUrl({ url: RouterPath.VIP_SUBSCRIBE })
        })
        break
      case '云储存管理':
        this.requireLogin(() => {
          router.pushUrl({ url: RouterPath.CLOUD_STORAGE })
        })
        break
      case '用户条款与隐私协议':
        router.pushUrl({ url: RouterPath.PRIVACY_SETTINGS })
        break
      case '建议与反馈':
        router.pushUrl({ url: RouterPath.FEEDBACK })
        break
      case '联系我们':
        router.pushUrl({ url: RouterPath.ABOUT })
        break
      default:
        ToastUtil.showDeveloping()
    }
  }

  private openQuickAction(title: string): void {
    switch (title) {
      case '高清证件照':
      case '证件照':
        this.requireLogin(() => {
          router.pushUrl({ url: 'pages/id_photo/IdPhotoHome' })
        })
        break
      case '智能扫描':
        this.requireLogin(() => {
          this.openScan()
        })
        break
      case '拍PPT':
        this.requireLogin(() => {
          router.pushUrl({ url: RouterPath.SCAN_CAMERA, params: { mode: 'ppt', source: 'camera' } })
        })
        break
      case '拍白板':
        this.requireLogin(() => {
          router.pushUrl({ url: RouterPath.SCAN_CAMERA, params: { mode: 'whiteboard', source: 'camera' } })
        })
        break
      case '拍手写板':
        this.requireLogin(() => {
          router.pushUrl({ url: RouterPath.SCAN_CAMERA, params: { mode: 'handwriting', source: 'camera' } })
        })
        break
      case '导入文档':
        this.requireLogin(() => {
          this.importDocument()
        })
        break
      case 'PDF签名':
        this.requireLogin(() => {
          this.openPdfProcessHome('signature')
        })
        break
      case 'PDF编辑':
        this.requireLogin(() => {
          this.openPdfProcessHome('edit')
        })
        break
      case 'PDF改内容':
        this.requireLogin(() => {
          this.openPdfProcessHome('modify')
        })
        break
      case 'PDF去水印':
        this.requireLogin(() => {
          this.openPdfProcessHome('removeWatermark')
        })
        break
      case 'PDF去手写':
        this.requireLogin(() => {
          this.openPdfProcessHome('removeHandwriting')
        })
        break
      case '导入图片':
      case '导入相册':
        this.requireLogin(() => {
          this.openAlbumImport()
        })
        break
      case '转Word':
        this.requireLogin(() => {
          this.openDocumentConvert('word')
        })
        break
      case '转PDF':
        this.requireLogin(() => {
          this.openDocumentConvert('pdf')
        })
        break
      case '转Excel':
        this.requireLogin(() => {
          this.openDocumentConvert('excel')
        })
        break
      case '生成Excel':
        this.requireLogin(() => {
          this.openDocumentConvert('excel', 'pdf')
        })
        break
      case '转图片':
      case '逐页转图片':
        this.requireLogin(() => {
          this.openDocumentConvert('picture')
        })
        break
      case '转长图':
        this.requireLogin(() => {
          this.openDocumentConvert('longPicture', 'pdf')
        })
        break
      case '生成Word':
        this.requireLogin(() => {
          this.openDocumentConvert('word', 'pdf')
        })
        break
      case '扫描证件':
        this.requireLogin(() => {
          router.pushUrl({ url: RouterPath.SCAN_CAMERA, params: { mode: 'idcard', source: 'camera' } })
        })
        break
      case '证件夹':
        this.requireLogin(() => {
          router.pushUrl({ url: 'pages/id_photo/IdPhotoGallery' })
        })
        break
      case '文件夹管理':
      case '新建文件夹':
        this.requireLogin(() => {
          router.pushUrl({ url: RouterPath.FOLDER_LIST })
        })
        break
      case '提取文字':
        this.requireLogin(() => {
          this.openTextExtractPicker()
        })
        break
      case '试卷擦除':
        this.requireLogin(() => {
          router.pushUrl({ url: RouterPath.SCAN_CAMERA, params: { mode: 'exam_erase', source: 'camera' } })
        })
        break
      case '去除水印':
        this.requireLogin(() => {
          router.pushUrl({ url: RouterPath.SCAN_CAMERA, params: { mode: 'watermark_remove', source: 'camera' } })
        })
        break
      case '更多工具':
        this.tabController.changeIndex(2)
        this.currentIndex = 2
        break
      default:
        ToastUtil.showDeveloping()
    }
  }

  private openToolAction(title: string, groupTitle: string = ''): void {
    if (groupTitle === 'PDF处理' && title === '提取文字') {
      this.openDocumentConvert('ocr', 'pdf')
      return
    }
    if (groupTitle === 'PDF处理' && title === '转长图') {
      this.openDocumentConvert('longPicture', 'pdf')
      return
    }
    this.openQuickAction(title)
  }

  private openPdfProcessHome(processType: string): void {
    router.pushUrl({
      url: RouterPath.PDF_SIGNATURE_HOME,
      params: {
        processType: processType
      }
    })
  }

  private getUserTitle(): string {
    if (!this.isLoggedIn || !this.userInfo) {
      return '点击登录'
    }
    return this.userInfo.nickname || '已登录用户'
  }

  private getUserSubtitle(): string {
    if (!this.isLoggedIn || !this.userInfo) {
      return '登录后享受更多功能'
    }
    if (this.userInfo.phone.length >= 11) {
      return `${this.userInfo.phone.substring(0, 3)}****${this.userInfo.phone.substring(7)}`
    }
    return this.userInfo.phone
  }

  private getLocalFavoriteCount(): number {
    return this.documentList.filter((doc: DocumentModel) => doc.isFavorite).length
  }

  private getProfileScanCount(): string {
    if (!this.isLoggedIn || !this.userInfo) {
      return '-'
    }
    return `${Math.max(this.userInfo.totalScanCount, this.documentStats.documentCount)}`
  }

  private getProfileFavoriteCount(): string {
    if (!this.isLoggedIn || !this.userInfo) {
      return '-'
    }
    return `${Math.max(this.userInfo.favoriteCount, this.getLocalFavoriteCount())}`
  }

  private getProfileIdCardCount(): string {
    if (!this.isLoggedIn || !this.userInfo) {
      return '-'
    }
    return `${this.documentList.filter((doc: DocumentModel) => isCertificateDocType(doc.docType)).length}`
  }

  private getVipCardTitle(): string {
    if (this.isLoggedIn && this.userInfo && this.userInfo.vipLevel > 0) {
      return 'VIP会员'
    }
    return '升级VIP享更多专属权益'
  }

  private getVipCardSubtitle(): string {
    if (this.isLoggedIn && this.userInfo && this.userInfo.vipLevel > 0) {
      return sessionManager.formatVipExpireDate(this.userInfo.vipExpireAt)
    }
    return '升级VIP享更多专属权益'
  }

  private getVipActionText(): string {
    if (this.isLoggedIn && this.userInfo && this.userInfo.vipLevel > 0) {
      return '会员中心'
    }
    return '去升级'
  }

  /**
   * 对齐安卓 DocumentFragmentAdapter：Word/Excel/PDF/Text 类型显示专用图标
   */
  private getDocThumbnail(doc: DocumentModel): string | Resource {
    switch (doc.docType) {
      case DocType.WORD:
        return $r('app.media.word_list_icon')
      case DocType.EXCEL:
        return $r('app.media.excel_list_icon')
      case DocType.PDF:
        return $r('app.media.pdf_list_icon')
      case DocType.TEXT:
        return $r('app.media.text_list_icon')
      default:
        return doc.thumbnailPath ? doc.thumbnailPath : $r('app.media.document_iron')
    }
  }

  private getDocumentRenderKey(doc: DocumentModel): string {
    return `${doc.id}_${doc.updatedAt}_${doc.thumbnailPath || ''}`
  }

  private hasSpecialDocIcon(docType: DocType): boolean {
    return docType === DocType.WORD || docType === DocType.EXCEL ||
      docType === DocType.PDF || docType === DocType.TEXT
  }

  private formatDocInfo(doc: DocumentModel): string {
    const dateStr = DateUtil.format(doc.updatedAt, 'YYYY/MM/DD')
    const timeStr = DateUtil.format(doc.updatedAt, 'HH:mm')
    const dateTime = `${dateStr}  ${timeStr}`
    if (doc.fileSize > 0) {
      const sizeStr = this.formatFileSize(doc.fileSize)
      return `${dateTime}  •  ${sizeStr}`
    }
    return dateTime
  }

  private formatFileSize(bytes: number): string {
    if (bytes <= 0) {
      return '0B'
    }
    if (bytes < 1024) {
      return `${bytes}B`
    }
    if (bytes < 1024 * 1024) {
      return `${(bytes / 1024).toFixed(1)}KB`
    }
    if (bytes < 1024 * 1024 * 1024) {
      return `${(bytes / (1024 * 1024)).toFixed(2)}MB`
    }
    return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)}GB`
  }

  @Builder
  TabBuilder(index: number) {
    Column() {
      Image(this.currentIndex === index ? this.tabList[index].iconSelected : this.tabList[index].icon)
        .width(22)
        .height(22)
        .objectFit(ImageFit.Contain)
        .opacity(this.currentIndex === index ? 1 : 0.55)

      Text(this.tabList[index].title)
        .fontSize(10)
        .fontWeight(this.currentIndex === index ? FontWeight.Bold : FontWeight.Normal)
        .fontColor(this.currentIndex === index ? LumiColor.PRIMARY : LumiColor.GRAY)
        .margin({ top: 3 })
    }
    .layoutWeight(1)
    .height('100%')
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .onClick(() => {
      this.tabController.changeIndex(index)
    })
  }

  @Builder
  ScanFab() {
    Column() {
      Row() {
        Image($r('app.media.ic_scan'))
          .width(22)
          .height(22)
          .fillColor('#FFFFFF')
      }
      .width(50)
      .height(50)
      .borderRadius(25)
      .linearGradient({ angle: 135, colors: [['#6366F1', 0], ['#4338CA', 1]] })
      .border({ width: 3.5, color: '#FFFFFF' })
      .justifyContent(FlexAlign.Center)
      .alignItems(VerticalAlign.Center)
      .shadow({ radius: 24, color: '#664F46E5', offsetX: 0, offsetY: 10 })

      Text('扫描')
        .fontSize(10)
        .fontWeight(FontWeight.Bold)
        .fontColor(LumiColor.PRIMARY)
        .margin({ top: 3 })
    }
    .layoutWeight(1)
    .offset({ y: -20 })
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .onClick(() => {
      this.requireLogin(() => {
        this.openScan()
      })
    })
  }

  build() {
    Stack({ alignContent: Alignment.Bottom }) {
      Tabs({ barPosition: BarPosition.End, controller: this.tabController }) {
        TabContent() {
          this.HomeContent()
        }

        TabContent() {
          this.DocumentContent()
        }

        TabContent() {
          this.ToolContent()
        }

        TabContent() {
          this.ProfileContent()
        }
      }
      .width('100%')
      .height('100%')
      .barHeight(0)
      .scrollable(false)
      .onChange((index: number) => {
        this.handleTabChange(index)
      })

      Stack({ alignContent: Alignment.Bottom }) {
        Row() {
          this.TabBuilder(0)
          this.TabBuilder(1)
          this.ScanFab()
          this.TabBuilder(2)
          this.TabBuilder(3)
        }
        .width('100%')
        .height(76 + this.bottomSafeHeight)
        .padding({ bottom: this.bottomSafeHeight, left: 4, right: 4 })
        .backgroundColor('#F2FFFFFF')
        .borderWidth({ top: 1 })
        .borderColor({ top: LumiColor.BORDER })
      }
      .width('100%')
      .clip(false)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(LumiColor.BG)
    .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])
    .bindContentCover($$this.showPrivacyDialog, this.PrivacyConsentDialog(), {
      modalTransition: ModalTransition.NONE
    })
  }

  @Builder
  PrivacyConsentDialog() {
    Column() {
      // 遮罩
      Column()
        .width('100%')
        .layoutWeight(1)
        .backgroundColor('#66000000')

      // 弹窗内容
      Column() {
        Text('隐私保护提示')
          .fontSize(20)
          .fontWeight(FontWeight.Bold)
          .fontColor('#333333')
          .margin({ top: 24, bottom: 16 })

        Scroll() {
          Text() {
            Span('请先阅读并同意')
              .fontSize(15)
              .fontColor('#333333')
            Span('《隐私政策》')
              .fontSize(15)
              .fontColor('#0A66C2')
              .decoration({ type: TextDecorationType.Underline })
              .onClick(() => {
                router.pushUrl({
                  url: RouterPath.WEB_BROWSER,
                  params: { url: APP_LINKS.PRIVACY_POLICY_URL, title: '隐私政策' }
                })
              })
            Span('，我们不会在未同意前进行自动启动、关联启动或后台同步。点击查看完整')
              .fontSize(15)
              .fontColor('#333333')
            Span('《用户条款与隐私协议》')
              .fontSize(15)
              .fontColor('#0A66C2')
              .decoration({ type: TextDecorationType.Underline })
              .onClick(() => {
                router.pushUrl({
                  url: RouterPath.WEB_BROWSER,
                  params: { url: APP_LINKS.USER_TERMS_URL, title: '用户条款' }
                })
              })
            Span('。')
              .fontSize(15)
              .fontColor('#333333')
          }
          .lineHeight(24)
        }
        .width('100%')
        .constraintSize({ maxHeight: 200 })
        .padding({ left: 24, right: 24 })

        // 按钮区域
        Row() {
          Button('不同意并退出')
            .fontSize(15)
            .fontColor('#F44336')
            .backgroundColor(Color.White)
            .border({ width: 1, color: '#E0E0E0' })
            .borderRadius(8)
            .layoutWeight(1)
            .height(44)
            .onClick(() => this.rejectPrivacy())

          Blank().width(16)

          Button('同意并继续')
            .fontSize(15)
            .fontColor(Color.White)
            .backgroundColor('#007AFF')
            .borderRadius(8)
            .layoutWeight(1)
            .height(44)
            .onClick(() => this.acceptPrivacy())
        }
        .width('100%')
        .padding({ left: 24, right: 24, top: 20, bottom: 24 })
      }
      .width('100%')
      .backgroundColor(Color.White)
      .borderRadius({ topLeft: 20, topRight: 20 })
    }
    .width('100%')
    .height('100%')
  }

  private greeting(): string {
    const hour: number = new Date().getHours()
    if (hour < 6) {
      return '夜深了'
    }
    if (hour < 11) {
      return '早上好'
    }
    if (hour < 14) {
      return '中午好'
    }
    if (hour < 18) {
      return '下午好'
    }
    return '晚上好'
  }

  private displayName(): string {
    if (this.userInfo && this.userInfo.nickname.length > 0) {
      return this.userInfo.nickname
    }
    return '访客'
  }

  private cloudPercentText(): string {
    if (this.userInfo && this.userInfo.storageTotal > 0) {
      const p: number = Math.round(this.userInfo.storageUsed * 100 / this.userInfo.storageTotal)
      return `云端已用 ${p}%`
    }
    return '本地优先处理'
  }

  private docTypeLabel(doc: DocumentModel): string {
    switch (doc.docType) {
      case DocType.PDF:
        return 'PDF'
      case DocType.WORD:
        return 'Word'
      case DocType.EXCEL:
        return 'Excel'
      case DocType.TEXT:
        return 'TXT'
      default:
        return '图片'
    }
  }

  private docTypeColor(doc: DocumentModel): string {
    switch (doc.docType) {
      case DocType.PDF:
        return LumiColor.RED
      case DocType.WORD:
        return LumiColor.PRIMARY
      case DocType.EXCEL:
        return LumiColor.TEAL
      case DocType.TEXT:
        return LumiColor.AMBER
      default:
        return LumiColor.SKY
    }
  }

  @Builder
  HomeHeader() {
    Row() {
      Column() {
        Text(`${this.greeting()}，${this.displayName()}`)
          .fontSize(LumiFont.SUB)
          .fontColor(LumiColor.GRAY2)
        Text('光影工作台')
          .fontSize(LumiFont.TITLE)
          .fontWeight(FontWeight.Bold)
          .fontColor(LumiColor.INK)
          .letterSpacing(0.2)
          .margin({ top: 2 })
      }
      .layoutWeight(1)
      .alignItems(HorizontalAlign.Start)

      Stack({ alignContent: Alignment.BottomEnd }) {
        Image(this.avatarUrl.length > 0 ? this.avatarUrl : $r('app.media.ic_default_avatar'))
          .width(36)
          .height(36)
          .borderRadius(18)
          .objectFit(ImageFit.Cover)
          .border({ width: 2, color: '#FFFFFF' })
          .shadow({ radius: 10, color: '#334F46E5', offsetX: 0, offsetY: 3 })
        Circle()
          .width(11)
          .height(11)
          .fill(LumiColor.GREEN)
          .border({ width: 2, color: LumiColor.BG })
      }
      .onClick(() => {
        this.tabController.changeIndex(3)
      })
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 10, bottom: 10 })
  }

  @Builder
  HomeSearchBar() {
    Column() {
      Row() {
        Image($r('app.media.ic_search'))
          .width(14)
          .height(14)
          .fillColor(LumiColor.GRAY)
        Text('搜索文档、OCR 文本或文件夹')
          .fontSize(12)
          .fontColor(LumiColor.GRAY)
          .margin({ left: 8 })
          .layoutWeight(1)
      }
      .width('100%')
      .height(38)
      .padding({ left: 12, right: 12 })
      .backgroundColor(LumiColor.WHITE)
      .borderRadius(LumiRadius.INPUT)
      .border({ width: 1, color: LumiColor.BORDER })
      .onClick(() => {
        router.pushUrl({ url: RouterPath.DOCUMENT_SEARCH })
      })
    }
    .width('100%')
    .padding({ left: 16, right: 16 })
    .margin({ bottom: 12 })
  }

  @Builder
  HomeHeroCard() {
    Stack({ alignContent: Alignment.TopStart }) {
      Column()
        .width('100%')
        .height('100%')
        .linearGradient({
          angle: 160,
          colors: [['#312E81', 0], ['#4F46E5', 0.58], ['#6366F1', 1]]
        })

      Column() {
        Row() {
          Row() {
            Image($r('app.media.ic_camera'))
              .width(18)
              .height(18)
              .fillColor('#FFFFFF')
          }
          .width(38)
          .height(38)
          .borderRadius(11)
          .backgroundColor('rgba(255,255,255,0.20)')
          .border({ width: 1, color: 'rgba(255,255,255,0.25)' })
          .justifyContent(FlexAlign.Center)
          .alignItems(VerticalAlign.Center)
        }
        .width('100%')
        .layoutWeight(1)
        .alignItems(VerticalAlign.Top)

        Column() {
          Text('智能扫描')
            .fontSize(16.5)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
            .letterSpacing(0.2)
          Text('自动切边 · 去阴影')
            .fontSize(10.5)
            .fontColor('rgba(255,255,255,0.88)')
            .margin({ top: 3 })
          Row() {
            Text('立即拍摄 →')
              .fontSize(11)
              .fontWeight(FontWeight.Bold)
              .fontColor('#312E81')
          }
          .padding({ left: 12, right: 12, top: 5, bottom: 5 })
          .backgroundColor('#FFFFFF')
          .borderRadius(999)
          .shadow({ radius: 12, color: '#2E000000', offsetX: 0, offsetY: 4 })
          .margin({ top: 10 })
        }
        .alignItems(HorizontalAlign.Start)
      }
      .width('100%')
      .height('100%')
      .padding(16)
      .justifyContent(FlexAlign.SpaceBetween)
    }
    .layoutWeight(115)
    .height(158)
    .borderRadius(18)
    .clip(true)
    .shadow({ radius: 28, color: '#4A4F46E5', offsetX: 0, offsetY: 12 })
    .onClick(() => {
      this.requireLogin(() => this.openScan())
    })
  }

  @Builder
  HomeMiniCard(title: string, sub: string, icon: Resource, color: string, action: string) {
    Row() {
      Row() {
        Image(icon)
          .width(18)
          .height(18)
          .fillColor(color)
      }
      .width(34)
      .height(34)
      .borderRadius(LumiRadius.TILE)
      .backgroundColor(`${color}1F`)
      .justifyContent(FlexAlign.Center)
      .alignItems(VerticalAlign.Center)

      Column() {
        Text(title)
          .fontSize(12.5)
          .fontWeight(FontWeight.Bold)
          .fontColor(LumiColor.INK)
          .maxLines(1)
        Text(sub)
          .fontSize(10)
          .fontColor(LumiColor.GRAY)
          .margin({ top: 2 })
          .maxLines(1)
      }
      .layoutWeight(1)
      .alignItems(HorizontalAlign.Start)
    }
    .layoutWeight(1)
    .width('100%')
    .padding({ left: 12, right: 12 })
    .backgroundColor(LumiColor.WHITE)
    .borderRadius(LumiRadius.CARD)
    .border({ width: 1, color: LumiColor.BORDER })
    .onClick(() => {
      this.requireLogin(() => this.openQuickAction(action))
    })
  }

  @Builder
  HomeHero() {
    Row({ space: 10 }) {
      this.HomeHeroCard()

      Column({ space: 10 }) {
        this.HomeMiniCard('文字提取', 'OCR 识别', $r('app.media.ic_text_extract1'), LumiColor.AMBER, '提取文字')
        this.HomeMiniCard('证件照', '换底色正装', $r('app.media.ic_hd_id_photo'), LumiColor.PINK, '证件照')
      }
      .layoutWeight(100)
      .height(158)
      .justifyContent(FlexAlign.SpaceBetween)
    }
    .width('100%')
    .padding({ left: 16, right: 16 })
    .alignItems(VerticalAlign.Top)
  }

  @Builder
  HomeQuickChips() {
    Scroll() {
      Row({ space: 7 }) {
        this.QuickChip('拍PPT', LumiColor.PRIMARY)
        this.QuickChip('试卷擦除', LumiColor.PURPLE)
        this.QuickChip('去水印', LumiColor.TEAL)
        this.QuickChip('PDF转换', LumiColor.AMBER)
        this.QuickChip('签名', LumiColor.PINK)
      }
      .padding({ left: 16, right: 16 })
    }
    .width('100%')
    .scrollable(ScrollDirection.Horizontal)
    .scrollBar(BarState.Off)
    .margin({ top: 12 })
  }

  @Builder
  QuickChip(title: string, dotColor: string) {
    Row({ space: 5 }) {
      Circle()
        .width(6)
        .height(6)
        .fill(dotColor)
      Text(title)
        .fontSize(11)
        .fontWeight(FontWeight.Medium)
        .fontColor(LumiColor.INK3)
    }
    .padding({ left: 10, right: 10, top: 5, bottom: 5 })
    .backgroundColor(LumiColor.WHITE)
    .borderRadius(999)
    .border({ width: 1, color: LumiColor.BORDER })
    .onClick(() => {
      this.requireLogin(() => this.openQuickAction(title))
    })
  }

  @Builder
  HomeBanner() {
    Stack({ alignContent: Alignment.Bottom }) {
      Swiper() {
        ForEach(this.bannerList, (banner: BannerItem) => {
          Image(banner.imageUrl)
            .width('100%')
            .height('100%')
            .objectFit(ImageFit.Cover)
            .onClick(() => this.handleBannerTap(banner))
        })
      }
      .width('100%')
      .height('100%')
      .autoPlay(this.bannerList.length > 1)
      .interval(4000)
      .loop(true)
      .indicator(false)
      .onChange((index: number) => {
        this.bannerCurrentIndex = index
      })

      if (this.bannerList.length > 1) {
        Row({ space: 4 }) {
          ForEach(this.bannerList, (item: BannerItem, index: number) => {
            Row()
              .width(this.bannerCurrentIndex === index ? 16 : 6)
              .height(6)
              .borderRadius(3)
              .backgroundColor(this.bannerCurrentIndex === index ? '#FFFFFF' : '#80FFFFFF')
              .animation({ duration: 200, curve: Curve.EaseInOut })
          })
        }
        .margin({ bottom: 8 })
      }
    }
    .width('100%')
    .height(92)
    .margin({ top: 12 })
    .clip(true)
    .borderRadius(LumiRadius.CARD_SM)
    .border({ width: 1, color: LumiColor.BORDER })
  }

  @Builder
  HomeSectionTitle(title: string, action: string) {
    Row() {
      Text(title)
        .fontSize(LumiFont.SECTION)
        .fontWeight(FontWeight.Bold)
        .fontColor(LumiColor.INK)
        .layoutWeight(1)
      if (action.length > 0) {
        Text(action)
          .fontSize(11.5)
          .fontWeight(FontWeight.Medium)
          .fontColor(LumiColor.PRIMARY)
      }
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 14, bottom: 8 })
  }

  @Builder
  HomeRecentSection() {
    Column() {
      Row() {
        Text('最近文档')
          .fontSize(LumiFont.SECTION)
          .fontWeight(FontWeight.Bold)
          .fontColor(LumiColor.INK)
          .layoutWeight(1)
        Text('全部 ›')
          .fontSize(11.5)
          .fontWeight(FontWeight.Medium)
          .fontColor(LumiColor.PRIMARY)
          .onClick(() => {
            this.tabController.changeIndex(1)
          })
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 16, bottom: 8 })

      if (this.documentList.length === 0) {
        Column() {
          Image($r('app.media.no_documents_available'))
            .width(72)
            .height(72)
            .objectFit(ImageFit.Contain)
            .opacity(0.72)
          Text('还没有文档，扫描一页就能开始')
            .fontSize(12)
            .fontColor(LumiColor.GRAY)
            .margin({ top: 10 })
          Row() {
            Text('立即扫描')
              .fontSize(12)
              .fontWeight(FontWeight.Bold)
              .fontColor('#FFFFFF')
          }
          .padding({ left: 18, right: 18, top: 8, bottom: 8 })
          .borderRadius(999)
          .linearGradient({ angle: 135, colors: [['#6366F1', 0], ['#4338CA', 1]] })
          .margin({ top: 12 })
          .onClick(() => {
            this.requireLogin(() => this.openScan())
          })
        }
        .width('100%')
        .padding({ top: 26, bottom: 30 })
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
        .margin({ left: 16, right: 16 })
      } else {
        Flex({ wrap: FlexWrap.Wrap, justifyContent: FlexAlign.Start }) {
          ForEach(this.documentList.slice(0, 4), (doc: DocumentModel) => {
            Column() {
              this.HomeDocCard(doc)
            }
            .width('50%')
            .padding({ left: 5, right: 5, bottom: 10 })
          }, (doc: DocumentModel) => this.getDocumentRenderKey(doc))
        }
        .width('100%')
        .padding({ left: 11, right: 11 })
      }
    }
    .width('100%')
  }

  @Builder
  HomeDocCard(doc: DocumentModel) {
    Column() {
      Stack({ alignContent: Alignment.BottomStart }) {
        Image(this.getDocThumbnail(doc))
          .width('100%')
          .height(112)
          .objectFit(this.hasSpecialDocIcon(doc.docType) ? ImageFit.Contain : ImageFit.Cover)
          .backgroundColor(LumiColor.BG_DEEP)

        Row() {
          Text(this.docTypeLabel(doc))
            .fontSize(9)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
        }
        .padding({ left: 6, right: 6, top: 2, bottom: 2 })
        .backgroundColor(this.docTypeColor(doc))
        .borderRadius(4)
        .margin({ left: 7, bottom: 7 })
      }
      .width('100%')
      .height(112)
      .clip(true)

      Column() {
        Text(doc.title)
          .fontSize(12)
          .fontWeight(FontWeight.Bold)
          .fontColor(LumiColor.INK)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .width('100%')
        Text(`${doc.pageCount} 页 · ${DateUtil.format(doc.updatedAt, 'MM-DD HH:mm')}`)
          .fontSize(10)
          .fontColor(LumiColor.GRAY)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .width('100%')
          .margin({ top: 3 })
      }
      .width('100%')
      .padding({ left: 10, right: 10, top: 8, bottom: 9 })
      .alignItems(HorizontalAlign.Start)
      .border({ width: { top: 1 }, color: { top: LumiColor.LINE } })
    }
    .width('100%')
    .backgroundColor(LumiColor.WHITE)
    .borderRadius(LumiRadius.CARD_SM)
    .border({ width: 1, color: LumiColor.BORDER })
    .clip(true)
    .onClick(() => this.openDocumentDetail(doc))
  }

  @Builder
  HomeContent() {
    Column() {
      Scroll() {
        Column() {
          this.HomeHeader()
          this.HomeSearchBar()
          this.HomeHero()
          this.HomeQuickChips()
          if (this.bannerList.length > 0) {
            this.HomeBanner()
          }
          this.HomeRecentSection()
        }
        .width('100%')
        .padding({ bottom: LumiSpace.TABBAR + this.bottomSafeHeight + 16 })
      }
      .width('100%')
      .layoutWeight(1)
      .scrollBar(BarState.Off)
      .edgeEffect(EdgeEffect.Spring)
      .align(Alignment.Top)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(LumiColor.BG)
    .padding({ top: this.topSafeHeight })
  }

  @Builder
  CategoryCard(name: string, count: number, icon: Resource, bgColor: string, category: string) {
    Row() {
      // 图标容器
      Stack() {
        Circle()
          .width(48)
          .height(48)
          .fill(bgColor)
        Image(icon)
          .width(24)
          .height(24)
      }

      // 名称和数量
      Column() {
        Text(name)
          .fontSize(16)
          .fontWeight(FontWeight.Bold)
          .fontColor('#333333')
        Text(`${count} 个文档`)
          .fontSize(14)
          .fontColor('#999999')
          .margin({ top: 2 })
      }
      .layoutWeight(1)
      .margin({ left: 14 })
      .alignItems(HorizontalAlign.Start)

      // 右箭头
      Image($r('app.media.ic_arrow_right'))
        .width(16)
        .height(16)
        .fillColor('#CCCCCC')
    }
    .width('100%')
    .height(72)
    .padding({ left: 16, right: 16 })
    .backgroundColor(Color.White)
    .borderRadius(16)
    .margin({ bottom: 10 })
    .shadow({ radius: 2, color: '#0A000000', offsetY: 1 })
    .onClick(() => this.openCategoryDocList(category))
  }

  @Builder
  HomeFunctionBtn(title: string, icon: Resource) {
    Column() {
      Image(icon)
        .width(42)
        .height(42)
        .objectFit(ImageFit.Contain)
      Text(title)
        .fontSize(13)
        .fontColor(Color.Black)
        .margin({ top: 4 })
    }
    .layoutWeight(1)
    .padding(8)
    .alignItems(HorizontalAlign.Center)
    .onClick(() => this.openQuickAction(title))
  }

  @Builder
  DocumentContent() {
    Stack({ alignContent: Alignment.TopStart }) {
      Image($r('app.media.documentbg'))
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)
        .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])

      Column() {
        // 固定头部区域
        Column() {
          // 顶部标题和搜索框容器
          Row() {
            Image($r('app.media.text_lumina'))
              .width(112)
              .height(48)
              .objectFit(ImageFit.Contain)
              .layoutWeight(1)

            // 搜索框
            Row() {
              Image($r('app.media.ic_search'))
                .width(20)
                .height(20)
              Text('搜索文档')
                .fontSize(14)
                .fontColor('#AAAAAA')
                .margin({ left: 8 })
                .layoutWeight(1)
            }
            .width(240)
            .height(40)
            .backgroundColor(Color.White)
            .borderRadius(12)
            .padding(10)
            .onClick(() => {
              router.pushUrl({ url: RouterPath.DOCUMENT_SEARCH })
            })
          }
          .width('100%')
          .padding({ left: 20, right: 20, top: 57 })

          // 功能快捷按钮
          Row() {
            Column() {
              Image($r('app.media.import_document'))
                .width(96)
                .height(80)
                .objectFit(ImageFit.Contain)
            }.layoutWeight(1).padding(8).onClick(() => this.openQuickAction('导入文档'))
            
            Column() {
              Image($r('app.media.import_image'))
                .width(96)
                .height(80)
                .objectFit(ImageFit.Contain)
            }.layoutWeight(1).padding(8).onClick(() => this.openQuickAction('导入图片'))

            Column() {
              Image($r('app.media.folder_management'))
                .width(96)
                .height(80)
                .objectFit(ImageFit.Contain)
            }.layoutWeight(1).padding(8).onClick(() => this.openQuickAction('文件夹管理'))
          }
          .width('100%')
          .padding({ left: 20, right: 20, top: 8 })

          // 标题栏 + 排序 + 分类Tab（对齐安卓 fragment_document.xml）
          Row() {
            Text(this.getCategoryTitle())
              .fontSize(20)
              .fontWeight(FontWeight.Bold)
              .fontColor(Color.Black)
              .layoutWeight(1)

            // 排序按钮
            Image(this.isSortAscending ? $r('app.media.descending_order_sort') : $r('app.media.descending_order_sort'))
              .width(32)
              .height(32)
              .padding(4)
              .rotate({ angle: this.isSortAscending ? 180 : 0 })
              .onClick(() => {
                this.categoryMode = 'none'
                this.isSortAscending = !this.isSortAscending
                this.loadDocuments()
              })

            // 按文件类型分类按钮
            Image(this.categoryMode === 'file_type' ? $r('app.media.ic_file_type_selected') : $r('app.media.ic_file_type'))
              .width(32)
              .height(32)
              .padding(4)
              .margin({ left: 4 })
              .onClick(() => this.toggleCategoryMode('file_type'))

            // 按用途分类按钮
            Image(this.categoryMode === 'purpose' ? $r('app.media.ic_file_purpose_selected') : $r('app.media.ic_file_purpose'))
              .width(32)
              .height(32)
              .padding(4)
              .margin({ left: 4 })
              .onClick(() => this.toggleCategoryMode('purpose'))
          }
          .width('100%')
          .padding({ left: 20, right: 20, top: 12 })
        }
        .width('100%')

        if (this.categoryMode === 'file_type') {
          // 文件类型分类视图（对齐安卓 CategoryMode.FILE_TYPE）
          Scroll() {
            Column() {
              this.CategoryCard('最近文件', this.countDocsByType('recent'),
                $r('app.media.ic_history'), '#E3F2FD', 'recent')
              this.CategoryCard('PDF 文件', this.countDocsByType('pdf'),
                $r('app.media.ic_pdf'), '#FFEBEE', 'pdf')
              this.CategoryCard('Word 文件', this.countDocsByType('word'),
                $r('app.media.ic_word'), '#E3F2FD', 'word')
              this.CategoryCard('Excel 文件', this.countDocsByType('excel'),
                $r('app.media.ic_excel'), '#E8F5E9', 'excel')
            }
            .width('100%')
            .padding({ left: 20, right: 20, top: 12, bottom: 90 })
          }
          .layoutWeight(1)
          .scrollBar(BarState.Off)
        } else if (this.categoryMode === 'purpose') {
          // 用途分类视图（对齐安卓 CategoryMode.PURPOSE）
          Scroll() {
            Column() {
              this.CategoryCard('证件照', this.countDocsByType('id_card'),
                $r('app.media.ic_id_card'), '#FFAB40', 'id_card')
              this.CategoryCard('合同文件', this.countDocsByType('contract'),
                $r('app.media.ic_document_file'), '#F3E5F5', 'contract')
              this.CategoryCard('发票文件', this.countDocsByType('invoice'),
                $r('app.media.ic_document_file'), '#E3F2FD', 'invoice')
              this.CategoryCard('作业文件', this.countDocsByType('homework'),
                $r('app.media.ic_edit_doc1'), '#5C6BC0', 'homework')
            }
            .width('100%')
            .padding({ left: 20, right: 20, top: 12, bottom: 90 })
          }
          .layoutWeight(1)
          .scrollBar(BarState.Off)
        } else if (this.documentList.length === 0) {
          Column() {
            Image($r('app.media.no_documents_available'))
              .width(100)
              .height(100)
              .opacity(0.6)
              .objectFit(ImageFit.Contain)

            Row() {
              Text('还没有文件，')
                .fontSize(14)
                .fontColor('#999999')
              Text('立即扫描')
                .fontSize(14)
                .fontColor('#1E90FF')
                .fontWeight(FontWeight.Bold)
            }
            .margin({ top: 12 })
            .onClick(() => this.requireLogin(() => this.openScan()))
          }
          .layoutWeight(1)
          .justifyContent(FlexAlign.Center)
        } else if (this.isGridMode) {
          // 网格模式（对齐安卓 GridLayoutManager(3) + item_document_grid.xml）
          Scroll() {
            Flex({ wrap: FlexWrap.Wrap, justifyContent: FlexAlign.Start }) {
              ForEach(this.documentList, (doc: DocumentModel) => {
                Column() {
                  this.DocumentGridItem(doc, true)
                }
                .width('33.33%')
                .padding(4)
              }, (doc: DocumentModel) => this.getDocumentRenderKey(doc))
            }
            .width('100%')
            .padding({ left: 16, right: 16, top: 12, bottom: 90 })
          }
          .layoutWeight(1)
          .scrollBar(BarState.Off)
        } else {
          // 列表模式
          List() {
            ForEach(this.documentList, (doc: DocumentModel) => {
              ListItem() {
                this.DocumentRow(doc, true)
              }
            }, (doc: DocumentModel) => this.getDocumentRenderKey(doc))
          }
          .layoutWeight(1)
          .padding({ left: 20, right: 20, top: 12, bottom: 90 })
          .scrollBar(BarState.Off)
        }
      }
      .width('100%')
      .height('100%')
    }
  }

  @Builder
  ToolContent() {
    Stack({ alignContent: Alignment.TopStart }) {
      Image($r('app.media.login_bg'))
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)
        .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])

      Column() {
        // 标题栏
        Row() {
          Image($r('app.media.logotext'))
            .height(28)
            .objectFit(ImageFit.Contain)
        }
        .width('100%')
        .padding({ left: 20, right: 16, top: 48, bottom: 24 })
        .justifyContent(FlexAlign.Start)

        Scroll() {
          Column() {
            this.ToolCard('文档扫描', [
              new ToolItemData('智能扫描', $r('app.media.intelligent_scanning')),
              new ToolItemData('扫描证件', $r('app.media.cert_scan_icon')),
              new ToolItemData('PDF签名', $r('app.media.ic_pdf_signature_card')),
              new ToolItemData('提取文字', $r('app.media.extract_words_icon'))
            ], 4)

            this.ToolCard('格式转换', [
              new ToolItemData('转Word', $r('app.media.to_word_icon')),
              new ToolItemData('转PDF', $r('app.media.topdf')),
              new ToolItemData('转Excel', $r('app.media.convert_excel_icon')),
              new ToolItemData('转图片', $r('app.media.import_pic'))
            ], 4)

            this.ToolCard('PDF处理', [
              new ToolItemData('PDF编辑', $r('app.media.ic_pdf_process_edit')),
              new ToolItemData('PDF签名', $r('app.media.ic_pdf_process_signature')),
              new ToolItemData('提取文字', $r('app.media.ic_pdf_process_extract_text')),
              new ToolItemData('PDF改内容', $r('app.media.ic_pdf_process_modify_content')),
              new ToolItemData('生成Word', $r('app.media.ic_pdf_process_generate_word')),
              new ToolItemData('生成Excel', $r('app.media.ic_pdf_process_generate_excel')),
              new ToolItemData('逐页转图片', $r('app.media.ic_pdf_process_pages_to_images')),
              new ToolItemData('转长图', $r('app.media.ic_pdf_process_long_image'))
            ], 4)

            this.ToolCard('证件证照', [
              new ToolItemData('高清证件照', $r('app.media.ic_hd_id_photo')),
              new ToolItemData('证件夹', $r('app.media.ic_id_folder'))
            ])

            this.ToolCard('导入', [
              new ToolItemData('导入文档', $r('app.media.import_document_iron')),
              new ToolItemData('导入相册', $r('app.media.import_album')),
              new ToolItemData('新建文件夹', $r('app.media.new_folder'))
            ])

            this.ToolCard('学习工具', [
              new ToolItemData('试卷擦除', $r('app.media.test_paper_erasure')),
              new ToolItemData('去除水印', $r('app.media.remove_watermark')),
              new ToolItemData('拍PPT', $r('app.media.ic_capture_ppt')),
              new ToolItemData('拍白板', $r('app.media.ic_capture_whiteboard')),
              new ToolItemData('拍手写板', $r('app.media.ic_capture_handwriting'))
            ])

          }
          .width('100%')
          .padding({ left: 16, right: 16, bottom: 120 })
        }
        .layoutWeight(1)
        .scrollBar(BarState.Off)
        .align(Alignment.TopStart)
      }
      .width('100%')
      .height('100%')
    }
  }

  @Builder
  ToolCard(title: string, items: ToolItemData[], cols: number = 3) {
    Column() {
      Text(title)
        .fontSize(16)
        .fontWeight(FontWeight.Bold)
        .fontColor(Color.Black)
        .width('100%')
        .margin({ bottom: 12 })
      
      GridRow({ columns: cols }) {
        ForEach(items, (item: ToolItemData) => {
          GridCol() {
            Column() {
              Image(item.icon)
                .width(36)
                .height(36)
                .objectFit(ImageFit.Contain)
              Text(item.title)
                .fontSize(13)
                .fontColor(Color.Black)
                .margin({ top: 6 })
            }
            .width('100%')
            .padding(8)
            .onClick(() => this.openToolAction(item.title, title))
          }
        })
      }
    }
    .justifyContent(FlexAlign.Center)
    .width('100%')
    .padding(14)
    .backgroundColor(Color.White)
    .borderRadius(16)
    .shadow({ radius: 10, color: '#14000000', offsetY: 4 })
    .margin({ bottom: 16 })
  }

  @Builder
  ProfileContent() {
    Stack({ alignContent: Alignment.TopStart }) {
      Image($r('app.media.documentbg'))
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)
        .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])

      Column() {
        // 顶部用户信息区域
        Row() {
          Image(this.avatarUrl || $r('app.media.ic_default_avatar'))
            .width(80)
            .height(80)
            .borderRadius(40)
            .padding(2)
            .border({
              width: 2,
              color: this.isLoggedIn && this.userInfo && this.userInfo.vipLevel > 0 ? '#FFD700' : Color.White,
              style: BorderStyle.Solid
            })
            .objectFit(ImageFit.Cover)
            .onComplete(() => {
              console.info(`[MainPage] Avatar image loaded OK, url length=${this.avatarUrl?.length || 0}`)
            })
            .onError((event) => {
              console.error(`[MainPage] Avatar image load FAILED, url=${this.avatarUrl?.substring(0, 60)}`)
            })
            .onClick(() => {
              if (this.isLoggedIn) {
                router.pushUrl({ url: RouterPath.EDIT_AVATAR })
              } else {
                router.pushUrl({ url: RouterPath.LOGIN })
              }
            })

          Column() {
            Row() {
              Text(this.getUserTitle())
                .fontSize(20)
                .fontWeight(FontWeight.Bold)
                .fontColor('#333333')

              if (this.isLoggedIn && this.userInfo) {
                Image(this.userInfo.vipLevel > 0 ? $r('app.media.vip1') : $r('app.media.not_vip'))
                  .width(18)
                  .height(18)
                  .margin({ left: 6 })
              }
            }

            Text(this.getUserSubtitle())
              .fontSize(14)
              .fontColor('#666666')
              .margin({ top: 8 })
          }
          .margin({ left: 16 })
          .layoutWeight(1)
          .alignItems(HorizontalAlign.Start)
          .onClick(() => this.openLoginOrProfile())
        }
        .width('100%')
        .padding({ left: 8, right: 8, top: 80, bottom: 24 })

        // VIP升级卡片
        Row() {
          Column() {
            Text(this.getVipCardTitle())
              .fontSize(16)
              .fontWeight(FontWeight.Bold)
              .fontColor(Color.White)
            
            Text(this.getVipCardSubtitle())
              .fontSize(12)
              .fontColor('#E0FFFFFF')
              .margin({ top: 4 })
          }
          .layoutWeight(1)
          .alignItems(HorizontalAlign.Start)

          Text(this.getVipActionText())
            .fontSize(14)
            .fontWeight(FontWeight.Bold)
            .fontColor('#4A7AC9')
            .backgroundColor(Color.White)
            .padding({ left: 20, right: 20, top: 8, bottom: 8 })
            .borderRadius(16)
        }
        .width('100%')
        .height(67)
        .margin({ bottom: 12 })
        // Use background image vip_bar.webp
        .backgroundImage($r('app.media.vip_bar'))
        .backgroundImageSize(ImageSize.Cover)
        .padding({ left: 16, right: 16, top: 12, bottom: 12 })
        .borderRadius(8)
        .onClick(() => this.openVipPage())

        Scroll() {
          Column() {
            // 统计卡片容器（对齐安卓：扫描文件、收藏、证件夹）
            Row() {
              this.ProfileStatCard('scan', '扫描文件', $r('app.media.scanner_logo'), '#4A90E2')
              Blank().width(12)
              this.ProfileStatCard('favorite', '收藏', $r('app.media.collect_logo'), '#FF6B6B')
              Blank().width(12)
              this.ProfileStatCard('idcard', '证件夹', $r('app.media.ic_id_folder'), '#52C41A')
            }
            .width('100%')
            .padding({ bottom: 16 })

            // 菜单列表 1
            Column() {
              this.ProfileMenuItem($r('app.media.ic_account_info'), '账号信息')
              Divider().color('#F0F0F0').margin({ left: 52 })
              this.ProfileMenuItem($r('app.media.ic_member_center'), '会员中心')
              Divider().color('#F0F0F0').margin({ left: 52 })
              this.ProfileMenuItem($r('app.media.ic_cloud_storage'), '云储存管理')
            }
            .width('100%')
            .margin({ bottom: 16 })
            .backgroundColor(LumiColor.BG)
            .borderRadius(12)

            // 第二组菜单
            Column() {
              this.ProfileMenuItem($r('app.media.ic_privacy_policy'), '用户条款与隐私协议')
              Divider().color('#F0F0F0').margin({ left: 52 })
              this.ProfileMenuItem($r('app.media.ic_feedback'), '建议与反馈')
              Divider().color('#F0F0F0').margin({ left: 52 })
              this.ProfileMenuItem($r('app.media.about'), '联系我们')
            }
            .width('100%')
            .margin({ bottom: 56 })
            .backgroundColor(LumiColor.BG)
            .borderRadius(12)
          }
          .width('100%')
          .padding({ bottom: 100 })
        }
        .layoutWeight(1)
        .scrollBar(BarState.Off)
        .align(Alignment.TopStart)
      }
      .width('100%')
      .height('100%')
      .padding({ left: 16, right: 16 })
    }
  }

  @Builder
  ProfileStatCard(type: string, title: string, icon: Resource, valueColor: string) {
    Column() {
      Image(icon)
        .width(24)
        .height(24)
        .objectFit(ImageFit.Contain)

      Text(title)
        .fontSize(11)
        .fontColor('#666666')
        .margin({ top: 6 })
        .maxLines(1)

      Text(type === 'scan' ? this.getProfileScanCount() : type === 'favorite' ? this.getProfileFavoriteCount() : this.getProfileIdCardCount())
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor(valueColor)
        .margin({ top: 2 })
    }
    .layoutWeight(1)
    .height(80)
    .backgroundImage($r('app.media.bottom_card'))
    .backgroundImageSize(ImageSize.Cover)
    .borderRadius(12)
    .padding({ top: 10, bottom: 8, left: 8, right: 8 })
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .onClick(() => this.onStatCardClick(title))
  }

  /**
   * 统计卡片点击处理
   */
  private onStatCardClick(title: string): void {
    if (title === '扫描文件') {
      this.requireLogin(() => {
        router.pushUrl({ url: RouterPath.DOCUMENT_MANAGEMENT })
      })
    } else if (title === '收藏') {
      this.requireLogin(() => {
        router.pushUrl({
          url: RouterPath.DOCUMENT_MANAGEMENT,
          params: { filterMode: 'favorites' }
        })
      })
    } else if (title === '证件夹') {
      this.requireLogin(() => {
        router.pushUrl({ url: RouterPath.ID_PHOTO_GALLERY })
      })
    }
  }

  @Builder
  ProfileMenuItem(icon: Resource, title: string) {
    Row() {
      Image(icon)
        .width(24)
        .height(24)
        .objectFit(ImageFit.Contain)
      
      Text(title)
        .fontSize(15)
        .fontColor('#333333')
        .margin({ left: 12 })
        .layoutWeight(1)

      Image($r('app.media.ic_arrow_right')) // Assuming ic_arrow_right is a valid svg in the project
        .width(20)
        .height(20)
        .opacity(0.5)
        .objectFit(ImageFit.Contain)
    }
    .width('100%')
    .height(56)
    .padding({ left: 16, right: 16 })
    .onClick(() => this.openMenuAction(title))
  }

  @Builder
  DocumentRow(doc: DocumentModel, compact: boolean = false) {
    Row() {
      // 缩略图 56x56 - 对齐安卓：Word/Excel/PDF/Text 显示专用图标
      Image(this.getDocThumbnail(doc))
        .width(compact ? 48 : 56)
        .height(compact ? 48 : 56)
        .objectFit(this.hasSpecialDocIcon(doc.docType) ? ImageFit.Contain : ImageFit.Cover)
        .borderRadius(compact ? 4 : 6)
        .backgroundColor('#EEF1F4')
        .border({ width: 0.5, color: '#F2F2F2' })

      // 文档信息
      Column() {
        Text(doc.title)
          .fontSize(compact ? 12 : 15)
          .fontWeight(FontWeight.Bold)
          .fontColor(Color.Black)
          .width('100%')
          .maxLines(compact ? 1 : 2)
          .textOverflow({ overflow: TextOverflow.Ellipsis })

        Text(this.formatDocInfo(doc))
          .fontSize(compact ? 9 : 12)
          .fontColor('#999999')
          .width('100%')
          .margin({ top: compact ? 4 : 4 })
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
      }
      .layoutWeight(1)
      .height(compact ? 48 : 56)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Start)
      .margin({ left: compact ? 8 : 12 })

      // 小圆按钮，点击跳转文档管理列表
      Row()
        .width(compact ? 18 : 18)
        .height(compact ? 18 : 18)
        .borderRadius(compact ? 9 : 9)
        .border({ width: compact ? 1 : 1.5, color: '#CCCCCC' })
        .margin({ left: compact ? 6 : 8 })
        .onClick(() => {
          router.pushUrl({ url: RouterPath.DOCUMENT_MANAGEMENT })
        })
    }
    .width('100%')
    .padding({
      left: compact ? 8 : 12,
      right: compact ? 8 : 12,
      top: compact ? 10 : 10,
      bottom: compact ? 10 : 10
    })
    .onClick(() => this.openDocumentDetail(doc))
  }

  /**
   * 网格模式文档卡片（对齐安卓 item_document_grid.xml）
   */
  @Builder
  DocumentGridItem(doc: DocumentModel, compact: boolean = false) {
    Column() {
      // 缩略图区域（80dp高）
      Stack({ alignContent: Alignment.BottomEnd }) {
        Image(this.getDocThumbnail(doc))
          .width('100%')
          .height(compact ? 76 : 80)
          .objectFit(this.hasSpecialDocIcon(doc.docType) ? ImageFit.Contain : ImageFit.Cover)
          .backgroundColor('#EEF1F4')
          .borderRadius(4)
          .border({ width: 0.5, color: '#F2F2F2' })

        // 页数标签
        if (doc.pageCount > 0) {
          Text(`${doc.pageCount}页`)
            .fontSize(compact ? 8 : 9)
            .fontWeight(FontWeight.Bold)
            .fontColor(Color.White)
            .backgroundColor('rgba(0,0,0,0.5)')
            .borderRadius(compact ? 3 : 4)
            .padding({
              left: compact ? 4 : 6,
              right: compact ? 4 : 6,
              top: compact ? 1 : 2,
              bottom: compact ? 1 : 2
            })
            .margin(compact ? 3 : 4)
        }
      }
      .width('100%')

      // 文档标题
      Text(doc.title)
        .fontSize(compact ? 9 : 12)
        .fontWeight(FontWeight.Bold)
        .fontColor(Color.Black)
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
        .width('100%')
        .margin({ top: compact ? 3 : 6 })

      // 时间
      Text(DateUtil.format(doc.updatedAt, 'YYYY/MM/DD HH:mm'))
        .fontSize(compact ? 8 : 10)
        .fontColor('#999999')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
        .width('100%')
        .margin({ top: compact ? 3 : 2 })
    }
    .padding(compact ? 8 : 8)
    .backgroundColor(Color.White)
    .borderRadius(8)
    .shadow({ radius: 2, color: 'rgba(0,0,0,0.08)', offsetY: 1 })
    .onClick(() => this.openDocumentDetail(doc))
  }
}
