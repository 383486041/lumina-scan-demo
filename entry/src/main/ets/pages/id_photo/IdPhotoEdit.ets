import { router } from '@kit.ArkUI';
import { idPhotoService } from '../../services/IdPhotoService'
import {
  IdPhotoSpec, IdPhoto, IdPhotoClothes, BeautyParams, BeautyPreset,
  createDefaultBeautyParams
} from '../../models'
import { RouterPath } from '../../common/router/RouterPath'
import { ToastUtil } from '../../common/components/ToastUtil'
import { HttpError } from '../../common/http/HttpClient'
import { ossService } from '../../services/OssService'
import { documentService } from '../../services/DocumentService'
import { LoginSheetController, LoginBottomSheet } from '../../features/auth/LoginBottomSheet'
import { requireLoginOrBack } from '../../common/auth/LoginGuard'
import { KVStore } from '../../common/storage/KVStore'
import { VipUpgradeDialog } from '../../common/components/VipUpgradeDialog'
import { featureQuotaManager } from '../../services/FeatureQuotaManager'
import { http } from '@kit.NetworkKit'
import { image } from '@kit.ImageKit'
import { fileIo, fileUri } from '@kit.CoreFileKit'
import { common } from '@kit.AbilityKit'
import { ImageUtil } from '../../utils/ImageUtil'

/** 对齐安卓 EditPreviewMode：持久化 matting 模式 key 前缀 */
const MATTING_MODE_KEY_PREFIX = 'id_photo_preview_mode_'
/** 持久化背景色 key 前缀 */
const BG_COLOR_KEY_PREFIX = 'id_photo_bg_color_'
/** 对齐安卓 persistCurrentIdPhoto：整个 IdPhoto 对象的本地持久化 key 前缀 */
const ID_PHOTO_CACHE_KEY_PREFIX = 'id_photo_cache_'

/** 背景色选项 */
interface BgColorOption {
  color: string
  name: string
}

interface MakeupOption {
  id: string
  name: string
  icon: Resource
}

@Entry
@Component
struct IdPhotoEdit {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @StorageProp('bottomSafeHeight') bottomSafeHeight: number = 0
  // 底部工具 Tab: 0=尺寸, 1=背景, 2=美颜, 3=AI换装
  @State currentTab: number = 0;
  @State currentSizeTab: number = 0;
  @State currentBgTab: number = 0;
  @State currentBeautyTab: number = 0;
  @State currentClothesTab: number = 0;
  @State isLoading: boolean = false;
  @State loadingText: string = '证件照制作中';
  @State loadingProgress: number = 0;

  // 核心数据
  @State currentIdPhoto: IdPhoto | null = null;
  @State currentSpec: IdPhotoSpec | null = null;
  @State previewUrl: string = '';
  @State specName: string = '一寸照';
  @State specSubtitle: string = '';
  @State previewWidth: number = 220;
  @State previewHeight: number = 308;

  // 规格面板数据
  @State sizeSpecs: IdPhotoSpec[] = [];
  @State allSpecs: IdPhotoSpec[] = [];

  // 背景面板数据
  @State selectedBgColor: string = '#FFFFFF';
  // 标记当前是否处于抠图预览模式（本地 matting + bgColor 合成），对齐安卓 PreviewBaseMode
  private isMattingBaseMode: boolean = false;
  // 本地抠图获得的 mattingUrl（仅用于本地预览，不同于服务端 idPhoto.mattingUrl）
  private localMattingUrl: string = '';
  // 标记背景色是否有未保存的变更（对齐安卓 BackgroundEditState.hasUnsavedBackgroundChange）
  private hasUnsavedBgChange: boolean = false;
  // 原始背景色（服务端值），用于判断是否 dirty
  private originalBgColor: string = '#FFFFFF';
  // 规格调整锚点ID：始终基于原始图ID调resize，防止链式裁切（持久化到KVStore跨会话恢复）
  private specResizeAnchorId: number = 0;

  // 美颜面板数据
  @State beautyParams: BeautyParams = createDefaultBeautyParams();
  @State beautyPresets: BeautyPreset[] = [];
  @State selectedPresetId: number = -1;
  @State smoothingValue: number = 0;
  @State whiteningValue: number = 0;
  
  // 淡妆相关状态
  @State currentMakeupTab: number = 0; // 0=口红, 1=腮红, 2=眼影, 3=眉毛, 4=修容
  @State makeupValues: number[] = [0, 0, 0, 0, 0]; // 对应强度的数组
  @State makeupSelections: string[] = ['soft_pink', 'daily', 'elegant_pink', 'wild', 'natural']; // 选中的款式

  // 精修程度（通过 generate-ai 接口的 retouchLevel 传递）
  @State retouchLevel: string = 'medium'; // light / medium / heavy
  private makeupTabs: string[] = ['口红', '腮红', '眼影', '眉毛', '修容'];

  private lipsticks: MakeupOption[] = [
    { id: 'soft_pink', name: '柔粉', icon: $r('app.media.lipstick_soft_pink') },
    { id: 'coral', name: '珊瑚', icon: $r('app.media.lipstick_coral') },
    { id: 'milk_tea', name: '奶茶', icon: $r('app.media.lipstick_milk_tea') },
    { id: 'bean_paste', name: '豆沙', icon: $r('app.media.lipstick_bean_paste') },
    { id: 'vitality_orange', name: '元气橘', icon: $r('app.media.lipstick_vitality_orange') },
    { id: 'watermelon_red', name: '西瓜红', icon: $r('app.media.lipstick_watermelon_red') }
  ];

  private blushes: MakeupOption[] = [
    { id: 'daily', name: '日常', icon: $r('app.media.blush_daily') },
    { id: 'first_love', name: '初恋', icon: $r('app.media.blush_first_love') },
    { id: 'peach', name: '蜜桃', icon: $r('app.media.blush_peach') },
    { id: 'barbie', name: '芭比', icon: $r('app.media.blush_barbie') }
  ];

  private eyeshadows: MakeupOption[] = [
    { id: 'elegant_pink', name: '优雅粉', icon: $r('app.media.eyeshadow_elegant_pink') },
    { id: 'milk_tea', name: '奶茶', icon: $r('app.media.eyeshadow_milk_tea') },
    { id: 'plum_red', name: '梅子红', icon: $r('app.media.eyeshadow_plum_red') },
    { id: 'vitality_orange', name: '元气橘', icon: $r('app.media.eyeshadow_vitality_orange') }
  ];

  private eyebrows: MakeupOption[] = [
    { id: 'wild', name: '野生眉', icon: $r('app.media.eyebrow_wild') },
    { id: 'brown', name: '棕色', icon: $r('app.media.eyebrow_brown') },
    { id: 'black', name: '黑色', icon: $r('app.media.eyebrow_black') },
    { id: 'straight', name: '一字眉', icon: $r('app.media.eyebrow_straight') },
    { id: 'male', name: '男士眉', icon: $r('app.media.eyebrow_male') }
  ];

  private contours: MakeupOption[] = [
    { id: 'natural', name: '自然', icon: $r('app.media.contour_natural') },
    { id: 'deep', name: '深邃', icon: $r('app.media.contour_deep') },
    { id: 'small_face', name: '小脸', icon: $r('app.media.contour_small_face') },
    { id: 'exquisite', name: '精致', icon: $r('app.media.contour_exquisite') }
  ];

  private getMakeupOptions(tabIndex: number): MakeupOption[] {
    switch (tabIndex) {
      case 0: return this.lipsticks;
      case 1: return this.blushes;
      case 2: return this.eyeshadows;
      case 3: return this.eyebrows;
      case 4: return this.contours;
      default: return [];
    }
  }

  // 换装面板数据
  @State clothesList: IdPhotoClothes[] = [];
  @State selectedClothesId: number = -1;

  // 入参
  private imagePath: string = '';
  private specId: number = 0;
  private pendingClothesId: number = -1;
  private pendingRemoveGlasses: boolean = false;
  private mode: string = ''; // camera / gallery / edit

  private bgColors: BgColorOption[] = [
    { color: '#FFFFFF', name: '白色' },
    { color: '#FF0000', name: '红色' },
    { color: '#1E90FF', name: '蓝色' },
    { color: '#808080', name: '灰色' },
    { color: '#00FFFF', name: '青色' }
  ];

