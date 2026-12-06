# Task Tracker

## Phase 0 — Repository Bootstrap & Baseline Verification

| ID | Task | Status | Notes |
|---|---|---|---|
| P0-01 | Inspect clean workspace and local toolchain | Done | Clean directory verified; JDK 25 (targeting Java 21), Maven, and Git verified |
| P0-02 | Define project name, package namespace, and structure | Done | `tender-intelligence-system` / `com.analyzertensor.tis` |
| P0-03 | Create core documentation (`README.md`, `PROJECT_REQUIREMENTS.md`, `DEVELOPMENT_RULES.md`, `TASK_TRACKER.md`, `DEVELOPMENT_LOG.md`) | Done | Created in repository root |
| P0-04 | Initialize Git repository and `.gitignore` | Done | `git init -b main` executed; root commit `82ee66b` |
| P0-05 | Create Maven `pom.xml` with Java 21 & Spring Boot 3 | Done | `spring-boot-starter-parent` 3.5.16, `--release 21` |
| P0-06 | Implement application entry point and `/api/v1/health` endpoint | Done | `TenderIntelligenceApplication`, `HealthController`, `HealthResponse`, `application.yml` |
| P0-07 | Add executable JUnit 5 tests (context load + MockMvc health tests) | Done | `TenderIntelligenceApplicationTests`, `HealthControllerTest` |
| P0-08 | Run `mvn clean test` and verify green build | Done | 3 tests run, 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`) |

---

## Phase 1 — Technical Architecture & System Design

| ID | Task | Status | Notes |
|---|---|---|---|
| P1-01 | Inspect current Phase 0 repository and configuration | Done | Verified `pom.xml`, docs, source, and test files |
| P1-02 | Define modular monolithic architecture & processing pipeline | Done | Documented in `ARCHITECTURE.md` |
| P1-03 | Design package structure & acyclic dependency rules | Done | Documented in `MODULE_DESIGN.md` |
| P1-04 | Design PostgreSQL schema, 10 core entities, constraints & indexes | Done | Documented in `DATABASE_DESIGN.md` |
| P1-05 | Define source traceability & amendment/conflict value history model | Done | `SourceReference` + immutable `ExtractedValue` ledger |
| P1-06 | Define REST API contracts & JSON report structure | Done | Documented in `API_CONTRACT.md` |
| P1-07 | Identify justified Phase 2+ libraries & architectural risks | Done | Documented in `ARCHITECTURE.md` |
| P1-08 | Validate architecture against all business & engineering rules | Done | Verified against all 9 validation criteria |

---

## Phase 2 — Multi-Document Upload & Ingestion Module

| ID | Task | Status | Notes |
|---|---|---|---|
| P2-01 | Add PostgreSQL, Spring Data JPA, Validation, Flyway & H2 (test) dependencies | Done | Configured in `pom.xml`; datasource configured via env vars in `application.yml` |
| P2-02 | Create Flyway `V1` migration for `tenders` and `tender_documents` | Done | `V1__create_tender_and_document_tables.sql` with `uq_tender_doc_active_checksum` |
| P2-03 | Implement JPA entities and repositories | Done | `TenderEntity`, `TenderDocumentEntity`, `TenderRepository`, `TenderDocumentRepository` |
| P2-04 | Implement `FileStorageService` abstraction & `LocalFileStorageService` | Done | Path-traversal protection, UUID storage keys, atomic writes, cleanup support |
| P2-05 | Implement `ChecksumService` & `FileValidationService` | Done | SHA-256 checksums; extension, bounded size, MIME consistency & magic-byte/structure checks (`PDF`, `XLSX`, `XLS`, `PNG`, `JPG/JPEG`) |
| P2-06 | Implement `TenderService`, `DocumentPersistenceService` & `DocumentIngestionService` | Done | Isolated `REQUIRES_NEW` per-file persistence, duplicate detection, race cleanup, partial-failure resilience |
| P2-07 | Implement `TenderController`, DTOs & `GlobalExceptionHandler` | Done | `POST/GET /api/v1/tenders`, `POST/GET /api/v1/tenders/{id}/documents` (no internal storage paths exposed) |
| P2-08 | Implement unit, integration, failure-cleanup & concurrency tests and verify `mvn clean test` | Done | 17 tests run, 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`) |

---

## Phase 3 — Document Processing, Normalization & Traceability Pipeline

