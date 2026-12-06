package com.analyzertensor.tis.ingestion.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Local storage configuration properties.
 */
@ConfigurationProperties(prefix = "tis.storage.local")
public class StorageProperties {

    private String basePath = "./data/uploads";

    public String getBasePath() {
        return basePath;
    }

    public void setBasePath(String basePath) {
        this.basePath = basePath;
    }
}
