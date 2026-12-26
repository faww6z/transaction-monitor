ALTER TABLE investigation_tool_events
    ADD COLUMN origin VARCHAR(16) NOT NULL DEFAULT 'MODEL' CHECK (origin IN ('MODEL', 'APPLICATION'));