| ID | Task | Status | Notes |
|---|---|---|---|
| P3-01 | Resolve precedence-rank 1–8 vs 1–9 inconsistency in docs, entity & Flyway `V2` | Done | Nullable `precedence_rank` (`1..8` or `NULL`), legacy `9` -> `NULL` in `V2` |
| P3-02 | Add Apache PDFBox `3.0.8` & Apache POI `5.5.1` (`poi-ooxml`) dependencies | Done | Configured in `pom.xml` |
| P3-03 | Create Flyway `V2` migration for `source_references`, `extracted_contents` & processing status | Done | `V2__add_processing_and_extraction_tables.sql` |
| P3-04 | Implement `OcrEngine`, `TesseractOcrEngine`, `OcrDocumentProcessor` & `ImageDocumentProcessor` | Done | CLI isolation, TSV confidence parsing, graceful unavailability handling |
| P3-05 | Implement `PdfDocumentProcessor`, `PositionalPdfTextExtractor` & `PdfTableDetector` | Done | Page-by-page text/layout/table extraction, selective scanned-page OCR, encrypted/corrupt/empty handling |
| P3-06 | Implement `ExcelDocumentProcessor` for `.xlsx` and `.xls` | Done | Multi-sheet, coordinates, merged cells, formulas/cached values, dates, numeric/text, empty sheets |
| P3-07 | Implement `DocumentNormalizationService`, `DocumentProcessingPersistenceService` & `TenderProcessingOrchestrator` | Done | Atomic claim locking, isolated per-document transactions, REST endpoints for trigger & content inspection |
| P3-08 | Add comprehensive PDF, Excel, OCR & pipeline tests and verify `mvn clean test` | Done | 31 tests run, 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`; committed at `db31ce7`) |

---

## Phase 4 — Pump Requirement Extraction Engine

| ID | Task | Status | Notes |
|---|---|---|---|
| P4-01 | Inspect Phase 0–3 repository, migrations, repositories & integration points | Done | Added tender-wide query on `ExtractedContentRepository` |
| P4-02 | Create Flyway `V3` migration & JPA entities/repositories | Done | `pump_requirements`, `pump_parameters`, `extracted_values`, `validation_warnings` |
| P4-03 | Implement `EquipmentClassifierService` & non-pump / false-positive filtering | Done | Separates pumps from valves, blowers, compressors, cranes, panels, instruments, standalone motors |
| P4-04 | Implement `PumpQuantityExtractionService` & `UnitNormalizationService` | Done | Distinguishes total/working/standby, flags conflicts, preserves raw units, refuses unsafe conversions |
| P4-05 | Implement `ParameterAliasRegistry` & `PumpParameterExtractionService` | Done | Dynamic open-ended parameters across prose, row tables, transposed tables, key-value datasheets & Excel |
| P4-06 | Implement `PumpValidationService`, `PumpExtractionPersistenceService` & `PumpExtractionOrchestrator` | Done | Idempotent transactional replacement, conflict/ambiguity preservation, missing/low-confidence warnings |
| P4-07 | Implement `PumpExtractionController` & `PumpExtractionResponse` DTOs | Done | `POST /api/v1/tenders/{id}/pumps/extract`, `GET /api/v1/tenders/{id}/pumps` |
| P4-08 | Add comprehensive Phase 4 unit & integration tests and verify `mvn clean test` | Done | 42 tests run, 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`) |

---

## Phase 5 — Corrigendum & Precedence Resolution Engine

