-- Phase 5: Corrigendum identification, amendment association, precedence resolution, and audit trail.

CREATE TABLE corrigenda (
    id UUID PRIMARY KEY,
    tender_id UUID NOT NULL,
    document_id UUID NOT NULL,
    corrigendum_type VARCHAR(32) NOT NULL,
    corrigendum_number VARCHAR(64),
    issue_date DATE,
    sequence_order INTEGER NOT NULL,
    title VARCHAR(512),
    classification_confidence NUMERIC(5,4),
    classification_evidence TEXT,
    source_reference_id UUID,
    CONSTRAINT fk_corrigenda_tender
        FOREIGN KEY (tender_id) REFERENCES tenders (id) ON DELETE CASCADE,
    CONSTRAINT fk_corrigenda_document
        FOREIGN KEY (document_id) REFERENCES tender_documents (id) ON DELETE CASCADE,
    CONSTRAINT fk_corrigenda_source_ref
        FOREIGN KEY (source_reference_id) REFERENCES source_references (id) ON DELETE SET NULL,
    CONSTRAINT uq_corrigenda_tender_doc UNIQUE (tender_id, document_id)
);

CREATE INDEX idx_corrigenda_tender_seq
    ON corrigenda (tender_id, sequence_order);

ALTER TABLE extracted_values
    ADD COLUMN corrigendum_id UUID;

ALTER TABLE extracted_values
    ADD CONSTRAINT fk_extracted_values_corrigendum
    FOREIGN KEY (corrigendum_id) REFERENCES corrigenda (id) ON DELETE SET NULL;

CREATE INDEX idx_extracted_values_corrigendum
    ON extracted_values (corrigendum_id);

CREATE TABLE amendment_items (
    id UUID PRIMARY KEY,
    tender_id UUID NOT NULL,
    corrigendum_id UUID NOT NULL,
    source_reference_id UUID,
    amendment_action VARCHAR(32) NOT NULL,
    target_type VARCHAR(32),
    target_id UUID,
    target_pump_tag VARCHAR(128),
    target_pump_name VARCHAR(256),
    target_parameter_name VARCHAR(128),
    target_clause_reference VARCHAR(128),
    original_text_excerpt TEXT NOT NULL,
    revised_raw_value TEXT,
    revised_normalized_value TEXT,
    revised_unit VARCHAR(64),
    clarification_notes TEXT,
    association_status VARCHAR(32) NOT NULL,
    association_confidence NUMERIC(5,4),
    association_evidence TEXT,
    generated_value_id UUID,
    CONSTRAINT fk_amendment_items_tender
        FOREIGN KEY (tender_id) REFERENCES tenders (id) ON DELETE CASCADE,
    CONSTRAINT fk_amendment_items_corrigendum
        FOREIGN KEY (corrigendum_id) REFERENCES corrigenda (id) ON DELETE CASCADE,
    CONSTRAINT fk_amendment_items_source_ref
        FOREIGN KEY (source_reference_id) REFERENCES source_references (id) ON DELETE SET NULL,
    CONSTRAINT fk_amendment_items_gen_val
        FOREIGN KEY (generated_value_id) REFERENCES extracted_values (id) ON DELETE SET NULL
);

CREATE INDEX idx_amendment_items_corrigendum
    ON amendment_items (corrigendum_id, association_status);

CREATE INDEX idx_amendment_items_target
    ON amendment_items (target_type, target_id);

CREATE TABLE resolution_decisions (
    id UUID PRIMARY KEY,
    tender_id UUID NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id UUID NOT NULL,
    logical_requirement_label VARCHAR(512) NOT NULL,
    resolution_status VARCHAR(32) NOT NULL,
    rule_applied VARCHAR(64) NOT NULL,
    selected_effective_value_id UUID,
    previous_effective_value_id UUID,
    candidate_value_ids_json TEXT NOT NULL,
    precedence_comparison TEXT,
    amendment_relationship TEXT,
    explanation TEXT NOT NULL,
    ambiguity_notes TEXT,
    resolved_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_resolution_decisions_tender
        FOREIGN KEY (tender_id) REFERENCES tenders (id) ON DELETE CASCADE,
    CONSTRAINT fk_resolution_decisions_selected_val
        FOREIGN KEY (selected_effective_value_id) REFERENCES extracted_values (id) ON DELETE SET NULL,
    CONSTRAINT fk_resolution_decisions_prev_val
        FOREIGN KEY (previous_effective_value_id) REFERENCES extracted_values (id) ON DELETE SET NULL
);

CREATE INDEX idx_resolution_decisions_tender_target
    ON resolution_decisions (tender_id, target_type, target_id);
