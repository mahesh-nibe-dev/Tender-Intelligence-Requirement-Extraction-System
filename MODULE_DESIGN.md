# Module & Package Design

## 1. Base Package & Dependency Policy

Base package: `com.analyzertensor.tis`

### Dependency Rules
1. Dependencies flow **downward only** (`api` -> `orchestration` -> domain modules -> `persistence` / `common`).
2. **No circular dependencies** between domain modules. Shared value objects (such as `SourceReference`, normalized units, and domain enums) live in `common` or dedicated `traceability` / `normalization` packages.
3. **Controllers never contain business logic** and never inject JPA repositories directly.
4. **Domain extractors never depend on HTTP/Servlet types** (`MultipartFile`, `HttpServletRequest`) or JPA entities; they operate purely on domain/normalized models.

---

## 2. Target Package Structure

```text
com.analyzertensor.tis
├── TenderIntelligenceApplication.java        # Spring Boot entry point
├── api/                                      # Layer 1: REST Controllers, Request/Response DTOs, Exception Advice
│   ├── health/                               # (Implemented in Phase 0) HealthController, HealthResponse
│   ├── tender/                               # TenderController, TenderUploadResponse, TenderStatusResponse
│   ├── report/                               # ReportController, PumpReportDto, BidConditionDto, WarningDto
│   └── advice/                               # GlobalExceptionHandler, ApiErrorResponse
├── orchestration/                            # Layer 2: End-to-End Pipeline Coordination
│   ├── TenderProcessingOrchestrator.java     # Coordinates ingestion -> extraction -> resolution -> validation
│   └── ProcessingJobService.java             # Async job execution & stage status updates
├── tender/                                   # Tender Workspace & Metadata Lifecycle
│   └── TenderService.java
├── ingestion/                                # File Acceptance, Validation, Checksum & Storage
│   ├── DocumentIngestionService.java
│   ├── FileValidationService.java
│   ├── ChecksumService.java
│   └── FileStorageService.java
├── processing/                               # Format-Specific Parsers (SPI + Implementations)
│   ├── DocumentProcessor.java                # Common processor interface
│   ├── DocumentProcessingRouter.java         # Routes by detected file type
│   ├── pdf/                                  # PdfDocumentProcessor, PdfTableDetector
│   ├── excel/                                # ExcelDocumentProcessor
│   ├── image/                                # ImageDocumentProcessor (preprocessing)
│   └── ocr/                                  # OcrDocumentProcessor (Tesseract adapter)
├── normalization/                            # Content & Value Normalization
│   ├── DocumentNormalizationService.java     # Produces unified NormalizedDocument blocks
│   ├── UnitNormalizationService.java         # Hydraulic/mechanical/electrical unit conversion
│   ├── DateNormalizationService.java         # ISO-8601 date & deadline parsing
│   └── MonetaryNormalizationService.java     # Currency & numeric magnitude normalization
├── classification/                           # Document Intelligence & Structural Indexing
│   ├── DocumentClassificationService.java    # Role detection (BOQ, Data Sheet, Corrigendum, etc.)
│   ├── SectionIndexer.java                   # Clause, heading, table & cross-reference indexing
│   └── PrecedenceRankResolver.java           # Maps document role & amendment order to precedence rank
├── extraction/                               # Independent Domain Extraction Engines
│   ├── pump/                                 # PumpIdentificationService, PumpQuantityExtractionService,
│   │                                         # PumpParameterExtractionService, PumpTypeClassificationService,
│   │                                         # SpecialRequirementExtractionService, EquipmentFilterService
│   └── bid/                                  # EligibilityExtractionService, QualificationExtractionService,
│                                             # DocumentRequirementExtractionService, DeadlineExtractionService,
│                                             # DepositExtractionService, CommercialConditionExtractionService,
│                                             # PenaltyExtractionService, BiddingConditionClassificationService
├── corrigendum/                              # Amendment Matching & Precedence Resolution
│   ├── CorrigendumDetectionService.java
│   ├── CorrigendumResolutionService.java
│   └── DocumentPrecedenceService.java
├── validation/                               # Consistency, Completeness & Conflict Engine
│   ├── RequirementValidationService.java
│   ├── ConflictDetectionService.java
│   ├── DuplicateDetectionService.java
│   └── MissingValueDetectionService.java
├── traceability/                             # Source Evidence Construction & Lookup
│   └── SourceTraceabilityService.java
├── reporting/                                # Canonical JSON Report Assembly & Export
│   ├── TenderReportAssembler.java
│   └── JsonExportService.java
├── persistence/                              # PostgreSQL JPA Entities, Repositories & Mappers
│   ├── entity/
│   ├── repository/
│   └── mapper/
└── common/                                   # Shared Enums, Exceptions, Constants, Domain Value Objects
    ├── enums/
    ├── exception/
    └── model/
```

