package com.analyzertensor.tis.processing.ocr;

import java.awt.image.BufferedImage;

/**
 * Abstraction for Optical Character Recognition engines.
 */
public interface OcrEngine {

    boolean isAvailable();

    OcrRecognitionResult recognize(BufferedImage image, OcrContext context);
}
