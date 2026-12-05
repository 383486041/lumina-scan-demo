/**
 * 登录守卫工具函数
 * 复用已有的 LoginSheetController 和 SessionManager
 */
import { router } from '@kit.ArkUI'
import { sessionManager } from '../../services/SessionManager'
import { LoginSheetController } from '../../features/auth/LoginBottomSheet'

/**
 * 登录守卫：已登录直接执行 action，未登录弹出登录弹窗，登录成功后自动执行 action
 */
export async function requireLoginThen(
  action: () => Promise<void> | void,
  loginSheet: LoginSheetController
): Promise<void> {
  const loggedIn = await sessionManager.isLoggedIn()
  if (loggedIn) {
    await action()
  } else {
    loginSheet.show({
      onSuccess: async () => {
        await action()
      }
    })
  }
}

/**
 * 整页登录守卫：未登录弹出登录弹窗，取消登录时回退页面
 * 适用于整个页面都需要登录才能访问的场景
 */
export async function requireLoginOrBack(
  loginSheet: LoginSheetController,
  onLoggedIn: () => Promise<void> | void
): Promise<void> {
  const loggedIn = await sessionManager.isLoggedIn()
  if (loggedIn) {
    await onLoggedIn()
  } else {
    loginSheet.show({
      onSuccess: async () => {
        await onLoggedIn()
      },
      onCancel: () => {
        router.back()
      }
    })
  }
}
