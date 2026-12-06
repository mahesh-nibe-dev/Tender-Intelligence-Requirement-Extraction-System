# Database Architecture & Schema Design

## 1. Design Goals

1. **PostgreSQL Persistence:** Relational schema supporting multi-tender storage, cross-tender analytics, ACID transactions, and structured querying.
2. **Zero Lost History:** Retain original, superseded, corrigendum-revised, and conflicting values simultaneously.
3. **Universal Source Traceability:** Every extracted fact, condition, amendment, and warning links back to exact source document coordinates (`PDF` page/clause/table/row, `XLSX` sheet/cell, or `OCR` block).
4. **Dynamic Extensibility:** Support heterogeneous pump categories and dynamically discovered technical parameters without schema alterations per tender.
5. **No Overengineering:** Keep a focused 10-table core schema with clear foreign keys and targeted indexes.

---

## 2. Entity-Relationship Overview

```text
tenders (1) ──< tender_documents (N)
   │                   │
   │                   ├──< extracted_contents (N) ──> source_references
   │                   └──< corrigenda (N) ──────────> source_references
   │
   ├──< source_references (N) [document_id -> tender_documents]
   │
   ├──< pump_requirements (N) ──< pump_parameters (N) ──> effective extracted_value
   │
   ├──< bid_conditions (N) ─────────────────────────────> effective extracted_value
   │
   ├──< extracted_values (N) ──> source_references, corrigenda, self(supersedes_value_id)
   │
   └──< validation_warnings (N) ──> primary/secondary source_references
```

---

## 3. Core Entities & Table Definitions

### 3.1 `tenders` (`Tender`)
Top-level tender pack and processing job record.

| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Unique tender processing ID |
| `tender_reference_number` | `VARCHAR(128)` | `NULL` | Extracted dynamically (never hardcoded) |
| `title` | `VARCHAR(512)` | `NULL` | Extracted tender title or user-supplied label |
| `issuing_authority` | `VARCHAR(256)` | `NULL` | Extracted client / organization name |
| `status` | `VARCHAR(32)` | `NOT NULL` | `CREATED`, `INGESTED`, `PROCESSING`, `COMPLETED`, `COMPLETED_WITH_WARNINGS`, `FAILED` |
| `processing_stage` | `VARCHAR(64)` | `NULL` | Current pipeline step for status polling |
| `error_message` | `TEXT` | `NULL` | Populated only if pipeline fails fatally |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | Creation timestamp |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | Last status/data update |
| `completed_at` | `TIMESTAMPTZ` | `NULL` | Pipeline completion timestamp |

### 3.2 `tender_documents` (`TenderDocument`)
Metadata and processing status for each uploaded file in a tender pack.

| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Document ID |
| `tender_id` | `UUID` | `FK -> tenders(id) ON DELETE CASCADE`, `NOT NULL` | Owning tender |
| `original_filename` | `VARCHAR(512)` | `NOT NULL` | Original uploaded filename |
| `file_extension` | `VARCHAR(16)` | `NOT NULL` | `pdf`, `xlsx`, `png`, `jpg` |
| `content_type` | `VARCHAR(128)` | `NOT NULL` | Verified MIME type |
| `file_size_bytes` | `BIGINT` | `NOT NULL`, `CHECK (>= 0)` | File size |
| `sha256_checksum` | `CHAR(64)` | `NOT NULL` | Used for duplicate detection within a tender |
| `storage_uri` | `VARCHAR(1024)` | `NULL` | Local/object storage path (not stored as DB BLOB) |
| `document_role` | `VARCHAR(48)` | `NOT NULL` | `CORRIGENDUM`, `SPECIAL_CONDITIONS`, `DATA_SHEET`, `TECHNICAL_SPECIFICATION`, `DRAWING`, `BOQ`, `GENERAL_CONDITIONS`, `STANDARD_CODE`, `SITE_REPORT`, `ANNEXURE`, `UNKNOWN` |
| `precedence_rank` | `SMALLINT` | `NULL`, `CHECK (IS NULL OR 1..8)` | `1..8` per contract hierarchy; `NULL` while unclassified |
| `corrigendum_sequence` | `INTEGER` | `NULL` | Ordering among corrigenda (higher = newer) |
| `page_count` | `INTEGER` | `NULL` | Page/sheet count discovered during processing |
| `ingestion_status` | `VARCHAR(32)` | `NOT NULL` | `INGESTED`, `DUPLICATE_SKIPPED`, `UNSUPPORTED`, `PROCESSED`, `FAILED` |
| `failure_reason` | `TEXT` | `NULL` | Individual file error without failing pack |
| `uploaded_at` | `TIMESTAMPTZ` | `NOT NULL` | Upload timestamp |
| `processed_at` | `TIMESTAMPTZ` | `NULL` | Processing timestamp |

