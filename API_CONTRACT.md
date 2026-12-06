# REST API Contract Specification

Base Path: `/api/v1`  
Content-Type: `application/json` (except file upload: `multipart/form-data`)

---

## 1. System Health (Implemented in Phase 0)

### `GET /api/v1/health`
Returns application readiness metadata (`200 OK`).

```json
{
  "status": "UP",
  "service": "tender-intelligence-system",
  "version": "0.1.0-SNAPSHOT",
  "timestamp": "2026-12-06T12:50:00Z"
}
```

---

## 2. Tender Lifecycle & Pack Ingestion

### `POST /api/v1/tenders`
Creates a new tender processing workspace.

**Request (`201 Created`):**
```json
{
  "title": "Optional user label for tender pack"
}
```

**Response (`201 Created`):**
```json
{
  "tender_id": "7d9c2a1e-4b3a-4e8a-9c12-6c1d3e9f4a10",
  "status": "CREATED",
  "created_at": "2026-12-06T13:00:00Z"
}
```

### `POST /api/v1/tenders/{tenderId}/documents`
Uploads one or more tender files (`PDF`, `XLSX`, `XLS`, `PNG`, `JPG`, `JPEG`). Individual invalid or duplicate files are reported per file without failing valid files in the same request.

**Request:** `multipart/form-data` with field `files` (multiple files).

**Response (`200 OK`, `207 Multi-Status`, `409 Conflict`, or `400 Bad Request`):**
```json
{
  "tender_id": "7d9c2a1e-4b3a-4e8a-9c12-6c1d3e9f4a10",
  "accepted_count": 2,
  "duplicate_count": 0,
  "rejected_count": 1,
  "documents": [
    {
      "document_id": "a1111111-0000-0000-0000-000000000001",
      "filename": "technical_specs.pdf",
      "extension": "pdf",
      "size_bytes": 1843200,
      "ingestion_status": "INGESTED",
      "message": "Accepted"
    },
    {
      "document_id": "a1111111-0000-0000-0000-000000000002",
      "filename": "boq.xlsx",
      "extension": "xlsx",
      "size_bytes": 92400,
      "ingestion_status": "INGESTED",
      "message": "Accepted"
    },
    {
      "document_id": "a1111111-0000-0000-0000-000000000003",
      "filename": "notes.docx",
      "extension": "docx",
      "size_bytes": 14000,
      "ingestion_status": "UNSUPPORTED",
      "message": "Unsupported file format. Supported formats: pdf, xlsx, xls, png, jpg, jpeg."
    }
  ]
}
```

### `POST /api/v1/tenders/{tenderId}/process`
**(Implemented)** Executes format-specific document extraction and normalization across all `INGESTED` documents in the tender workspace, returning `200 OK` with per-document outcomes (`PROCESSED`, `PARTIAL_SUCCESS`, `FAILED`, `SKIPPED`).

**Response (`200 OK`):**
```json
{
  "tender_id": "7d9c2a1e-4b3a-4e8a-9c12-6c1d3e9f4a10",
  "status": "COMPLETED",
  "processed_documents": 6,
  "partial_documents": 0,
  "failed_documents": 0,
  "skipped_documents": 0,
  "total_segments_extracted": 42,
  "documents": []
}
```

### `GET /api/v1/tenders/{tenderId}` / `GET /api/v1/tenders/{tenderId}/documents` / `GET /api/v1/tenders/{tenderId}/documents/{documentId}/contents`
Retrieves tender detail & document statuses, uploaded document metadata list (without exposing internal `storage_key`), and extracted content segments with `SourceReference` coordinates.

### `GET /api/v1/tenders`
Lists created and processed tenders (`page`, `size`).

---

## 3. Structured Intelligence & JSON Export

### `GET /api/v1/tenders/{tenderId}/report`
**(Implemented in Phase 7)** Read-only endpoint that assembles the complete structured `TenderReportResponse` across all phases without triggering extraction or mutating historical ledgers.

- `report_status` indicates readiness: `COMPLETE` (all documents processed, zero unresolved conflicts), `PARTIAL` (missing/pending/failed partial documents or unresolved conflicts), `PROCESSING` (active processing), or `FAILED`.
- Effective vs. historical separation: active parameters/conditions surface `effective_value` only for `EFFECTIVE` entries, while `SUPERSEDED`/`ORIGINAL`/`CONFLICTING`/`WITHDRAWN` items remain explicitly separated (`historical_values`, `conflicting_values`, `withdrawn = true`).

