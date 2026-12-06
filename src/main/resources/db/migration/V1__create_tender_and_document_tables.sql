CREATE TABLE tenders (
    id UUID PRIMARY KEY,
    tender_reference_number VARCHAR(128),
    title VARCHAR(512),
    issuing_authority VARCHAR(256),
    status VARCHAR(32) NOT NULL,
    processing_stage VARCHAR(64),
    error_message TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_tenders_status_created ON tenders (status, created_at DESC);

CREATE TABLE tender_documents (
    id UUID PRIMARY KEY,
    tender_id UUID NOT NULL,
    original_filename VARCHAR(512) NOT NULL,
    file_extension VARCHAR(16) NOT NULL,
    content_type VARCHAR(128) NOT NULL,
    file_size_bytes BIGINT NOT NULL CHECK (file_size_bytes >= 0),
    sha256_checksum VARCHAR(64),
    active_checksum VARCHAR(64),
    storage_key VARCHAR(1024),
    document_role VARCHAR(48) NOT NULL,
    precedence_rank SMALLINT NOT NULL CHECK (precedence_rank BETWEEN 1 AND 9),
    corrigendum_sequence INTEGER,
    page_count INTEGER,
    ingestion_status VARCHAR(32) NOT NULL,
    failure_reason TEXT,
    uploaded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_tender_documents_tender
        FOREIGN KEY (tender_id) REFERENCES tenders (id) ON DELETE CASCADE,
    CONSTRAINT uq_tender_doc_active_checksum
        UNIQUE (tender_id, active_checksum)
);

CREATE INDEX idx_tender_documents_tender_status
    ON tender_documents (tender_id, ingestion_status);

CREATE INDEX idx_tender_documents_tender_role
    ON tender_documents (tender_id, document_role, precedence_rank);
