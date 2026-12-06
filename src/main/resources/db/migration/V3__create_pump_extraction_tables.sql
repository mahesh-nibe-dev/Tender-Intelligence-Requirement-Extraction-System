-- Phase 4: Pump Requirement Extraction tables (pump_requirements, pump_parameters, extracted_values, validation_warnings).

CREATE TABLE pump_requirements (
    id UUID PRIMARY KEY,
    tender_id UUID NOT NULL,
    pump_code VARCHAR(64) NOT NULL,
    pump_name VARCHAR(256) NOT NULL,
    pump_tag VARCHAR(128),
    pump_category VARCHAR(64) NOT NULL,
    configuration VARCHAR(256),
    quantity_value INTEGER,
    quantity_status VARCHAR(32) NOT NULL,
    working_count INTEGER,
    standby_count INTEGER,
    quantity_source_wording VARCHAR(256),
    classification_confidence NUMERIC(5,4),
    classification_evidence TEXT,
    special_requirements TEXT,
    primary_source_reference_id UUID,
    CONSTRAINT fk_pump_requirements_tender
        FOREIGN KEY (tender_id) REFERENCES tenders (id) ON DELETE CASCADE,
    CONSTRAINT fk_pump_requirements_primary_source
        FOREIGN KEY (primary_source_reference_id) REFERENCES source_references (id) ON DELETE SET NULL,
    CONSTRAINT uq_pump_code UNIQUE (tender_id, pump_code)
);

CREATE INDEX idx_pump_requirements_tender_cat
    ON pump_requirements (tender_id, pump_category);

CREATE TABLE pump_parameters (
    id UUID PRIMARY KEY,
    pump_requirement_id UUID NOT NULL,
    parameter_group VARCHAR(32) NOT NULL,
    parameter_name VARCHAR(128) NOT NULL,
    display_label VARCHAR(256) NOT NULL,
    effective_value_id UUID,
    extraction_status VARCHAR(32) NOT NULL,
    CONSTRAINT fk_pump_parameters_pump
        FOREIGN KEY (pump_requirement_id) REFERENCES pump_requirements (id) ON DELETE CASCADE,
    CONSTRAINT uq_pump_param_name UNIQUE (pump_requirement_id, parameter_group, parameter_name)
);

CREATE INDEX idx_pump_params_name_val
    ON pump_parameters (parameter_name);

CREATE TABLE extracted_values (
    id UUID PRIMARY KEY,
    tender_id UUID NOT NULL,
    source_reference_id UUID,
    target_type VARCHAR(32) NOT NULL,
    target_id UUID NOT NULL,
    raw_value TEXT NOT NULL,
    normalized_value TEXT,
    normalized_numeric NUMERIC(18,6),
    unit_original VARCHAR(64),
    unit_normalized VARCHAR(64),
    extraction_status VARCHAR(32) NOT NULL,
    precedence_rank SMALLINT,
    resolution_state VARCHAR(24) NOT NULL,
    supersedes_value_id UUID,
    confidence NUMERIC(5,4),
    evidence_text TEXT,
    interpretation_notes TEXT,
    CONSTRAINT fk_extracted_values_tender
        FOREIGN KEY (tender_id) REFERENCES tenders (id) ON DELETE CASCADE,
    CONSTRAINT fk_extracted_values_source_ref
        FOREIGN KEY (source_reference_id) REFERENCES source_references (id) ON DELETE SET NULL,
    CONSTRAINT fk_extracted_values_supersedes
        FOREIGN KEY (supersedes_value_id) REFERENCES extracted_values (id) ON DELETE SET NULL,
    CONSTRAINT chk_extracted_values_precedence
        CHECK (precedence_rank IS NULL OR precedence_rank BETWEEN 1 AND 8)
);

CREATE INDEX idx_extracted_values_target
    ON extracted_values (target_type, target_id, resolution_state);

CREATE INDEX idx_extracted_values_tender_target
    ON extracted_values (tender_id, target_type);

ALTER TABLE pump_parameters
    ADD CONSTRAINT fk_pump_params_effective_val
    FOREIGN KEY (effective_value_id) REFERENCES extracted_values (id) ON DELETE SET NULL;

CREATE TABLE validation_warnings (
    id UUID PRIMARY KEY,
    tender_id UUID NOT NULL,
    severity VARCHAR(16) NOT NULL,
    warning_type VARCHAR(48) NOT NULL,
    target_type VARCHAR(32),
    target_id UUID,
    message TEXT NOT NULL,
    details_json TEXT,
    primary_source_reference_id UUID,
    secondary_source_reference_id UUID,
    CONSTRAINT fk_validation_warnings_tender
        FOREIGN KEY (tender_id) REFERENCES tenders (id) ON DELETE CASCADE,
    CONSTRAINT fk_validation_warnings_primary_src
        FOREIGN KEY (primary_source_reference_id) REFERENCES source_references (id) ON DELETE SET NULL,
    CONSTRAINT fk_validation_warnings_secondary_src
        FOREIGN KEY (secondary_source_reference_id) REFERENCES source_references (id) ON DELETE SET NULL
);

CREATE INDEX idx_warnings_tender_severity
    ON validation_warnings (tender_id, severity, warning_type);
