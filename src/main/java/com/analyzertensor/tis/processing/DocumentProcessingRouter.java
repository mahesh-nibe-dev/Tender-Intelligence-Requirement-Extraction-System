package com.analyzertensor.tis.processing;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Routes documents to the matching format-specific {@link DocumentProcessor}.
 */
@Component
public class DocumentProcessingRouter {

    private final List<DocumentProcessor> processors;

    public DocumentProcessingRouter(List<DocumentProcessor> processors) {
        this.processors = processors;
    }

    public Optional<DocumentProcessor> findProcessor(String fileExtension) {
        if (fileExtension == null || fileExtension.isBlank()) {
            return Optional.empty();
        }
        return processors.stream()
                .filter(p -> p.supports(fileExtension))
                .findFirst();
    }
}
