/**
 * 权限管理器
 * 统一封装权限申请、检查、弹窗处理
 */
import { abilityAccessCtrl, bundleManager, Permissions } from '@kit.AbilityKit'
import { common } from '@kit.AbilityKit'

/**
 * 权限常量定义
 */
export class PermissionConst {
  /** 相机权限 */
  static readonly CAMERA: Permissions = 'ohos.permission.CAMERA'
  /** 麦克风权限 */
  static readonly MICROPHONE: Permissions = 'ohos.permission.MICROPHONE'
  /** 读取媒体图片 */
  static readonly READ_MEDIA_IMAGE: Permissions = 'ohos.permission.READ_IMAGEVIDEO'
  /** 写入媒体图片 */
  static readonly WRITE_MEDIA_IMAGE: Permissions = 'ohos.permission.WRITE_IMAGEVIDEO'
  /** 网络权限 */
  static readonly INTERNET: Permissions = 'ohos.permission.INTERNET'
}

/**
 * 权限检查结果
 */
export interface PermissionResult {
  /** 是否全部授权 */
  allGranted: boolean
  /** 已授权的权限 */
  granted: Permissions[]
  /** 被拒绝的权限 */
  denied: Permissions[]
}

/**
 * 权限管理器
 */
export class PermissionManager {
  private static atManager: abilityAccessCtrl.AtManager = abilityAccessCtrl.createAtManager()

  /**
   * 检查单个权限是否已授权
   * @param permission 权限名称
   * @returns 是否已授权
   */
  static async checkPermission(permission: Permissions): Promise<boolean> {
    try {
      const bundleInfo = await bundleManager.getBundleInfoForSelf(
        bundleManager.BundleFlag.GET_BUNDLE_INFO_WITH_APPLICATION
      )
      const tokenId = bundleInfo.appInfo.accessTokenId
      const grantStatus = PermissionManager.atManager.checkAccessTokenSync(tokenId, permission)
      return grantStatus === abilityAccessCtrl.GrantStatus.PERMISSION_GRANTED
    } catch (err) {
      console.error(`[Permission] Check permission failed: ${JSON.stringify(err)}`)
      return false
    }
  }

  /**
   * 检查多个权限
   * @param permissions 权限列表
   * @returns 权限检查结果
   */
  static async checkPermissions(permissions: Permissions[]): Promise<PermissionResult> {
    const granted: Permissions[] = []
    const denied: Permissions[] = []

    for (const permission of permissions) {
      const isGranted = await PermissionManager.checkPermission(permission)
      if (isGranted) {
        granted.push(permission)
      } else {
        denied.push(permission)
      }
    }

    return {
      allGranted: denied.length === 0,
      granted,
      denied
    }
  }

  /**
   * 请求单个权限
   * @param context 上下文
   * @param permission 权限名称
   * @returns 是否授权成功
   */
  static async requestPermission(context: common.UIAbilityContext, permission: Permissions): Promise<boolean> {
    try {
      // 先检查是否已授权
      const isGranted = await PermissionManager.checkPermission(permission)
      if (isGranted) {
        return true
      }

      // 请求权限
      const result = await PermissionManager.atManager.requestPermissionsFromUser(context, [permission])
      return result.authResults[0] === abilityAccessCtrl.GrantStatus.PERMISSION_GRANTED
    } catch (err) {
      console.error(`[Permission] Request permission failed: ${JSON.stringify(err)}`)
      return false
    }
  }

  /**
   * 请求多个权限
   * @param context 上下文
   * @param permissions 权限列表
   * @returns 权限请求结果
   */
  static async requestPermissions(
    context: common.UIAbilityContext,
    permissions: Permissions[]
  ): Promise<PermissionResult> {
    try {
      // 先检查哪些权限需要申请
      const checkResult = await PermissionManager.checkPermissions(permissions)
      if (checkResult.allGranted) {
        return checkResult
      }

      // 请求未授权的权限
      const result = await PermissionManager.atManager.requestPermissionsFromUser(context, checkResult.denied)

      const granted: Permissions[] = [...checkResult.granted]
      const denied: Permissions[] = []

      result.permissions.forEach((permission, index) => {
        if (result.authResults[index] === abilityAccessCtrl.GrantStatus.PERMISSION_GRANTED) {
          granted.push(permission as Permissions)
        } else {
          denied.push(permission as Permissions)
        }
      })

      return {
        allGranted: denied.length === 0,
        granted,
        denied
      }
    } catch (err) {
      console.error(`[Permission] Request permissions failed: ${JSON.stringify(err)}`)
      return {
        allGranted: false,
        granted: [],
        denied: permissions
      }
    }
  }

  /**
   * 请求相机权限
   * @param context 上下文
   * @returns 是否授权成功
   */
  static async requestCameraPermission(context: common.UIAbilityContext): Promise<boolean> {
    return PermissionManager.requestPermission(context, PermissionConst.CAMERA)
  }

  /**
   * 请求媒体读写权限
   * @param context 上下文
   * @returns 权限请求结果
   */
  static async requestMediaPermissions(context: common.UIAbilityContext): Promise<PermissionResult> {
    return PermissionManager.requestPermissions(context, [
      PermissionConst.READ_MEDIA_IMAGE,
      PermissionConst.WRITE_MEDIA_IMAGE
    ])
  }

  /**
   * 请求扫描所需的全部权限
   * @param context 上下文
   * @returns 权限请求结果
   */
  static async requestScanPermissions(context: common.UIAbilityContext): Promise<PermissionResult> {
    return PermissionManager.requestPermissions(context, [
      PermissionConst.CAMERA,
      PermissionConst.READ_MEDIA_IMAGE,
      PermissionConst.WRITE_MEDIA_IMAGE
    ])
  }
}
