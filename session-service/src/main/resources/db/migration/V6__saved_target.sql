CREATE INDEX saved_target ON session_reference(target,session_id) WHERE data IS NOT NULL;
