# Tender Intelligence System (TIS)

A modular Java 21 / Spring Boot 3 backend application for extracting structured, source-traceable technical and commercial intelligence from multi-document tender packages.

## Business Objective

Sales and proposal engineers receive multi-document tender packs (technical specifications, equipment data sheets, Bills of Quantities, drawings, commercial terms, and corrigenda). Manual extraction is slow and error-prone. TIS automates the extraction and validation of:

1. Pump-wise technical requirements (identification, hydraulic, mechanical, electrical, and special parameters).
2. Equipment quantities and classifications (strictly separating pumps from auxiliary equipment).
3. Technical specifications and operating parameters with original and normalized units.
4. Bid eligibility and qualification conditions.
5. Commercial and contractual conditions.
6. Deadlines, fees, deposits, and submission requirements.
7. Penalties, testing, warranty, Defect Liability Period (DLP), and O&M obligations.
8. Corrigenda, amendments, and conflicting document values resolved by document precedence.
9. Missing, ambiguous, and inconsistent information flagged explicitly without fabrication.

## Technology Stack

| Component | Technology | Status in Phase 0 |
|---|---|---|
| Language | Java 21 (compiled with `--release 21`) | Configured |
| Framework | Spring Boot 3.5.16 | Configured |
| Build Tool | Apache Maven | Configured |
| API Style | REST (JSON over HTTP) | Initial health endpoint active |
| Testing | JUnit 5, Spring Boot Test, MockMvc | Initial tests active |
| Database | PostgreSQL | Planned (persistence phase) |
| Packaging / VCS | Docker, Git & GitHub | Git initialized; Docker planned |

## Planned Repository Structure

```text
tender-intelligence-system/
├── pom.xml
├── .gitignore
├── README.md
├── PROJECT_REQUIREMENTS.md
├── DEVELOPMENT_RULES.md
├── TASK_TRACKER.md
├── DEVELOPMENT_LOG.md
└── src/
    ├── main/
    │   ├── java/com/analyzertensor/tis/
    │   │   ├── TenderIntelligenceApplication.java
    │   │   └── api/
    │   │       └── health/
    │   │           ├── HealthController.java
    │   │           └── HealthResponse.java
    │   └── resources/
    │       └── application.yml
    └── test/
        └── java/com/analyzertensor/tis/
            ├── TenderIntelligenceApplicationTests.java
            └── api/
                └── health/
                    └── HealthControllerTest.java
```

Future phases will introduce dedicated modular packages under `com.analyzertensor.tis` (such as `ingestion`, `processing`, `intelligence`, `extraction`, `validation`, `persistence`, and `reporting`) only as each phase is implemented.

## Prerequisites

- JDK 21+ (verified with Eclipse Temurin JDK 25 targeting Java 21 release bytecode)
- Apache Maven 3.9+
- Git

## Build, Test, and Run

Run the test suite:

```bash
mvn clean test
```

Run the application locally:

```bash
mvn spring-boot:run
```

Verify endpoints once running:

- Application health endpoint: `GET http://localhost:8080/api/v1/health`
- Spring Boot Actuator health: `GET http://localhost:8080/actuator/health`
- Consolidated tender intelligence report: `GET http://localhost:8080/api/v1/tenders/{tenderId}/report`
- Downloadable report exports (JSON / PDF): `GET http://localhost:8080/api/v1/tenders/{tenderId}/report/download?format=pdf` (`?format=json` default)

## Current Project Status

- **Phases 0–9 Implemented & QA-Hardened:** Multi-document ingestion (`PDF`, `XLSX`, `XLS`, `PNG`, `JPG`/`JPEG` with magic-byte, ZipSlip, image-dimension, and control-character checks), PDF/Excel/Image+OCR processing, pump requirement extraction, corrigendum & precedence resolution, bid eligibility & tender condition extraction, consolidated JSON report assembly (`GET /api/v1/tenders/{tenderId}/report`), read-only JSON & PDF report download (`GET /api/v1/tenders/{tenderId}/report/download`), and system-wide QA & security hardening.
- **Supported Export Formats:** UTF-8 JSON (`application/json`) and structured multi-page A4 PDF (`application/pdf`) via `ExportFormat` & `ReportExportService`, using sanitized attachment filenames (`tender-report-<safe-ref-or-id>.<json|pdf>`), zero database mutations, and zero extra dependencies beyond Apache PDFBox `3.0.8` already in `pom.xml`.
- **Test Environment & Known Limitations:** Automated tests (`80` passing under `@ActiveProfiles("test")`) execute against H2 2.3 in PostgreSQL compatibility mode with Flyway `V1–V5`; live PostgreSQL and Docker packaging/authentication remain deployment prerequisites for production rollouts. Word (`.doc`/`.docx`) ingestion is not supported (`UNSUPPORTED`).
- See [TASK_TRACKER.md](TASK_TRACKER.md) for detailed milestone status and [DEVELOPMENT_LOG.md](DEVELOPMENT_LOG.md) for architectural decisions and verification logs.
