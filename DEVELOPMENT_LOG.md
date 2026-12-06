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

---

## 2026-12-06 — Phase 2: Multi-Document Upload & Ingestion Module

### Summary
Implemented tender workspace management and multi-document upload/ingestion with PostgreSQL/Flyway schema versioning, server-controlled local filesystem storage, binary signature + MIME consistency validation (`PDF`, `XLSX`, `XLS`, `PNG`, `JPG/JPEG`), SHA-256 deduplication, per-file transaction isolation, and automatic orphan cleanup on storage/database errors.

### Technical Decisions
- **ADR-201 — Active Checksum Uniqueness Constraint (`uq_tender_doc_active_checksum`):** Used a nullable `active_checksum` column with `UNIQUE (tender_id, active_checksum)` for concurrent duplicate prevention across PostgreSQL and H2 `MODE=PostgreSQL`.
- **ADR-202 — Isolated Per-File Transactions (`REQUIRES_NEW`):** Used `DocumentPersistenceService` with `REQUIRES_NEW` and conditional tender status update.
- **ADR-203 — H2 PostgreSQL-Mode Integration Testing Fallback:** Used H2 `MODE=PostgreSQL` with Flyway enabled and `ddl-auto=validate` because Docker/PostgreSQL is unavailable locally.
- **ADR-204 — Structural Signature Validation:** Validated `%PDF-`+`%%EOF`, OOXML ZIP entries, OLE2 headers, and `ImageIO` decoding without trusting client MIME types.

---

## 2026-12-06 — Phase 3: Document Processing, Normalization & Traceability Pipeline

### Summary
Implemented format-independent document processing for PDF, Excel (`.xlsx`/`.xls`), and images (`.png`/`.jpg`) with an abstract `OcrEngine` / Tesseract CLI adapter, normalized segment representation, Flyway `V2` migration, atomic concurrency-safe processing claim locking, and REST endpoints. Committed and pushed at `db31ce7`.

### Verification Results
- **Command:** `mvn clean test` -> `BUILD SUCCESS` (31 tests run, 0 failures, 0 errors, 0 skipped)

---

## 2026-12-06 — Phase 4: Pump Requirement Extraction Engine

### Summary
Implemented the deterministic, evidence-first Pump Requirement Extraction Engine covering equipment classification vs. non-pump/false-positive filtering, multi-layout extraction (prose paragraphs, section headings, key-value datasheets, row-per-pump schedules, transposed multi-pump tables, Excel worksheets), dynamic parameter aliasing and safe unit normalization, total/working/standby quantity interpretation, conflict/ambiguity validation, idempotent PostgreSQL/Flyway `V3` persistence, and REST APIs.

### Technical Decisions
- **ADR-401 — Evidence-First Dynamic Parameter & Value Ledger:** Persisted `pump_requirements`, `pump_parameters`, `extracted_values`, and `validation_warnings` in Flyway `V3__create_pump_extraction_tables.sql`. Every extracted parameter and quantity retains its `raw_value`, `unit_original`, `normalized_value`, `unit_normalized`, `evidence_text`, `interpretation_notes`, and `SourceReferenceEntity` FK.
- **ADR-402 — Non-Pump Separation & False-Positive Guard:** `EquipmentClassifierService` explicitly separates valves, cranes/hoists, blowers, compressors, electrical panels, instruments, and standalone motors, and penalizes incidental facility prose (`pump room`, `pump house`, `pump suction header`) lacking pump duty context.
- **ADR-403 — Layout-Agnostic Table & Section Correlation:** `PumpParameterExtractionService` supports row-per-pump tables, transposed multi-pump column tables, key-value datasheets, and abbreviation-aware prose sentence splitting (`SENTENCE_SPLIT` avoiding breaks on `Nos.`, `Sr.`, etc.) while enriching section-heading-anchored pumps and preserving `AMBIGUOUS_ASSOCIATION` warnings whenever pump ownership is unclear.
- **ADR-404 — Safe Unit Normalization Without Speculative Conversions:** `UnitNormalizationService` normalizes unambiguous hydraulic/mechanical/electrical/thermal units (e.g., `L/s` -> `m3/h`, `HP` -> `kW`, `ft` -> `m`, `kPa` -> `bar`, `°F` -> `°C`) while explicitly refusing unsafe conversions (e.g., pressure `bar` to head `m` without fluid specific gravity) and flagging `UNIT_INCONSISTENCY`.
- **ADR-405 — Idempotent Tender-Scoped Replacement with Per-Tender Lock:** `PumpExtractionOrchestrator` guards extraction per `tenderId` with a `ReentrantLock` and `PumpExtractionPersistenceService` replaces prior pump-domain records inside one `@Transactional` unit without altering ingestion or document-processing records.

