package com.prashant.field_service_platform.shared.storage;

import java.net.URI;
import java.time.Duration;
import java.util.Optional;

/**
 * Where uploaded files live. Clients upload and download straight to the store with short-lived
 * signed URLs; the app only signs, checks and deletes. Swap the adapter without touching callers.
 */
public interface FileStorage {

  /** A URL that accepts one {@code PUT} of this content type until the time runs out. */
  URI presignUpload(String key, String contentType, Duration validFor);

  URI presignDownload(String key, Duration validFor);

  /** What is stored under the key, or empty when nothing is there. */
  Optional<StoredObject> stat(String key);

  /** SHA-256 of the stored bytes as lower-case hex (reads the whole object). */
  String sha256(String key);

  void delete(String key);
}