  private sizeTabs: string[] = ['寸照', '考试', '签证', '学生', '职业'];
  private sizeTabCategories: string[] = ['common', 'exam', 'visa', 'student', 'career'];
  private clothesTabs: string[] = ['男装', '女装', '学生', '童装'];
  private clothesTabCategories: string[] = ['male', 'female', 'student', 'child'];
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
      this.parseParamsAndInit()
      this.showEntryVipInterceptPopup()
    })
  }

  private showEntryVipInterceptPopup(): void {
    featureQuotaManager.showVipInterceptPopup('id_photo_edit', false).catch((err: Error) => {
      console.error(`[IdPhotoEdit] showVipInterceptPopup failed: ${err.message}`)
    })
  }

  /**
   * 离开编辑页时自动保存变更（背景色 + processedUrl）
   */
  aboutToDisappear(): void {
    // 轻量兜底：如果 handleBack 未走到（如系统级销毁），至少同步 backgroundColor
    if (this.hasUnsavedBgChange && this.currentIdPhoto && this.currentIdPhoto.id > 0) {
      const processedUrl = this.currentIdPhoto.processedUrl
      if (processedUrl) {
        idPhotoService.updateProcessedUrl(this.currentIdPhoto.id, processedUrl, this.selectedBgColor).catch((err: Error) => {
          console.warn(`[IdPhotoEdit] aboutToDisappear fallback failed: ${err.message}`)
        })
      }
    }
  }

  /** 拦截系统返回键/手势 */
  onBackPress(): boolean {
    if (this.isLoading) return true // 加载中禁止返回
    // 新建流程需跳转主页，或有未保存变更需先同步，统一走 handleBack
    if ((this.mode && this.mode !== 'edit') || this.hasUnsavedBgChange) {
      this.handleBack()
      return true
    }
    return false
  }

  /** 返回前完成合成上传（与导出流程一致） */
  private async handleBack(): Promise<void> {
    if (!this.currentIdPhoto || this.currentIdPhoto.id <= 0) {
      router.back()
      return
    }

    if (this.hasUnsavedBgChange) {
      const idPhoto = this.currentIdPhoto
      const bgColor = this.selectedBgColor
      const mattingSource = this.localMattingUrl || idPhoto.mattingUrl

      if (mattingSource && this.isMattingBaseMode) {
        try {
          this.isLoading = true
          this.loadingText = '正在同步背景...'
          const newProcessedUrl = await this.composeForegroundWithBg(mattingSource, bgColor)
          if (newProcessedUrl) {
            await idPhotoService.updateProcessedUrl(idPhoto.id, newProcessedUrl, bgColor)
            idPhoto.processedUrl = newProcessedUrl
          }
        } catch (err) {
          console.warn(`[IdPhotoEdit] handleBack compose failed: ${JSON.stringify(err)}`)
        } finally {
          this.isLoading = false
        }
      } else {
        const processedUrl = idPhoto.processedUrl
        if (processedUrl) {
          try {
            await idPhotoService.updateProcessedUrl(idPhoto.id, processedUrl, bgColor)
          } catch (err) {
            console.warn(`[IdPhotoEdit] handleBack updateProcessedUrl failed: ${JSON.stringify(err)}`)
          }
        }
      }
      idPhoto.backgroundColor = bgColor
      this.hasUnsavedBgChange = false
    }

    // 新建流程（camera/gallery）：返回主页而非前置页（对齐安卓端）
    if (this.mode && this.mode !== 'edit') {
      router.clear()
      router.pushUrl({ url: RouterPath.MAIN })
    } else {
      router.back()
    }
  }

  /** 解析参数并初始化 */
  private parseParamsAndInit(): void {
    const params = router.getParams() as Record<string, Object>
    if (params) {
      this.imagePath = (params['imagePath'] || '') as string
      // Image 组件需要 file:// URI，拍照流程传入的是原始沙箱路径无法直接显示
      if (this.imagePath && !this.imagePath.startsWith('file://') && !this.imagePath.startsWith('http')) {
        this.imagePath = fileUri.getUriFromPath(this.imagePath)
      }
      this.specId = (params['specId'] || 0) as number
      this.mode = (params['mode'] || '') as string

      const bgColor = (params['backgroundColor'] || '') as string
      if (bgColor) {
        this.selectedBgColor = bgColor
      }
      this.pendingClothesId = (params['selectedClothesId'] || -1) as number
      this.pendingRemoveGlasses = (params['removeGlasses'] || false) as boolean
      const retouchParam = (params['retouchLevel'] || '') as string
      if (retouchParam) {
        this.retouchLevel = retouchParam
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
          this.specName = this.currentSpec.name
          this.specSubtitle = `${this.currentSpec.widthMm}x${this.currentSpec.heightMm}mm · ${this.currentSpec.widthPx}x${this.currentSpec.heightPx}px`
          this.specId = this.currentSpec.id
        } catch (_e) {
          // ignore
        }
      }

      // 如果有已有的证件照ID（编辑模式）
      const idPhotoId = (params['idPhotoId'] || 0) as number
      if (idPhotoId > 0) {
        this.loadExistingIdPhoto(idPhotoId)
      } else if (this.imagePath) {
        // 新建模式：上传图片并创建
        this.createNewIdPhoto()
      }
    }

    this.loadInitialData()
  }

  /** 加载初始化数据（规格、换装模板、美颜预设） */
  private async loadInitialData(): Promise<void> {
    try {
      // 并行加载
      const specsPromise = idPhotoService.getSpecs()
      const presetsPromise = idPhotoService.getBeautyPresets()
      const clothesPromise = idPhotoService.getClothesList(this.clothesTabCategories[this.currentClothesTab])

      const specs = await specsPromise
      this.allSpecs = specs

      // 如果已有 specId（从服务端或参数恢复），先用 specId 匹配规格并切到正确的分类 Tab
      if (!this.currentSpec && this.specId > 0) {
        const matched = this.allSpecs.find((s: IdPhotoSpec) => s.id === this.specId)
        if (matched) {
          this.currentSpec = matched
          this.specName = matched.name
          this.specSubtitle = `${matched.widthMm}x${matched.heightMm}mm · ${matched.widthPx}x${matched.heightPx}px`
          // 切换到对应的分类 Tab
          const catIdx = this.sizeTabCategories.indexOf(matched.category)
          if (catIdx >= 0) {
            this.currentSizeTab = catIdx
          }
        }
      }

      this.filterSizeSpecs()

      // 仍未匹配到规格时，使用当前分类下的第一个
      if (!this.currentSpec && this.sizeSpecs.length > 0) {
        this.currentSpec = this.sizeSpecs.find((s: IdPhotoSpec) => s.name === this.specName) || this.sizeSpecs[0];
        if (this.currentSpec) {
          this.specId = this.currentSpec.id;
          this.specName = this.currentSpec.name;
          this.specSubtitle = `${this.currentSpec.widthMm}x${this.currentSpec.heightMm}mm · ${this.currentSpec.widthPx}x${this.currentSpec.heightPx}px`;
        }
      }

      try {
        this.beautyPresets = await presetsPromise
      } catch (_e) {
        console.warn('[IdPhotoEdit] loadBeautyPresets failed')
      }

      try {
        this.clothesList = await clothesPromise
      } catch (_e) {
        console.warn('[IdPhotoEdit] loadClothes failed')
      }

      // 初始计算预览尺寸
      if (this.currentSpec) {
        this.updatePreviewSize(this.currentSpec)
      }
    } catch (err) {
      console.error(`[IdPhotoEdit] loadInitialData failed: ${JSON.stringify(err)}`)
    }
  }

  /** 根据当前尺寸Tab过滤规格 */
  private filterSizeSpecs(): void {
    const category = this.sizeTabCategories[this.currentSizeTab]
    if (category) {
      this.sizeSpecs = this.allSpecs.filter((s: IdPhotoSpec) => s.category === category)
    } else {
      this.sizeSpecs = this.allSpecs
    }
  }

  /** 加载已有证件照（编辑模式） */
  private async loadExistingIdPhoto(idPhotoId: number): Promise<void> {
    try {
      this.isLoading = true
      this.loadingText = '加载中...'
      const idPhoto = await idPhotoService.getIdPhotoDetail(idPhotoId)
      this.currentIdPhoto = idPhoto

      // 对齐安卓 getCachedIdPhotoInternal：优先从本地缓存恢复（含最新 specId 等状态）
      const cached = await this.getCachedIdPhoto(idPhotoId)

      // 恢复规格调整锚点ID（原始图ID），防止链式裁切
      try {
        const savedAnchor = await KVStore.getString(`id_photo_resize_anchor_${idPhoto.id}`, '')
        if (savedAnchor) {
          this.specResizeAnchorId = parseInt(savedAnchor)
        }
      } catch {
        // ignore
      }
      if (this.specResizeAnchorId <= 0) {
        this.specResizeAnchorId = idPhoto.id
      }

      // 恢复规格：本地缓存 > 服务端
      if (cached && cached.specId > 0) {
        this.specId = cached.specId
      } else if (idPhoto.specId > 0) {
        this.specId = idPhoto.specId
      }
      // 恢复背景色：本地缓存 > 服务端
      if (cached && cached.backgroundColor) {
        this.selectedBgColor = cached.backgroundColor
      } else if (idPhoto.backgroundColor) {
        this.selectedBgColor = idPhoto.backgroundColor
      }
      if (idPhoto.title) {
        this.specName = idPhoto.title
      }

      this.updatePreviewFromIdPhoto(idPhoto)
    } catch (err) {
      console.error(`[IdPhotoEdit] loadExistingIdPhoto failed: ${JSON.stringify(err)}`)
      if (err instanceof HttpError && err.code === 404) {
        await documentService.deleteDocument(`id_photo_${idPhotoId}`).catch(() => {})
        ToastUtil.showShort('证件照已失效，已从文档列表隐藏')
        router.back()
        return
      }
      ToastUtil.showShort('加载证件照失败')
    } finally {
      this.isLoading = false
    }
  }

  /** 新建证件照：上传 → 创建 → AI生成（对齐安卓端 generate-ai 流程） */
  private async createNewIdPhoto(): Promise<void> {
    try {
      this.isLoading = true
      this.loadingText = '正在上传图片...'
      this.loadingProgress = 10

      // 1. 创建证件照记录
      this.loadingText = '正在创建证件照...'
      this.loadingProgress = 30
      const idPhoto = await idPhotoService.createIdPhoto(this.imagePath, this.specId, this.specName)
      this.currentIdPhoto = idPhoto
      this.specResizeAnchorId = idPhoto.id
      // 持久化锚点ID，确保退出后再进入仍能基于原始图裁切
      if (idPhoto.id > 0) {
        KVStore.put(`id_photo_resize_anchor_${idPhoto.id}`, idPhoto.id.toString()).catch(() => {})
      }

      // 2. 调用 generate-ai 一次性完成AI生成（含换装、背景色等）
      this.loadingText = '正在AI生成证件照...'
      this.loadingProgress = 50
      const clothesTemplate = this.pendingClothesId > 0 ? this.pendingClothesId.toString() : undefined
      try {
        const processedUrl = await idPhotoService.generateAiPhoto(
          idPhoto.id,
          idPhoto.originalUrl,
          this.specId,
          clothesTemplate,
          this.selectedBgColor,
          this.retouchLevel
        )
        if (processedUrl) {
          idPhoto.processedUrl = processedUrl
          this.currentIdPhoto = idPhoto
        }
        if (this.pendingClothesId > 0) {
          this.selectedClothesId = this.pendingClothesId
        }
      } catch (aiErr) {
        console.warn(`[IdPhotoEdit] generateAiPhoto failed: ${JSON.stringify(aiErr)}`)
        // AI生成失败不阻断流程，继续使用原图（402配额不足也不弹窗，导出时再拦截）
        ToastUtil.showShort('AI生成失败，已使用原图')
      }

      this.loadingProgress = 100
      this.updatePreviewFromIdPhoto(idPhoto)

      // 对齐安卓 persistCurrentIdPhoto：持久化完整 IdPhoto 到本地缓存
      this.persistCurrentIdPhoto(idPhoto)

      // 插入本地文档列表
      try {
        const thumbnailUrl = idPhoto.processedUrl || idPhoto.originalUrl
        await documentService.upsertIdPhotoDocument(idPhoto.id, this.specName || '证件照', thumbnailUrl)
      } catch (docErr) {
        console.warn(`[IdPhotoEdit] upsertIdPhotoDocument failed: ${JSON.stringify(docErr)}`)
      }

      ToastUtil.showShort('证件照制作完成')
    } catch (err) {
      console.error(`[IdPhotoEdit] createNewIdPhoto failed: ${JSON.stringify(err)}`)
      ToastUtil.showShort('证件照制作失败，请重试')
    } finally {
      this.isLoading = false
    }
  }

  /** VIP升级成功后重试AI生成（对齐安卓端 clearAiInvoked + 重试） */
  private async retryAiGenerate(idPhoto: IdPhoto): Promise<void> {
    try {
      this.isLoading = true
      this.loadingText = '正在AI生成证件照...'
      const clothesTemplate = this.selectedClothesId > 0 ? this.selectedClothesId.toString() : undefined
      const processedUrl = await idPhotoService.generateAiPhoto(
        idPhoto.id,
        idPhoto.originalUrl,
        this.specId,
        clothesTemplate,
        this.selectedBgColor,
        this.retouchLevel
      )
      if (processedUrl) {
        idPhoto.processedUrl = processedUrl
        this.currentIdPhoto = idPhoto
        this.persistCurrentIdPhoto(idPhoto)
        this.updatePreviewFromIdPhoto(idPhoto)
        ToastUtil.showShort('AI生成完成')
      }
    } catch (err) {
      console.error(`[IdPhotoEdit] retryAiGenerate failed: ${JSON.stringify(err)}`)
      ToastUtil.showShort('AI生成失败')
    } finally {
      this.isLoading = false
    }
  }

  /**
   * 从 IdPhoto 对象更新预览（对齐安卓端 primePreviewModeByPhotoId + buildPreviewCandidates）
   * - 先检查持久化的 matting 模式：如果之前做过抠图，恢复 MATTING_BASE 模式
   * - MATTING_BASE：显示 mattingUrl + 背景色（后续换色无需重新抠图）
   * - AI_BASE：显示 clothesUrl > processedUrl > originalUrl
   */
  private updatePreviewFromIdPhoto(idPhoto: IdPhoto): void {
    // 先设置公共状态（服务端值作为初始值）
    this.selectedBgColor = idPhoto.backgroundColor || '#FFFFFF'
    this.originalBgColor = this.selectedBgColor
    this.hasUnsavedBgChange = false

    if (idPhoto.beautyParams) {
      this.beautyParams = idPhoto.beautyParams
      this.smoothingValue = idPhoto.beautyParams.smoothing
      this.whiteningValue = idPhoto.beautyParams.whitening
      this.makeupValues[0] = idPhoto.beautyParams.makeup.lipstick
      this.makeupValues[1] = idPhoto.beautyParams.makeup.blush
    }

    // 对齐安卓 primePreviewModeByPhotoId：检查持久化的 matting 模式 + 本地背景色
    this.isPersistedMattingMode(idPhoto.id).then(async (isMatting: boolean) => {
      // 优先使用本地持久化的背景色（服务端可能未同步）
      if (idPhoto.id > 0) {
        try {
          const localBgColor = await KVStore.getString(`${BG_COLOR_KEY_PREFIX}${idPhoto.id}`)
          if (localBgColor) {
            this.selectedBgColor = localBgColor
            this.originalBgColor = localBgColor
          }
        } catch (_e) {
          // 无本地缓存，使用服务端值
        }
      }

      if (isMatting && idPhoto.mattingUrl) {
        // 恢复 MATTING_BASE 模式：使用服务端 mattingUrl + 背景色
        this.isMattingBaseMode = true
        this.localMattingUrl = idPhoto.mattingUrl
        this.resolveAndSetPreviewUrl(idPhoto.mattingUrl)
      } else {
        // AI_BASE 模式：clothesUrl > processedUrl > originalUrl
        this.isMattingBaseMode = false
        this.localMattingUrl = ''
        const rawUrl = idPhoto.clothesUrl || idPhoto.processedUrl || idPhoto.originalUrl
        this.resolveAndSetPreviewUrl(rawUrl)
      }
    }).catch(() => {
      // 读取失败，默认 AI 模式
      this.isMattingBaseMode = false
      this.localMattingUrl = ''
      const rawUrl = idPhoto.clothesUrl || idPhoto.processedUrl || idPhoto.originalUrl
      this.resolveAndSetPreviewUrl(rawUrl)
    })
  }

  /**
   * 对齐安卓 persistCurrentIdPhoto：将完整 IdPhoto 持久化到 KVStore
   * 包含 specId、processedUrl、backgroundColor 等所有字段
   */
  private persistCurrentIdPhoto(idPhoto: IdPhoto): void {
    if (idPhoto.id <= 0) return
    try {
      const json = JSON.stringify(idPhoto)
      KVStore.put(`${ID_PHOTO_CACHE_KEY_PREFIX}${idPhoto.id}`, json).catch((err: Error) => {
        console.warn(`[IdPhotoEdit] persistCurrentIdPhoto failed: ${err.message}`)
      })
    } catch (err) {
      console.warn(`[IdPhotoEdit] persistCurrentIdPhoto serialize failed: ${JSON.stringify(err)}`)
    }
  }

  /**
   * 对齐安卓 getCachedIdPhotoInternal：从 KVStore 读取本地缓存的 IdPhoto
   */
  private async getCachedIdPhoto(idPhotoId: number): Promise<IdPhoto | null> {
    if (idPhotoId <= 0) return null
    try {
      const json = await KVStore.getString(`${ID_PHOTO_CACHE_KEY_PREFIX}${idPhotoId}`, '')
      if (json) {
        return JSON.parse(json) as IdPhoto
      }
    } catch (_e) {
      // ignore
    }
    return null
  }

  /**
   * 对齐安卓 repository.markEditPreviewModeMatting / getEditPreviewMode
   * 持久化 matting 模式到 KVStore，确保 re-entry 时恢复
   */
  private markMattingMode(idPhotoId: number): void {
    if (idPhotoId <= 0) return
    KVStore.put(`${MATTING_MODE_KEY_PREFIX}${idPhotoId}`, 'matting')
      .catch((err: Error) => {
        console.warn(`[IdPhotoEdit] persist matting mode failed: ${err.message}`)
      })
  }

  private async isPersistedMattingMode(idPhotoId: number): Promise<boolean> {
    if (idPhotoId <= 0) return false
    try {
      const mode = await KVStore.getString(`${MATTING_MODE_KEY_PREFIX}${idPhotoId}`)
      return mode === 'matting'
    } catch (_e) {
      return false
    }
  }

  /** 解析 OSS URL 签名并设置预览 */
  private resolveAndSetPreviewUrl(rawUrl: string): void {
    if (!rawUrl) return
    if (ossService.isPrivateOssUrl(rawUrl)) {
      ossService.getAccessibleUrl(rawUrl).then((signedUrl: string) => {
        this.previewUrl = signedUrl
      }).catch(() => {
        this.previewUrl = rawUrl
      })
    } else {
      this.previewUrl = rawUrl
    }
  }

  // ===== 操作方法 =====

  /**
   * 更换背景色（对齐安卓端 applyPreviewBackground + enterMattingModeIfNeeded）
   * 1. 首次切换：调 POST /image/matting 获取透明前景图，进入 MATTING_BASE 模式
   * 2. 后续换色：只改本地 selectedBgColor + backgroundColor，不再调 API（previewUrl 已是透明图）
   */
  private async doChangeBackground(color: string): Promise<void> {
    if (!this.currentIdPhoto) return
    this.selectedBgColor = color
    this.hasUnsavedBgChange = color.toUpperCase() !== this.originalBgColor.toUpperCase()
    // 持久化背景色到本地，确保重新进入时能恢复
    if (this.currentIdPhoto.id > 0) {
      KVStore.put(`${BG_COLOR_KEY_PREFIX}${this.currentIdPhoto.id}`, color).catch(() => {})
    }

    // 已在抠图模式且有本地 matting 结果：只改颜色，不重新抠图
    if (this.isMattingBaseMode && this.localMattingUrl) {
      this.currentIdPhoto.backgroundColor = color
      return
    }

    // 首次切换背景：调通用抠图 API
    try {
      this.isLoading = true
      this.loadingText = '正在抠图...'

      // 抠图源优先级：clothesUrl > processedUrl > originalUrl
      const sourceUrl = this.currentIdPhoto.clothesUrl ||
        this.currentIdPhoto.processedUrl || this.currentIdPhoto.originalUrl
      if (!sourceUrl) {
        ToastUtil.showShort('没有可用的图片')
        return
      }

      const mattingUrl = await idPhotoService.imageMattingByUrl(sourceUrl)
      if (mattingUrl) {
        this.localMattingUrl = mattingUrl
        this.isMattingBaseMode = true
        this.markMattingMode(this.currentIdPhoto!.id)
        this.currentIdPhoto!.mattingUrl = mattingUrl
        // 同步 mattingUrl 到服务端，确保 re-entry 时能返回 mattingUrl
        idPhotoService.syncMatting(this.currentIdPhoto!.id, mattingUrl).catch((syncErr: Error) => {
          console.warn(`[IdPhotoEdit] syncMatting failed: ${syncErr.message}`)
        })
        // 切换预览到透明前景图，背景色由 Stack.backgroundColor 提供
        this.resolveAndSetPreviewUrl(mattingUrl)
        this.currentIdPhoto!.backgroundColor = color
      }
    } catch (err) {
      console.error(`[IdPhotoEdit] imageMattingByUrl failed: ${JSON.stringify(err)}`)
      ToastUtil.showShort('抠图失败，背景色将在导出时应用')
    } finally {
      this.isLoading = false
    }
  }

  /** 应用美颜 */
  private async doApplyBeauty(): Promise<void> {
    if (!this.currentIdPhoto) return
    const params: BeautyParams = {
      smoothing: this.smoothingValue,
      whitening: this.whiteningValue,
      acneRemoval: this.beautyParams.acneRemoval,
      darkCircle: this.beautyParams.darkCircle,
      sharpening: this.beautyParams.sharpening,
      makeup: { 
        type: 'light', 
        lipstick: this.makeupValues[0] || 0, 
        blush: this.makeupValues[1] || 0,
        eyeshadow: this.makeupValues[2] || 0,
        eyebrow: this.makeupValues[3] || 0,
        contour: this.makeupValues[4] || 0,
        lipstickType: this.makeupSelections[0],
        blushType: this.makeupSelections[1],
        eyeshadowType: this.makeupSelections[2],
        eyebrowType: this.makeupSelections[3],
        contourType: this.makeupSelections[4]
      }
    }
    try {
      this.isLoading = true
      this.loadingText = '正在美颜处理...'
      const idPhoto = await idPhotoService.applyBeauty(this.currentIdPhoto.id, params)
      this.currentIdPhoto = idPhoto
      this.beautyParams = params
      this.persistCurrentIdPhoto(idPhoto)
      this.updatePreviewFromIdPhoto(idPhoto)
    } catch (err) {
      console.error(`[IdPhotoEdit] applyBeauty failed: ${JSON.stringify(err)}`)
      ToastUtil.showShort('美颜处理失败')
    } finally {
      this.isLoading = false
    }
  }

  /** 应用美颜预设 */
  private async doApplyPreset(preset: BeautyPreset): Promise<void> {
    if (!this.currentIdPhoto) return
    this.selectedPresetId = preset.id
    this.smoothingValue = preset.params.smoothing
    this.whiteningValue = preset.params.whitening
    this.makeupValues[0] = preset.params.makeup.lipstick
    this.makeupValues[1] = preset.params.makeup.blush
    this.beautyParams = preset.params
    await this.doApplyBeauty()
  }

  /** 切换精修程度 → 重新AI生成 */
  private async doRegenerate(): Promise<void> {
    if (!this.currentIdPhoto) return
    try {
      this.isLoading = true
      this.loadingText = '正在重新AI生成...'
      const clothesTemplate = this.selectedClothesId > 0 ? this.selectedClothesId.toString() : undefined
      const processedUrl = await idPhotoService.generateAiPhoto(
        this.currentIdPhoto.id,
        this.currentIdPhoto.originalUrl,
        this.specId,
        clothesTemplate,
        this.selectedBgColor,
        this.retouchLevel
      )
      if (processedUrl) {
        this.currentIdPhoto.processedUrl = processedUrl
        this.persistCurrentIdPhoto(this.currentIdPhoto)
        this.updatePreviewFromIdPhoto(this.currentIdPhoto)
      }
    } catch (err) {
      console.error(`[IdPhotoEdit] doRegenerate failed: ${JSON.stringify(err)}`)
      ToastUtil.showShort('重新生成失败')
    } finally {
      this.isLoading = false
    }
  }

  /** AI换装 */
  private async doChangeClothes(clothes: IdPhotoClothes): Promise<void> {
    if (!this.currentIdPhoto) return
    this.selectedClothesId = clothes.id
    try {
      this.isLoading = true
      this.loadingText = '正在AI换装...'
      const idPhoto = await idPhotoService.changeClothes(this.currentIdPhoto.id, clothes.id)
      this.currentIdPhoto = idPhoto
      this.persistCurrentIdPhoto(idPhoto)
      this.updatePreviewFromIdPhoto(idPhoto)
    } catch (err) {
      console.error(`[IdPhotoEdit] changeClothes failed: ${JSON.stringify(err)}`)
      ToastUtil.showShort('换装失败')
    } finally {
      this.isLoading = false
    }
  }

  /**
   * 根据规格计算预览尺寸（对齐安卓端 updatePreviewSize）
   * 公式：容器可用区域 × 规格宽高比 × 面积缩放因子
   */
  private updatePreviewSize(spec: IdPhotoSpec): void {
    // 预览容器可用尺寸（vp），预留边距
    const containerW: number = 300
    const containerH: number = 360
    const usableW: number = containerW * 0.85
    const usableH: number = containerH * 0.9

    const specRatio: number = spec.widthMm / spec.heightMm

    // 按比例计算最大尺寸
    let maxW: number
    let maxH: number
    if (usableW / usableH > specRatio) {
      maxH = usableH
      maxW = maxH * specRatio
    } else {
      maxW = usableW
      maxH = maxW / specRatio
    }

    // 按面积比例缩放（小规格显示小一些）
    const maxArea: number = this.allSpecs.length > 0
      ? Math.max(...this.allSpecs.map((s: IdPhotoSpec): number => s.widthMm * s.heightMm))
      : spec.widthMm * spec.heightMm
    const specArea: number = spec.widthMm * spec.heightMm
    const scale: number = Math.max(0.7, Math.min(1.0, Math.sqrt(specArea / maxArea)))

    const targetW: number = maxW * scale
    const targetH: number = maxH * scale

    // 防止超出
    const fitScale: number = Math.min(usableW / targetW, usableH / targetH, 1.0)
    this.previewWidth = Math.max(Math.round(targetW * fitScale), 80)
    this.previewHeight = Math.max(Math.round(targetH * fitScale), 80)
  }

  /**
   * 切换规格 — 实时调用服务端 resize，始终基于 specResizeAnchorId（原始图）裁切，
   * 防止同一张图被多次裁切导致画质下降
   */
  private async doResize(spec: IdPhotoSpec): Promise<void> {
    if (!this.currentIdPhoto) return

    // 规格未变时只同步本地展示态，不再触发接口
    if (this.currentIdPhoto.specId === spec.id) {
      this.applySpecState(spec)
      return
    }

    // 始终基于原始图ID裁切，避免链式裁切
    const baseId = this.specResizeAnchorId > 0 ? this.specResizeAnchorId : this.currentIdPhoto.id
    try {
      this.isLoading = true
      this.loadingText = '正在调整规格...'
      const before = this.currentIdPhoto
      const resized = await idPhotoService.resize(baseId, spec.id)
      // 合并保留原有字段
      if (!resized.originalUrl && before.originalUrl) {
        resized.originalUrl = before.originalUrl
      }
      if (!resized.mattingUrl && before.mattingUrl) {
        resized.mattingUrl = before.mattingUrl
      }
      if (!resized.clothesUrl && before.clothesUrl) {
        resized.clothesUrl = before.clothesUrl
      }
      if (resized.specId <= 0) {
        resized.specId = spec.id
      }
      const appliedSpec = this.findSpecById(resized.specId) || spec
      this.currentIdPhoto = resized
      this.applySpecState(appliedSpec)
      // Keep a stable resize anchor so spec switches always crop from the same base image.
      this.specResizeAnchorId = baseId
      // 对齐安卓 persistCurrentIdPhoto：持久化完整 IdPhoto + 锚点映射
      this.persistCurrentIdPhoto(resized)
      if (resized.id > 0) {
        KVStore.put(`id_photo_resize_anchor_${resized.id}`, baseId.toString()).catch(() => {})
      }
      this.updatePreviewFromIdPhoto(resized)
    } catch (err) {
      console.error(`[IdPhotoEdit] doResize failed: ${JSON.stringify(err)}`)
      if ((err as Record<string, number>)?.code === 402) {
        ToastUtil.showShort('该功能为VIP专享')
      } else {
        ToastUtil.showShort('调整规格失败')
      }
    } finally {
      this.isLoading = false
    }
  }

  private applySpecState(spec: IdPhotoSpec): void {
    this.currentSpec = spec
    this.specId = spec.id
    this.specName = spec.name
    this.specSubtitle = `${spec.widthMm}x${spec.heightMm}mm · ${spec.widthPx}x${spec.heightPx}px`
    this.updatePreviewSize(spec)
  }

  private findSpecById(specId: number): IdPhotoSpec | null {
    if (specId <= 0) {
      return null
    }
    const matched = this.allSpecs.find((item: IdPhotoSpec) => item.id === specId)
    return matched || null
  }

  /**
   * 导出（跳转到导出页）
   * 对齐安卓端 saveAllChangesOnExit → prepareExport 流程：
   * 1. 若有未保存的背景色变更：本地合成前景+背景 → 上传OSS → 同步 processedUrl + backgroundColor
   * 2. 传递完整参数（含 idPhotoJson、isMattingBaseMode、backgroundColor）
   */
  private async navigateToExport(): Promise<void> {
    if (!this.currentIdPhoto) {
      ToastUtil.showShort('请先完成证件照制作')
      return
    }

    const idPhoto = this.currentIdPhoto!

    // 对齐安卓端 saveAllChangesOnExit：背景色变更时，本地合成图片 → 上传 → 同步
    if (this.hasUnsavedBgChange && idPhoto.id > 0) {
      const mattingSource = this.localMattingUrl || idPhoto.mattingUrl
      if (mattingSource && this.isMattingBaseMode) {
        try {
          this.isLoading = true
          this.loadingText = '正在同步背景...'
          const newProcessedUrl = await this.composeForegroundWithBg(mattingSource, this.selectedBgColor)
          if (newProcessedUrl) {
            await idPhotoService.updateProcessedUrl(idPhoto.id, newProcessedUrl, this.selectedBgColor)
            idPhoto.processedUrl = newProcessedUrl
          }
        } catch (err) {
          console.warn(`[IdPhotoEdit] composeForegroundWithBg failed: ${JSON.stringify(err)}`)
        } finally {
          this.isLoading = false
        }
      } else {
        // 非抠图模式：仅同步 backgroundColor（阻塞等待完成）
        const processedUrl = idPhoto.processedUrl
        if (processedUrl) {
          try {
            await idPhotoService.updateProcessedUrl(idPhoto.id, processedUrl, this.selectedBgColor)
          } catch (err) {
            console.warn(`[IdPhotoEdit] updateProcessedUrl failed: ${JSON.stringify(err)}`)
          }
        }
      }
      idPhoto.backgroundColor = this.selectedBgColor
      this.hasUnsavedBgChange = false
    }

    // ---- 对齐安卓 getPreviewUrl 优先级：clothesUrl > processedUrl > mattingUrl > originalUrl ----
    const previewUrl = idPhoto.clothesUrl || idPhoto.processedUrl ||
      idPhoto.mattingUrl || idPhoto.originalUrl || ''

    const backgroundColor = this.selectedBgColor ||
      idPhoto.backgroundColor || '#FFFFFF'

    // mattingUrl：抠图模式下使用本地抠图结果，否则用服务端字段
    const mattingUrl = this.isMattingBaseMode && this.localMattingUrl
      ? this.localMattingUrl : (idPhoto.mattingUrl || '')

    router.pushUrl({
      url: RouterPath.ID_PHOTO_EXPORT,
      params: {
        idPhotoId: idPhoto.id,
        spec: this.currentSpec ? JSON.stringify(this.currentSpec) : '',
        specName: this.specName,
        backgroundColor: backgroundColor,
        previewUrl: previewUrl,
        processedUrl: idPhoto.processedUrl || '',
        clothesUrl: idPhoto.clothesUrl || '',
        mattingUrl: mattingUrl,
        originalUrl: idPhoto.originalUrl || '',
        isMattingBaseMode: this.isMattingBaseMode,
        idPhotoJson: JSON.stringify(idPhoto)
      }
    })
  }

  /**
   * 对齐安卓端 foregroundComposer.compose + uploadAndUpdateProcessedUrl：
   * 下载透明前景图 → 合成背景色 → 保存本地 → 上传OSS → 返回新 processedUrl
   */
  private async composeForegroundWithBg(mattingUrl: string, bgColor: string): Promise<string> {
    // 1. 下载前景图（透明PNG）
    const signedUrl = await ossService.getAccessibleUrl(mattingUrl)
    const httpRequest = http.createHttp()
    let fgBuffer: ArrayBuffer
    try {
      const resp = await httpRequest.request(signedUrl, {
        method: http.RequestMethod.GET,
        expectDataType: http.HttpDataType.ARRAY_BUFFER
      })
      fgBuffer = resp.result as ArrayBuffer
    } finally {
      httpRequest.destroy()
    }

    const fgPixelMap = await ImageUtil.loadFromBuffer(fgBuffer, { maxWidth: 4096, maxHeight: 4096 })
    if (!fgPixelMap) throw new Error('解码前景图失败')
    const fgInfo = await fgPixelMap.getImageInfo()
    const w = fgInfo.size.width
    const h = fgInfo.size.height

    // 2. 读取前景像素
    const fgPixelBuf = new ArrayBuffer(w * h * 4)
    await fgPixelMap.readPixelsToBuffer(fgPixelBuf)
    fgPixelMap.release()
    const srcPixels = new Uint8Array(fgPixelBuf)

    // 3. 创建输出画布，填充背景色（BGRA 字节序）
    const outputBuf = new ArrayBuffer(w * h * 4)
    const dstPixels = new Uint8Array(outputBuf)
    const bgRgb = this.parseColorToRgb(bgColor)
    const bgR = bgRgb[0], bgG = bgRgb[1], bgB = bgRgb[2]

    for (let i = 0; i < srcPixels.length; i += 4) {
      const srcR = srcPixels[i]
      const srcG = srcPixels[i + 1]
      const srcB = srcPixels[i + 2]
      const alpha = srcPixels[i + 3]
      if (alpha === 255) {
        dstPixels[i] = srcB
        dstPixels[i + 1] = srcG
        dstPixels[i + 2] = srcR
        dstPixels[i + 3] = 0xFF
      } else if (alpha > 0) {
        const a = alpha / 255
        dstPixels[i] = Math.round(srcB * a + bgB * (1 - a))
        dstPixels[i + 1] = Math.round(srcG * a + bgG * (1 - a))
        dstPixels[i + 2] = Math.round(srcR * a + bgR * (1 - a))
        dstPixels[i + 3] = 0xFF
      } else {
        dstPixels[i] = bgB
        dstPixels[i + 1] = bgG
        dstPixels[i + 2] = bgR
        dstPixels[i + 3] = 0xFF
      }
    }

    // 4. 创建输出 PixelMap 并保存到本地
    const outputPixelMap = await image.createPixelMap(outputBuf, {
      size: { width: w, height: h },
      pixelFormat: image.PixelMapFormat.BGRA_8888,
      editable: false
    })
    const context = getContext(this) as common.UIAbilityContext
    const filePath = `${context.tempDir}/id_photo_bg_${Date.now()}.jpg`
    await ImageUtil.saveToFile(outputPixelMap, filePath, { quality: 95 })
    outputPixelMap.release()

    // 5. 上传到 OSS
    const newUrl = await ossService.uploadFile(filePath, 'image/jpeg')
    console.info(`[IdPhotoEdit] composeForegroundWithBg: uploaded ${newUrl}`)
    return newUrl
  }

  /** 解析颜色字符串为 [R, G, B] */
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

  /** 切换换装分类Tab */
  private async switchClothesTab(index: number): Promise<void> {
    this.currentClothesTab = index
    try {
      this.clothesList = await idPhotoService.getClothesList(this.clothesTabCategories[index])
    } catch (err) {
      console.error(`[IdPhotoEdit] loadClothes failed: ${JSON.stringify(err)}`)
    }
  }

  build() {
    Stack() {
      Column() {
        // Top Bar
        Row() {
          Image($r('sys.media.ohos_ic_public_arrow_left'))
            .width(24).height(24)
            .fillColor('#000000')
            .onClick(() => this.handleBack())
            .margin({ right: 16 })

          Column() {
            Text(this.specName)
              .fontSize(18)
              .fontWeight(FontWeight.Bold)
              .fontColor('#333333')
            if (this.specSubtitle) {
              Text(this.specSubtitle)
                .fontSize(12)
                .fontColor('#999999')
            }
          }
          .layoutWeight(1)
          .alignItems(HorizontalAlign.Center)

          Text('导出')
            .fontColor('#FFFFFF')
            .fontSize(16)
            .fontWeight(FontWeight.Bold)
            .padding({ left: 16, right: 16, top: 6, bottom: 6 })
            .backgroundColor('#1E90FF')
            .borderRadius(20)
            .onClick(() => this.navigateToExport())
        }
        .width('100%')
        .height(56)
        .backgroundColor('#FFFFFF')
        .padding({ left: 16, right: 16 })
        .shadow({ radius: 2, color: 'rgba(0,0,0,0.05)', offsetY: 2 })

        // Preview Area（Cover 仅做视觉预览，实际裁切在导出时由服务端一次性完成）
        Stack() {
          Stack({ alignContent: Alignment.Bottom }) {
            if (this.previewUrl) {
              Image(this.previewUrl)
                .width('100%')
                .height('100%')
                .objectFit(ImageFit.Cover)
            } else {
              Rect({ width: '100%', height: '100%' })
                .fill('#E5E5E5')
            }
          }
          .backgroundColor(this.selectedBgColor)
          .borderRadius(12)
          .clip(true)
          .width(this.previewWidth)
          .height(this.previewHeight)
          .animation({ duration: 200, curve: Curve.EaseInOut })
        }
        .layoutWeight(1)
        .width('100%')
        .backgroundColor('#F5F6F8')
        .alignContent(Alignment.Center)
        // Add padding so the card never touches the edges on small screens
        .padding({ top: 24, bottom: 24, left: 32, right: 32 })

        // Bottom Panel
        Column() {
          // Tool Content
          Stack() {
            if (this.currentTab === 0) {
              this.buildSizePanel()
            } else if (this.currentTab === 1) {
              this.buildBgPanel()
            } else if (this.currentTab === 2) {
              this.buildBeautyPanel()
            }
          }
          .height(200)
          .width('100%')

          Divider().color('#EEEEEE').strokeWidth(0.5)

          // Bottom Tabs
          Row() {
            this.buildBottomTab(0, '尺寸')
            this.buildBottomTab(1, '背景')
            this.buildBottomTab(2, '美颜')
          }
          .height(44)
          .width('100%')
          .padding({ bottom: this.bottomSafeHeight })
        }
        .backgroundColor('#FFFFFF')
        .borderRadius({ topLeft: 16, topRight: 16 })
        .shadow({ radius: 16, color: 'rgba(0,0,0,0.08)', offsetY: -4 })
      }
      .width('100%')
      .height('100%')
      .backgroundColor('#F5F6F8')

      // Loading Overlay（对齐安卓端：标题 → 预览卡片 → 进度条 → 状态文字）
      if (this.isLoading) {
        Stack() {
          Column() {
            Text(this.loadingText)
              .fontColor('#333333')
              .fontSize(18)
              .fontWeight(FontWeight.Bold)
              .margin({ bottom: 32 })

            // 预览卡片：优先显示已有预览图，其次显示源照片
            Stack() {
              Image(this.previewUrl || this.imagePath)
                .width(180).height(252)
                .objectFit(ImageFit.Cover)
                .borderRadius(4)
            }
            .backgroundColor(this.selectedBgColor)
            .borderRadius(4)
            .shadow({ radius: 8, color: 'rgba(0,0,0,0.15)', offsetY: 4 })

            if (this.loadingProgress > 0) {
              Progress({ value: this.loadingProgress, total: 100, type: ProgressType.Linear })
                .width(240)
                .height(8)
                .margin({ top: 32 })
            } else {
              LoadingProgress().width(48).height(48).margin({ top: 32 })
            }

            Text(this.loadingText)
              .fontColor('#666666')
              .fontSize(14)
              .margin({ top: 16 })
          }
          .width('100%')
          .height('100%')
          .justifyContent(FlexAlign.Center)
          .backgroundColor('rgba(245,246,248,0.95)')
        }
      }
    }
    .padding({ top: this.topSafeHeight })
  }

  @Builder buildBottomTab(index: number, title: string) {
    Column() {
      Text(title)
        .fontSize(14)
        .fontColor(this.currentTab === index ? '#1E90FF' : '#333333')
      Rect()
        .width(24)
        .height(2)
        .fill(this.currentTab === index ? '#1E90FF' : '#FFFFFF')
        .margin({ top: 6 })
    }
    .layoutWeight(1)
    .justifyContent(FlexAlign.Center)
    .onClick(() => this.currentTab = index)
  }

  @Builder buildTopTab(index: number, title: string, currentIndex: number, onClick: (i: number) => void) {
    Column() {
      Text(title)
        .fontSize(14)
        .fontColor(currentIndex === index ? '#1E90FF' : '#666666')
        .fontWeight(currentIndex === index ? FontWeight.Bold : FontWeight.Normal)
        .padding({ left: 12, right: 12, top: 6, bottom: 6 })
      Rect()
        .width(20)
        .height(2)
        .fill(currentIndex === index ? '#1E90FF' : 'transparent')
    }
    .onClick(() => onClick(index))
  }

  // ===== 尺寸面板 =====
  @Builder buildSizePanel() {
    Column() {
      Scroll() {
        Row() {
          ForEach(this.sizeTabs, (tab: string, index: number) => {
            Column() {
              Text(tab)
                .fontSize(14)
                .fontColor(this.currentSizeTab === index ? '#1E90FF' : '#666666')
                .fontWeight(this.currentSizeTab === index ? FontWeight.Bold : FontWeight.Normal)
                .padding({ left: 12, right: 12, top: 6, bottom: 6 })
              Rect()
                .width(20)
                .height(2)
                .fill(this.currentSizeTab === index ? '#1E90FF' : 'transparent')
            }
            .onClick(() => {
              this.currentSizeTab = index
              this.filterSizeSpecs()
            })
          })
          Row() {
            Text('自定义').fontSize(14).fontColor('#666666')
            Image($r('sys.media.ohos_ic_public_arrow_right')).width(14).height(14).fillColor('#666666').margin({ left: 2 })
          }.padding({ left: 12, right: 12, top: 6, bottom: 6 })
        }
      }
      .scrollable(ScrollDirection.Horizontal)
      .scrollBar(BarState.Off)
      .width('100%')
      .padding({ top: 8 })

      // 规格列表
      if (this.sizeSpecs.length > 0) {
        Scroll() {
          Row() {
            ForEach(this.sizeSpecs, (spec: IdPhotoSpec) => {
              Column() {
                Text(spec.name)
                  .fontSize(14)
                  .fontColor(this.currentSpec?.id === spec.id ? '#1E90FF' : '#333333')
                  .fontWeight(FontWeight.Bold)
                  .maxLines(1)
                  .textOverflow({ overflow: TextOverflow.Ellipsis })

                Text(`${spec.widthMm}x${spec.heightMm}mm`)
                  .fontSize(12)
                  .fontColor(this.currentSpec?.id === spec.id ? '#1E90FF' : '#999999')
                  .margin({ top: 4 })
              }
              .constraintSize({ minWidth: 90 })
              .height(64)
              .padding({ left: 16, right: 16 })
              .backgroundColor(this.currentSpec?.id === spec.id ? '#EAF2FF' : '#F5F5F5')
              .borderRadius(8)
              .borderWidth(this.currentSpec?.id === spec.id ? 1 : 0)
              .borderColor('#1E90FF')
              .margin({ right: 8, top: 4, bottom: 4 })
              .justifyContent(FlexAlign.Center)
              .onClick(() => this.doResize(spec))
            })
          }
          .padding({ left: 12, right: 12 })
        }
        .scrollable(ScrollDirection.Horizontal)
        .scrollBar(BarState.Off)
        .width('100%')
        .layoutWeight(1)
      } else {
        Row() {
          Text('暂无该分类的规格').fontSize(13).fontColor('#999999')
        }
        .layoutWeight(1)
        .width('100%')
        .justifyContent(FlexAlign.Center)
      }
    }
    .padding({ left: 16, right: 16 })
  }

  // ===== 背景面板 =====
  @Builder buildBgPanel() {
    Column() {
      Row() {
        Column() {
          Text('常用颜色')
            .fontSize(14)
            .fontColor(this.currentBgTab === 0 ? '#1E90FF' : '#666666')
            .fontWeight(this.currentBgTab === 0 ? FontWeight.Bold : FontWeight.Normal)
            .padding({ left: 12, right: 12, top: 6, bottom: 6 })
          Rect().width(20).height(2).fill(this.currentBgTab === 0 ? '#1E90FF' : 'transparent')
        }.onClick(() => this.currentBgTab = 0)

        Column() {
          Text('自定义颜色')
            .fontSize(14)
            .fontColor(this.currentBgTab === 1 ? '#1E90FF' : '#666666')
            .fontWeight(this.currentBgTab === 1 ? FontWeight.Bold : FontWeight.Normal)
            .padding({ left: 12, right: 12, top: 6, bottom: 6 })
          Rect().width(20).height(2).fill(this.currentBgTab === 1 ? '#1E90FF' : 'transparent')
        }.onClick(() => this.currentBgTab = 1)
      }
      .margin({ bottom: 8 })
      .padding({ top: 8 })

      if (this.currentBgTab === 0) {
        Row() {
          ForEach(this.bgColors, (item: BgColorOption) => {
            Stack() {
              if (this.selectedBgColor === item.color) {
                Image($r('sys.media.ohos_ic_public_ok'))
                  .width(20)
                  .height(20)
                  .fillColor(item.color === '#FFFFFF' ? '#1E90FF' : '#FFFFFF')
              }
            }
            .width(56)
            .height(72)
            .backgroundColor(item.color)
            .margin({ top: 4, bottom: 4, left: 6, right: 6 })
            .borderRadius(4)
            .border({ width: item.color === '#FFFFFF' ? 1 : 0, color: '#E0E0E0' })
            .onClick(() => this.doChangeBackground(item.color))
          })
        }
        .layoutWeight(1)
        .width('100%')
        .justifyContent(FlexAlign.Center)
      } else {
        // 自定义颜色滑块（Hue）
        Row() {
          Slider({ value: 50, min: 0, max: 360 })
            .width('100%')
            .onChange((value: number) => {
              const hue = Math.round(value)
              const color = this.hueToHex(hue)
              this.doChangeBackground(color)
            })
        }
        .layoutWeight(1)
        .padding({ left: 16, right: 16 })
        .alignItems(VerticalAlign.Center)
      }
    }
    .padding({ left: 16, right: 16 })
  }

  /** HSL色相转HEX */
  private hueToHex(hue: number): string {
    const h = hue / 60
    const c = 1
    const x = c * (1 - Math.abs(h % 2 - 1))
    let r = 0
    let g = 0
    let b = 0
    if (h < 1) { r = c; g = x; b = 0 }
    else if (h < 2) { r = x; g = c; b = 0 }
    else if (h < 3) { r = 0; g = c; b = x }
    else if (h < 4) { r = 0; g = x; b = c }
    else if (h < 5) { r = x; g = 0; b = c }
    else { r = c; g = 0; b = x }
    const toHex = (v: number): string => {
      const hex = Math.round(v * 255).toString(16)
      return hex.length === 1 ? `0${hex}` : hex
    }
    return `#${toHex(r)}${toHex(g)}${toHex(b)}`
  }

  // ===== 美颜面板 =====
  @Builder buildBeautyPanel() {
    Column() {
      Scroll() {
        Row() {
          Column() {
            Text('一键美化').fontSize(14).fontColor(this.currentBeautyTab === 0 ? '#1E90FF' : '#666666').fontWeight(this.currentBeautyTab === 0 ? FontWeight.Bold : FontWeight.Normal).padding({ left: 12, right: 12, top: 6, bottom: 6 })
            Rect().width(20).height(2).fill(this.currentBeautyTab === 0 ? '#1E90FF' : 'transparent')
          }.onClick(() => this.currentBeautyTab = 0)
          Column() {
            Text('磨皮').fontSize(14).fontColor(this.currentBeautyTab === 1 ? '#1E90FF' : '#666666').fontWeight(this.currentBeautyTab === 1 ? FontWeight.Bold : FontWeight.Normal).padding({ left: 12, right: 12, top: 6, bottom: 6 })
            Rect().width(20).height(2).fill(this.currentBeautyTab === 1 ? '#1E90FF' : 'transparent')
          }.onClick(() => this.currentBeautyTab = 1)
          Column() {
            Text('美白').fontSize(14).fontColor(this.currentBeautyTab === 2 ? '#1E90FF' : '#666666').fontWeight(this.currentBeautyTab === 2 ? FontWeight.Bold : FontWeight.Normal).padding({ left: 12, right: 12, top: 6, bottom: 6 })
            Rect().width(20).height(2).fill(this.currentBeautyTab === 2 ? '#1E90FF' : 'transparent')
          }.onClick(() => this.currentBeautyTab = 2)
          Column() {
            Text('淡妆').fontSize(14).fontColor(this.currentBeautyTab === 3 ? '#1E90FF' : '#666666').fontWeight(this.currentBeautyTab === 3 ? FontWeight.Bold : FontWeight.Normal).padding({ left: 12, right: 12, top: 6, bottom: 6 })
            Rect().width(20).height(2).fill(this.currentBeautyTab === 3 ? '#1E90FF' : 'transparent')
          }.onClick(() => this.currentBeautyTab = 3)
          Column() {
            Text('精修').fontSize(14).fontColor(this.currentBeautyTab === 4 ? '#1E90FF' : '#666666').fontWeight(this.currentBeautyTab === 4 ? FontWeight.Bold : FontWeight.Normal).padding({ left: 12, right: 12, top: 6, bottom: 6 })
            Rect().width(20).height(2).fill(this.currentBeautyTab === 4 ? '#1E90FF' : 'transparent')
          }.onClick(() => this.currentBeautyTab = 4)
        }
      }
      .scrollable(ScrollDirection.Horizontal)
      .scrollBar(BarState.Off)
      .padding({ top: 8 })

      if (this.currentBeautyTab === 0) {
        // 一键美化预设
        Scroll() {
          Row({ space: 10 }) {
            // 原图选项
            Column() {
              Image($r('app.media.original'))
                .width(72).height(96)
                .objectFit(ImageFit.Cover)
                .borderRadius(10)
                .border({
                  width: this.selectedPresetId === -1 ? 2 : 0,
                  color: '#1E90FF'
                })
              Text('原图')
                .fontSize(11)
                .fontColor(this.selectedPresetId === -1 ? '#1E90FF' : '#666666')
                .margin({ top: 4 })
            }
            .onClick(() => {
              this.selectedPresetId = -1
              this.smoothingValue = 0
              this.whiteningValue = 0
              this.makeupValues = [0, 0, 0, 0, 0]
              this.doApplyBeauty()
            })

            ForEach(this.beautyPresets, (preset: BeautyPreset) => {
              Column() {
                if (preset.thumbnailUrl) {
                  Image(preset.thumbnailUrl)
                    .width(72).height(96)
                    .objectFit(ImageFit.Cover)
                    .borderRadius(10)
                    .border({
                      width: this.selectedPresetId === preset.id ? 2 : 0,
                      color: '#1E90FF'
                    })
                } else {
                  Rect({ width: 72, height: 96 })
                    .fill(this.selectedPresetId === preset.id ? '#D0E0FF' : '#EEEEEE')
                    .radius(10)
                }
                Text(preset.name)
                  .fontSize(11)
                  .fontColor(this.selectedPresetId === preset.id ? '#1E90FF' : '#666666')
                  .margin({ top: 4 })
              }
              .onClick(() => this.doApplyPreset(preset))
            })
          }.padding({ top: 8, bottom: 8 })
        }
        .scrollable(ScrollDirection.Horizontal)
        .scrollBar(BarState.Off)
        .width('100%')
      } else if (this.currentBeautyTab === 1) {
        this.buildBeautySlider('磨皮强度', this.smoothingValue, (v: number) => {
          this.smoothingValue = v
        })
      } else if (this.currentBeautyTab === 2) {
        this.buildBeautySlider('美白强度', this.whiteningValue, (v: number) => {
          this.whiteningValue = v
        })
      } else if (this.currentBeautyTab === 3) {
        // 淡妆面板：只包含款式选项和子Tab（移除滑动条）
        Column() {
          Scroll() {
            Row({ space: 16 }) {
              ForEach(this.getMakeupOptions(this.currentMakeupTab), (option: MakeupOption) => {
                Column() {
                  Image(option.icon)
                    .width(64).height(84)
                    .objectFit(ImageFit.Cover)
                    .borderRadius(8)
                    .border({
                      width: this.makeupSelections[this.currentMakeupTab] === option.id ? 2 : 0,
                      color: '#1E90FF'
                    })
                }
                .onClick(() => {
                  this.makeupSelections[this.currentMakeupTab] = option.id
                  // auto apply when clicked
                  this.doApplyBeauty()
                })
              })
            }
          }
          .scrollable(ScrollDirection.Horizontal)
          .scrollBar(BarState.Off)
          .padding({ top: 16, bottom: 16 })

          Scroll() {
            Row() {
              ForEach(this.makeupTabs, (tab: string, index: number) => {
                Column() {
                  Text(tab).fontSize(14).fontColor(this.currentMakeupTab === index ? '#1E90FF' : '#666666').fontWeight(this.currentMakeupTab === index ? FontWeight.Bold : FontWeight.Normal).padding({ left: 12, right: 12, top: 6, bottom: 6 })
                  Rect().width(20).height(2).fill(this.currentMakeupTab === index ? '#1E90FF' : 'transparent')
                }.onClick(() => this.currentMakeupTab = index)
              })
            }
          }
          .scrollable(ScrollDirection.Horizontal)
          .scrollBar(BarState.Off)
          .padding({ top: 4, bottom: 4 })
        }
      } else if (this.currentBeautyTab === 4) {
        // 精修程度面板
        Column() {
          Text('精修程度').fontSize(14).fontWeight(FontWeight.Bold).fontColor('#333333').margin({ bottom: 12 })
          Row({ space: 12 }) {
            ForEach(['light', 'medium', 'heavy'], (level: string) => {
              Column() {
                Text(level === 'light' ? '轻度' : level === 'medium' ? '中度' : '重度')
                  .fontSize(14)
                  .fontColor(this.retouchLevel === level ? '#FFFFFF' : '#666666')
                  .backgroundColor(this.retouchLevel === level ? '#5B8DEF' : '#F0F0F0')
                  .borderRadius(16)
                  .padding({ left: 20, right: 20, top: 8, bottom: 8 })
              }
              .onClick(() => {
                this.retouchLevel = level
                this.doRegenerate()
              })
            })
          }.justifyContent(FlexAlign.Center).width('100%')
          Text('切换精修程度将重新AI生成').fontSize(11).fontColor('#999999').margin({ top: 8 })
        }
        .padding(12)
        .margin({ top: 12 })
        .backgroundColor('#F5F6F8')
        .borderRadius(8)
      }
    }
    .padding({ left: 16, right: 16 })
  }

  @Builder buildBeautySlider(title: string, value: number, onChange: (v: number) => void) {
    Column() {
      Row() {
        Text(title).fontSize(14).fontWeight(FontWeight.Bold).fontColor('#333333').layoutWeight(1)
        Text(`${Math.round(value)}`).fontSize(14).fontWeight(FontWeight.Bold).fontColor('#5B8DEF')
      }.width('100%').margin({ bottom: 8 })

      Slider({ value: value, min: 0, max: 100 })
        .blockColor('#FFFFFF')
        .trackColor('#E0E0E0')
        .selectedColor('#5B8DEF')
        .width('100%')
        .onChange((v: number) => onChange(v))

      Button('应用')
        .width(100)
        .height(32)
        .fontSize(13)
        .backgroundColor('#5B8DEF')
        .fontColor('#FFFFFF')
        .borderRadius(16)
        .margin({ top: 4 })
        .onClick(() => this.doApplyBeauty())
    }
    .padding(12)
    .margin({ top: 12 })
    .backgroundColor('#F5F6F8')
    .borderRadius(8)
  }

  // ===== 换装面板 =====
  @Builder buildClothesPanel() {
    Column() {
      Row() {
        ForEach(this.clothesTabs, (tab: string, index: number) => {
          Text(tab)
            .fontColor(this.currentClothesTab === index ? '#FFFFFF' : '#666666')
            .backgroundColor(this.currentClothesTab === index ? '#333333' : '#F5F5F5')
            .borderRadius(15)
            .padding({ left: 12, right: 12, top: 4, bottom: 4 })
            .margin({ right: 8 })
            .onClick(() => this.switchClothesTab(index))
        })
      }.width('100%').margin({ bottom: 12 })

      if (this.clothesList.length > 0) {
        Scroll() {
          Row({ space: 10 }) {
            ForEach(this.clothesList, (clothes: IdPhotoClothes) => {
              Column() {
                if (clothes.thumbnailUrl) {
                  Image(clothes.thumbnailUrl)
                    .width(72).height(96)
                    .objectFit(ImageFit.Cover)
                    .borderRadius(10)
                    .border({
                      width: this.selectedClothesId === clothes.id ? 2 : 0,
                      color: '#1E90FF'
                    })
                } else {
                  Rect({ width: 72, height: 96 })
                    .fill(this.selectedClothesId === clothes.id ? '#D0E0FF' : '#EEEEEE')
                    .radius(10)
                }
                Text(clothes.name)
                  .fontSize(11)
                  .fontColor(this.selectedClothesId === clothes.id ? '#1E90FF' : '#666666')
                  .margin({ top: 4 })
                  .maxLines(1)
                  .textOverflow({ overflow: TextOverflow.Ellipsis })
              }
              .width(80)
              .onClick(() => this.doChangeClothes(clothes))
            })
          }.padding({ top: 4, bottom: 8 })
        }
        .scrollable(ScrollDirection.Horizontal)
        .scrollBar(BarState.Off)
        .width('100%')
        .layoutWeight(1)
      } else {
        Row() {
          Text('暂无该分类的服装模板').fontSize(13).fontColor('#999999')
        }
        .layoutWeight(1)
        .width('100%')
        .justifyContent(FlexAlign.Center)
      }
    }
    .padding({ left: 16, right: 16, top: 12 })
  }
}