### Verification Results
- **Command:** `mvn clean test` (executed with `BypassSandbox: true` due to Scoop Maven installation outside workspace)
- **Result:** `BUILD SUCCESS` (Total time: `25.449 s`, 92 main source files and 18 test files compiled with `--release 21`)
- **Tests:**
  - `com.analyzertensor.tis.api.health.HealthControllerTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.pump.PumpExtractionIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.tender.TenderIngestionIntegrationTest`: 5 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.EquipmentClassifierServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.PumpExtractionEngineTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.ConcurrentUploadIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.FileValidationServiceTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.StorageFailureAndCleanupTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.storage.LocalFileStorageServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.normalization.UnitNormalizationServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.orchestration.ConcurrentAndFailureProcessingTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.orchestration.TenderProcessingPipelineIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.excel.ExcelDocumentProcessorTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.ocr.TesseractAndImageOcrTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.pdf.PdfDocumentProcessorTest`: 4 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.TenderIntelligenceApplicationTests`: 1 run, 0 failures, 0 errors, 0 skipped
  - **Total:** **42 run, 0 failures, 0 errors, 0 skipped**


---

## 2026-12-06 — Phase 5: Corrigendum & Precedence Resolution Engine

### Summary
Implemented deterministic document classification (`1–8` contractual precedence hierarchy), corrigendum/amendment/addendum/clarification/revised-document/withdrawal identification, clause and table amendment association, full historical-evidence-preserving precedence resolution, audit-trail persistence (`corrigenda`, `amendment_items`, `resolution_decisions`), and REST API endpoints via Flyway `V4`.

### Technical Decisions
- **ADR-501 — Non-Destructive Historical Value Preservation:** Existing `extracted_values` rows from Phase 4 are never deleted or overwritten to resolve conflicts. Phase 5 tracks chronological corrigendum updates as linked `extracted_values` rows (`supersedes_value_id`, `corrigendum_id`) and updates `resolution_state` (`EFFECTIVE`, `SUPERSEDED`, `CONFLICTING`, `WITHDRAWN`, `ORIGINAL`) alongside explainable `resolution_decisions` audit rows.
- **ADR-502 — False-Positive & No-Guessing Guardrails:** `DocumentClassificationService` filters incidental phrases such as `document revision history` and `price revision` before identifying corrigenda and leaves `corrigendum_number` / `issue_date` as `NULL` with warnings when absent. `AmendmentAssociationService` marks ambiguous multi-pump clauses (`AMBIGUOUS`) and out-of-scope clauses (`UNMATCHED`) without fabricating links.
- **ADR-503 — Clarifications, Withdrawals & Cycle Safety:** `CLARIFIES_REQUIREMENT` attaches interpretation context (`CLARIFIED`) without overwriting numeric parameter values. `WITHDRAWS_REQUIREMENT` marks explicit withdrawals (`WITHDRAWN`) while preserving historical evidence, `validateTransition` blocks unsafe `WITHDRAWN -> EFFECTIVE` transitions, and cyclic `supersedes_value_id` chains are flagged with `SUPERSESSION_CYCLE`.
- **ADR-504 — Idempotent Concurrency-Safe Re-Resolution:** `CorrigendumResolutionOrchestrator` serializes resolution per tender using a `ReentrantLock` wrapping `CorrigendumResolutionPersistenceService`. Re-resolution removes only prior Phase 5 generated values (via `amendment_items.generated_value_id`), `corrigenda`, `amendment_items`, `resolution_decisions`, and Phase 5 warnings, preserving baseline Phase 4 extracted evidence without duplication.

