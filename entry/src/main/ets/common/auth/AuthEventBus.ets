/**
 * 认证事件总线
 * 用于在 HttpClient token 失效、登出等场景通知 UI 层
 */

export enum AuthEvent {
  TOKEN_EXPIRED = 'token_expired',
  DEVICE_KICKED = 'device_kicked',
  LOGOUT = 'logout'
}

export type AuthEventListener = (event: AuthEvent) => void

class AuthEventBusImpl {
  private listeners: Set<AuthEventListener> = new Set()

  on(listener: AuthEventListener): void {
    this.listeners.add(listener)
  }

  off(listener: AuthEventListener): void {
    this.listeners.delete(listener)
  }

  emit(event: AuthEvent): void {
    this.listeners.forEach((listener) => {
      try {
        listener(event)
      } catch (err) {
        console.error(`[AuthEventBus] listener error: ${JSON.stringify(err)}`)
      }
    })
  }
}

export const authEventBus = new AuthEventBusImpl()
