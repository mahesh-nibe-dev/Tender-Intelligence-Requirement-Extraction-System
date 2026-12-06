# Development Log

## 2026-12-06 — Phase 0: Repository Bootstrap & Baseline Verification

### Environment Inspection
- **Workspace:** `C:\Users\Mahesh\Desktop\Tender Intelligence System Required\project` confirmed clean/empty (0 pre-existing files).
- **Java:** Eclipse Temurin OpenJDK `25.0.4.1` LTS installed (`JAVA_HOME` configured). Maven compiler configured with `<java.version>21</java.version>` and `<maven.compiler.release>21</maven.compiler.release>` to guarantee strict Java 21 compatibility.
- **Git:** `git version 2.55.0.windows.5` available. Repository initialized on branch `main`.
- **Docker:** `docker` CLI not detected on local PATH; recorded as a known environment limitation for future containerization work.

### Architectural Decisions
- **ADR-001 — Clean Modular Monolith:** Selected Spring Boot `3.5.16` on Java 21 with base package `com.analyzertensor.tis`, avoiding premature empty packages or unnecessary infrastructure.
- **ADR-002 — Minimal Phase 0 Dependencies:** Included only `spring-boot-starter-web` (REST APIs + Jackson), `spring-boot-starter-actuator` (standard `/actuator/health` readiness endpoint), and `spring-boot-starter-test` (JUnit 5 + MockMvc). Deferred PostgreSQL/JPA and document-parsing libraries (PDF/Excel/OCR) to their respective implementation phases so the baseline application starts without requiring a database server.
- **ADR-003 — Health Endpoint Design:** Exposed `GET /api/v1/health` returning a typed Java 21 record (`HealthResponse`) alongside Spring Boot Actuator's `/actuator/health`.
- **ADR-004 — Strict Java 21 Bytecode Target:** Enforced `<maven.compiler.release>21</maven.compiler.release>` in `pom.xml` so builds remain portable across Java 21+ runtimes.

### Verification Results
- **Command:** `mvn clean test` (executed outside sandbox due to local Scoop Maven installation and Maven Central dependency resolution)
- **Result:** `BUILD SUCCESS` (Total time: `25.113 s`)
- **Tests:**
  - `com.analyzertensor.tis.api.health.HealthControllerTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.TenderIntelligenceApplicationTests`: 1 run, 0 failures, 0 errors, 0 skipped
  - **Total:** 3 run, 0 failures, 0 errors, 0 skipped

---

## 2026-12-06 — Phase 1: Technical Architecture & System Design

### Summary
Completed full system architecture, module/package boundaries, PostgreSQL database design, historical value/corrigendum ledger design, end-to-end processing pipeline, and REST API specification without premature implementation or extra Java scaffolding.

### Architectural Decisions
- **ADR-101 — Acyclic Modular Monolith:** Defined strict downward-only package boundaries (`api` -> `orchestration` -> domain modules -> `persistence` / `common`) with `extraction.pump` and `extraction.bid` isolated as independent sibling engines.
- **ADR-102 — Hybrid Per-Page PDF + OCR Processing:** Designed `PdfDocumentProcessor` to evaluate text density per page so digital pages parse directly and scanned/image-only pages route to `OcrDocumentProcessor`.
- **ADR-103 — Immutable `ExtractedValue` Ledger & `SourceReference` Table:** Separated provenance (`source_references`) and value history (`extracted_values`) so original, superseded, corrigendum-revised, and conflicting values remain queryable side by side.
- **ADR-104 — Dynamic `PumpParameter` Key-Value Model:** Modeled pump specifications dynamically by parameter group and canonical key instead of fixed columns, accommodating varied pump categories.
- **ADR-105 — External File Storage over DB BLOBs:** Designed `tender_documents.storage_uri` to reference filesystem/object storage rather than storing multi-megabyte tender binaries inside PostgreSQL rows.
- **ADR-106 — Deferred Dependency & Schema Rollout:** Kept `pom.xml` unchanged in Phase 1; documented Apache PDFBox, Apache POI (`poi-ooxml`), Tesseract OCR CLI adapter, Spring Data JPA, PostgreSQL, Flyway, and Testcontainers for their target implementation phases.

### Artifacts Created / Updated
- Created: `ARCHITECTURE.md`, `MODULE_DESIGN.md`, `DATABASE_DESIGN.md`, `API_CONTRACT.md`
- Updated: `TASK_TRACKER.md`, `DEVELOPMENT_LOG.md`

### Validation Performed
- Verified all 13 functional domains, hybrid PDF/OCR/Excel handling, dynamic pump & bid extraction, corrigendum precedence, missing/conflicting value representation (`NOT_STATED` / `CONFLICTING`), full source traceability, and structured JSON output against `PROJECT_REQUIREMENTS.md` and `DEVELOPMENT_RULES.md`.
- Confirmed zero unnecessary Java classes or dependencies were introduced (`pom.xml` and `src/` untouched).

---

## 2026-12-06 — Phase 2: Multi-Document Upload & Ingestion Module

### Summary
Implemented tender workspace management and multi-document upload/ingestion with PostgreSQL/Flyway schema versioning, server-controlled local filesystem storage, binary signature + MIME consistency validation (`PDF`, `XLSX`, `XLS`, `PNG`, `JPG/JPEG`), SHA-256 deduplication, per-file transaction isolation, and automatic orphan cleanup on storage/database errors.