| ID | Task | Status | Notes |
|---|---|---|---|
| P5-01 | Inspect Phase 0–4 repository, precedence design, `V1–V3` migrations & value ledger | Done | Aligned `ARCHITECTURE.md` ranks `1–8` and reused `extracted_values` / `source_references` |
| P5-02 | Create Flyway `V4` migration & corrigendum/resolution entities & repositories | Done | `corrigenda`, `amendment_items`, `resolution_decisions`, `corrigendum_id` FK on `extracted_values` |
| P5-03 | Implement `PrecedenceRankResolver` & `DocumentClassificationService` | Done | Ranks `1–8` (`CORRIGENDUM`..`STANDARD_CODE`) + `NULL` unranked; false-positive guard on incidental prose; preserves null missing dates/numbers |
| P5-04 | Implement `CorrigendumIdentificationService` & chronological ordering | Done | Identifies corrigenda/amendments/addenda/clarifications/revised docs/withdrawals; emits `MISSING_PUBLICATION_DATE` / `MISSING_REFERENCE_NUMBER` |
| P5-05 | Implement `AmendmentAssociationService` | Done | Matches tags, names, parameters, quantities, clarifications, withdrawals & deadlines; isolates `AMBIGUOUS`, `UNMATCHED`, `CONFLICTING` without guessing |
| P5-06 | Implement `PrecedenceResolutionService` & lifecycle safety | Done | Resolves hierarchical & multi-corrigendum chains, clarifications, withdrawals, equal-precedence conflicts, cycle detection & transition guards |
| P5-07 | Implement `CorrigendumResolutionPersistenceService`, `CorrigendumResolutionOrchestrator` & REST APIs | Done | Per-tender `ReentrantLock`, idempotent transactional updates, `/resolution/resolve`, `/resolution`, `/resolution/conflicts`, `/corrigenda` |
| P5-08 | Add Phase 5 unit & integration tests and verify `mvn clean test` | Done | 55 tests run, 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`) |

---

## Phase 6 — Bid Eligibility & Tender Conditions Extraction Engine

| ID | Task | Status | Notes |
|---|---|---|---|
| P6-01 | Inspect repository, schemas (`V1–V4`), `extracted_values` & Phase 5 resolution | Done | Identified schema gap between `DATABASE_DESIGN.md` draft & compound/document checklist requirements |
| P6-02 | Create Flyway `V5` migration, Phase 6 enums & JPA entities/repositories | Done | `bid_conditions` (compound `parent_condition_id`), `bid_document_requirements`, `BidConditionRepository`, `BidDocumentRequirementRepository` |
| P6-03 | Implement `MonetaryNormalizationService` & `DateNormalizationService` | Done | Indian/international scales, explicit currency preservation (`NULL` when unstated), multi-format dates + explicit timezone preservation |
| P6-04 | Implement `BidConditionClassificationService` | Done | 14 categories, mandatory/conditional/optional/informational levels, applicability roles & false-positive guards |
| P6-05 | Implement technical, financial, submission & document extractors | Done | Preserves AND/OR compound trees, 1 vs 2 each vs 3 combined wording, FY ranges, EMD/fees/deadlines & document checklists |
| P6-06 | Implement validation, Phase 5 precedence integration, persistence & APIs | Done | `BidConditionValidationService`, `BidConditionPersistenceService`, `BidConditionExtractionOrchestrator`, `BidConditionController` |
| P6-07 | Add comprehensive Phase 6 unit & integration tests and verify `mvn clean test` | Done | 66 tests run, 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`) |

---

## Phase 7 — Consolidated Tender Intelligence Report Engine

| ID | Task | Status | Notes |
|---|---|---|---|
| P7-01 | Inspect existing orchestrators, repositories, entities, `V1–V5` schemas & API contracts | Done | Verified read-time report assembly requires zero schema migrations (`V1–V5` sufficient & untouched) |
| P7-02 | Design `ReportStatus`, domain `TenderReport` & `TenderReportResponse` DTO | Done | Separates `reporting` domain records from `api.report` HTTP DTOs (`TenderReportResponse.from(...)`) covering Tender Overview, Document Inventory, Pump Requirements, Grouped Bid Conditions, Corrigendum History, Warnings & Summary |
| P7-03 | Implement strictly read-only `TenderReportAssembler` | Done | Reuses existing domain read models; enforces `EFFECTIVE` vs `SUPERSEDED`/`CONFLICTING`/`WITHDRAWN`/`ORIGINAL` separation & zero mutations |
| P7-04 | Implement `ReportController` (`GET /api/v1/tenders/{tenderId}/report`) | Done | Handles `404`, `COMPLETE`/`PARTIAL`/`PROCESSING`/`FAILED` states, source traceability, and zero entity/storage path leaks |
| P7-05 | Add comprehensive Phase 7 unit & integration tests and verify `mvn clean test` | Done | 71 tests run (`TenderReportAssemblerUnitTest`: 2, `ConsolidatedReportIntegrationTest`: 3), 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`) |
| P7-06 | Update documentation (`API_CONTRACT.md`, `README.md`, `TASK_TRACKER.md`, `DEVELOPMENT_LOG.md`) | Done | Documented report architecture, statuses, value semantics, and limitations |

---

## Phase 8 — Report Export & Download Engine (JSON & PDF)

| ID | Task | Status | Notes |
|---|---|---|---|
| P8-01 | Inspect `TenderReport`, `TenderReportResponse`, `GlobalExceptionHandler`, and dependencies | Done | Zero DB migrations (`V1–V5` untouched) and zero new Maven dependencies (reuses `pdfbox:3.0.8` + Jackson) |
| P8-02 | Design acyclic `com.analyzertensor.tis.export` package & exceptions | Done | Added `ExportFormat`, `ExportMetadata`, `ReportExporter`, `SpillableExportBuffer`, `UnsupportedExportFormatException`, `ReportExportException` |
| P8-03 | Implement `JsonReportExporter` & `PdfReportExporter` / `PdfLayoutWriter` | Done | Canonical snake_case UTF-8 JSON export; Unicode TTF PDFBox renderer with status banner, multi-page tables, row slicing, `AND`/`OR` trees, and page numbers |
| P8-04 | Implement `ReportExportService` & `GET /api/v1/tenders/{tenderId}/report/download` | Done | Safe filenames, `Content-Type`, `Content-Disposition`, `Content-Length`, `404`/`400` mapping, read-only zero-mutation execution |
| P8-05 | Add unit & integration export tests and run `mvn clean test` | Done | 78 tests run (`ReportExportUnitTest`: 4, `ReportExportIntegrationTest`: 3), 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`) |
| P8-06 | Update documentation (`API_CONTRACT.md`, `README.md`, `TASK_TRACKER.md`, `DEVELOPMENT_LOG.md`) | Done | Documented export formats, headers, filename rules, limitations, ADRs, and verified results |