### 3.3 `source_references` (`SourceReference`)
Canonical source-coordinate ledger preserving exact document provenance.

| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Source coordinate ID |
| `tender_id` | `UUID` | `FK -> tenders(id) ON DELETE CASCADE`, `NOT NULL` | Partitioning/query efficiency |
| `document_id` | `UUID` | `FK -> tender_documents(id) ON DELETE CASCADE`, `NOT NULL` | Source document |
| `source_type` | `VARCHAR(32)` | `NOT NULL` | `PDF_TEXT`, `PDF_TABLE`, `EXCEL_CELL`, `OCR_BLOCK`, `IMAGE` |
| `page_number` | `INTEGER` | `NULL` | 1-based PDF/image page number |
| `section_name` | `VARCHAR(256)` | `NULL` | Detected section heading |
| `clause_number` | `VARCHAR(64)` | `NULL` | Detected clause/item identifier |
| `table_index` | `INTEGER` | `NULL` | Table index on page/section |
| `row_index` | `INTEGER` | `NULL` | 1-based table or worksheet row |
| `column_index` | `INTEGER` | `NULL` | 1-based table or worksheet column |
| `sheet_name` | `VARCHAR(128)` | `NULL` | Excel worksheet name |
| `cell_coordinate` | `VARCHAR(32)` | `NULL` | Excel cell address (e.g., `D14`) or range |
| `raw_excerpt` | `TEXT` | `NOT NULL` | Exact original extracted text snippet |
| `extraction_confidence` | `NUMERIC(5,4)` | `NULL` | OCR/parser confidence (`0.0000..1.0000`) |

### 3.4 `extracted_contents` (`ExtractedContent`)
Normalized structural blocks produced by PDF, Excel, Image, and OCR processors.

| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Block ID |
| `tender_id` | `UUID` | `FK -> tenders(id) ON DELETE CASCADE`, `NOT NULL` | Owning tender |
| `document_id` | `UUID` | `FK -> tender_documents(id) ON DELETE CASCADE`, `NOT NULL` | Source document |
| `source_reference_id` | `UUID` | `FK -> source_references(id) ON DELETE CASCADE`, `NOT NULL` | Exact provenance |
| `content_kind` | `VARCHAR(32)` | `NOT NULL` | `HEADING`, `PARAGRAPH`, `TABLE`, `WORKSHEET_ROW`, `OCR_BLOCK` |
| `sequence_order` | `INTEGER` | `NOT NULL` | Reading order within document |
| `raw_text` | `TEXT` | `NOT NULL` | Plain normalized text |
| `structured_payload` | `JSONB` | `NULL` | Structured table matrix / cell map |
| `ocr_used` | `BOOLEAN` | `NOT NULL` | Whether OCR produced this block |

### 3.5 `pump_requirements` (`PumpRequirement`)
One row per distinct pump line item / equipment identity in a tender.

| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Unique pump ID |
| `tender_id` | `UUID` | `FK -> tenders(id) ON DELETE CASCADE`, `NOT NULL` | Owning tender |
| `pump_code` | `VARCHAR(64)` | `NOT NULL` | Deterministic per-tender identifier (e.g., `PUMP-001`) |
| `pump_name` | `VARCHAR(256)` | `NOT NULL` | Extracted service/pump name |
| `pump_tag` | `VARCHAR(128)` | `NULL` | Equipment tag if stated (`NOT_STATED` tracked when absent) |
| `pump_category` | `VARCHAR(128)` | `NOT NULL` | Classified pump category |
| `configuration` | `VARCHAR(256)` | `NULL` | Configuration (e.g., horizontal split-case, vertical turbine) |
| `quantity_value` | `INTEGER` | `NULL` | Effective total unit count (`NULL` when `NOT_STATED`) |
| `quantity_status` | `VARCHAR(32)` | `NOT NULL` | `EXTRACTED`, `NOT_STATED`, `CONFLICTING` |
| `working_count` | `INTEGER` | `NULL` | Working units if stated |
| `standby_count` | `INTEGER` | `NULL` | Standby units if stated |
| `special_requirements` | `JSONB` | `NULL` | List of special construction/testing/accessory notes with source refs |
| `primary_source_reference_id` | `UUID` | `FK -> source_references(id)`, `NULL` | Primary source where pump was identified |

### 3.6 `pump_parameters` (`PumpParameter`)
Dynamic technical parameters belonging to a `PumpRequirement`.

| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Parameter ID |
| `pump_requirement_id` | `UUID` | `FK -> pump_requirements(id) ON DELETE CASCADE`, `NOT NULL` | Owning pump |
| `parameter_group` | `VARCHAR(32)` | `NOT NULL` | `IDENTIFICATION`, `HYDRAULIC`, `MECHANICAL`, `ELECTRICAL`, `ADDITIONAL` |
| `parameter_name` | `VARCHAR(128)` | `NOT NULL` | Canonical key (e.g., `flow_rate`, `total_head`, `motor_power`) |
| `display_label` | `VARCHAR(256)` | `NOT NULL` | Original/human-readable parameter label |
| `effective_value_id` | `UUID` | `FK -> extracted_values(id)`, `NULL` | Winning value after precedence resolution |
| `extraction_status` | `VARCHAR(32)` | `NOT NULL` | `EXTRACTED`, `NOT_STATED`, `CONFLICTING`, `AMBIGUOUS` |

### 3.7 `bid_conditions` & `bid_document_requirements` (`BidCondition`, `BidDocumentRequirement` — Flyway `V5`)
Structured bidder eligibility, technical/financial qualification (including self-referencing `parent_condition_id` AND/OR compound trees), EMD/fees, deadlines, and document checklists.

| Table | Key Columns | Constraints & Notes |
|---|---|---|
| `bid_conditions` | `id`, `tender_id`, `parent_condition_id`, `condition_code`, `category`, `sub_type`, `title`, `original_text`, `structured_summary`, `requirement_level`, `applicability`, `logical_operator`, `group_order`, `threshold_operator`, `threshold_wording`, `amount_numeric`, `currency_code`, `normalized_amount`, `percentage_value`, `duration_value`, `duration_unit`, `required_count`, `financial_year_range`, `event_date_type`, `event_timestamp_text`, `location_text`, `payment_methods`, `exceptions_exemptions`, `clause_number`, `extraction_status`, `confidence`, `evidence_text`, `interpretation_notes`, `effective_value_id`, `primary_source_reference_id` | `uq_bid_condition_code` on `(tender_id, condition_code)`; self-FK `parent_condition_id`; FK `effective_value_id -> extracted_values(id)`; FK `primary_source_reference_id -> source_references(id)` |
| `bid_document_requirements` | `id`, `tender_id`, `bid_condition_id`, `requirement_code`, `document_name`, `purpose`, `requirement_level`, `applicable_bidder_category`, `related_criterion`, `issuing_authority`, `submission_stage`, `clause_number`, `original_wording`, `extraction_status`, `confidence`, `interpretation_notes`, `primary_source_reference_id` | `uq_bid_doc_req_code` on `(tender_id, requirement_code)`; tracks `MANDATORY` / `CONDITIONAL` / `OPTIONAL` submission checklists |

### 3.8 `corrigenda` (`Corrigendum`)
Tracked amendments and addenda detected across tender documents.

| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Corrigendum entry ID |
| `tender_id` | `UUID` | `FK -> tenders(id) ON DELETE CASCADE`, `NOT NULL` | Owning tender |
| `document_id` | `UUID` | `FK -> tender_documents(id) ON DELETE CASCADE`, `NOT NULL` | Corrigendum document |
| `corrigendum_number` | `VARCHAR(64)` | `NULL` | Extracted corrigendum number/label |
| `issue_date` | `DATE` | `NULL` | Extracted issue date |
| `sequence_order` | `INTEGER` | `NOT NULL` | Chronological/amendment sequence (higher prevails) |
| `target_clause_reference` | `VARCHAR(128)` | `NULL` | Target clause/sheet/item referenced |
| `amendment_summary` | `TEXT` | `NOT NULL` | Description of what changed |
| `resolution_status` | `VARCHAR(32)` | `NOT NULL` | `APPLIED`, `CONFLICT`, `UNMATCHED` |
| `source_reference_id` | `UUID` | `FK -> source_references(id)`, `NOT NULL` | Source coordinate in corrigendum |

### 3.9 `extracted_values` (`ExtractedValue`)
Immutable value ledger storing original, revised, superseded, and conflicting values.

| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Value ID |
| `tender_id` | `UUID` | `FK -> tenders(id) ON DELETE CASCADE`, `NOT NULL` | Owning tender |
| `source_reference_id` | `UUID` | `FK -> source_references(id)`, `NULL` | Null only for explicit synthetic `NOT_STATED` |
| `corrigendum_id` | `UUID` | `FK -> corrigenda(id)`, `NULL` | Populated if value comes from a corrigendum |
| `target_type` | `VARCHAR(32)` | `NOT NULL` | `PUMP_PARAMETER`, `PUMP_QUANTITY`, `BID_CONDITION`, `TENDER_METADATA` |
| `target_id` | `UUID` | `NOT NULL` | ID of the target `PumpParameter`, `PumpRequirement`, `BidCondition`, or `Tender` |
| `raw_value` | `TEXT` | `NOT NULL` | Exact original text (`NOT_STATED` when missing) |
| `normalized_value` | `TEXT` | `NULL` | Normalized string/ISO date/standardized representation |
| `normalized_numeric` | `NUMERIC(18,6)` | `NULL` | Normalized numeric value for comparisons/analytics |
| `unit_original` | `VARCHAR(64)` | `NULL` | Original unit as written in document |
| `unit_normalized` | `VARCHAR(64)` | `NULL` | Canonical SI/domain unit |
| `extraction_status` | `VARCHAR(32)` | `NOT NULL` | `EXTRACTED`, `NOT_STATED`, `AMBIGUOUS`, `UNREADABLE` |
| `precedence_rank` | `SMALLINT` | `NULL` | Precedence rank of originating document (`1..8`, `NULL` if unclassified) |
| `resolution_state` | `VARCHAR(24)` | `NOT NULL` | `EFFECTIVE`, `ORIGINAL`, `SUPERSEDED`, `CONFLICTING` |
| `supersedes_value_id` | `UUID` | `FK -> extracted_values(id)`, `NULL` | Links amended value to prior value |
| `confidence` | `NUMERIC(5,4)` | `NULL` | Extraction confidence (`0.0000..1.0000`) |

### 3.10 `validation_warnings` (`ValidationWarning`)
Explicit record of missing values, conflicts, inconsistencies, and anomalies.

| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Warning ID |
| `tender_id` | `UUID` | `FK -> tenders(id) ON DELETE CASCADE`, `NOT NULL` | Owning tender |
| `severity` | `VARCHAR(16)` | `NOT NULL` | `CRITICAL`, `WARNING`, `INFO` |
| `warning_type` | `VARCHAR(48)` | `NOT NULL` | `MISSING_VALUE`, `INVALID_NUMBER`, `UNIT_INCONSISTENCY`, `DUPLICATE_PUMP`, `CONFLICTING_SPECIFICATION`, `CONFLICTING_DEADLINE`, `UNREALISTIC_REQUIREMENT`, `MISSING_SOURCE_REFERENCE`, `CORRIGENDUM_CONFLICT`, `DOCUMENT_PROCESSING_FAILURE` |
| `target_type` | `VARCHAR(32)` | `NULL` | Entity type affected |
| `target_id` | `UUID` | `NULL` | Entity ID affected |
| `message` | `TEXT` | `NOT NULL` | Human-readable explanation for Sales Engineer |
| `details_json` | `JSONB` | `NULL` | Conflicting value IDs, expected vs. found units, etc. |
| `primary_source_reference_id` | `UUID` | `FK -> source_references(id)`, `NULL` | First source involved |
| `secondary_source_reference_id` | `UUID` | `FK -> source_references(id)`, `NULL` | Second source (for cross-document conflicts) |

---

## 4. Constraints & Indexing Strategy

### Key Integrity Constraints
- `uq_tender_doc_checksum` on `tender_documents(tender_id, sha256_checksum)` (partial unique index `WHERE ingestion_status <> 'DUPLICATE_SKIPPED'` so rejected duplicates can still be audited).
- `uq_pump_code` on `pump_requirements(tender_id, pump_code)`.
- `uq_pump_param_name` on `pump_parameters(pump_requirement_id, parameter_group, parameter_name)`.
- `uq_bid_condition_code` on `bid_conditions(tender_id, condition_code)`.
- Circular FK consideration: `pump_parameters.effective_value_id -> extracted_values.id` and `bid_conditions.effective_value_id -> extracted_values.id` are nullable and set after `extracted_values` insertion (or via `DEFERRABLE INITIALLY DEFERRED` constraint in PostgreSQL).

### Indexing Considerations
- `idx_tender_documents_tender_role` on `tender_documents(tender_id, document_role, precedence_rank)`.
- `idx_extracted_contents_doc_seq` on `extracted_contents(document_id, sequence_order)`.
- `idx_source_refs_doc_page` on `source_references(document_id, page_number)`.
- `idx_extracted_values_target` on `extracted_values(target_type, target_id, resolution_state)`.
- `idx_pump_params_name_val` on `pump_parameters(parameter_name)` (supports cross-tender analytics).
- `idx_bid_conditions_tender_cat` on `bid_conditions(tender_id, category, extraction_status)` and `idx_bid_conditions_parent` on `bid_conditions(parent_condition_id)` (Flyway `V5`).
- `idx_bid_doc_reqs_tender_lvl` on `bid_document_requirements(tender_id, requirement_level)` (Flyway `V5`).
- `idx_warnings_tender_severity` on `validation_warnings(tender_id, severity, warning_type)`.
- `idx_corrigenda_tender_seq` on `corrigenda(tender_id, sequence_order)` and `uq_corrigenda_tender_doc` on `corrigenda(tender_id, document_id)` (Flyway `V4`).
- `idx_extracted_values_corrigendum` on `extracted_values(corrigendum_id)` (Flyway `V4`).
- `idx_amendment_items_corrigendum` on `amendment_items(corrigendum_id, association_status)` and `idx_amendment_items_target` on `amendment_items(target_type, target_id)` (Flyway `V4`).
- `idx_resolution_decisions_tender_target` on `resolution_decisions(tender_id, target_type, target_id)` (Flyway `V4`).

---

## 5. Source Reference Preservation Matrix

| Document Type | Populated `SourceReference` Fields |
|---|---|
| Digital PDF text | `document_id`, `source_type=PDF_TEXT`, `page_number`, `section_name`, `clause_number`, `raw_excerpt` |
| Digital PDF table | `document_id`, `source_type=PDF_TABLE`, `page_number`, `section_name`, `table_index`, `row_index`, `column_index`, `raw_excerpt` |
| Excel (`.xlsx`) | `document_id`, `source_type=EXCEL_CELL`, `sheet_name`, `cell_coordinate`, `row_index`, `column_index`, `raw_excerpt` |
| Scanned PDF / Image | `document_id`, `source_type=OCR_BLOCK`, `page_number`, `section_name`, `clause_number`, `raw_excerpt`, `extraction_confidence` |
