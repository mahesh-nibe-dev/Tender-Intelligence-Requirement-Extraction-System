package com.analyzertensor.tis.common.enums;

/**
 * Extraction engine/technique used to produce a normalized content segment.
 */
public enum ExtractionMethod {
    PDFBOX_TEXT,
    PDFBOX_TABLE,
    POI_EXCEL,
    IMAGE_OCR,
    PDF_PAGE_OCR,
    NONE
}