---

## Phase 9 — System-Wide QA, Security Hardening & Production Readiness

| ID | Task | Status | Notes |
|---|---|---|---|
| P9-01 | Full architecture, package cycle, DI, and repository boundary audit | Done | Verified 34 packages with zero cycles, 100% constructor injection, zero repo injection in controllers, zero native concatenated SQL |
| P9-02 | Security & upload input validation hardening (`FileValidationService`, `GlobalExceptionHandler`) | Done | Blocked ISO control chars/CR-LF in filenames, added `.xlsx` ZipSlip & 5,000-entry limit, pre-decode `ImageReader` pixel-bomb cap (`12000px` / `40M px`), mapped `HttpMessageNotReadableException` & missing query params to `400` |
| P9-03 | Persistence, resolution & DTO null-safety fixes (`PrecedenceResolutionService`, `CorrigendumResolutionPersistenceService`, `ResolutionResponse`) | Done | Guarded nullable `sourceReference` chains across Phase 5 & DTO mappers; fixed boxed-unboxing NPE on null `quantityValue` and prevented `NOT_STATED` overwrite to `EXTRACTED` |
| P9-04 | End-to-end QA & hardening test suite (`SystemHardeningQaIntegrationTest`) | Done | Verified full workflow, pump vs motor exclusion, ZipSlip & CR/LF rejection, `400`/`404` contracts, transaction rollback, concurrent resolution serialization, and non-mutation (`80` total tests pass) |
| P9-05 | Documentation & API contract synchronization | Done | Aligned `API_CONTRACT.md` with actual synchronous `/process` & `/documents` behavior, updated `README.md`, `TASK_TRACKER.md`, `DEVELOPMENT_LOG.md` |

---

## Phase 10 — Deployment, Production Configuration & Final Release

| ID | Task | Status | Notes |
|---|---|---|---|
| P10-01 | Inspect entry point, `application.yml`, storage/ingestion/OCR properties & local tooling | Done | Verified `TIS_STORAGE_BASE_PATH`, `TIS_TESSERACT_COMMAND`, `/actuator/health`, `/api/v1/health`; confirmed Docker/psql/Tesseract unavailable locally |
| P10-02 | Create multi-stage `Dockerfile` & `.dockerignore` | Done | Maven/Temurin 21 build stage + `eclipse-temurin:21-jre-jammy` runtime stage, non-root `tis:tis` (`1001`), optional `INSTALL_OCR=true|false`, `MaxRAMPercentage=75.0` |
| P10-03 | Create `docker-compose.yml` & `.env.example` | Done | `postgres:16-alpine` + `app` service with `service_healthy` dependency, named volumes `tis_pgdata` & `tis_uploads`, no hardcoded credentials |
| P10-04 | Create `application-prod.yml` & harden base `application.yml` | Done | Env-required DB creds, `ddl-auto: validate`, `flyway.enabled: true`, `open-in-view: false`, `server.shutdown: graceful`, zero stack-trace/detail leaks |
| P10-05 | Author `DEPLOYMENT.md`, `PHASE_10_FINAL_REPORT.md` & `ProductionConfigurationVerificationTest` | Done | Documented prerequisites, Flyway, OCR, storage, backups, security limits; verified `82` passing tests + `mvn clean package` fat JAR (`81,378,772` bytes) |

---

## Release Summary

- All planned implementation phases (Phases 0–10) are implemented on `main` pending final user review before commit/push and live Docker/PostgreSQL smoke verification in target infrastructure.
