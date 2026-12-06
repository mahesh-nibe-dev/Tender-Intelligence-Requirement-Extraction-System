-- Phase 6: Bid Eligibility, Qualification, Submission Conditions & Document Requirements.

CREATE TABLE bid_conditions (
    id UUID PRIMARY KEY,
    tender_id UUID NOT NULL,
    parent_condition_id UUID,
    condition_code VARCHAR(64) NOT NULL,
    category VARCHAR(48) NOT NULL,
    sub_type VARCHAR(64),
    title VARCHAR(256) NOT NULL,
    original_text TEXT NOT NULL,
    structured_summary TEXT NOT NULL,
    requirement_level VARCHAR(24) NOT NULL,
    applicability VARCHAR(32) NOT NULL,
    logical_operator VARCHAR(16) NOT NULL,
    group_order INTEGER NOT NULL DEFAULT 0,
    threshold_operator VARCHAR(16),
    threshold_wording TEXT,
    amount_numeric NUMERIC(18,2),
    currency_code VARCHAR(16),
    normalized_amount NUMERIC(18,2),
    percentage_value NUMERIC(7,4),
    duration_value INTEGER,
    duration_unit VARCHAR(24),
    required_count INTEGER,
    financial_year_range VARCHAR(64),
    event_date_type VARCHAR(48),
    event_timestamp_text VARCHAR(128),
    location_text VARCHAR(256),
    payment_methods VARCHAR(256),
    exceptions_exemptions TEXT,
    clause_number VARCHAR(64),
    extraction_status VARCHAR(32) NOT NULL,
    confidence NUMERIC(5,4),
    evidence_text TEXT,
    interpretation_notes TEXT,
    effective_value_id UUID,
    primary_source_reference_id UUID,
    CONSTRAINT fk_bid_conditions_tender
        FOREIGN KEY (tender_id) REFERENCES tenders (id) ON DELETE CASCADE,
    CONSTRAINT fk_bid_conditions_parent
        FOREIGN KEY (parent_condition_id) REFERENCES bid_conditions (id) ON DELETE CASCADE,
    CONSTRAINT fk_bid_conditions_effective_val
        FOREIGN KEY (effective_value_id) REFERENCES extracted_values (id) ON DELETE SET NULL,
    CONSTRAINT fk_bid_conditions_primary_source
        FOREIGN KEY (primary_source_reference_id) REFERENCES source_references (id) ON DELETE SET NULL,
    CONSTRAINT uq_bid_condition_code UNIQUE (tender_id, condition_code)
);

CREATE INDEX idx_bid_conditions_tender_cat
    ON bid_conditions (tender_id, category, extraction_status);

CREATE INDEX idx_bid_conditions_parent
    ON bid_conditions (parent_condition_id);

CREATE TABLE bid_document_requirements (
    id UUID PRIMARY KEY,
    tender_id UUID NOT NULL,
    bid_condition_id UUID,
    requirement_code VARCHAR(64) NOT NULL,
    document_name VARCHAR(256) NOT NULL,
    purpose VARCHAR(512),
    requirement_level VARCHAR(24) NOT NULL,
    applicable_bidder_category VARCHAR(32) NOT NULL,
    related_criterion VARCHAR(256),
    issuing_authority VARCHAR(256),
    submission_stage VARCHAR(128),
    clause_number VARCHAR(64),
    original_wording TEXT NOT NULL,
    extraction_status VARCHAR(32) NOT NULL,
    confidence NUMERIC(5,4),
    interpretation_notes TEXT,
    primary_source_reference_id UUID,
    CONSTRAINT fk_bid_doc_reqs_tender
        FOREIGN KEY (tender_id) REFERENCES tenders (id) ON DELETE CASCADE,
    CONSTRAINT fk_bid_doc_reqs_condition
        FOREIGN KEY (bid_condition_id) REFERENCES bid_conditions (id) ON DELETE SET NULL,
    CONSTRAINT fk_bid_doc_reqs_source_ref
        FOREIGN KEY (primary_source_reference_id) REFERENCES source_references (id) ON DELETE SET NULL,
    CONSTRAINT uq_bid_doc_req_code UNIQUE (tender_id, requirement_code)
);

CREATE INDEX idx_bid_doc_reqs_tender_lvl
    ON bid_document_requirements (tender_id, requirement_level);
