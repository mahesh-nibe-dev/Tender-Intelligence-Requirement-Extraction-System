# System Architecture

## 1. Architectural Overview

The **Tender Intelligence System (TIS)** is designed as a **Java 21 / Spring Boot 3 modular monolith** backed by **PostgreSQL** and packaged with **Docker**.

A modular monolith is the right fit for this system because:
- A tender pack (5–15+ heterogeneous files) requires **transactional consistency** across document ingestion, extracted facts, corrigendum precedence resolution, and validation warnings.
- In-process module boundaries enforce clean separation of concerns without the operational overhead, serialization latency, or distributed-failure modes of microservices, Kafka, or Kubernetes.
- Java 21 virtual threads (`spring.threads.virtual.enabled=true` when async processing is introduced) allow clean concurrent processing of I/O- and subprocess-heavy tasks (PDF rendering, OCR, workbook parsing) inside a single deployable unit.

---

## 2. Logical Layers & Functional Domains

The architecture organizes the 13 core functional capabilities into five cohesive layers:

```text
+-------------------------------------------------------------------------+
| 1. API / Presentation Layer (REST Controllers + DTOs)                   |
|    - Tender Pack Upload, Job Status, Report Query, JSON Download        |
+-------------------------------------------------------------------------+
                                    |
                                    v
+-------------------------------------------------------------------------+
| 2. Orchestration Layer                                                  |
|    - Tender Management & End-to-End Processing Pipeline Coordinator     |
+-------------------------------------------------------------------------+
          |                  |                    |                 |
          v                  v                    v                 v
+------------------+ +---------------+ +--------------------+ +-----------+
| 3a. Ingestion &  | | 3b. Document  | | 3c. Extraction &   | | 3d. Rules |
|     Processing   | |   Classifier  | |   Normalization    | | & Audit   |
| - File Validation| | - Role Detect | | - Pump Engine      | | - Corrig. |
| - PDF / Excel    | | - Precedence  | | - Bid Condition    | | - Conflict|
| - Image / OCR    | | - Cross-Refs  | | - Unit/Date/Money  | | - Validate|
+------------------+ +---------------+ +--------------------+ +-----------+
                                    |
                                    v
+-------------------------------------------------------------------------+
| 4. Traceability, Reporting & Persistence Layer                          |
|    - SourceReference Ledger, ExtractedValue History, PostgreSQL / JPA   |
|    - Deterministic Structured JSON Report Assembler                     |
+-------------------------------------------------------------------------+
```

### Functional Coverage Mapping
1. **Tender Management:** Creates tender processing workspaces, tracks lifecycle states, and aggregates tender metadata.
2. **Document Ingestion:** Multi-file upload, MIME/magic-byte & extension validation (`PDF`, `XLSX`, `PNG`, `JPG`), size limits, SHA-256 duplicate detection, and isolated per-file failure handling.
3. **PDF Processing:** Extracts digital text, layout coordinates, and tables per page; delegates image-only or low-text-density pages to OCR.
4. **Excel Processing:** Parses `.xlsx` workbooks, worksheets, merged cells, formula evaluations, and exact cell coordinates.
5. **OCR & Image Processing:** Pre-processes scanned pages and image files (`.png`, `.jpg`) and runs OCR with block-level text and confidence capture.
6. **Document Classification:** Dynamically identifies document roles (corrigenda, special conditions, data sheets, technical specs, drawings, BOQ, GCC, standards, site reports, annexures) from content cues rather than filenames or fixed page numbers.
7. **Pump Requirement Extraction:** Independently identifies pumps, extracts quantities and working/standby counts, excludes non-pump equipment (valves, cranes, blowers, panels), and captures dynamic hydraulic, mechanical, electrical, and special parameters.
8. **Bid Condition Extraction:** Dynamically extracts eligibility, financial/technical qualification, OEM rules, required submission documents, deadlines, fees/deposits, commercial terms, penalties/LD, testing, warranty/DLP, O&M, site conditions, and approved makes, classifying each as `CRITICAL` or `ROUTINE`.
9. **Corrigendum Management:** Detects amendments, maps them to target tender items/clauses, and applies document precedence while preserving full amendment history.
10. **Data Normalization:** Normalizes units (flow, head, power, pressure, temperature, electrical ratings), dates, and monetary values while retaining raw extracted strings.
11. **Validation & Conflict Detection:** Explicitly marks missing items as `NOT_STATED`, detects unit/numeric anomalies, duplicate pumps, conflicting specs/deadlines, and unresolved corrigenda.
12. **Source Traceability:** Attaches immutable `SourceReference` coordinates (document, page, section/clause, table/row, Excel sheet/cell, raw excerpt) to every extracted value and warning.
13. **Reporting & JSON Export:** Produces a versioned, schema-consistent JSON intelligence report for UI consumption, download, and cross-tender analytics.

---

