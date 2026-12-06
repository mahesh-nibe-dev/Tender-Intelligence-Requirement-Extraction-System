# Tender Intelligence & Requirement Extraction System

A modular **Java 21 / Spring Boot 3.5.16** backend service that transforms multi-document engineering tender packs into structured, source-traceable technical specifications, commercial eligibility criteria, corrigendum audit trails, and downloadable JSON/PDF intelligence reports.

- **Architecture:** Backend-only REST modular monolith (`com.analyzertensor.tis`) backed by PostgreSQL & Flyway
- **Runtime:** Java 21 (`--release 21`) | Spring Boot 3.5.16 | Apache Maven | Docker & Docker Compose
- **Verification:** `mvn clean test` & `mvn clean package` passing (**82 / 82** tests, 0 failures, 0 errors, 0 skipped on H2 PostgreSQL-compatibility mode; see [Testing & Quality](#testing-and-quality))

---

## Table of Contents

1. [Project Overview](#project-overview)
2. [Core Features](#core-features)
3. [System Architecture](#system-architecture)
4. [Technology Stack](#technology-stack)
5. [Application Workflow](#application-workflow)
6. [API Documentation](#api-documentation)
7. [Project Structure](#project-structure)
8. [Getting Started](#getting-started)
9. [Example Output](#example-output)
10. [Testing and Quality](#testing-and-quality)
11. [Engineering Highlights](#engineering-highlights)
12. [Known Limitations](#known-limitations)
13. [Future Improvements](#future-improvements)
14. [Author and Repository](#author-and-repository)

---

## Project Overview

Industrial and infrastructure tenders (such as municipal pumping stations and EPC water projects) arrive as multi-file tender packs spanning technical specifications, Bills of Quantities (BOQ), Notice Inviting Tender (NIT) clauses, spreadsheet checklists, scanned annexures, and sequential corrigenda. Proposal and sales engineers normally spend hours cross-referencing hundreds of pages to reconcile pump capacities, eligibility thresholds, financial deposits, and deadline extensions issued across amendment documents.

The **Tender Intelligence System (TIS)** automates this backend extraction and reconciliation pipeline without discarding source evidence:

- **Structured Technical & Commercial Extraction:** Parses uploaded PDFs, Excel workbooks, and scanned images into normalized segments with exact document, page, section, row, and cell coordinates.
- **Equipment Isolation & Dynamic Parameters:** Identifies individual pump units and duty/standby quantities while rejecting non-pump equipment (valves, cranes, blowers, panels, standalone motors) and extracting dynamic hydraulic, mechanical, electrical, and special parameters.
- **Corrigendum & Precedence Resolution:** Classifies documents across contractual precedence ranks (`1` = latest corrigendum through `8` = referenced standards), links amendments to base requirements, selects `EFFECTIVE` values, and preserves prior values cleanly as `SUPERSEDED`, `ORIGINAL`, `CONFLICTING`, or `WITHDRAWN`.
- **Consolidated Reporting & Export:** Assembles a read-only tender intelligence report and streams deterministic UTF-8 JSON and structured multi-page A4 PDF downloads.

---

## Core Features

- **Multi-Document Ingestion:** Batch upload with filename sanitization, ISO control-character rejection, declared MIME checks, magic-byte validation (`PDF`, `XLSX`, `XLS`, `PNG`, `JPG`/`JPEG`), ZipSlip & entry-count guards, image dimension bounds checks, SHA-256 checksum deduplication, and server-generated UUID storage keys.
- **PDF & Spreadsheet Processing:** Layout-aware digital PDF text and table detection (`Apache PDFBox 3.0.8`), plus multi-sheet `.xlsx`/`.xls` parsing with formula evaluation, merged region awareness, and exact cell coordinates (`Apache POI 5.5.1`).
- **OCR Integration:** Selective page-level OCR fallback (`Tesseract` CLI via isolated OS subprocess) for scanned PDFs and standalone PNG/JPEG uploads, capturing confidence metadata and surfacing explicit `OCR_UNAVAILABLE` warnings when Tesseract is absent.
- **Pump Requirement Extraction:** Multi-format pump identification (key-value datasheets, row tables, transposed tables, Excel worksheets), unit normalization (flow, head, power, pressure, temperature, electrical ratings), and working/standby/total quantity extraction.
- **Bid Eligibility & Tender Condition Extraction:** Structured extraction of bidder eligibility, financial turnover, experience criteria (preserving compound `AND`/`OR` condition trees), Earnest Money Deposit (EMD), tender fees, deadlines, bid validity, exemptions, and required submission document checklists with Indian/international monetary scale normalization.
- **Corrigendum Identification & Precedence Resolution:** Chronological ordering of corrigenda/addenda/clarifications, semantic amendment matching, supersession cycle blocking, clarification preservation (without silently altering numbers), and conflict retention when equal-precedence sources disagree.
- **Source Traceability Ledger:** Immutable `source_references` and `extracted_values` tables linking every requirement, resolution decision, and validation warning back to its originating document and coordinates.
- **Consolidated Tender Intelligence Reports:** Strictly read-only (`@Transactional(readOnly = true)`) assembly separating active `EFFECTIVE` values from `SUPERSEDED`/`ORIGINAL`, `CONFLICTING`, and `WITHDRAWN` items and exposing honest `ReportStatus` states (`COMPLETE`, `PARTIAL`, `PROCESSING`, `FAILED`).
- **JSON & PDF Exports:** Synchronous attachment downloads (`GET /api/v1/tenders/{tenderId}/report/download?format=json|pdf`) backed by a thresholded spill-to-temp-file buffer, embedded Unicode font subsetting in PDFs, multi-page wrapped tables, and sanitized attachment filenames.

---

## System Architecture

```mermaid
flowchart TD
    Client["REST Client / Gateway"] --> API["API Layer (Controllers, DTOs, GlobalExceptionHandler)"]

    subgraph Core Pipeline
        direction LR
        Ingest["Document Upload (Ingestion and Validation)"] --> Process["Document Processing (Router, PDF, Excel, Image)"]
        Process --> ExtractRaw["Text, Table Extraction and OCR (PDFBox, POI, Tesseract)"]
        ExtractRaw --> DomainExtract["Requirement Extraction (Pump Engine and Bid Conditions)"]
        DomainExtract --> Resolve["Corrigendum Resolution (Precedence Rank 1..8 and Conflicts)"]
        Resolve --> Report["Consolidated Reporting (TenderReportAssembler)"]
        Report --> Export["JSON and PDF Export (JsonReportExporter, PdfReportExporter)"]
    end

    API --> Ingest
    API --> Process
    API --> DomainExtract
    API --> Resolve
    API --> Report
    API --> Export

    subgraph Storage & Persistence
        DB[("PostgreSQL / JPA - Flyway V1-V5")]
        Files[("Local / Volume Storage - UUID Keys")]
    end

    Ingest --> Files
    Process --> Files
    Ingest --> DB
    ExtractRaw --> DB
    DomainExtract --> DB
    Resolve --> DB
    Report --> DB
```

Module boundaries follow strict downward dependencies (`api` -> `export` / `orchestration` / `reporting` -> domain modules -> `persistence` / `common`) with **34** Java packages verified free of circular dependencies. Controllers never inject JPA repositories directly, and domain models remain separated from REST DTOs and JPA entities.

---

## Technology Stack

| Category | Technology | Verified Version / Details |
|---|---|---|
| **Backend** | Java, Spring Boot (Web, Validation, Data JPA, Actuator) | Java `21` (`--release 21`), Spring Boot `3.5.16` |
| **Database & Persistence** | PostgreSQL, Flyway (`flyway-core`, `flyway-database-postgresql`), Hibernate | `ddl-auto: validate`, `open-in-view: false`, Flyway migrations `V1`–`V5` |
| **Test Database** | H2 Database | `2.3` (`MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE`, test scope only) |
| **Document Processing** | Apache PDFBox, Apache POI (`poi-ooxml`) | PDFBox `3.0.8`, Apache POI `5.5.1` |
| **OCR** | Tesseract OCR (external CLI subprocess adapter) | Configured via `TIS_TESSERACT_COMMAND` (`eng` default) |
| **Build & Testing** | Apache Maven, JUnit 5, Spring Boot Test, MockMvc, AssertJ | Verified under Temurin JDK & Maven `3.9.9` build image |
| **Containerization** | Docker (multi-stage build), Docker Compose | `maven:3.9.9-eclipse-temurin-21` -> `eclipse-temurin:21-jre-jammy`, `postgres:16-alpine` |

---

## Application Workflow

1. **Create Tender Workspace:** `POST /api/v1/tenders` initializes a tender record (`status = CREATED`).
2. **Upload Tender Pack:** `POST /api/v1/tenders/{tenderId}/documents` validates file signatures, detects SHA-256 duplicates, stores valid binaries under UUID keys, and returns per-file statuses (`200`, `207`, `409`, or `400`).
3. **Extract Content & Coordinates:** `POST /api/v1/tenders/{tenderId}/process` routes each document to PDF, Excel, or Image/OCR processors and saves normalized segments linked to `source_references`.
4. **Extract Technical & Commercial Requirements:**
   - `POST /api/v1/tenders/{tenderId}/pumps/extract` identifies pumps, quantities, parameters, and missing-value warnings.
   - `POST /api/v1/tenders/{tenderId}/bid-conditions/extract` extracts eligibility, financial thresholds, deadlines, compound `AND`/`OR` rules, and document checklists.
5. **Resolve Corrigenda & Precedence:** `POST /api/v1/tenders/{tenderId}/resolution/resolve` identifies corrigenda, associates amendments, applies precedence ranks (`1..8`), marks prior values `SUPERSEDED`, and flags unresolved contradictions `CONFLICTING`.
6. **Assemble & Export Intelligence Report:** `GET /api/v1/tenders/{tenderId}/report` returns consolidated JSON; `GET /api/v1/tenders/{tenderId}/report/download?format=json|pdf` streams downloadable reports without mutating persisted data.

### Illustrative Example

Suppose a tender pack contains two uploaded documents processed through steps 1–6:

- **Input Documents (Illustrative):**
  - `TechSpec.pdf` (classified `TECHNICAL_SPECIFICATION`, Rank `4`): specifies `Raw Water Pump (PMP-101)`, `Quantity: 2W + 1S`, `Flow Rate: 100 m3/h`, `Total Dynamic Head: 40 m`, plus an `Overhead crane in pump house`.
  - `Corrigendum_1.pdf` (classified `CORRIGENDUM`, Rank `1`): states `"For PMP-101, Flow Rate revised from 100 m3/h to 150 m3/h."`
- **Verified Engine Behavior on Similar Inputs:**
  - The crane sentence is filtered out (`EquipmentClassifierService`), keeping only `PMP-101`.
  - Precedence resolution records `150 m3/h` from `Corrigendum_1.pdf` as `EFFECTIVE` (active `effective_value`) and transitions `100 m3/h` from `TechSpec.pdf` to `SUPERSEDED` inside `historical_values`, retaining both `SourceReference` records.

*(Exact persisted payload structures verified in automated integration tests can be inspected in [ConsolidatedReportIntegrationTest.java](src/test/java/com/analyzertensor/tis/api/report/ConsolidatedReportIntegrationTest.java) and [ReportExportIntegrationTest.java](src/test/java/com/analyzertensor/tis/api/report/ReportExportIntegrationTest.java).)*

---

## API Documentation

**Base Path:** `/api/v1`

> **Note:** OpenAPI / Swagger UI (`springdoc-openapi`) is **not currently configured** in this repository. Complete request/response payloads and error codes are documented in [API_CONTRACT.md](API_CONTRACT.md).

### Implemented Endpoints

| Method | Endpoint | Purpose | Expected Response |
|---|---|---|---|
| `GET` | `/api/v1/health` | Application readiness check | `200 OK` (`status`, `service`, `version`, `timestamp`) |
| `GET` | `/actuator/health` | Spring Boot Actuator health (includes DB pool check, `show-details: never`) | `200 OK` (`{"status":"UP"}`) |
| `POST` | `/api/v1/tenders` | Create tender workspace | `201 Created` (`TenderResponse`); `400` on invalid/oversized payload |
| `GET` | `/api/v1/tenders` | List tenders (`?page=0&size=20`, max `100`) | `200 OK` (`PageResponse<TenderResponse>`) |
| `GET` | `/api/v1/tenders/{tenderId}` | Get tender details & document inventory | `200 OK` (`TenderDetailResponse`); `404` if missing |
| `POST` | `/api/v1/tenders/{tenderId}/documents` | Upload multipart documents (`files` field) | `200`, `207 Multi-Status`, `409 Conflict`, or `400 Bad Request` |
| `GET` | `/api/v1/tenders/{tenderId}/documents` | List uploaded document metadata (no storage keys) | `200 OK` (`List<DocumentSummaryDto>`) |
| `POST` | `/api/v1/tenders/{tenderId}/process` | Run PDF, Excel, Image/OCR document extraction | `200 OK` (`TenderProcessingResponse`) |
| `GET` | `/api/v1/tenders/{tenderId}/documents/{documentId}/contents` | Retrieve normalized segments & source references | `200 OK` (`List<ExtractedContentDto>`) |
| `POST` | `/api/v1/tenders/{tenderId}/pumps/extract` | Run idempotent pump requirement extraction | `200 OK` (`PumpExtractionResponse`) |
| `GET` | `/api/v1/tenders/{tenderId}/pumps` | Query persisted pumps (`?category=` filter optional) | `200 OK` (`PumpExtractionResponse`) |
| `POST` | `/api/v1/tenders/{tenderId}/bid-conditions/extract` | Run idempotent bid condition & checklist extraction | `200 OK` (`BidConditionExtractionResponse`) |
| `GET` | `/api/v1/tenders/{tenderId}/bid-conditions` | Query persisted conditions (`?category=&status=` optional) | `200 OK` (`BidConditionExtractionResponse`) |
| `POST` | `/api/v1/tenders/{tenderId}/resolution/resolve` | Run idempotent corrigendum & precedence resolution | `200 OK` (`ResolutionResponse`) |
| `GET` | `/api/v1/tenders/{tenderId}/resolution` | Get effective requirements & resolution decisions | `200 OK` (`ResolutionResponse`) |
| `GET` | `/api/v1/tenders/{tenderId}/resolution/conflicts` | List `CONFLICTING`, `AMBIGUOUS`, and `WITHDRAWN` items | `200 OK` (`ConflictReviewResponse`) |
| `GET` | `/api/v1/tenders/{tenderId}/corrigenda` | List ordered corrigenda and parsed amendments | `200 OK` (`CorrigendaResponse`) |
| `GET` | `/api/v1/tenders/{tenderId}/report` | Assemble read-only consolidated JSON report | `200 OK` (`TenderReportResponse`); `404` if missing |
| `GET` | `/api/v1/tenders/{tenderId}/report/download` | Download read-only report (`?format=json` or `pdf`, default `json`) | `200 OK` attachment (`application/json` / `application/pdf`); `400` on invalid format |

### Example API Requests

Create a tender:

```bash
curl -X POST http://localhost:8080/api/v1/tenders \
  -H "Content-Type: application/json" \
  -d '{"tender_reference_number":"WT/2026/001","title":"Pumping Station Package","issuing_authority":"Municipal Water Board"}'
```

Upload documents and run processing + extraction + resolution:

```bash
curl -F "files=@TechSpec.pdf" -F "files=@Corrigendum1.pdf" \
  http://localhost:8080/api/v1/tenders/<tenderId>/documents

curl -X POST http://localhost:8080/api/v1/tenders/<tenderId>/process
curl -X POST http://localhost:8080/api/v1/tenders/<tenderId>/pumps/extract
curl -X POST http://localhost:8080/api/v1/tenders/<tenderId>/resolution/resolve
curl -X POST http://localhost:8080/api/v1/tenders/<tenderId>/bid-conditions/extract
```

Fetch and download consolidated reports:

```bash
curl http://localhost:8080/api/v1/tenders/<tenderId>/report
curl -OJ "http://localhost:8080/api/v1/tenders/<tenderId>/report/download?format=pdf"
```

---

## Project Structure

```text
├── Dockerfile                       # Multi-stage JDK 21 build & non-root JRE 21 runtime + optional Tesseract OCR
├── docker-compose.yml               # PostgreSQL 16 + Spring Boot app stack with persistent volumes
├── .env.example                     # Placeholder environment configuration template
├── pom.xml                          # Maven build, Java 21 compiler target, Spring Boot 3.5.16 dependencies
├── API_CONTRACT.md                  # REST endpoint payloads & error specification
├── DEPLOYMENT.md                    # Docker, PostgreSQL, Flyway, OCR & security operations guide
└── src/
    ├── main/java/com/analyzertensor/tis/
    │   ├── api/                     # REST controllers (tender, pump, bid, corrigendum, report, health, advice)
    │   ├── tender/                  # Tender workspace lifecycle service
    │   ├── ingestion/               # Multipart validation, SHA-256 deduplication, UUID local file storage
    │   ├── processing/              # Format-specific parsers (PDFBox, POI Excel, Image, Tesseract OCR CLI)
    │   ├── normalization/           # Unit, date/timezone, monetary/currency, and segment normalization
    │   ├── classification/          # Document role classification and 1..8 precedence rank resolver
    │   ├── extraction/              # Independent pump requirement and bid eligibility/condition engines
    │   ├── corrigendum/             # Corrigendum detection, amendment association, precedence resolution
    │   ├── reporting/               # Pure read-only domain report model & TenderReportAssembler
    │   ├── export/                  # JSON & multi-page PDF exporters, filename sanitization, spillable buffer
    │   ├── orchestration/           # Document processing pipeline coordinator & isolated persistence
    │   ├── persistence/             # 13 JPA entities and Spring Data JPA repositories
    │   └── common/                  # Domain enums and typed exceptions
    └── main/resources/
        ├── application.yml          # Base environment-driven configuration
        ├── application-prod.yml     # Strict prod profile (graceful shutdown, validate DDL, non-leaking errors)
        └── db/migration/            # Flyway PostgreSQL schema migrations V1 through V5
```

---

## Getting Started

### Prerequisites

- **JDK 21+** and **Apache Maven 3.9+** (for local build/test execution)
- **Docker Engine 24+** and **Docker Compose v2** (for containerized PostgreSQL deployment)
- **Tesseract OCR CLI** *(optional locally; installed in default Docker image via `INSTALL_OCR=true`)*

### 1. Clone and Configure Environment

```bash
git clone https://github.com/mahesh-nibe-dev/Tender-Intelligence-Requirement-Extraction-System.git
cd Tender-Intelligence-Requirement-Extraction-System
cp .env.example .env
```

Edit `.env` and replace `POSTGRES_USER` and `POSTGRES_PASSWORD` placeholder values (`application-prod.yml` and `docker-compose.yml` intentionally omit fallback credentials).

### 2. Run Automated Tests

```bash
mvn clean test
```

### 3. Package Executable JAR

```bash
mvn clean package
```

Produces `target/tender-intelligence-system-0.1.0-SNAPSHOT.jar`.

### 4. Run Locally Against an Existing PostgreSQL Instance

Ensure PostgreSQL is reachable and supply database credentials via environment variables:

```bash
SPRING_PROFILES_ACTIVE=prod \
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/tender_intelligence \
SPRING_DATASOURCE_USERNAME=<db_user> \
SPRING_DATASOURCE_PASSWORD=<db_password> \
java -jar target/tender-intelligence-system-0.1.0-SNAPSHOT.jar
```

### 5. Deploy with Docker Compose

```bash
docker compose up -d --build
curl -fsS http://localhost:8080/actuator/health
```

- `postgres` (`postgres:16-alpine`) stores database state in volume `tis_pgdata`.
- `app` waits for PostgreSQL health, runs Flyway migrations `V1–V5`, and stores uploaded documents in volume `tis_uploads` (`/var/lib/tis/uploads`).
- Detailed build flags (`INSTALL_OCR=false`), backup/restore commands, and troubleshooting steps are documented in [DEPLOYMENT.md](DEPLOYMENT.md).

---

## Example Output

- **Consolidated JSON (`GET /api/v1/tenders/{tenderId}/report` and `/report/download?format=json`):** Outputs `schema_version`, `report_status` (`COMPLETE`, `PARTIAL`, `PROCESSING`, `FAILED`), `tender_overview`, `document_inventory`, `pump_requirements` (each parameter separating `effective_value`, `historical_values`, `conflicting_values`, `withdrawn`, and `primary_source`), `bid_conditions` (grouped by category with nested `child_conditions` `AND`/`OR` hierarchies and `document_requirements`), `corrigendum_history`, `validation_warnings`, and `extraction_summary`. See the canonical JSON example in [API_CONTRACT.md](API_CONTRACT.md#3-structured-intelligence--json-export).
- **PDF Report (`/report/download?format=pdf`):** Renders a multi-page A4 PDF using embedded `LiberationSans-Regular.ttf` subsets covering Cover & `ReportStatus` warning banner, Overview, Processing Summary, Document Inventory, Pump-Wise Requirements, Eligibility/Financial Conditions, Required Document Checklist, Corrigendum History, Conflicts & Ambiguities, Validation Warnings, and `Page X of Y` footers. Verified via PDFBox `Loader.loadPDF` and `PDFTextStripper` in [ReportExportUnitTest.java](src/test/java/com/analyzertensor/tis/export/ReportExportUnitTest.java) and [ReportExportIntegrationTest.java](src/test/java/com/analyzertensor/tis/api/report/ReportExportIntegrationTest.java).

---

## Testing and Quality

Verified execution after final source/configuration changes (documented in [PHASE_10_FINAL_REPORT.md](PHASE_10_FINAL_REPORT.md)):

| Command | Result | Scope & Counts |
|---|---|---|
| `mvn clean test` | `BUILD SUCCESS` (`54.108 s`) | **82 tests run**, **0 failures**, **0 errors**, **0 skipped** across 32 test files (`--release 21`) |
| `mvn clean package` | `BUILD SUCCESS` (`01:18 min`) | **82 tests run**, **0 failures**, **0 errors**, **0 skipped**; packaged `81,378,772`-byte executable fat JAR |

- **Verification Environment Caveat:** All automated integration tests run under `@ActiveProfiles("test")` using **H2 2.3** in PostgreSQL compatibility mode (`MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE`) with Flyway `V1–V5` and Hibernate `ddl-auto: validate`. Because Docker CLI, PostgreSQL server, and Tesseract CLI were not installed on the development host, live PostgreSQL runtime migrations and container execution were **not** verified locally and must be smoke-tested in the target Docker environment.

---

## Engineering Highlights

- **Modular Monolith with Acyclic Dependencies:** Strictly enforced package hierarchy across 34 packages; `reporting` exposes pure domain records (`TenderReport`) while `api.report` maps HTTP DTOs (`TenderReportResponse`) cleanly without dependency cycles.
- **Immutable Extraction Ledger:** `extracted_values` never deletes prior facts; amendments append `EFFECTIVE` values pointing via `supersedes_value_id` to `SUPERSEDED` predecessors, while ambiguous equal-precedence contradictions preserve all candidates as `CONFLICTING`.
- **Source-Reference Integrity:** Every extracted segment, parameter, condition, amendment, and warning tracks a `SourceReference` (document, source type, page number, section, table/row, Excel sheet/cell, excerpt) without inventing missing metadata.
- **Chronological Corrigendum Precedence:** Separates explicit supersession from document upload timestamps, prevents `WITHDRAWN` items from returning as active, rejects supersession cycles, and guards against null `source_reference` records on `NOT_STATED` entries.
- **Idempotent Extraction & Resolution:** Repeated `/pumps/extract`, `/bid-conditions/extract`, and `/resolution/resolve` executions serialize safely per tender and produce consistent row counts without duplicating records.
- **Defense-in-Depth Upload & Path Safety:** Rejects ISO control characters / CR-LF filenames, ZipSlip archives, ZIP entry bombs (`> 5000` entries), oversized image rasters (`ImageReader` bounds pre-check before `BufferedImage` allocation), mismatched magic bytes, and unsafe path escapes in `LocalFileStorageService`.
- **Isolated Transactions & Safe Export Buffering:** Per-document `REQUIRES_NEW` processing persistence isolates partial pack failures, read-only reporting uses `@Transactional(readOnly = true)`, and `SpillableExportBuffer` streams payloads up to `512 KB` in memory before spilling to auto-deleted temp files.

---

## Known Limitations

- **Backend API Only:** No web UI / frontend is included; interaction is via REST APIs documented in [API_CONTRACT.md](API_CONTRACT.md).
- **No Built-In Authentication / Authorization:** Endpoints are currently unauthenticated. Do not expose to public or untrusted networks without placing the service behind an authenticated, TLS-terminating gateway or adding Spring Security.
- **No Built-In API Rate Limiting:** Request throttling for uploads, processing, and PDF exports must be enforced at an ingress / reverse-proxy layer.
- **Word Documents Unsupported:** `.doc` and `.docx` uploads are explicitly rejected with `IngestionStatus.UNSUPPORTED` (supported formats: `PDF`, `XLSX`, `XLS`, `PNG`, `JPG`/`JPEG`).
- **Tesseract OCR Dependency:** Scanned PDF pages and images rely on external `tesseract` CLI availability; missing binaries surface explicit `OCR_UNAVAILABLE` warnings rather than failing digital extraction.
- **JVM-Local Concurrency Locks:** Per-tender `ReentrantLock` maps coordinate concurrency within a single JVM instance (`replicas: 1` recommended until distributed database locking is introduced).
- **Live PostgreSQL & Docker Runtime Unverified Locally:** Automated validation ran against H2 PostgreSQL compatibility mode; container startup and PostgreSQL 16 integration require verification on the deployment host.

---

## Future Improvements

- Add Spring Security (OIDC/JWT + role-based tender access control) and endpoint rate limiting.
- Add Swagger / OpenAPI (`springdoc-openapi`) documentation UI derived from live controller contracts.
- Replace in-memory per-tender `ReentrantLock` synchronization with PostgreSQL advisory locks or job queues for horizontal scaling.
- Add Apache POI HWPF/XWPF support for `.doc`/`.docx` tender documents and Testcontainers PostgreSQL CI verification.
- Build a proposal-review web UI consuming `/api/v1/tenders/{id}/report` and conflict-resolution endpoints.

---

## Author and Repository

- **Author:** Mahesh (`mahesh-nibe-dev`)
- **Repository:** [Tender-Intelligence-Requirement-Extraction-System](https://github.com/mahesh-nibe-dev/Tender-Intelligence-Requirement-Extraction-System)

### Further Reading

- [API_CONTRACT.md](API_CONTRACT.md) — Endpoint specifications, payloads, headers, and error formats
- [ARCHITECTURE.md](ARCHITECTURE.md) — System design, data lifecycle, and architectural decisions
- [DATABASE_DESIGN.md](DATABASE_DESIGN.md) — PostgreSQL schema design and Flyway migration structure (`V1`–`V5`)
- [DEPLOYMENT.md](DEPLOYMENT.md) — Docker Compose, environment configuration, backups, and operations
- [TASK_TRACKER.md](TASK_TRACKER.md) & [DEVELOPMENT_LOG.md](DEVELOPMENT_LOG.md) — Phase-by-phase build log and ADRs
- [PHASE_10_FINAL_REPORT.md](PHASE_10_FINAL_REPORT.md) — Final release verification summary
