export class PdfEditSessionPage {
  id: string = ''
  rawImagePath: string = ''
  displayImagePath: string = ''
  rawThumbPath: string = ''
  displayThumbPath: string = ''
  order: number = 0
  cloudId?: number = undefined
  previewVersion?: number = undefined
}

export class PdfEditSessionData {
  documentId: string = ''
  documentTitle: string = ''
  sourcePdfPath: string = ''
  editMode: string = ''
  currentPageIndex: number = 0
  pages: PdfEditSessionPage[] = []
}

export class PdfEditStrokePoint {
  x: number = 0
  y: number = 0
  isBreak: boolean = false
  thickness: number = 4
}

export class PdfEditAnnotationItem {
  id: string = ''
  type: string = ''
  pageIndex: number = 0
  x: number = 0
  y: number = 0
  width: number = 0
  height: number = 0
  normalizedX: number = 0
  normalizedY: number = 0
  normalizedWidth: number = 0
  normalizedHeight: number = 0
  text: string = ''
  sourceText: string = ''
  sourceRegionId: string = ''
  pdfX: number = 0
  pdfY: number = 0
  pdfWidth: number = 0
  pdfHeight: number = 0
  pdfPageWidth: number = 0
  pdfPageHeight: number = 0
  imagePath: string = ''
  color: string = '#111827'
  thickness: number = 4
  rotation: number = 0
  points: PdfEditStrokePoint[] = []
}

export class PdfTextRegionItem {
  id: string = ''
  pageIndex: number = 0
  text: string = ''
  x: number = 0
  y: number = 0
  width: number = 0
  height: number = 0
  confidence: number = 1
  source: string = 'nativePdfText'
  pdfX: number = 0
  pdfY: number = 0
  pdfWidth: number = 0
  pdfHeight: number = 0
  pdfPageWidth: number = 0
  pdfPageHeight: number = 0
  canDirectEdit: boolean = true
}

export class PdfTextRegionPayload {
  pageWidth: number = 0
  pageHeight: number = 0
  regions: PdfTextRegionItem[] = []
}

export class PdfNativeEditOperation {
  type: string = ''
  pageIndex: number = 0
  objectId: string = ''
  text: string = ''
  x: number = 0
  y: number = 0
  width: number = 0
  height: number = 0
  pageWidth: number = 0
  pageHeight: number = 0
  imagePath: string = ''
  rotation: number = 0
}

export class PdfEditCommitData {
  documentId: string = ''
  currentPageIndex: number = 0
  savedAt: number = 0
  exportedPdfPath: string = ''
  pages: PdfEditSessionPage[] = []
  annotations: PdfEditAnnotationItem[] = []
}

export class PdfSignatureCropSourceData {
  mode: string = 'signature'
  imagePath: string = ''
  returnToScanPage: boolean = false
}

export class PdfSignatureScanResultData {
  mode: string = 'signature'
  imagePath: string = ''
}

export const PDF_EDITOR_SESSION_STORAGE_KEY: string = 'pdfEditorSessionData'
export const PDF_EDITOR_COMMIT_STORAGE_KEY: string = 'pdfEditorCommitData'
export const PDF_SIGNATURE_CROP_SOURCE_STORAGE_KEY: string = 'pdfSignatureCropSourceData'
export const PDF_SIGNATURE_SCAN_RESULT_STORAGE_KEY: string = 'pdfSignatureScanResultData'
