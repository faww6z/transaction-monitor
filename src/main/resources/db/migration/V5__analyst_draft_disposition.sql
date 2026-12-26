ALTER TABLE alert_events
    ADD COLUMN investigation_run_id BIGINT REFERENCES investigation_runs (id),
    ADD COLUMN draft_disposition VARCHAR(16) CHECK (draft_disposition IN ('ACCEPTED', 'REJECTED')),
    ADD CONSTRAINT alert_event_draft_review_pair CHECK (
        (investigation_run_id IS NULL AND draft_disposition IS NULL)
        OR (investigation_run_id IS NOT NULL AND draft_disposition IS NOT NULL)
    );
