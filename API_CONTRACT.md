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
Uploads one or more tender files (`PDF`, `XLSX`, `PNG`, `JPG`). Individual invalid or duplicate files are reported per file without failing valid files in the same request.

**Request:** `multipart/form-data` with field `files` (multiple files).

**Response (`207 Multi-Status` or `200 OK`):**
```json
{
  "tender_id": "7d9c2a1e-4b3a-4e8a-9c12-6c1d3e9f4a10",
  "accepted_count": 2,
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
      "document_id": null,
      "filename": "notes.docx",
      "extension": "docx",
      "size_bytes": 14000,
      "ingestion_status": "UNSUPPORTED",
      "message": "Unsupported file format. Supported formats: pdf, xlsx, png, jpg"
    }
  ]
}
```

### `POST /api/v1/tenders/{tenderId}/process`
Starts asynchronous extraction, normalization, corrigendum resolution, and validation.

**Response (`202 Accepted`):**
```json
{
  "tender_id": "7d9c2a1e-4b3a-4e8a-9c12-6c1d3e9f4a10",
  "status": "PROCESSING",
  "status_url": "/api/v1/tenders/7d9c2a1e-4b3a-4e8a-9c12-6c1d3e9f4a10/status"
}
```

### `GET /api/v1/tenders/{tenderId}/status`
Polls processing progress and per-document completion state.

**Response (`200 OK`):**
```json
{
  "tender_id": "7d9c2a1e-4b3a-4e8a-9c12-6c1d3e9f4a10",
  "status": "COMPLETED_WITH_WARNINGS",
  "processing_stage": "VALIDATION_COMPLETE",
  "total_documents": 6,
  "processed_documents": 6,
  "failed_documents": 0,
  "pumps_identified": 2,
  "conditions_extracted": 12,
  "warnings_count": 3,
  "updated_at": "2026-12-06T13:01:12Z"
}
```

### `GET /api/v1/tenders`
Lists processed and in-progress tenders (`page`, `size`).

---

## 3. Structured Intelligence & JSON Export

### `GET /api/v1/tenders/{tenderId}/report`
Returns the complete structured tender intelligence report.

**Response (`200 OK`):**
```json
{
  "schema_version": "1.0",
  "tender_id": "7d9c2a1e-4b3a-4e8a-9c12-6c1d3e9f4a10",
  "tender_metadata": {
    "tender_reference_number": "EXTRACTED_REF_NO",
    "title": "Extracted Tender Title",
    "issuing_authority": "Extracted Authority"
  },
  "documents_processed": [
    {
      "document_id": "a1111111-0000-0000-0000-000000000001",
      "filename": "technical_specs.pdf",
      "document_role": "TECHNICAL_SPECIFICATION",
      "precedence_rank": 4,
      "page_count": 42,
      "ingestion_status": "PROCESSED"
    }
  ],
  "pump_requirements": [
    {
      "pump_id": "PUMP-001",
      "identity": {
        "name": "Example Process Pump",
        "tag": "NOT_STATED",
        "category": "CENTRIFUGAL",
        "configuration": "Horizontal Split Case"
      },
      "quantity": {
        "total": 3,
        "working": 2,
        "standby": 1,
        "status": "EXTRACTED"
      },
      "parameters": [
        {
          "group": "HYDRAULIC",
          "name": "flow_rate",
          "display_label": "Rated Discharge",
          "original_value": "500",
          "original_unit": "L/s",
          "normalized_value": "1800.0",
          "normalized_unit": "m3/h",
          "extraction_status": "EXTRACTED",
          "resolution_state": "EFFECTIVE",
          "revision_history": [
            {
              "value": "450",
              "unit": "L/s",
              "resolution_state": "SUPERSEDED",
              "source_reference": {
                "document_name": "datasheet_pumps.pdf",
                "page": 2,
                "section": "Duty Parameters",
                "table_index": 1,
                "row_index": 4
              }
            }
          ],
          "source_reference": {
            "document_name": "corrigendum_01.pdf",
            "page": 1,
            "clause": "Item 2",
            "raw_excerpt": "Rated Discharge revised from 450 L/s to 500 L/s"
          }
        }
      ],
      "special_requirements": [],
      "source_references": []
    }
  ],
  "bidding_conditions": [
    {
      "condition_id": "COND-001",
      "category": "DEADLINE",
      "priority": "CRITICAL",
      "description": "Bid submission deadline",
      "extracted_value": "2026-12-20T15:00:00+05:30",
      "original_value": "20-12-2026 15:00 hrs",
      "verification_status": "VERIFIED",
      "source_reference": {
        "document_name": "nit.pdf",
        "page": 1,
        "clause": "1.4",
        "raw_excerpt": "Last date of bid submission: 20-12-2026 15:00 hrs"
      }
    }
  ],
  "validation_warnings": [
    {
      "warning_id": "WARN-001",
      "severity": "WARNING",
      "warning_type": "MISSING_VALUE",
      "message": "NPSHa not stated for PUMP-001; marked as NOT_STATED.",
      "target_type": "PUMP_PARAMETER",
      "target_id": "PUMP-001"
    }
  ],
  "processing_summary": {
    "total_documents": 6,
    "processed_documents": 6,
    "failed_documents": 0,
    "total_pumps_identified": 2,
    "total_pump_units": 5,
    "critical_conditions_count": 4,
    "routine_conditions_count": 8,
    "warnings_count": 1
  }
}
```

### `GET /api/v1/tenders/{tenderId}/report/download`
Returns the exact same report JSON with `Content-Disposition: attachment; filename="tender-{tenderId}-report.json"`.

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