**Response (`200 OK`):**
```json
{
  "schema_version": "1.0",
  "report_status": "COMPLETE",
  "generated_at": "2026-12-06T22:10:00Z",
  "tender_overview": {
    "tender_id": "7d9c2a1e-4b3a-4e8a-9c12-6c1d3e9f4a10",
    "tender_reference_number": "EXTRACTED_REF_NO",
    "title": "Extracted Tender Title",
    "issuing_authority": "Extracted Authority",
    "tender_status": "COMPLETED",
    "submission_deadline": "2026-12-28T17:00+05:30"
  },
  "document_inventory": [
    {
      "document_id": "a1111111-0000-0000-0000-000000000001",
      "original_filename": "technical_specs.pdf",
      "document_role": "TECHNICAL_SPECIFICATION",
      "precedence_rank": 4,
      "page_count": 42,
      "processing_status": "PROCESSED",
      "extraction_status": "EXTRACTED"
    }
  ],
  "pump_requirements": [
    {
      "pump_id": "b1111111-0000-0000-0000-000000000001",
      "pump_code": "PUMP-001",
      "pump_name": "Raw Water Pump",
      "pump_tag": "PMP-101",
      "pump_category": "CENTRIFUGAL",
      "active": true,
      "resolution_status": "ACTIVE",
      "quantity": {
        "total": 3,
        "working": 2,
        "standby": 1,
        "status": "EXTRACTED",
        "resolution_status": "EFFECTIVE"
      },
      "parameters": [
        {
          "group": "HYDRAULIC",
          "parameter_name": "flow_rate",
          "display_label": "Flow Rate",
          "resolution_state": "EFFECTIVE",
          "withdrawn": false,
          "effective_value": {
            "raw_value": "150 m3/h",
            "normalized_value": "150 m3/h",
            "resolution_state": "EFFECTIVE",
            "precedence_rank": 1,
            "source_reference": {
              "source_type": "PDF_TEXT",
              "page_number": 1,
              "raw_excerpt": "For PMP-101, Flow Rate revised to 150 m3/h"
            }
          },
          "historical_values": [
            {
              "raw_value": "100 m3/h",
              "resolution_state": "SUPERSEDED",
              "precedence_rank": 4
            }
          ],
          "primary_source": {
            "source_type": "PDF_TEXT",
            "page_number": 1,
            "raw_excerpt": "For PMP-101, Flow Rate revised to 150 m3/h"
          }
        }
      ],
      "special_requirements": [],
      "primary_source": {}
    }
  ],
  "bid_conditions": {
    "total_conditions": 1,
    "conditions_by_category": {
      "SUBMISSION_DEADLINE": [
        {
          "condition_code": "COND-001",
          "category": "SUBMISSION_DEADLINE",
          "title": "Revised Bid Submission Deadline",
          "requirement_level": "MANDATORY",
          "event_timestamp_text": "2026-12-28T17:00+05:30",
          "extraction_status": "EXTRACTED"
        }
      ]
    },
    "document_requirements": []
  },
  "corrigendum_history": {
    "corrigenda": [],
    "amendments": [],
    "resolution_decisions": [],
    "unresolved_conflicts": []
  },
  "validation_warnings": [],
  "extraction_summary": {
    "total_uploaded_documents": 6,
    "processed_documents": 6,
    "pending_documents": 0,
    "failed_documents": 0,
    "identified_pumps": 2,
    "active_pumps": 2,
    "withdrawn_pumps": 0,
    "extracted_pump_parameters": 8,
    "extracted_bid_conditions": 7,
    "required_documents_count": 4,
    "corrigenda_identified": 1,
    "unresolved_conflicts": 0,
    "validation_warnings": 1,
    "critical_warnings": 0
  }
}
```

### `GET /api/v1/tenders/{tenderId}/report/download`
**(Implemented in Phase 8)** Strictly read-only attachment download endpoint reusing `TenderReportAssembler` without triggering extraction or mutating persisted state.

- **Query Parameter:** `format` (optional, case-insensitive, defaults to `json`). Supported values: `json`, `pdf`.
- **Response Headers:**
  - `Content-Type`: `application/json` (`format=json`) or `application/pdf` (`format=pdf`)
  - `Content-Length`: exact exported payload size in bytes
  - `Content-Disposition`: `attachment; filename="tender-report-<identifier>.<ext>"`
