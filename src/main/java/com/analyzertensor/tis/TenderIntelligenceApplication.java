package com.analyzertensor.tis;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Main entry point for the Tender Intelligence System application.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class TenderIntelligenceApplication {

    public static void main(String[] args) {
        SpringApplication.run(TenderIntelligenceApplication.class, args);
    }
}