---

## 3. Module Responsibilities & Contracts

| Module | Primary Responsibility | Inputs | Outputs | Allowed Dependencies |
|---|---|---|---|---|
| `api` | HTTP routing, multipart upload handling, validation, DTO mapping, JSON download headers | HTTP requests | DTO JSON responses / `.json` stream | `orchestration`, `tender`, `reporting`, `common` |
| `orchestration` | Pipeline sequencing, async execution, failure isolation, stage tracking | `tenderId` | Updated tender state & persisted artifacts | `tender`, `processing`, `normalization`, `classification`, `extraction`, `corrigendum`, `validation`, `reporting`, `persistence`, `common` |
| `tender` | Tender CRUD, metadata, lifecycle state transitions | Tender commands | `Tender` domain state | `persistence`, `common` |
| `ingestion` | Multi-file acceptance, extension/magic-byte validation, size checks, SHA-256 deduplication, file storage | Uploaded file streams | `TenderDocument` records (`INGESTED` / `DUPLICATE_SKIPPED` / `UNSUPPORTED`) | `persistence`, `common` |
| `processing` | Extracts raw text, tables, worksheet cells, and OCR blocks from PDF/XLSX/PNG/JPG | Stored file path + document metadata | Raw extracted pages/sheets/blocks + `SourceReference` coordinates | `common`, `traceability` |
| `normalization` | Unifies raw parsed artifacts into `NormalizedDocument`; standardizes units, dates, and currency amounts | Raw extracted blocks / parameter strings | `NormalizedDocument`, `NormalizedValue` | `common`, `traceability` |
| `classification` | Identifies document roles, section/clause hierarchies, cross-references, and precedence rank (`1..8`) | `NormalizedDocument` | Classified role, rank, section index | `common` |
| `extraction.pump` | Identifies pump items, separates non-pump equipment, extracts quantities & dynamic parameters | Classified `NormalizedDocument` list | `PumpRequirement`, `PumpParameter`, `ExtractedValue` | `normalization`, `traceability`, `common` |
| `extraction.bid` | Extracts eligibility, qualifications, deadlines, fees, commercial terms, penalties, and `CRITICAL`/`ROUTINE` priority | Classified `NormalizedDocument` list | `BidCondition`, `ExtractedValue` | `normalization`, `traceability`, `common` |
| `corrigendum` | Matches amendments to base items/clauses and resolves effective values by precedence without losing history | Extracted items + classified corrigenda | Updated `ExtractedValue` ledger (`EFFECTIVE` / `SUPERSEDED` / `CONFLICTING`) | `traceability`, `common` |
| `validation` | Inserts explicit `NOT_STATED` markers; detects duplicates, unit errors, conflicts, and missing sources | Resolved pump & bid data + documents | `ValidationWarning` list | `traceability`, `common` |
| `traceability` | Constructs and validates immutable `SourceReference` coordinates | Raw parser coordinates | `SourceReference` | `common` |
| `reporting` | Builds canonical JSON report structure and serializes downloadable JSON | Persisted tender domain graph | `TenderReportDto`, serialized JSON bytes | `persistence`, `common` |
| `persistence` | JPA entities, Spring Data repositories, Flyway migrations, domain-to-entity mappers | Domain models | Persisted entities / domain models | `common` |

---

## 4. Acyclic Dependency Verification

- `extraction.pump` and `extraction.bid` are **completely independent sibling modules** — neither depends on the other.
- `processing` depends on neither `extraction` nor `persistence`.
- `corrigendum` and `validation` operate over unified domain models (`PumpRequirement`, `BidCondition`, `ExtractedValue`, `SourceReference`) rather than calling into `processing`.
- `orchestration` is the single coordinator linking stages together sequentially and transactionally.
