export interface NativeDetectPoint {
  x: number
  y: number
}

export interface NativeDetectQuad {
  leftTop: NativeDetectPoint
  rightTop: NativeDetectPoint
  rightBottom: NativeDetectPoint
  leftBottom: NativeDetectPoint
  confidence: number
  sourceWidth: number
  sourceHeight: number
}

declare namespace documentDetect {
  function detectDocument(buffer: ArrayBuffer, width: number, height: number, rotation: number, scene: string): NativeDetectQuad | null
  function warpPerspective(inputPath: string, outputPath: string, quad: NativeDetectQuad, scene: string): boolean
  function isOpenCvEnabled(): boolean
  function probeOpenCv(buffer: ArrayBuffer, width: number, height: number): number
  function getLastDetectDebug(): string
}

export default documentDetect
