import { router } from '@kit.ArkUI';
import { idPhotoService } from '../../services/IdPhotoService'
import { documentService } from '../../services/DocumentService'
import { idCardService, CertificateType } from '../../services/IdCardService'
import { IdPhotoListItem, IdPhotoSpec, IdCardModel } from '../../models'
import { RouterPath } from '../../common/router/RouterPath'
import { ToastUtil } from '../../common/components/ToastUtil'
import { LoginSheetController, LoginBottomSheet } from '../../features/auth/LoginBottomSheet'
import { requireLoginOrBack } from '../../common/auth/LoginGuard'
import { DateUtil } from '../../utils/index'

interface GalleryCategoryItem {
  id: string
  name: string
}

@Entry
@Component
struct IdPhotoGallery {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State currentMode: string = 'hub'; // hub / certList / gallery
  @State currentCertType: string = '';
  @State currentCertTypeName: string = '';

  // Gallery states
  @State currentCategory: string = 'all';
  @State isSelectionMode: boolean = false;
  @State selectedIds: Set<number> = new Set();
  @State galleryPhotos: IdPhotoListItem[] = [];
  @State isLoading: boolean = false;
  @State isLoadingMore: boolean = false;
  @State currentPage: number = 1;
  @State hasMore: boolean = true;

  // 编辑动作：从外部传入，'compress' 表示选择后进入压缩页
  private editAction: string = '';

  // Spec map for looking up pixel dimensions
  @State specMap: Map<number, IdPhotoSpec> = new Map();

  // Cert counts
  @State idCardCount: number = 0;
  @State bankCardCount: number = 0;
  @State householdCount: number = 0;
  @State generalCount: number = 0;

  // CertList states
  @State certListItems: IdCardModel[] = [];
  @State isCertListLoading: boolean = false;

