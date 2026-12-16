ALTER TABLE customers
    ADD COLUMN IF NOT EXISTS id_document_data         BYTEA,
    ADD COLUMN IF NOT EXISTS id_document_content_type TEXT,
    ADD COLUMN IF NOT EXISTS id_document_filename     TEXT,
    ADD COLUMN IF NOT EXISTS id_document_sha256       TEXT,
    ADD COLUMN IF NOT EXISTS id_document_uploaded_at  TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS id_document_uploaded_by  UUID;