## 3. End-to-End Document-Processing Pipeline

1. **Tender Creation & Multi-File Ingestion:**
   - User creates a tender (`POST /api/v1/tenders`) or uploads files (`POST /api/v1/tenders/{id}/documents`).
   - Ingestion validates format (`.pdf`, `.xlsx`, `.png`, `.jpg`), enforces size bounds, computes SHA-256 checksums to detect duplicates, and persists raw artifacts safely.
   - Unsupported or corrupt individual files are recorded as `FAILED` / `UNSUPPORTED` / `DUPLICATE_SKIPPED` on `TenderDocument` without aborting valid documents in the same pack.

2. **Asynchronous Pipeline Trigger:**
   - Client triggers processing (`POST /api/v1/tenders/{id}/process`), returning `202 Accepted` immediately.
   - `TenderProcessingOrchestrator` transitions the tender to `PROCESSING` and runs the pipeline asynchronously, updating stage checkpoints for live status polling.

3. **Format-Specific Extraction (`DocumentProcessor` SPI):**
   - Each `INGESTED` document is routed by format to `PdfDocumentProcessor`, `ExcelDocumentProcessor`, or `ImageDocumentProcessor`.
   - **Hybrid PDF Strategy:** `PdfDocumentProcessor` evaluates every PDF page independently. Pages with reliable digital text yield structured text blocks and detected tables; pages with sparse/absent text or embedded raster scans are rendered to images and passed to `OcrDocumentProcessor`.
   - Outputs are normalized into `ExtractedContent` blocks linked to `SourceReference` records.

4. **Document Classification & Structural Indexing:**
   - `DocumentClassificationService` inspects headings, keywords, table headers, and amendment markers to classify document role and assign default precedence rank (`1` = latest corrigendum through `8` = standards/codes).
   - `SectionIndexer` detects section headers, clause numbers, and cross-document references.

5. **Independent Domain Extraction & Normalization:**
   - **Pump Engine:** Filters out non-pump equipment (`EquipmentFilterService`), identifies distinct pump units/tags, extracts quantities & duty/standby splits, extracts dynamic parameters across categories, and normalizes units via `UnitNormalizationService`.
   - **Bid Condition Engine:** Extracts non-technical & commercial clauses, normalizes dates/currencies, and classifies criticality (`CRITICAL` vs `ROUTINE`).
   - Every extracted attribute writes an `ExtractedValue` linked to its `SourceReference`.

6. **Corrigendum & Precedence Resolution:**
   - `CorrigendumResolutionService` processes documents ordered by precedence rank and corrigendum sequence (latest amendment wins).
   - Matched amendments create a new `EFFECTIVE` `ExtractedValue` with `supersedes_value_id` pointing to the prior value (transitioned to `SUPERSEDED`), preserving full audit history.
   - Ambiguous or equal-precedence disagreements remain marked `CONFLICTING`.

7. **Validation & Conflict Detection:**
   - `RequirementValidationService` evaluates completeness (inserting explicit `NOT_STATED` markers where required), numeric/unit consistency, duplicate pumps, conflicting values, missing traceability, and failed documents, emitting `ValidationWarning` records.

8. **Persistence & Report Generation:**
   - All results are persisted in PostgreSQL.
   - `TenderReportAssembler` builds the canonical JSON output from persisted domain data, exposed via `/api/v1/tenders/{id}/report` and `/download`.

---

## 4. Representation of Original, Revised, Conflicting & Corrigendum Values

No extracted fact is ever overwritten destructively. Instead, every mutable or multi-source attribute is backed by an immutable ledger in `extracted_values`:

- **Single Source:** One `ExtractedValue` row with `resolution_state = EFFECTIVE`.
- **Corrigendum Amendment:**
  - Base document value stays intact with `resolution_state = SUPERSEDED` (and `ORIGINAL` role retained in audit history).
  - Corrigendum value is recorded as `resolution_state = EFFECTIVE`, referencing `corrigendum_id` and `supersedes_value_id`.
- **Unresolved Conflict (Same Precedence or Ambiguous Match):**
  - Both competing values remain stored with `resolution_state = CONFLICTING`.
  - A `ValidationWarning` (`CONFLICTING_SPECIFICATION` or `CONFLICTING_DEADLINE` or `CORRIGENDUM_CONFLICT`) links both `SourceReference` records so a Sales Engineer can inspect both sources side by side.
- **Missing Value:**
  - Explicit `extraction_status = NOT_STATED` with `raw_value = "NOT_STATED"` — never inferred or fabricated.

---

## 5. Key Architectural Decisions (Phase 1)

