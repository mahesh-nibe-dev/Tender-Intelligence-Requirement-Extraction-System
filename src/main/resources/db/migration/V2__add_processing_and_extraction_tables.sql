-- Align precedence_rank with documented 1-8 contractual precedence hierarchy
-- (NULL represents unclassified documents before classification, preserving Phase 2 rows that stored 9).
ALTER TABLE tender_documents ALTER COLUMN precedence_rank DROP NOT NULL;

UPDATE tender_documents
SET precedence_rank = NULL
WHERE precedence_rank = 9;

ALTER TABLE tender_documents
    ADD CONSTRAINT chk_tender_documents_precedence_rank
    CHECK (precedence_rank IS NULL OR precedence_rank BETWEEN 1 AND 8);

-- Track document-level processing lifecycle separately from upload ingestion status.
ALTER TABLE tender_documents ADD COLUMN processing_status VARCHAR(32) NOT NULL DEFAULT 'PENDING';
ALTER TABLE tender_documents ADD COLUMN processing_error TEXT;

CREATE INDEX idx_tender_documents_processing_status
    ON tender_documents (tender_id, ingestion_status, processing_status);

-- Canonical source-coordinate ledger.
CREATE TABLE source_references (
    id UUID PRIMARY KEY,
    tender_id UUID NOT NULL,
    document_id UUID NOT NULL,
    source_type VARCHAR(32) NOT NULL,
    page_number INTEGER,
    section_name VARCHAR(256),
    clause_number VARCHAR(64),
    table_index INTEGER,
    row_index INTEGER,
    column_index INTEGER,
    sheet_name VARCHAR(128),
    cell_coordinate VARCHAR(32),
    raw_excerpt TEXT NOT NULL,
    extraction_confidence NUMERIC(5,4),
    CONSTRAINT fk_source_references_tender
        FOREIGN KEY (tender_id) REFERENCES tenders (id) ON DELETE CASCADE,
    CONSTRAINT fk_source_references_document
        FOREIGN KEY (document_id) REFERENCES tender_documents (id) ON DELETE CASCADE
);

CREATE INDEX idx_source_refs_doc_page
    ON source_references (document_id, page_number);

CREATE INDEX idx_source_refs_doc_sheet
    ON source_references (document_id, sheet_name);

-- Normalized structural content segments extracted from PDF, Excel, Image, and OCR processors.
CREATE TABLE extracted_contents (
    id UUID PRIMARY KEY,
    tender_id UUID NOT NULL,
    document_id UUID NOT NULL,
    source_reference_id UUID NOT NULL,
    content_kind VARCHAR(32) NOT NULL,
    extraction_method VARCHAR(32) NOT NULL,
    processing_status VARCHAR(32) NOT NULL,
    sequence_order INTEGER NOT NULL,
    raw_text TEXT NOT NULL,
    structured_payload TEXT,
    ocr_used BOOLEAN NOT NULL,
    CONSTRAINT fk_extracted_contents_tender
        FOREIGN KEY (tender_id) REFERENCES tenders (id) ON DELETE CASCADE,
    CONSTRAINT fk_extracted_contents_document
        FOREIGN KEY (document_id) REFERENCES tender_documents (id) ON DELETE CASCADE,
    CONSTRAINT fk_extracted_contents_source_ref
        FOREIGN KEY (source_reference_id) REFERENCES source_references (id) ON DELETE CASCADE
);

CREATE INDEX idx_extracted_contents_doc_seq
    ON extracted_contents (document_id, sequence_order);
