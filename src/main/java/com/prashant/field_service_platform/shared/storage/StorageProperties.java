package com.prashant.field_service_platform.shared.storage;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings under {@code app.storage}. The public endpoint is the address clients can reach (it is
 * part of what a signed URL covers); leave it empty when it is the same as the endpoint.
 */
@ConfigurationProperties("app.storage")
public record StorageProperties(
    String endpoint,
    @Nullable String publicEndpoint,
    @DefaultValue("field-service-evidence") String bucket,
    String accessKey,
    String secretKey,
    @DefaultValue("us-east-1") String region) {

  public StorageProperties {
    if (accessKey == null || accessKey.isBlank() || secretKey == null || secretKey.isBlank()) {
      throw new IllegalArgumentException(
          "app.storage.access-key and secret-key (STORAGE_ACCESS_KEY, STORAGE_SECRET_KEY) are"
              + " required");
    }
  }

  public String clientEndpoint() {
    return publicEndpoint == null || publicEndpoint.isBlank() ? endpoint : publicEndpoint;
  }
}
