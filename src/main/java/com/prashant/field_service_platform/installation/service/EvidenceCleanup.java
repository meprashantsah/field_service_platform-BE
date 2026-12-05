package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.installation.repository.InstallationEvidenceRepository;
import com.prashant.field_service_platform.shared.storage.FileStorage;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Removes evidence slots that were never confirmed, and their files. */
@Slf4j
@Component
@RequiredArgsConstructor
public class EvidenceCleanup {

  static final Duration UNCONFIRMED_LIFETIME = Duration.ofHours(24);

  private final InstallationEvidenceRepository evidence;
  private final FileStorage storage;
  private final TransactionTemplate tx;
  private final Clock clock;

  @Scheduled(fixedDelay = 1, initialDelay = 1, timeUnit = TimeUnit.HOURS)
  void scheduled() {
    purgeUnconfirmed();
  }

  /** Slots go first (one transaction), then the files; a failed delete only leaves a stray file. */
  public int purgeUnconfirmed() {
    List<String> keys =
        Objects.requireNonNull(
            tx.execute(status ->
                evidence.deleteUnconfirmedBefore(clock.instant().minus(UNCONFIRMED_LIFETIME))));
    for (String key : keys) {
      try {
        storage.delete(key);
      } catch (RuntimeException e) {
        log.warn("Could not delete unconfirmed evidence file {}", key, e);
      }
    }
    if (!keys.isEmpty()) {
      log.info("Removed {} unconfirmed evidence slots", keys.size());
    }
    return keys.size();
  }
}
