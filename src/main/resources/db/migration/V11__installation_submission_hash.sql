-- Phase 04: a sync_id reused with different content must be refused, so keep a hash of the request.
-- Safe as NOT NULL: no submissions can exist before this phase.
ALTER TABLE installation_completion_submission
    ADD COLUMN request_hash varchar(64) NOT NULL;
