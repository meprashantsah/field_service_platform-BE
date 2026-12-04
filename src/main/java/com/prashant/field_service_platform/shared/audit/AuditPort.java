package com.prashant.field_service_platform.shared.audit;

/**
 * Writes an audit record. It must be called inside the transaction of the change it describes, so
 * the record and the change commit or roll back together.
 */
public interface AuditPort {

  void record(AuditEntry entry);
}