### Technical Decisions
- **ADR-201 — Active Checksum Uniqueness Constraint (`uq_tender_doc_active_checksum`):** Used a nullable `active_checksum` column (`NULL` for `DUPLICATE_SKIPPED`/`UNSUPPORTED`/`FAILED` audit rows; populated with `sha256_checksum` for `INGESTED`/`PROCESSED` rows) with `UNIQUE (tender_id, active_checksum)`. This enforces database-level duplicate prevention under concurrent uploads in standard SQL compatible with both PostgreSQL and H2 `MODE=PostgreSQL`.
- **ADR-202 — Isolated Per-File Transactions (`REQUIRES_NEW`):** Placed document persistence in `DocumentPersistenceService` with `Propagation.REQUIRES_NEW` and used a conditional `UPDATE` query (`transitionStatusIfExpected`) for transitioning `TenderEntity.status` from `CREATED` to `INGESTED`, preventing single-file failures or concurrent uploads from rolling back sibling files or causing optimistic-lock conflicts.
- **ADR-203 — H2 PostgreSQL-Mode Integration Testing Fallback:** Verified `docker` and `psql` are unavailable in the local environment; added `com.h2database:h2` (`test` scope) running in `MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE` with Flyway enabled and `hibernate.ddl-auto=validate` so migrations and JPA mappings are exercised on every build.
- **ADR-204 — Structural Signature Validation:** Validated `%PDF-` + `%%EOF` for PDFs, OOXML ZIP entries (`[Content_Types].xml` + `xl/`) for `.xlsx`, OLE2 headers (`>= 512` bytes) for `.xls`, and magic bytes + `ImageIO` decoding for `.png`/`.jpg`, rejecting client-MIME mismatches while allowing generic `application/octet-stream`.

### Verification Results
- **Command:** `mvn clean test` (executed with `BypassSandbox: true` due to Scoop Maven installation outside workspace)
- **Result:** `BUILD SUCCESS` (Total time: `22.950 s`, 33 main source files and 8 test files compiled with `--release 21`)
- **Tests:** 17 run, 0 failures, 0 errors, 0 skipped

---

## 2026-12-06 — Phase 3: Document Processing, Normalization & Traceability Pipeline

### Summary
Implemented format-independent document processing for PDF (digital, scanned, mixed, encrypted, corrupt, empty), Excel (`.xlsx`/`.xls` multi-sheet, coordinates, merged cells, formulas/cached values, dates, empty sheets), and standalone images (`.png`/`.jpg`) with an abstract `OcrEngine` / Tesseract CLI adapter, normalized segment representation, Flyway `V2` migration, atomic concurrency-safe processing claim locking, and REST endpoints to trigger processing and inspect extracted segments.

### Technical Decisions
- **ADR-301 — Precedence Rank Alignment (1–8 Nullable):** Resolved the Phase 1/2 discrepancy (`1..8` in `ARCHITECTURE.md` vs `1..9` in `V1`) via Flyway `V2__add_processing_and_extraction_tables.sql`: made `precedence_rank` nullable, migrated any `9` rows to `NULL`, and added `chk_tender_documents_precedence_rank CHECK (precedence_rank IS NULL OR precedence_rank BETWEEN 1 AND 8)` without breaking PostgreSQL or H2 compatibility.
- **ADR-302 — Apache PDFBox 3.0.8 + Coordinate Table Detection:** Standardized on PDFBox 3.0.8 with `RandomAccessReadBuffer` streaming, single-page `PositionalPdfTextExtractor`, `PdfTableDetector` for multi-column tables, and per-page `PDImageXObject` + text-threshold inspection for selective single-page OCR rendering (`PDFRenderer`).
- **ADR-303 — Apache POI 5.5.1 Unified Workbook Processing:** Handled `.xlsx` and `.xls` uniformly via `WorkbookFactory`, evaluating formulas with cached-value fallback and preserving merged region ranges and ISO-8601 dates alongside A1 cell coordinates.
- **ADR-304 — Subprocess Tesseract OCR Isolation:** Implemented `TesseractOcrEngine` over `OcrEngine` using `ProcessBuilder` with TSV output parsing for word confidence (`0.0000..1.0000`), bounded timeouts, and non-fabricating `OCR_UNAVAILABLE` / `OCR_FAILED` outcomes when `tesseract` is missing.
- **ADR-305 — Atomic Processing Claim & Per-Document Transactions:** Added `claimDocumentForProcessing` (`PENDING`/`FAILED` -> `PROCESSING`) and isolated `REQUIRES_NEW` persistence transactions in `DocumentProcessingPersistenceService` to prevent duplicate concurrent processing and isolate document failures.

### Verification Results
- **Command:** `mvn clean test` (executed with `BypassSandbox: true` due to Scoop Maven installation outside workspace)
- **Result:** `BUILD SUCCESS` (Total time: `53.671 s`, 65 main source files and 13 test files compiled with `--release 21`)
- **Tests:**
  - `com.analyzertensor.tis.api.health.HealthControllerTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.tender.TenderIngestionIntegrationTest`: 5 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.ConcurrentUploadIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.FileValidationServiceTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.StorageFailureAndCleanupTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.storage.LocalFileStorageServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.orchestration.ConcurrentAndFailureProcessingTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.orchestration.TenderProcessingPipelineIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.excel.ExcelDocumentProcessorTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.ocr.TesseractAndImageOcrTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.pdf.PdfDocumentProcessorTest`: 4 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.TenderIntelligenceApplicationTests`: 1 run, 0 failures, 0 errors, 0 skipped
  - **Total:** **31 run, 0 failures, 0 errors, 0 skipped**