| ID | Decision | Rationale |
|---|---|---|
| ADR-101 | Modular monolith with acyclic package dependencies | Preserves transactional integrity across extraction, precedence, and validation without distributed complexity. |
| ADR-102 | Hybrid per-page PDF text + OCR routing | Tenders frequently mix digital text pages with scanned annexures or drawings; per-page routing avoids skipping scanned content or wasting OCR on digital pages. |
| ADR-103 | Immutable `ExtractedValue` history + `SourceReference` table | Guarantees full auditability of original vs. corrigendum vs. conflicting values with exact document coordinates. |
| ADR-104 | Dynamic key-value `PumpParameter` model | Different pump types (centrifugal, dosing, submersible, fire, diesel) have varying technical parameters; avoids brittle fixed-column schemas. |
| ADR-105 | Precedence-rank resolution (`1..8`) without destructive overwrite | Satisfies contractual order-of-precedence rules while retaining superseded values for engineering review. |
| ADR-106 | Defer external broker/microservice infrastructure | Tender packs are bounded batch jobs well served by in-process Spring async execution + PostgreSQL state tracking. |

---

## 6. Recommended Libraries for Later Phases

*(Not added to `pom.xml` in Phase 1; listed for Phase 2+ justification.)*

| Phase | Library / Tool | Purpose | Justification |
|---|---|---|---|
| Phase 2 (Ingestion/Docs) | `org.apache.pdfbox:pdfbox` | Digital PDF parsing, page rendering, metadata | Mature Apache-licensed pure-Java PDF engine; handles text, coordinates, and page-to-image rendering for OCR. |
| Phase 2 (PDF Tables) | Layout-aware PDFBox table extractor (or compatible table extraction module) | Table & row detection in PDFs | Needed for multi-column equipment data sheets and BOQ tables (note: PDFBox 2.x vs 3.x compatibility must be aligned if considering `tabula-java`). |
| Phase 2 (Excel) | `org.apache.poi:poi-ooxml` | `.xlsx` workbook, sheet, cell, and merged-region extraction | Industry-standard Java library for Excel `.xlsx` parsing with formula evaluation and exact cell references. |
| Phase 2 (OCR) | External `tesseract` CLI process adapter (or `net.sourceforge.tess4j:tess4j`) | OCR for scanned PDFs and `.png`/`.jpg` images | CLI subprocess adapter isolates native C++ Tesseract memory/crashes from the JVM heap while capturing text and TSV confidence data. |
| Phase 2 (Validation) | `spring-boot-starter-validation` | Bean Validation on REST inputs & multipart metadata | Standard declarative request validation (`@NotNull`, `@NotBlank`, size checks). |
| Phase 3+ (Persistence) | `spring-boot-starter-data-jpa`, `org.postgresql:postgresql`, `org.flywaydb:flyway-core` (+ `flyway-database-postgresql`) | ORM, PostgreSQL driver, versioned schema migrations | Reproducible database migrations and transactional persistence across tender entities. |
| Phase 5 (QA / Integration) | `org.testcontainers:postgresql`, `org.testcontainers:junit-jupiter` | Real PostgreSQL integration testing | Validates constraints, JSONB columns, indexes, and Flyway migrations against real PostgreSQL in CI/local tests. |
| Phase 5 (API Docs) | `org.springdoc:springdoc-openapi-starter-webmvc-ui` (optional) | OpenAPI 3 / Swagger UI generation | Helpful interactive documentation for REST endpoints if desired in final delivery. |

---

## 7. Architectural Risks & Scalability Considerations

1. **PDFBox Version Conflict Risk:** `tabula-java` historically depends on PDFBox 2.x while newer PDFBox releases are 3.x. Before Phase 2 implementation, decide whether to standardize on PDFBox 3.x with a custom coordinate-based table extractor or align on a single compatible PDFBox line.
2. **OCR Process Memory & Latency:** High-DPI scanned PDFs can spike CPU and RAM. Mitigate via page-by-page streaming, bounded worker concurrency, configurable DPI ceiling (e.g., 200–300 DPI), and subprocess timeouts.
3. **Scanned Drawing Extraction Limits:** Engineering P&IDs or GA drawings often contain rotated labels, dimension callouts, and vector/raster symbols that OCR extracts partially. Ambiguous or low-confidence drawing text must be surfaced with confidence metadata and warnings rather than guessed.
4. **Heuristic Generalization Across Unseen Tenders:** Tender templates vary widely across municipalities, EPCs, and utilities. Avoid rigid keyword-position assumptions; combine table-header synonym dictionaries, pattern matching, unit cues, and section-context scoring.
5. **Corrigendum Semantic Matching:** Corrigenda sometimes reference items implicitly (e.g., *"Item 3 of BOQ"* or *"Clause 4.2.1"*). Maintain rich section/clause/table indexing during Step 4 so corrigendum resolution can link by clause, tag, or table row and emit `UNMATCHED` warnings when automatic linkage is uncertain.
6. **Large Blob Storage vs. Database Bloat:** Store raw uploaded files on configurable filesystem/object storage referenced by `storage_uri` rather than storing multi-megabyte binary blobs directly inside PostgreSQL rows.
