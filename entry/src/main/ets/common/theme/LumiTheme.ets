/**
 * LuminaScan 设计令牌（对齐 docs/光影扫描设计稿 v3.0）
 * 所有新页面统一从这里取色 / 圆角 / 字阶，不要再写死颜色。
 */
export class Brand {
  static readonly NAME: string = '光影扫描'
  static readonly NAME_EN: string = 'LuminaScan'
  static readonly SLOGAN: string = 'LuminaScan · 一拍即成高清文档'
  static readonly VERSION: string = 'v3.0.0'
}

export class LumiColor {
  // 主色
  static readonly PRIMARY: string = '#4F46E5'
  static readonly PRIMARY_DEEP: string = '#4338CA'
  static readonly PRIMARY_LIGHT: string = '#6366F1'
  static readonly PRIMARY_SOFT: string = '#EEF2FF'
  static readonly PRIMARY_BORDER: string = '#C7D2FE'
  // 文字
  static readonly INK: string = '#0F172A'
  static readonly INK2: string = '#475569'
  static readonly INK3: string = '#334155'
  static readonly GRAY: string = '#94A3B8'
  static readonly GRAY2: string = '#64748B'
  // 背景 / 线
  static readonly BG: string = '#F6F8FC'
  static readonly BG_DEEP: string = '#F1F5F9'
  static readonly WHITE: string = '#FFFFFF'
  static readonly LINE: string = '#F1F5F9'
  static readonly BORDER: string = '#E2E8F0'
  static readonly PLACEHOLDER: string = '#E2E8F0'
  // 状态 / 功能色
  static readonly GREEN: string = '#22C55E'
  static readonly TEAL: string = '#10B981'
  static readonly RED: string = '#EF4444'
  static readonly RED_SOFT: string = '#FEF2F2'
  static readonly AMBER: string = '#F59E0B'
  static readonly AMBER_SOFT: string = '#FFFBEB'
  static readonly PURPLE: string = '#8B5CF6'
  static readonly PINK: string = '#EC4899'
  static readonly SKY: string = '#0EA5E9'
  // 黑金 Pro
  static readonly DARK_BG: string = '#0A0E1A'
  static readonly GOLD: string = '#FDE68A'
  static readonly GOLD_DEEP: string = '#F59E0B'
  // 相机
  static readonly CAM_BG: string = '#090B10'
  static readonly CAM_STAGE: string = '#141822'
  static readonly DETECT: string = '#22C55E'
}

export class LumiRadius {
  static readonly CARD: number = 16
  static readonly CARD_SM: number = 14
  static readonly BUTTON: number = 14
  static readonly TILE: number = 10
  static readonly INPUT: number = 12
  static readonly PILL: number = 999
}

export class LumiSpace {
  static readonly PAGE: number = 16
  static readonly TABBAR: number = 76
}

export class LumiFont {
  static readonly TITLE: number = 18.5
  static readonly NAV: number = 17
  static readonly SECTION: number = 13.5
  static readonly BODY: number = 13.5
  static readonly SUB: number = 11
  static readonly TINY: number = 10
}

export class LumiShadow {
  static readonly CARD: ShadowOptions = { radius: 14, color: '#0D0F172A', offsetX: 0, offsetY: 4 }
  static readonly CARD_HOVER: ShadowOptions = { radius: 22, color: '#1A0F172A', offsetX: 0, offsetY: 10 }
  static readonly PRIMARY: ShadowOptions = { radius: 20, color: '#474F46E5', offsetX: 0, offsetY: 8 }
  static readonly DARK: ShadowOptions = { radius: 26, color: '#290F172A', offsetX: 0, offsetY: 10 }
}

/** 主按钮渐变 */
export function primaryGradient(): LinearGradientOptions {
  return { angle: 135, colors: [['#6366F1', 0], ['#4338CA', 1]] }
}

/** 通用卡片底色 + 描边，供 Column().backgroundColor(...) 使用 */
export const CARD_BG: string = LumiColor.WHITE
