package com.analyzertensor.tis.processing;

import com.analyzertensor.tis.processing.model.DocumentProcessingRequest;
import com.analyzertensor.tis.processing.model.DocumentProcessingResult;

/**
 * Strategy SPI for extracting structured, source-traceable content from a specific document format.
 */
public interface DocumentProcessor {

    boolean supports(String fileExtension);

    DocumentProcessingResult process(DocumentProcessingRequest request);
}
