# Project Requirements Specification

## 1. Purpose & Scope

The **Tender Intelligence System (TIS)** converts multi-document tender packs into structured, machine-readable, and source-traceable JSON reports for engineering and commercial evaluation.

The system must generalize across unseen tenders without depending on fixed filenames, fixed page numbers, hardcoded equipment tags, or sample-specific terminology.

---

## 2. Core Functional Requirements

### FR-1: Multi-Document Tender Pack Ingestion
- Accept multiple tender files in a single tender processing job.
- Support digital PDFs, scanned PDFs, Excel workbooks (`.xlsx`), and images (`.png`, `.jpg`).
- Validate file formats and sizes, detect duplicates, assign a unique tender processing ID, and isolate individual file errors without crashing the entire pack.

### FR-2: Document Processing & Normalization
- Extract text and tables from digital PDFs.
- Extract workbook, worksheet, row, and cell data from `.xlsx` spreadsheets.
- Support OCR / image processing pipelines for scanned PDFs and drawings.
- Produce a unified normalized document representation preserving page, section, clause, table, sheet, and cell coordinates.

### FR-3: Document Intelligence & Structural Classification
- Classify document roles (e.g., technical specification, equipment data sheet, BOQ, corrigendum, commercial terms, site report, annexure).
- Detect cross-references across documents within the same tender pack.

### FR-4: Pump-Wise Technical Requirement Extraction
- Identify every pump item independently and assign unique IDs.
- Extract equipment quantities and working/standby arrangements.
- Classify pump types and configurations while strictly preventing non-pump equipment (valves, cranes, blowers, electrical panels) from being mixed into pump records.
- Extract hydraulic, mechanical, electrical, and special parameters dynamically without assuming a rigid fixed schema per pump.
- Preserve both original extracted values/units and normalized values/units.

### FR-5: Bidding, Commercial & Contractual Condition Extraction
- Extract bid eligibility and technical/financial qualification criteria.
- Extract required submission documents and mandatory certificates.
- Extract submission deadlines, opening dates, bid validity, tender fees, EMD, and performance security.
- Extract commercial terms, payment schedules, delivery timelines, penalties, liquidated damages, testing/inspection requirements, warranty/DLP, O&M obligations, site conditions, and approved makes.
- Classify conditions by criticality (e.g., `CRITICAL` disqualifiers/bid-impacting terms vs. `ROUTINE` operational/commercial terms).

### FR-6: Corrigendum Resolution & Document Precedence
- Detect amendments issued through corrigenda and addenda.
- Resolve conflicting values using the tender's order of precedence (latest corrigenda prevailing over special conditions, data sheets, technical specifications, drawings, BOQ, general conditions, and standards).
- Retain both original and superseded/revised values for auditability.

### FR-7: Validation & Consistency Checking
- Represent missing attributes explicitly as `NOT_STATED` — never fabricate values.
- Flag missing critical parameters, invalid numbers, unit inconsistencies, duplicate pump records, conflicting specifications, conflicting deadlines, and missing source references.

### FR-8: Structured Output & Persistence
- Produce a consistent, versioned JSON output schema suitable for downstream PostgreSQL persistence and cross-tender analytics.
- Attach source references (document name, page/sheet/clause/table) to every extracted requirement and condition.

### FR-9: API & User Interface Support
- Provide clean REST APIs for tender upload, processing status, structured results retrieval, validation warnings, and JSON download.

---

## 3. Non-Functional Requirements

- **NFR-1 (Traceability):** Every extracted field and condition must carry verifiable source coordinates.
- **NFR-2 (No Fabrication):** Missing or unreadable values must never be guessed or silently invented.
- **NFR-3 (Generalization):** Zero hardcoded tender numbers, filenames, pump tags, or expected values.
- **NFR-4 (Modularity):** Clean separation of ingestion, parsing, domain extraction, validation, persistence, and REST presentation in a modular monolith.
- **NFR-5 (Explainability):** Deterministic, auditable rule and validation pipelines with clear logging and error reporting.
- **NFR-6 (Quality Assurance):** Automated JUnit 5 unit and integration tests covering core extraction, precedence, validation, and API behavior.

---

## 4. Phased Delivery Roadmap

- **Phase 0 — Repository Bootstrap & Baseline Verification:** Clean Spring Boot 3 / Java 21 Maven setup, core documentation, Git initialization, health endpoint, and executable JUnit 5 baseline tests.
- **Phase 1 — Tender Ingestion & Normalization:** Multi-file upload API, format/size/duplicate checks, PDF/XLSX/Image/OCR processors, normalized document model.
- **Phase 2 — Document Intelligence & Pump Extraction:** Section/role classification, pump identification, quantity extraction, parameter/unit normalization, special requirements.
- **Phase 3 — Bidding Condition Extraction:** Eligibility, qualification, financial/deadline/commercial extraction, and criticality classification.
- **Phase 4 — Corrigendum Resolution & Validation Engine:** Precedence engine, conflict/duplicate/missing-value checks, validation warnings.
- **Phase 5 — Persistence, Final JSON Schema & End-to-End QA:** PostgreSQL schema & repositories, Docker packaging, comprehensive integration tests, and full documentation.
