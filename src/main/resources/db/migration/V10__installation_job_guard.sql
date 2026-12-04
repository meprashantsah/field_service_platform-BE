-- =====================================================================
-- Module: installation   |   database guard for the job status transitions
-- The application enforces the same table (JobStatus); this is the last line of defence.
-- =====================================================================
CREATE FUNCTION installation_job_guard() RETURNS trigger AS $$
BEGIN
    IF NEW.status IS DISTINCT FROM OLD.status AND NOT (
           (OLD.status = 'SCHEDULED'   AND NEW.status IN ('ASSIGNED', 'CANCELLED'))
        OR (OLD.status = 'ASSIGNED'    AND NEW.status IN ('IN_PROGRESS', 'COMPLETED', 'CANCELLED'))
        OR (OLD.status = 'IN_PROGRESS' AND NEW.status IN ('COMPLETED', 'CANCELLED'))) THEN
        RAISE EXCEPTION 'illegal installation job status change % -> %', OLD.status, NEW.status
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_installation_job_guard
    BEFORE UPDATE ON installation_job
    FOR EACH ROW EXECUTE FUNCTION installation_job_guard();
