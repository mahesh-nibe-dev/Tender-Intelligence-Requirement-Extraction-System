package com.analyzertensor.tis.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

/**
 * Verifies Phase 10 production Spring profile, environment variable contracts,
 * Flyway configuration, and Docker/Compose file integrity without requiring live Docker/PostgreSQL.
 */
class ProductionConfigurationVerificationTest {

    @Test
    void productionProfileEnforcesEnvDrivenCredentialsValidateSchemaAndSafeErrors() throws Exception {
        YamlPropertiesFactoryBean prodYaml = new YamlPropertiesFactoryBean();
        prodYaml.setResources(new ClassPathResource("application-prod.yml"));
        Properties prod = prodYaml.getObject();
        assertThat(prod).isNotNull();

        // Environment-driven database settings with zero hardcoded default passwords
        assertThat(prod.getProperty("spring.datasource.url")).isEqualTo("${SPRING_DATASOURCE_URL}");
        assertThat(prod.getProperty("spring.datasource.username")).isEqualTo("${SPRING_DATASOURCE_USERNAME}");
        assertThat(prod.getProperty("spring.datasource.password")).isEqualTo("${SPRING_DATASOURCE_PASSWORD}");
        assertThat(prod.getProperty("spring.datasource.driver-class-name")).isEqualTo("org.postgresql.Driver");
        assertThat(prod.getProperty("spring.datasource.url")).doesNotContainIgnoringCase("h2");

        // Schema validation + Flyway migrations
        assertThat(prod.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(prod.getProperty("spring.jpa.open-in-view")).isEqualTo("false");
        assertThat(prod.getProperty("spring.flyway.enabled")).isEqualTo("true");
        assertThat(prod.getProperty("spring.flyway.locations")).isEqualTo("classpath:db/migration");
        assertThat(prod.getProperty("spring.flyway.baseline-on-migrate")).isEqualTo("false");

        // Graceful shutdown + non-leaking error & actuator settings
        assertThat(prod.getProperty("server.shutdown")).isEqualTo("graceful");
        assertThat(prod.getProperty("server.error.include-stacktrace")).isEqualTo("never");
        assertThat(prod.getProperty("server.error.include-message")).isEqualTo("never");
        assertThat(prod.getProperty("server.error.include-exception")).isEqualTo("false");
        assertThat(prod.getProperty("management.endpoint.health.show-details")).isEqualTo("never");
        assertThat(prod.getProperty("management.endpoints.web.exposure.include")).isEqualTo("health");

        // Base configuration also must not embed default production passwords
        YamlPropertiesFactoryBean baseYaml = new YamlPropertiesFactoryBean();
        baseYaml.setResources(new ClassPathResource("application.yml"));
        Properties base = baseYaml.getObject();
        assertThat(base).isNotNull();
        assertThat(base.getProperty("spring.datasource.password")).isEqualTo("${SPRING_DATASOURCE_PASSWORD:}");
        assertThat(base.getProperty("spring.datasource.username")).isEqualTo("${SPRING_DATASOURCE_USERNAME:}");
        assertThat(base.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
    }

    @Test
    void deploymentArtifactsReferenceRealPropertiesHealthEndpointAndMigrations() throws Exception {
        for (int i = 1; i <= 5; i++) {
            String prefix = "V" + i + "__";
            assertThat(new ClassPathResource("db/migration").exists()).isTrue();
            try (var files = Files.list(Path.of("src/main/resources/db/migration"))) {
                long matchCount = files
                        .filter(p -> p.getFileName().toString().startsWith(prefix))
                        .count();
                assertThat(matchCount).isEqualTo(1L);
            }
        }

        String envExample = Files.readString(Path.of(".env.example"));
        assertThat(envExample).contains("POSTGRES_USER=replace_with_db_user");
        assertThat(envExample).contains("POSTGRES_PASSWORD=replace_with_strong_db_password");
        assertThat(envExample).contains("TIS_STORAGE_BASE_PATH=/var/lib/tis/uploads");
        assertThat(envExample).contains("TIS_TESSERACT_COMMAND=tesseract");

        String dockerfile = Files.readString(Path.of("Dockerfile"));
        assertThat(dockerfile).contains("FROM maven:3.9.9-eclipse-temurin-21 AS build");
        assertThat(dockerfile).contains("FROM eclipse-temurin:21-jre-jammy AS runtime");
        assertThat(dockerfile).contains("USER tis:tis");
        assertThat(dockerfile).contains("http://localhost:8080/actuator/health");
        assertThat(dockerfile).contains("tesseract-ocr");

        String compose = Files.readString(Path.of("docker-compose.yml"));
        assertThat(compose).contains("condition: service_healthy");
        assertThat(compose).contains("jdbc:postgresql://postgres:5432/");
        assertThat(compose).contains("tis_pgdata:/var/lib/postgresql/data");
        assertThat(compose).contains("tis_uploads:/var/lib/tis/uploads");
        assertThat(compose).contains("http://localhost:8080/actuator/health");
        assertThat(compose).doesNotContain("tis_password");
    }
}
