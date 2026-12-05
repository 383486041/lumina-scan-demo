export interface PdfEditDocumentInfo {
  ok: boolean
  pdfiumEnabled: boolean
  pageCount: number
  path: string
  errorCode: string
  message: string
}

export interface PdfNativeTextObject {
  id: string
  pageIndex: number
  text: string
  x: number
  y: number
  width: number
  height: number
  pageWidth: number
  pageHeight: number
  fontSize: number
  confidence: number
  source: string
}

export interface PdfNativePageInfo {
  ok: boolean
  pdfiumEnabled: boolean
  pageIndex: number
  pageWidth: number
  pageHeight: number
  errorCode: string
  message: string
}

export interface PdfEditApplyResult {
  ok: boolean
  pdfiumEnabled: boolean
  outputPath: string
  changedPages: number
  errorCode: string
  message: string
}

declare namespace pdfEdit {
  function isPdfiumEnabled(): boolean
  function getLastError(): string
  function openDocument(path: string): PdfEditDocumentInfo
  function getPageInfo(path: string, pageIndex: number): PdfNativePageInfo
  function getPageTextObjects(path: string, pageIndex: number): PdfNativeTextObject[]
  function hitTestText(path: string, pageIndex: number, x: number, y: number): PdfNativeTextObject | null
  function applyOperations(inputPath: string, outputPath: string, operationsJson: string): PdfEditApplyResult
}

export default pdfEdit