### Known Limitations
- Local environment lacks PostgreSQL and Docker CLI; verification ran against H2 2.3 in PostgreSQL compatibility mode (`MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE`) with Flyway `V1`–`V4` and Hibernate `ddl-auto: validate`.
- Bid eligibility / commercial-condition extraction (`bid_conditions`) and final unified report assembly remain scoped to Phase 6.

### Verification Results
- **Command:** `mvn clean test` (executed with `BypassSandbox: true` due to Scoop Maven installation outside workspace)
- **Result:** `BUILD SUCCESS` (Total time: `26.750 s`, 114 main source files and 22 test files compiled with `--release 21`)
- **Tests:**
  - `com.analyzertensor.tis.api.corrigendum.CorrigendumResolutionIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.health.HealthControllerTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.pump.PumpExtractionIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.tender.TenderIngestionIntegrationTest`: 5 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.classification.DocumentClassificationAndCorrigendumTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.corrigendum.AmendmentAssociationServiceTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.corrigendum.PrecedenceResolutionServiceTest`: 5 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.EquipmentClassifierServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.PumpExtractionEngineTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.ConcurrentUploadIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.FileValidationServiceTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.StorageFailureAndCleanupTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.storage.LocalFileStorageServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.normalization.UnitNormalizationServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.orchestration.ConcurrentAndFailureProcessingTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.orchestration.TenderProcessingPipelineIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.excel.ExcelDocumentProcessorTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.ocr.TesseractAndImageOcrTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.pdf.PdfDocumentProcessorTest`: 4 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.TenderIntelligenceApplicationTests`: 1 run, 0 failures, 0 errors, 0 skipped
  - **Total:** **55 run, 0 failures, 0 errors, 0 skipped**


---

## 2026-12-06 — Phase 6: Bid Eligibility & Tender Conditions Extraction Engine

### Summary
Implemented a deterministic, context-aware Bid Eligibility and Tender Conditions Extraction Engine backed by Flyway `V5` (`bid_conditions` with hierarchical `parent_condition_id` AND/OR support, and `bid_document_requirements`), `MonetaryNormalizationService`, `DateNormalizationService`, Phase 5 precedence integration, idempotent transactional persistence, and filtered REST APIs (`/api/v1/tenders/{tenderId}/bid-conditions/...`).

### Technical Decisions
- **ADR-601 — Compound Qualification Tree & Document Requirement Separation (`V5`):** Extended the Phase 1 `bid_conditions` design to support nested `parent_condition_id` (`LogicalOperator` `NONE`/`AND`/`OR`), `RequirementLevel` (`MANDATORY`/`CONDITIONAL`/`OPTIONAL`/`INFORMATIONAL`/`NOT_STATED`), `BidderApplicability`, explicit monetary/currency/duration/count/FY-range/date-type attributes, plus a dedicated `bid_document_requirements` table instead of dumping rules into an unstructured JSON blob.
- **ADR-602 — Honest Currency & Timezone Normalization:** `MonetaryNormalizationService` expands Indian (`Lakh`, `Crore`) and international (`Thousand`, `Million`, `Billion`) scales only when matched and preserves `currency_code = NULL` when currency is unstated. `DateNormalizationService` preserves explicit timezone offsets (`IST` -> `+05:30`, `UTC`/`GMT` -> `Z`) without fabricating omitted timezones.
- **ADR-603 — Context-Aware Classification & False-Positive Filtering:** `BidConditionClassificationService` incorporates active section headings, sentence wording, and negative guards so estimated project costs (`"Estimated cost of the work"`), technical pump parameters, and contract execution periods are not misclassified as bidder turnover, bid conditions, or submission deadlines. Multi-branch `OR`/`AND` clauses preserve per-project (`PER_PROJECT`) vs. combined (`COMBINED_VALUE`) vs. single-project counts.
- **ADR-604 — Reuse of Phase 5 Precedence & Historical Value Preservation:** `BidConditionValidationService` reuses `PrecedenceRankResolver` and Phase 5 `EXTENDS_DEADLINE` amendments to mark amended baseline values `SUPERSEDED` and winning corrigendum/higher-rank values `EFFECTIVE` in `extracted_values` without deleting history.

### Known Limitations
- Local verification executed against H2 2.3 in PostgreSQL compatibility mode (`MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE`) because PostgreSQL and Docker CLI are not installed locally.
- Unifying pump requirements, bid conditions, corrigenda, and warnings into a single consolidated `/report` & `/report/download` JSON export remains scoped to Phase 7.

### Verification Results
- **Command:** `mvn clean test` (executed with `BypassSandbox: true` due to Scoop Maven installation outside workspace)
- **Result:** `BUILD SUCCESS` (Total time: `41.445 s`, 139 main source files and 26 test files compiled with `--release 21`)
- **Tests:**
  - `com.analyzertensor.tis.api.bid.BidConditionExtractionIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.corrigendum.CorrigendumResolutionIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.health.HealthControllerTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.pump.PumpExtractionIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.tender.TenderIngestionIntegrationTest`: 5 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.classification.DocumentClassificationAndCorrigendumTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.corrigendum.AmendmentAssociationServiceTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.corrigendum.PrecedenceResolutionServiceTest`: 5 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.bid.BidConditionClassificationAndQualificationTest`: 4 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.bid.BidSubmissionAndDocumentExtractionTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.EquipmentClassifierServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.PumpExtractionEngineTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.ConcurrentUploadIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.FileValidationServiceTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.StorageFailureAndCleanupTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.storage.LocalFileStorageServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.normalization.MonetaryAndDateNormalizationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.normalization.UnitNormalizationServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.orchestration.ConcurrentAndFailureProcessingTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.orchestration.TenderProcessingPipelineIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.excel.ExcelDocumentProcessorTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.ocr.TesseractAndImageOcrTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.pdf.PdfDocumentProcessorTest`: 4 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.TenderIntelligenceApplicationTests`: 1 run, 0 failures, 0 errors, 0 skipped
  - **Total:** **66 run, 0 failures, 0 errors, 0 skipped**


---

## 2026-12-06 — Phase 7: Consolidated Tender Intelligence Report Engine

### Summary
Implemented a strictly read-only Consolidated Tender Intelligence Report Engine (`TenderReportAssembler`, `TenderReport`, `ReportController`, `TenderReportResponse`, `ReportStatus`) unifying tender overview, document inventory, pump-wise requirements, grouped bid conditions (including compound `AND`/`OR` hierarchies), corrigendum/amendment history, validation warnings, calculated extraction summaries, and full source traceability via `GET /api/v1/tenders/{tenderId}/report`.

### Technical Decisions
- **ADR-701 — Zero-Migration Read-Time Assembly (`V1–V5` Reused):** Chose on-demand `@Transactional(readOnly = true)` assembly over persisted report snapshots (`V6`), eliminating duplicated data while guaranteeing report generation never triggers extraction or mutates `extracted_values` or `resolution_decisions`.
- **ADR-702 — Strict Effective vs. Historical & Withdrawn Separation:** `TenderReportAssembler` only promotes `ResolutionState.EFFECTIVE` records into `effective_value`. `SUPERSEDED` and `ORIGINAL` records remain separated under `historical_values`, `CONFLICTING` records remain explicitly isolated under `conflicting_values`, and `WITHDRAWN` pumps/parameters/bid conditions are excluded from active values (`active = false` / `withdrawn = true`).
- **ADR-703 — Honest Report Readiness States (`ReportStatus`):** Reports `PROCESSING` during active runs, `FAILED` on failed tenders or total document failure, `PARTIAL` when uploaded documents remain pending, partially failed, or unresolved conflicts remain, and `COMPLETE` only when all documents processed cleanly with zero unresolved conflicts.
- **ADR-704 — Acyclic Reporting Domain Model & Audit Hardening:** Separated `TenderReport` domain records in `reporting` from `TenderReportResponse` HTTP DTOs in `api.report` (`TenderReportResponse.from(TenderReport)`), ensuring `reporting` has zero imports from `api.*`. Added parameter-level `primary_source` traceability on every `ReportPumpParameter` and made document summary counting mutually exclusive across ingestion rejections (`UNSUPPORTED`/`FAILED`), skipped duplicates (`DUPLICATE_SKIPPED`), and active/pending documents.

### Known Limitations
- Local verification executed against H2 2.3 in PostgreSQL compatibility mode (`MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE`) because PostgreSQL and Docker CLI are not installed locally.
- `/report/download` attachment export and Docker containerization/production packaging remain scoped to Phase 8.

### Verification Results
- **Command:** `mvn clean test` (executed with `BypassSandbox: true` due to Scoop Maven installation outside workspace)
- **Result:** `BUILD SUCCESS` (Total time: `33.874 s`, 144 main source files and 28 test files compiled with `--release 21`)
- **Tests:**
  - `com.analyzertensor.tis.api.bid.BidConditionExtractionIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.corrigendum.CorrigendumResolutionIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.health.HealthControllerTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.pump.PumpExtractionIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.report.ConsolidatedReportIntegrationTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.tender.TenderIngestionIntegrationTest`: 5 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.classification.DocumentClassificationAndCorrigendumTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.corrigendum.AmendmentAssociationServiceTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.corrigendum.PrecedenceResolutionServiceTest`: 5 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.bid.BidConditionClassificationAndQualificationTest`: 4 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.bid.BidSubmissionAndDocumentExtractionTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.EquipmentClassifierServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.PumpExtractionEngineTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.ConcurrentUploadIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.FileValidationServiceTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.StorageFailureAndCleanupTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.storage.LocalFileStorageServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.normalization.MonetaryAndDateNormalizationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.normalization.UnitNormalizationServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.orchestration.ConcurrentAndFailureProcessingTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.orchestration.TenderProcessingPipelineIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.excel.ExcelDocumentProcessorTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.ocr.TesseractAndImageOcrTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.pdf.PdfDocumentProcessorTest`: 4 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.reporting.TenderReportAssemblerUnitTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.TenderIntelligenceApplicationTests`: 1 run, 0 failures, 0 errors, 0 skipped
  - **Total:** **71 run, 0 failures, 0 errors, 0 skipped**

---

## 2026-12-06 — Phase 8: Report Export & Download Engine (JSON & PDF)

### Summary
Implemented a dedicated read-only report export module (`com.analyzertensor.tis.export`) supporting UTF-8 JSON and structured multi-page A4 PDF downloads at `GET /api/v1/tenders/{tenderId}/report/download?format=json|pdf` while leaving `GET /api/v1/tenders/{tenderId}/report` and schemas `V1–V5` untouched.

### Technical Decisions
- **ADR-801 — Strictly Acyclic Export Package (`api.report -> export -> reporting`):** Separated `ExportFormat`, `ExportMetadata`, `ReportExporter`, `JsonReportExporter`, `PdfLayoutWriter`, `PdfReportExporter`, `SpillableExportBuffer`, and `ReportExportService` cleanly from controllers and JPA repositories, reusing `TenderReportAssembler` without duplicating extraction or precedence resolution.
- **ADR-802 — Embedded Unicode PDFBox Renderer (`pdfbox:3.0.8`):** Reused the existing `org.apache.pdfbox:pdfbox` (`3.0.8`) dependency with its bundled `LiberationSans-Regular.ttf` TrueType font (embedded subset) and glyph-aware sanitization fallback (`₹` → `INR `, etc.) rather than adding external PDF libraries. Built `PdfLayoutWriter` with multi-page wrapped tables, header repetition, oversized-row line slicing, indented recursive `AND`/`OR` bid condition trees, running headers, and two-pass `Page X of Y` footers.
- **ADR-803 — Synchronous Bounded-Memory Buffering & Safe Filename Sanitization:** Used `SpillableExportBuffer` (in-memory up to `512 KB`, spilling to auto-deleted temp files for large exports) and PDFBox `MemoryUsageSetting.setupMixed(8 MB)` rather than async `StreamingResponseBody` dispatch, ensuring atomic failure reporting (`400`/`404`/`500` `ApiErrorResponse`) and deterministic stream/temp-file cleanup. Sanitized attachment filenames from `tender_reference_number` with safe `tenderId` fallback.

### Known Limitations
- Local verification executed against H2 2.3 in PostgreSQL compatibility mode (`MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE`) because PostgreSQL and Docker CLI are not installed locally.
- Fonts without specific rare glyphs (e.g., non-Latin emojis or `₹` when absent from Liberation Sans) gracefully degrade via explicit readable substitutions rather than crashing rendering.

### Verification Results
- **Command:** `mvn clean test` (executed with `BypassSandbox: true` due to Scoop Maven installation outside workspace)
- **Result:** `BUILD SUCCESS` (Total time: `38.839 s`, 154 main source files and 30 test files compiled with `--release 21`)
- **Tests:**
  - `com.analyzertensor.tis.api.bid.BidConditionExtractionIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.corrigendum.CorrigendumResolutionIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.health.HealthControllerTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.pump.PumpExtractionIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.report.ConsolidatedReportIntegrationTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.report.ReportExportIntegrationTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.api.tender.TenderIngestionIntegrationTest`: 5 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.classification.DocumentClassificationAndCorrigendumTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.corrigendum.AmendmentAssociationServiceTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.corrigendum.PrecedenceResolutionServiceTest`: 5 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.export.ReportExportUnitTest`: 4 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.bid.BidConditionClassificationAndQualificationTest`: 4 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.bid.BidSubmissionAndDocumentExtractionTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.EquipmentClassifierServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.PumpExtractionEngineTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.ConcurrentUploadIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.FileValidationServiceTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.service.StorageFailureAndCleanupTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.ingestion.storage.LocalFileStorageServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.normalization.MonetaryAndDateNormalizationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.normalization.UnitNormalizationServiceTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.orchestration.ConcurrentAndFailureProcessingTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.orchestration.TenderProcessingPipelineIntegrationTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.excel.ExcelDocumentProcessorTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.ocr.TesseractAndImageOcrTest`: 3 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.processing.pdf.PdfDocumentProcessorTest`: 4 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.reporting.TenderReportAssemblerUnitTest`: 2 run, 0 failures, 0 errors, 0 skipped
  - `com.analyzertensor.tis.TenderIntelligenceApplicationTests`: 1 run, 0 failures, 0 errors, 0 skipped
  - **Total:** **78 run, 0 failures, 0 errors, 0 skipped**

---

## 2026-12-06 — Phase 9: System-Wide QA, Hardening & Production Readiness

### Summary
Conducted full-repository architecture, security, persistence, extraction, resolution, API contract, and export QA audit across all 34 packages (`154` main files, `31` test files) and Flyway schemas `V1–V5`, fixing critical null-source resolution crashes, upload validation hardening gaps, API error mappings, and API contract drift.

### Technical Decisions & Defects Fixed
- **ADR-901 — Phase 5 Resolution & DTO Null-Source Safety:** Guarded `getSourceReference().getDocument()` dereferences in `CorrigendumResolutionPersistenceService`, `PrecedenceResolutionService`, and `ResolutionResponse` when synthesized `NOT_STATED` values lack a source reference, and eliminated primitive ternary unboxing NPE on null `pump.getQuantityValue()` while preserving `NOT_STATED` quantity status without fabricating `EXTRACTED`.
- **ADR-902 — Defense-in-Depth Upload & Input Validation:** Hardened `FileValidationService` to reject ISO control characters (`< 0x20`, `0x7F`, CR/LF) in filenames (preventing log injection), scan all `.xlsx` ZIP headers cleanly with ZipSlip path rejection (`..`, leading `/` or `\`) and a `5000` entry limit, and validate raster dimensions (`12,000` max edge / `40M` pixels) via `ImageReader` before `BufferedImage` allocation.
- **ADR-903 — Consistent `400 Bad Request` Error Mapping & API Contract Alignment:** Mapped `HttpMessageNotReadableException` (`INVALID_REQUEST_BODY`) and `MissingServletRequestParameterException` (`MISSING_PARAMETER`) in `GlobalExceptionHandler`, and aligned `API_CONTRACT.md` with actual synchronous `POST /tenders/{tenderId}/process` (`200 OK`), `/documents` (`pdf, xlsx, xls, png, jpg, jpeg`), and `/documents/{documentId}/contents` endpoints.

### Security, Deployment Prerequisites & Outstanding Risks
- **Authentication / Authorization:** Endpoints currently ship unauthenticated by design inside the modular monolith; production deployment MUST place the service behind Spring Security (JWT/OAuth2/mTLS) or an authenticated API gateway with rate limiting.
- **Word Documents:** `.doc`/`.docx` files are explicitly rejected as `UNSUPPORTED` (supported formats: `PDF`, `XLSX`, `XLS`, `PNG`, `JPG`/`JPEG`).
- **Database Verification Scope:** Full test suite passed against H2 2.3 in PostgreSQL compatibility mode (`MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE`) with Flyway `V1–V5` and `ddl-auto: validate`; live PostgreSQL validation and Docker packaging remain queued for production deployment.

### Verification Results
- **Command:** `mvn clean test` (executed with `BypassSandbox: true` due to Scoop Maven installation outside workspace)
- **Result:** `BUILD SUCCESS` (Total time: `51.174 s`, 154 main source files and 31 test files compiled with `--release 21`)
- **Tests:** `80 run, 0 failures, 0 errors, 0 skipped` (including 2 new integration QA tests in `com.analyzertensor.tis.qa.SystemHardeningQaIntegrationTest` alongside all 78 Phase 0–8 tests)

---

## 2026-12-06 — Phase 10: Deployment, Production Configuration & Final Release

### Summary
Prepared the Tender Intelligence System for reproducible Docker Compose + PostgreSQL deployment via a multi-stage Java 21 `Dockerfile`, `.dockerignore`, `docker-compose.yml`, `.env.example`, hardened `application-prod.yml`, `DEPLOYMENT.md`, `ProductionConfigurationVerificationTest`, and `PHASE_10_FINAL_REPORT.md`, without altering existing business APIs or Flyway schemas `V1–V5`.

### Technical Decisions
- **ADR-1001 — Fail-Fast Environment-Driven Production Profile (`application-prod.yml`):** Required `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` with zero fallback credentials (and removed `tis_user`/`tis_password` defaults from base `application.yml`), enforced `ddl-auto: validate`, `open-in-view: false`, `flyway.enabled: true`, `baseline-on-migrate: false`, `server.shutdown: graceful`, `server.error.include-stacktrace: never`, and `management.endpoint.health.show-details: never`.
- **ADR-1002 — Multi-Stage Non-Root JRE 21 Container with Optional Tesseract OCR (`INSTALL_OCR`):** Built executable fat JAR using `maven:3.9.9-eclipse-temurin-21` and packaged onto `eclipse-temurin:21-jre-jammy` running as non-root `tis:tis` (`UID 1001`), owning `/var/lib/tis/uploads` (volume `tis_uploads`), installing `tesseract-ocr` + `tesseract-ocr-eng` + `fonts-liberation` + `curl` by default while allowing `--build-arg INSTALL_OCR=false`.
- **ADR-1003 — Compose Orchestration & Property Mapping Alignment:** Aligned Compose env vars strictly with actual properties in `application.yml` (`TIS_STORAGE_BASE_PATH`, `TIS_TESSERACT_COMMAND`, `TIS_OCR_LANGUAGE`, etc.), persisted DB data on named volume `tis_pgdata`, isolated PostgreSQL internally (`5432` not published externally), and wired `/actuator/health` and `pg_isready` health checks.

### Known Limitations & Prerequisites
- Live Docker builds, Compose container startup, Tesseract CLI container OCR, and live PostgreSQL `16` runtime migrations could NOT be executed locally because `docker`, `psql`, and `tesseract` are not installed on the development host.
- Application-level authentication/authorization and API rate limiting remain outside the application monolith and MUST be enforced via an authenticated gateway / TLS reverse proxy before internet or multi-tenant exposure.

### Verification Results
- **Command 1:** `mvn clean test` (`BypassSandbox: true`, `54.108 s`, `154` main files, `32` test files) → **82 run, 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`)**, including 2 new configuration verification tests in `ProductionConfigurationVerificationTest`.
- **Command 2:** `mvn clean package` (`BypassSandbox: true`, `01:18 min`) → **`BUILD SUCCESS`**, **82 run, 0 failures, 0 errors, 0 skipped**, producing `target/tender-intelligence-system-0.1.0-SNAPSHOT.jar` (`81,378,772` bytes).
