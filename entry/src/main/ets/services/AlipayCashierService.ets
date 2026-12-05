/**
 * 支付宝鸿蒙收银台 SDK 封装
 * 统一调用官方 @cashier_alipay/cashiersdk，并将 resultStatus 归一化给业务层使用
 */
import { BusinessError } from '@kit.BasicServicesKit'
import { Log, Pay } from '@cashier_alipay/cashiersdk'

export type AlipayPayStatus = 'succeeded' | 'pending' | 'cancelled' | 'failed'

export interface AlipayPayResult {
  status: AlipayPayStatus
  resultStatus: string
  memo: string
  result: string
  raw: Map<string, string>
}

export class AlipayCashierService {
  private static instance: AlipayCashierService
  private logInitialized: boolean = false

  private constructor() {}

  static getInstance(): AlipayCashierService {
    if (!AlipayCashierService.instance) {
      AlipayCashierService.instance = new AlipayCashierService()
    }
    return AlipayCashierService.instance
  }

  async pay(orderString: string, showLoading: boolean = true): Promise<AlipayPayResult> {
    if (!orderString) {
      return {
        status: 'failed',
        resultStatus: 'params_error',
        memo: '订单串为空',
        result: '',
        raw: new Map<string, string>()
      }
    }

    this.ensureLogCallback()

    try {
      const raw = await new Pay().pay(orderString, showLoading)
      const resultStatus = raw.get('resultStatus') || ''
      const memo = raw.get('memo') || ''
      const result = raw.get('result') || ''
      const status = this.mapStatus(resultStatus)

      console.info(`[AlipayCashierService] pay finished: resultStatus=${resultStatus}, status=${status}, memo=${memo}`)

      return {
        status: status,
        resultStatus: resultStatus,
        memo: memo,
        result: result,
        raw: raw
      }
    } catch (err) {
      const error = err as BusinessError
      const errorCode = typeof error?.code === 'number' ? String(error.code) : 'sdk_error'
      const errorMessage = error?.message || (err instanceof Error ? err.message : '支付宝 SDK 调用失败')
      const raw = new Map<string, string>()
      raw.set('errorCode', errorCode)
      raw.set('memo', errorMessage)

      console.error(`[AlipayCashierService] pay failed: code=${errorCode}, message=${errorMessage}`)

      return {
        status: 'failed',
        resultStatus: errorCode,
        memo: errorMessage,
        result: '',
        raw: raw
      }
    }
  }

  private ensureLogCallback(): void {
    if (this.logInitialized) {
      return
    }

    try {
      Log.setupLogCallback((logLine: string) => {
        console.info(`[AlipaySdk] ${logLine}`)
      })
      this.logInitialized = true
    } catch (err) {
      const error = err as BusinessError
      console.warn(`[AlipayCashierService] setup sdk log failed: ${error?.message || JSON.stringify(err)}`)
      this.logInitialized = true
    }
  }

  private mapStatus(resultStatus: string): AlipayPayStatus {
    switch (resultStatus) {
      case '9000':
        return 'succeeded'
      case '8000':
      case '6004':
        return 'pending'
      case '6001':
        return 'cancelled'
      default:
        return 'failed'
    }
  }
}

export const alipayCashierService = AlipayCashierService.getInstance()
