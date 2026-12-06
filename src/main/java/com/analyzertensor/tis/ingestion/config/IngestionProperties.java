package com.analyzertensor.tis.ingestion.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configurable constraints for tender document ingestion.
 */
@ConfigurationProperties(prefix = "tis.ingestion")
public class IngestionProperties {

    private long maxFileSizeBytes = 26_214_400L;
    private int maxFilesPerRequest = 30;

    public long getMaxFileSizeBytes() {
        return maxFileSizeBytes;
    }

    public void setMaxFileSizeBytes(long maxFileSizeBytes) {
        this.maxFileSizeBytes = maxFileSizeBytes;
    }

    public int getMaxFilesPerRequest() {
        return maxFilesPerRequest;
    }

    public void setMaxFilesPerRequest(int maxFilesPerRequest) {
        this.maxFilesPerRequest = maxFilesPerRequest;
    }
}