- **Safe Filename Rules:** Derived from `tender_reference_number` after stripping path traversal (`..`, `/`, `\`), CR/LF, quotes, and non-`[A-Za-z0-9._-]` characters (collapsed cleanly and capped at 64 chars). Falls back to `tenderId` when `tender_reference_number` is blank or invalid.
- **Format Behavior & Limitations:**
  - `json`: UTF-8 JSON preserving exact `/report` schema structure, nested `AND`/`OR` bid conditions, ISO-8601 timestamps, plain non-scientific `BigDecimal` values, source references, and active/historical/conflicting/withdrawn separation.
  - `pdf`: Structured multi-page A4 document rendered via bundled Apache PDFBox (`LiberationSans-Regular.ttf` embedded subset) with prominent `ReportStatus` warning banner, cover metadata, overview, summary, document inventory, pump requirements, grouped bid conditions (`AND`/`OR` tree), financial/submission checklist, corrigendum history, conflicts/ambiguities, warnings, wrapped multi-page tables, running headers, and `Page X of Y` footers. Unsupported font glyphs (e.g., `₹` if absent in font) fall back gracefully (`INR `) without failing or omitting content.
- **Error Responses:** Unknown tender returns `404 Not Found` (`TENDER_NOT_FOUND`); invalid/blank `format` returns `400 Bad Request` (`UNSUPPORTED_EXPORT_FORMAT`); rendering I/O failure returns `500 Internal Server Error` (`REPORT_EXPORT_FAILED`).

**Example Calls:**
```bash
curl -OJ "http://localhost:8080/api/v1/tenders/{tenderId}/report/download?format=json"
curl -OJ "http://localhost:8080/api/v1/tenders/{tenderId}/report/download?format=pdf"
```

---

## 4. Pump Extraction & Domain Drill-Down Endpoints

- `POST /api/v1/tenders/{tenderId}/pumps/extract` — **(Implemented in Phase 4)** Runs idempotent pump requirement extraction over processed content segments and returns `PumpExtractionResponse` (`pump_requirements`, dynamic `parameters`, `values`, `source` coordinates, and `validation_warnings`).
- `GET /api/v1/tenders/{tenderId}/pumps` — **(Implemented in Phase 4)** Returns persisted `pump_requirements` and `validation_warnings` with optional `?category=` filter (`PumpCategory`).
- `POST /api/v1/tenders/{tenderId}/bid-conditions/extract` — **(Implemented in Phase 6)** Runs idempotent bid eligibility, technical/financial qualification, EMD/fee/validity/deadline extraction, compound AND/OR tree construction, and required submission document checklist extraction, returning `BidConditionExtractionResponse`.
- `GET /api/v1/tenders/{tenderId}/bid-conditions` — **(Implemented in Phase 6)** Returns persisted `bid_conditions` (with nested `child_conditions`, `values`, and `source_reference`), `document_requirements`, and `validation_warnings`, supporting optional `?category=` (`BidConditionCategory`) and `?status=` (`BidConditionStatus`) filters.
- `GET /api/v1/tenders/{tenderId}/conditions` — *(Planned alias in Phase 7 Unified Report)* Returns consolidated report conditions view.
- `GET /api/v1/tenders/{tenderId}/warnings` — *(Planned)* Returns `validation_warnings` with optional `?severity=CRITICAL|WARNING|INFO` and `?type=` filters.
- `POST /api/v1/tenders/{tenderId}/resolution/resolve` — **(Implemented in Phase 5)** Runs idempotent document classification (precedence ranks `1–8`), corrigendum/amendment association, and precedence resolution while preserving all historical `extracted_values` and returning `ResolutionResponse` (`documents`, `corrigenda`, `amendments`, `decisions`, `effective_pumps`, `warnings`).
- `GET /api/v1/tenders/{tenderId}/resolution` — **(Implemented in Phase 5)** Returns persisted `ResolutionResponse` with effective requirements, full candidate value history, and audit explanations.
- `GET /api/v1/tenders/{tenderId}/resolution/conflicts` — **(Implemented in Phase 5)** Returns `ConflictReviewResponse` containing unresolved `CONFLICTING`, `AMBIGUOUS`, and `WITHDRAWN` decisions, unmatched/ambiguous/conflicting amendment items, and validation warnings for review.
- `GET /api/v1/tenders/{tenderId}/corrigenda` — **(Implemented in Phase 5)** Returns `CorrigendaResponse` containing chronologically ordered `corrigenda` and parsed `amendments`.

---

## 5. Standardized Error Response

All `4xx` / `5xx` errors return a uniform JSON body:

```json
{
  "timestamp": "2026-12-06T13:05:00Z",
  "status": 404,
  "error": "Not Found",
  "code": "TENDER_NOT_FOUND",
  "message": "Tender with id 7d9c2a1e-4b3a-4e8a-9c12-6c1d3e9f4a10 was not found.",
  "path": "/api/v1/tenders/7d9c2a1e-4b3a-4e8a-9c12-6c1d3e9f4a10/report"
}
```
