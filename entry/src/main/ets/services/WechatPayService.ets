/**
 * 微信鸿蒙 OpenSDK 支付封装
 * 统一负责发起支付请求、接收微信回调，并将结果归一化给业务层使用
 */
import { common, Want } from '@kit.AbilityKit'
import {
  BaseResp,
  Command,
  ErrCode,
  Log,
  LogInterface,
  LogLevel,
  PayReq,
  PayResp,
  WXAPIFactory,
  WXApi
} from '@tencent/wechat_open_sdk'

export type WechatPayStatus = 'succeeded' | 'cancelled' | 'failed'

export interface WechatPayRequest {
  appId: string
  partnerId: string
  prepayId: string
  nonceStr: string
  timeStamp: string
  packageValue: string
  sign: string
  signType?: string
  extData?: string
  callbackAbility?: string
}

export interface WechatPayResult {
  status: WechatPayStatus
  errCode: number
  errStr: string
  prepayId: string
  returnKey: string
  extData: string
}

interface PendingWechatPay {
  resolve: (result: WechatPayResult) => void
  timerId: number
}

class WechatSdkLogBridge implements LogInterface {
  print(level: LogLevel, tag: string, message: string): void {
    const line = `[WechatOpenSdk][${tag}] ${message}`
    switch (level) {
      case LogLevel.warn:
        console.warn(line)
        return
      case LogLevel.error:
      case LogLevel.fatal:
        console.error(line)
        return
      case LogLevel.debug:
      case LogLevel.info:
      case LogLevel.verbose:
      default:
        console.info(line)
        return
    }
  }
}

export class WechatPayService {
  private static instance: WechatPayService
  private logInitialized: boolean = false
  private wxApis: Map<string, WXApi> = new Map()
  private currentAppId: string = ''
  private pendingPay?: PendingWechatPay

  private constructor() {}

  static getInstance(): WechatPayService {
    if (!WechatPayService.instance) {
      WechatPayService.instance = new WechatPayService()
    }
    return WechatPayService.instance
  }

  async pay(context: common.UIAbilityContext, request: WechatPayRequest): Promise<WechatPayResult> {
    const invalidReason = this.validateRequest(request)
    if (invalidReason) {
      return this.buildResult('failed', ErrCode.ERR_COMM, invalidReason)
    }

    this.ensureLogImpl()
    this.currentAppId = request.appId

    const wxApi = this.getWxApi(request.appId)
    if (!wxApi.isWXAppInstalled()) {
      return this.buildResult('failed', ErrCode.ERR_COMM, '未检测到微信，请确认已安装微信')
    }

    if (this.pendingPay) {
      return this.buildResult('failed', ErrCode.ERR_COMM, '上一笔微信支付尚未完成')
    }

    const payReq = new PayReq()
    payReq.appId = request.appId
    payReq.partnerId = request.partnerId
    payReq.prepayId = request.prepayId
    payReq.nonceStr = request.nonceStr
    payReq.timeStamp = request.timeStamp
    payReq.packageValue = request.packageValue
    payReq.sign = request.sign
    payReq.signType = request.signType
    payReq.extData = request.extData
    payReq.callbackAbility = request.callbackAbility || 'EntryAbility'

    const resultPromise = new Promise<WechatPayResult>((resolve) => {
      const timerId = setTimeout(() => {
        console.warn('[WechatPayService] pay result timeout')
        this.finishPending(this.buildResult('failed', ErrCode.ERR_COMM, '微信支付结果超时，请稍后查看订单状态'))
      }, 5 * 60 * 1000)
      this.pendingPay = { resolve, timerId }
    })

    try {
      const sent = await wxApi.sendReq(context, payReq)
      if (!sent) {
        const result = this.buildResult('failed', ErrCode.ERR_SENT_FAILED, '微信支付请求发送失败')
        this.finishPending(result)
        return result
      }
      console.info(`[WechatPayService] pay request sent: appId=${request.appId}, prepayId=${request.prepayId}, signType=${request.signType || 'default'}`)
      return await resultPromise
    } catch (err) {
      const message = err instanceof Error ? err.message : JSON.stringify(err)
      console.error(`[WechatPayService] send pay request failed: ${message}`)
      const result = this.buildResult('failed', ErrCode.ERR_COMM, message || '微信支付调用失败')
      this.finishPending(result)
      return result
    }
  }