  private categories: GalleryCategoryItem[] = [
    { id: 'all', name: '全部' },
    { id: 'common', name: '寸照' },
    { id: 'exam', name: '考试' },
    { id: 'visa', name: '签证' },
    { id: 'student', name: '学生' },
    { id: 'other', name: '其他' }
  ];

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
    // 读取编辑动作参数
    const params = router.getParams() as Record<string, Object>
    if (params?.editAction) {
      this.editAction = params.editAction as string
    }
    requireLoginOrBack(this.loginSheet, async () => {
      this.loadCertCounts()
      // 去压缩模式直接进入证件照列表
      if (this.editAction === 'compress') {
        this.currentMode = 'gallery'
        this.refreshGallery()
      }
    })
  }

  onPageShow(): void {
    // 每次显示时刷新数据
    if (this.currentMode === 'gallery') {
      this.refreshGallery()
    }
  }

  /** 加载证件数量 */
  private async loadCertCounts(): Promise<void> {
    try {
      const countsMap = await idCardService.getCardTypeCounts()
      this.idCardCount = countsMap.get(CertificateType.CERTIFICATE_ID) || 0
      this.bankCardCount = countsMap.get(CertificateType.CERTIFICATE_BANK) || 0
      this.householdCount = countsMap.get(CertificateType.CERTIFICATE_HOUSEHOLD) || 0
      this.generalCount = countsMap.get(CertificateType.CERTIFICATE_GENERAL) || 0
    } catch (err) {
      console.warn(`[IdPhotoGallery] loadCertCounts failed: ${JSON.stringify(err)}`)
    }
  }

  /** 加载规格映射表 */
  private async loadSpecMap(): Promise<void> {
    if (this.specMap.size > 0) return
    try {
      const specs = await idPhotoService.getSpecs()
      const map = new Map<number, IdPhotoSpec>()
      for (const spec of specs) {
        map.set(spec.id, spec)
      }
      this.specMap = map
    } catch (err) {
      console.warn(`[IdPhotoGallery] loadSpecMap failed: ${JSON.stringify(err)}`)
    }
  }

  /** 加载证件照列表 */
  private async loadGalleryPhotos(refresh: boolean = false): Promise<void> {
    try {
      if (refresh) {
        this.currentPage = 1
        this.hasMore = true
        this.isLoading = true
        await this.loadSpecMap()
      } else {
        this.isLoadingMore = true
      }

      const category = this.currentCategory === 'all' ? undefined : this.currentCategory
      const photos = await idPhotoService.getIdPhotoList(this.currentPage, 20, category)

      if (refresh) {
        this.galleryPhotos = photos
      } else {
        // 追加
        const combined: IdPhotoListItem[] = []
        for (const item of this.galleryPhotos) {
          combined.push(item)
        }
        for (const item of photos) {
          combined.push(item)
        }
        this.galleryPhotos = combined
      }

      this.hasMore = photos.length >= 20
      this.currentPage++
    } catch (err) {
      console.error(`[IdPhotoGallery] loadGalleryPhotos failed: ${JSON.stringify(err)}`)
      if (refresh) {
        ToastUtil.showShort('加载失败')
      }
    } finally {
      this.isLoading = false
      this.isLoadingMore = false
    }
  }

  /** 刷新当前列表 */
  private refreshGallery(): void {
    this.loadGalleryPhotos(true)
  }

  /** 删除选中的证件照 */
  private async deleteSelected(): Promise<void> {
    if (this.selectedIds.size === 0) return
    try {
      this.isLoading = true
      const ids: number[] = Array.from(this.selectedIds)
      await idPhotoService.batchDeleteIdPhotos(ids)
      // 同步删除主页文档列表中关联的证件照文档（本地 + 云端）
      await documentService.deleteDocumentsByIdPhotoIds(ids)
      this.selectedIds.clear()
      this.isSelectionMode = false
      ToastUtil.showShort('删除成功')
      this.refreshGallery()
    } catch (err) {
      console.error(`[IdPhotoGallery] deleteSelected failed: ${JSON.stringify(err)}`)
      ToastUtil.showShort('删除失败')
    } finally {
      this.isLoading = false
    }
  }

  /** 加载证件列表（对齐安卓端 loadCertificateList） */
  private async loadCertificateList(cardType: string): Promise<void> {
    this.isCertListLoading = true
    try {
      this.certListItems = await idCardService.getByCardType(cardType)
    } catch (err) {
      console.error(`[IdPhotoGallery] loadCertificateList failed: ${JSON.stringify(err)}`)
      ToastUtil.showShort('加载失败')
    } finally {
      this.isCertListLoading = false
    }
  }

  /** 切换选择 */
  private toggleSelect(id: number): void {
    if (this.selectedIds.has(id)) {
      this.selectedIds.delete(id)
    } else {
      this.selectedIds.add(id)
    }
    // 触发UI更新
    this.selectedIds = new Set(this.selectedIds)
  }

  /** 获取证件照尺寸文本 */
  getPhotoSizeText(photo: IdPhotoListItem): string {
    // 优先使用自身的 widthPx/heightPx
    if (photo.widthPx > 0 && photo.heightPx > 0) {
      return `${photo.widthPx}x${photo.heightPx}px`
    }
    // 通过 specId 从 specMap 查找
    if (photo.specId > 0) {
      const spec = this.specMap.get(photo.specId)
      if (spec && spec.widthPx > 0 && spec.heightPx > 0) {
        return `${spec.widthPx}x${spec.heightPx}px`
      }
    }
    return ''
  }

  getTopBarTitle(): string {
    if (this.isSelectionMode) return `已选择 ${this.selectedIds.size} 项`;
    if (this.currentMode === 'hub') return '证件夹';
    if (this.currentMode === 'certList') return this.currentCertTypeName;
    if (this.currentMode === 'gallery') return '我的证件照';
    return '';
  }

  handleBack(): void {
    if (this.isSelectionMode) {
      this.isSelectionMode = false;
      this.selectedIds.clear()
    } else if (this.currentMode !== 'hub') {
      this.currentMode = 'hub';
    } else {
      router.back();
    }
  }

  build() {
    Column() {
      // Top Bar
      Row() {
        Image($r('sys.media.ohos_ic_public_arrow_left'))
          .width(24).height(24)
          .fillColor('#000000')
          .onClick(() => this.handleBack())

        Text(this.getTopBarTitle())
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#333333')
          .layoutWeight(1)
          .textAlign(TextAlign.Center)
          .margin({ right: this.isSelectionMode ? 0 : 24 })

        if (this.isSelectionMode) {
          Text('取消')
            .fontSize(14)
            .fontColor('#1E90FF')
            .onClick(() => {
              this.isSelectionMode = false
              this.selectedIds.clear()
            })
        }
      }
      .width('100%')
      .height(this.topSafeHeight + 56)
      .backgroundColor('#FFFFFF')
      .padding({ left: 16, right: 16, top: this.topSafeHeight })
      .shadow({ radius: 2, color: 'rgba(0,0,0,0.05)', offsetY: 2 })

      // Content based on Mode
      if (this.currentMode === 'hub') {
        this.buildHubMode()
      } else if (this.currentMode === 'certList') {
        this.buildCertListMode()
      } else if (this.currentMode === 'gallery') {
        this.buildGalleryMode()
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F5F6F8')
  }

  @Builder buildHubMode() {
    Scroll() {
      Column() {
        // 我的证件照
        Text('我的证件照')
          .fontSize(14)
          .fontColor('#666666')
          .width('100%')
          .margin({ bottom: 10 })

        Row() {
          Image($r('app.media.ic_id_card_portrait'))
            .width(40).height(40)
            .backgroundColor('#1E90FF')
            .borderRadius(20)
            .padding(8)

          Text('证件照')
            .fontSize(16)
            .fontWeight(FontWeight.Bold)
            .fontColor('#333333')
            .margin({ left: 14 })
            .layoutWeight(1)

          Text('添加')
            .fontSize(14)
            .fontColor('#999999')

          Image($r('sys.media.ohos_ic_public_arrow_right'))
            .width(16).height(16)
            .fillColor('#999999')
            .margin({ left: 4 })
        }
        .width('100%')
        .height(72)
        .backgroundColor('#FFFFFF')
        .borderRadius(12)
        .padding({ left: 16, right: 16 })
        .onClick(() => {
          this.currentMode = 'gallery'
          this.loadGalleryPhotos(true)
        })

        // 我的证件
        Text('我的证件')
          .fontSize(14)
          .fontColor('#666666')
          .width('100%')
          .margin({ top: 24, bottom: 10 })

        this.buildHubCard('身份证', $r('app.media.ic_card_id'), '#4A90E2', this.idCardCount, 'certificate_id')
        this.buildHubCard('银行卡', $r('app.media.ic_card_bank'), '#F5A623', this.bankCardCount, 'certificate_bank')
        this.buildHubCard('户口本', $r('app.media.ic_card_household'), '#50E3C2', this.householdCount, 'certificate_household')
        this.buildHubCard('通用证件', $r('app.media.ic_card_general'), '#9013FE', this.generalCount, 'certificate_general')

        // 添加其他资料
        Text('添加其他资料')
          .width('100%')
          .height(52)
          .backgroundColor('#1E90FF')
          .borderRadius(26)
          .fontColor('#FFFFFF')
          .fontSize(16)
          .fontWeight(FontWeight.Bold)
          .textAlign(TextAlign.Center)
          .margin({ top: 16 })
          .onClick(() => {
            router.pushUrl({
              url: RouterPath.SCAN_CAMERA,
              params: { mode: 'idcard', certType: 'certificate_general' }
            })
          })

      }
      .padding({ left: 16, right: 16, top: 16, bottom: 32 })
      .width('100%')
    }
    .layoutWeight(1)
    .width('100%')
  }

  @Builder buildHubCard(title: string, icon: Resource, bgColor: string, count: number, type: string) {
    Row() {
      Image(icon)
        .width(40).height(40)

      Text(title)
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#FFFFFF')
        .margin({ left: 14 })
        .layoutWeight(1)

      Text(count > 0 ? `${count}张` : '添加')
        .fontSize(14)
        .fontColor('rgba(255,255,255,0.8)')

      Image($r('sys.media.ohos_ic_public_arrow_right'))
        .width(16).height(16)
        .fillColor('rgba(255,255,255,0.8)')
        .margin({ left: 4 })
    }
    .width('100%')
    .height(90)
    .backgroundColor(bgColor)
    .borderRadius(12)
    .padding({ left: 20, right: 20 })
    .margin({ bottom: 12 })
    .onClick(() => {
      if (count > 0) {
        this.currentCertType = type
        this.currentCertTypeName = title
        this.currentMode = 'certList'
        this.loadCertificateList(type)
      } else {
        // 跳转扫描拍摄
        router.pushUrl({
          url: RouterPath.SCAN_CAMERA,
          params: { mode: 'idcard', certType: type }
        })
      }
    })
  }

  @Builder buildCertListMode() {
    Stack({ alignContent: Alignment.BottomEnd }) {
      Column() {
        // 标题栏 + 数量
        Row() {
          Text(this.currentCertTypeName)
            .fontSize(15)
            .fontWeight(FontWeight.Bold)
            .fontColor('#333333')
          Text(`(${this.certListItems.length})`)
            .fontSize(13)
            .fontColor('#999999')
            .margin({ left: 4 })
        }
        .width('100%')
        .padding({ left: 16, right: 16, top: 12, bottom: 8 })

        if (this.isCertListLoading) {
          Column() {
            LoadingProgress().width(48).height(48)
            Text('加载中...').fontSize(14).fontColor('#999999').margin({ top: 12 })
          }
          .width('100%')
          .layoutWeight(1)
          .justifyContent(FlexAlign.Center)
        } else if (this.certListItems.length === 0) {
          // 空状态
          Column() {
            Image($r('app.media.ic_empty_state'))
              .width(120).height(120)
              .opacity(0.5)
            Text(`暂无${this.currentCertTypeName}`)
              .fontSize(14)
              .fontColor('#999999')
              .margin({ top: 16 })
            Text('点击右下角按钮扫描添加')
              .fontSize(12)
              .fontColor('#CCCCCC')
              .margin({ top: 8 })
          }
          .width('100%')
          .layoutWeight(1)
          .justifyContent(FlexAlign.Center)
        } else {
          // 证件列表（对齐安卓 CertificateListAdapter 样式）
          List({ space: 8 }) {
            ForEach(this.certListItems, (item: IdCardModel) => {
              ListItem() {
                Row() {
                  // 缩略图
                  Image(item.thumbPaths || $r('app.media.document_iron'))
                    .width(56)
                    .height(56)
                    .objectFit(ImageFit.Cover)
                    .borderRadius(6)
                    .backgroundColor('#EEF1F4')
                    .border({ width: 0.5, color: '#F2F2F2' })

                  // 文档信息
                  Column() {
                    Text(item.title)
                      .fontSize(15)
                      .fontWeight(FontWeight.Bold)
                      .fontColor('#333333')
                      .maxLines(1)
                      .textOverflow({ overflow: TextOverflow.Ellipsis })

                    Text(this.formatCertInfo(item))
                      .fontSize(12)
                      .fontColor('#999999')
                      .margin({ top: 4 })
                      .maxLines(1)
                      .textOverflow({ overflow: TextOverflow.Ellipsis })
                  }
                  .alignItems(HorizontalAlign.Start)
                  .layoutWeight(1)
                  .margin({ left: 12 })
                }
                .width('100%')
                .padding({ left: 12, right: 12, top: 10, bottom: 10 })
                .backgroundColor(Color.White)
                .borderRadius(12)
                .onClick(() => {
                  // 跳转证件预览页（对齐安卓 IdCardPreviewActivity.start）
                  router.pushUrl({
                    url: RouterPath.ID_CARD_PREVIEW,
                    params: { docId: item.id, title: item.title }
                  })
                })
              }
              .padding({ left: 8, right: 8 })
            }, (item: IdCardModel) => item.id)
          }
          .padding({ top: 8, bottom: 80 })
          .layoutWeight(1)
          .width('100%')
        }
      }
      .width('100%')
      .height('100%')

      // FAB Add
      Button({ type: ButtonType.Circle, stateEffect: true }) {
        Image($r('sys.media.ohos_ic_public_add'))
          .width(24).height(24)
          .fillColor('#FFFFFF')
      }
      .width(56).height(56)
      .backgroundColor('#1E90FF')
      .margin(24)
      .onClick(() => {
        router.pushUrl({
          url: RouterPath.SCAN_CAMERA,
          params: { mode: 'idcard', certType: this.currentCertType }
        })
      })
    }
    .width('100%')
    .layoutWeight(1)
  }

  private formatCertInfo(item: IdCardModel): string {
    const dateStr = DateUtil.format(item.updatedAt, 'YYYY/MM/DD HH:mm')
    const parts: string[] = [`${dateStr}更新`]
    if (item.pageCount > 0) {
      parts.push(`${item.pageCount}页`)
    }
    if (item.fileSize > 0) {
      parts.push(this.formatFileSize(item.fileSize))
    }
    return parts.join('  ·  ')
  }

  private formatFileSize(bytes: number): string {
    if (bytes < 1024) return `${bytes}B`
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(0)}KB`
    return `${(bytes / (1024 * 1024)).toFixed(1)}MB`
  }

  @Builder buildGalleryMode() {
    Column() {
      // Category Tabs
      Scroll() {
        Row() {
          ForEach(this.categories, (cat: GalleryCategoryItem) => {
            Text(cat.name)
              .fontSize(14)
              .fontColor(this.currentCategory === cat.id ? '#5B8DEF' : '#666666')
              .backgroundColor(this.currentCategory === cat.id ? 'rgba(91,141,239,0.1)' : 'transparent')
              .borderRadius(16)
              .padding({ left: 16, right: 16, top: 8, bottom: 8 })
              .margin({ right: 8 })
              .onClick(() => {
                this.currentCategory = cat.id
                this.refreshGallery()
              })
          })
        }
        .padding({ left: 12, right: 12, top: 8, bottom: 8 })
      }
      .scrollable(ScrollDirection.Horizontal)
      .scrollBar(BarState.Off)
      .width('100%')
      .backgroundColor('#FFFFFF')

      // Category Header
      Row() {
        Text(this.categories.find((c: GalleryCategoryItem) => c.id === this.currentCategory)?.name || '全部')
          .fontSize(15)
          .fontWeight(FontWeight.Bold)
          .fontColor('#333333')
        Text(`(${this.galleryPhotos.length})`)
          .fontSize(13)
          .fontColor('#999999')
          .margin({ left: 4 })

        Blank()

        if (this.galleryPhotos.length > 0) {
          Text(this.isSelectionMode ? '完成' : '管理')
            .fontSize(14)
            .fontColor('#1E90FF')
            .onClick(() => {
              this.isSelectionMode = !this.isSelectionMode
              if (!this.isSelectionMode) {
                this.selectedIds.clear()
              }
            })
        }
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 12, bottom: 8 })

      // Content
      if (this.isLoading && this.galleryPhotos.length === 0) {
        Column() {
          LoadingProgress().width(48).height(48)
          Text('加载中...').fontSize(14).fontColor('#999999').margin({ top: 12 })
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
      } else if (this.galleryPhotos.length === 0) {
        Column() {
          Image($r('app.media.ic_empty_state'))
            .width(120).height(120)
            .opacity(0.5)
          Text('暂无证件照')
            .fontSize(14)
            .fontColor('#999999')
            .margin({ top: 16 })
          Text('点击右下角按钮拍摄证件照')
            .fontSize(12)
            .fontColor('#CCCCCC')
            .margin({ top: 8 })
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
      } else {
        List({ space: 8 }) {
          ForEach(this.galleryPhotos, (photo: IdPhotoListItem) => {
            ListItem() {
              this.GalleryPhotoItem(photo)
            }
            .padding({ left: 8, right: 8 })
          }, (photo: IdPhotoListItem) => `${photo.id}_${this.selectedIds.has(photo.id) ? 's' : 'u'}`)
        }
        .padding({ top: 8, bottom: 8 })
        .layoutWeight(1)
        .width('100%')
      }

      // Bottom Bar for Selection Mode
      if (this.isSelectionMode) {
        Row() {
          Button(`删除 (${this.selectedIds.size})`)
            .width('100%')
            .height(48)
            .backgroundColor(this.selectedIds.size > 0 ? '#FF4D4F' : '#CCCCCC')
            .fontColor('#FFFFFF')
            .fontSize(16)
            .borderRadius(24)
            .enabled(this.selectedIds.size > 0)
            .onClick(() => this.deleteSelected())
        }
        .width('100%')
        .padding(16)
        .backgroundColor('#FFFFFF')
        .shadow({ radius: 8, color: 'rgba(0,0,0,0.1)', offsetY: -2 })
      }
    }
    .width('100%')
    .layoutWeight(1)

    // FAB Camera
    if (!this.isSelectionMode) {
      Row() {
        Blank()
        Button({ type: ButtonType.Circle, stateEffect: true }) {
          Image($r('sys.media.ohos_ic_public_camera'))
            .width(24).height(24)
            .fillColor('#FFFFFF')
        }
        .width(56).height(56)
        .backgroundColor('#1E90FF')
        .margin(24)
        .onClick(() => {
          router.pushUrl({
            url: RouterPath.SCAN_CAMERA,
            params: { mode: 'id_photo' }
          })
        })
      }.width('100%').position({ x: 0, y: '100%' }).translate({ y: -100 })
    }
  }

  /**
   * 证件照列表项（对齐安卓 item_id_photo_gallery.xml + IdPhotoGalleryAdapter.bindSelection）
   * 选中时：蓝色边框 2px + 蓝色遮罩 + 实心勾选
   * 未选中时：灰色边框 1px + 空心圆形
   */
  @Builder GalleryPhotoItem(photo: IdPhotoListItem) {
    Row() {
      // 左侧内容
      Column() {
        Text(photo.specName || photo.title)
          .fontSize(15)
          .fontWeight(FontWeight.Bold)
          .fontColor('#1F2329')
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })

        Text(this.getPhotoSizeText(photo))
          .fontSize(12)
          .fontColor('#8B95A7')
          .margin({ top: 4 })
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
      }
      .layoutWeight(1)
      .alignItems(HorizontalAlign.Start)

      // 右侧：管理模式显示勾选图标，普通模式显示日期
      if (this.isSelectionMode) {
        if (this.selectedIds.has(photo.id)) {
          // 选中：实心勾选
          Stack() {
            Circle()
              .width(22).height(22)
              .fill('#2F6CE0')
            Image($r('sys.media.ohos_ic_public_ok'))
              .width(14).height(14)
              .fillColor(Color.White)
          }
          .margin({ left: 12 })
        } else {
          // 未选中：空心圆形
          Circle()
            .width(22).height(22)
            .strokeWidth(1.5)
            .stroke('#B0B8C8')
            .fill(Color.Transparent)
            .margin({ left: 12 })
        }
      } else {
        Text(photo.createdAt ? photo.createdAt.substring(0, 10) : '')
          .fontSize(12)
          .fontColor('#B0B8C8')
          .margin({ left: 12 })
      }
    }
    .width('100%')
    .padding({ left: 14, right: 14, top: 12, bottom: 12 })
    .backgroundColor(this.selectedIds.has(photo.id) && this.isSelectionMode ? '#F0F5FF' : Color.White)
    .borderRadius(10)
    .borderWidth(this.selectedIds.has(photo.id) && this.isSelectionMode ? 2 : 1)
    .borderColor(this.selectedIds.has(photo.id) && this.isSelectionMode ? '#3F7CFF' : '#E9EDF3')
    .onClick(() => {
      if (this.isSelectionMode) {
        this.toggleSelect(photo.id)
      } else if (this.editAction === 'compress') {
        const previewUrl = photo.processedUrl || ''
        const spec = this.specMap.get(photo.specId)
        const specText = spec ? `${spec.widthMm}x${spec.heightMm}mm` : '--'
        router.pushUrl({
          url: RouterPath.ID_PHOTO_COMPRESS,
          params: { idPhotoId: photo.id, previewUrl: previewUrl, specText: specText }
        })
      } else {
        router.pushUrl({
          url: RouterPath.ID_PHOTO_EDIT,
          params: { idPhotoId: photo.id, mode: 'edit' }
        })
      }
    })
    .gesture(
      LongPressGesture().onAction(() => {
        if (!this.isSelectionMode) {
          this.isSelectionMode = true
          this.toggleSelect(photo.id)
        }
      })
    )
  }
}