  handleEntryAbilityWant(want: Want): boolean {
    const appId = this.extractAppId(want) || this.currentAppId
    if (!appId) {
      return false
    }

    try {
      const handled = this.getWxApi(appId).handleWant(want, {
        onReq: (req) => {
          console.info(`[WechatPayService] receive sdk request callback: type=${req.type}`)
        },
        onResp: (resp) => {
          this.handleSdkResponse(resp)
        }
      })
      if (handled) {
        console.info('[WechatPayService] handled wechat callback want')
      }
      return handled
    } catch (err) {
      const message = err instanceof Error ? err.message : JSON.stringify(err)
      console.error(`[WechatPayService] handle want failed: ${message}`)
      return false
    }
  }

  private handleSdkResponse(resp: BaseResp): void {
    if (resp.type !== Command.kCommandPay && resp.type !== Command.kCommandJointPay) {
      console.info(`[WechatPayService] ignore non-pay response, type=${resp.type}`)
      return
    }

    const payResp = resp as PayResp
    const status = this.mapStatus(payResp.errCode)
    const result: WechatPayResult = {
      status: status,
      errCode: payResp.errCode,
      errStr: payResp.errStr || '',
      prepayId: payResp.prepayId || '',
      returnKey: payResp.returnKey || '',
      extData: payResp.extData || ''
    }

    console.info(`[WechatPayService] pay response received: errCode=${result.errCode}, status=${result.status}, errStr=${result.errStr}`)
    this.finishPending(result)
  }

  private finishPending(result: WechatPayResult): void {
    const pending = this.pendingPay
    if (!pending) {
      return
    }
    clearTimeout(pending.timerId)
    this.pendingPay = undefined
    pending.resolve(result)
  }

  private getWxApi(appId: string): WXApi {
    const cacheKey = appId || '__default__'
    const cached = this.wxApis.get(cacheKey)
    if (cached) {
      return cached
    }
    const wxApi = WXAPIFactory.createWXAPI(appId)
    this.wxApis.set(cacheKey, wxApi)
    return wxApi
  }

  private ensureLogImpl(): void {
    if (this.logInitialized) {
      return
    }
    Log.setLogImpl(new WechatSdkLogBridge())
    this.logInitialized = true
  }

  private validateRequest(request: WechatPayRequest): string {
    if (!request.appId) {
      return '缺少 appId'
    }
    if (!request.partnerId) {
      return '缺少 partnerId'
    }
    if (!request.prepayId) {
      return '缺少 prepayId'
    }
    if (!request.nonceStr) {
      return '缺少 nonceStr'
    }
    if (!request.timeStamp) {
      return '缺少 timeStamp'
    }
    if (!request.packageValue) {
      return '缺少 packageValue'
    }
    if (!request.sign) {
      return '缺少 sign'
    }
    return ''
  }

  private extractAppId(want: Want): string {
    const params = want.parameters as Record<string, Object> | undefined
    const appId = params?.['wxopensdk_appid']
    if (typeof appId === 'string' && appId.length > 0) {
      return appId
    }
    return ''
  }

  private mapStatus(errCode: number): WechatPayStatus {
    switch (errCode) {
      case ErrCode.ERR_OK:
        return 'succeeded'
      case ErrCode.ERR_USER_CANCEL:
        return 'cancelled'
      default:
        return 'failed'
    }
  }

  private buildResult(status: WechatPayStatus, errCode: number, errStr: string): WechatPayResult {
    return {
      status: status,
      errCode: errCode,
      errStr: errStr,
      prepayId: '',
      returnKey: '',
      extData: ''
    }
  }
}

export const wechatPayService = WechatPayService.getInstance()
