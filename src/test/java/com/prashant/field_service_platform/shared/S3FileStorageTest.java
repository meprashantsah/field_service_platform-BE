package com.prashant.field_service_platform.shared;

import static org.assertj.core.api.Assertions.assertThat;

import com.prashant.field_service_platform.shared.storage.FileStorage;
import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The storage port against a real S3-compatible store: signed upload, check, download, delete. */
class S3FileStorageTest extends AbstractPostgresIntegrationTest {

  private static final byte[] CONTENT = "pretend this is a photo".getBytes(StandardCharsets.UTF_8);

  private final HttpClient http = HttpClient.newHttpClient();

  @Autowired private FileStorage storage;

  @Test
  void aSignedUploadUrlStoresTheFileAndTheOtherCallsSeeIt() throws Exception {
    String key = "test/" + UUID.randomUUID();

    assertThat(storage.stat(key)).isEmpty();
    HttpResponse<String> put =
        http.send(
            HttpRequest.newBuilder(storage.presignUpload(key, "image/jpeg", Duration.ofMinutes(5)))
                .header("Content-Type", "image/jpeg")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(CONTENT))
                .build(),
            HttpResponse.BodyHandlers.ofString());

    assertThat(put.statusCode()).isEqualTo(200);
    assertThat(storage.stat(key))
        .hasValueSatisfying(stored -> {
          assertThat(stored.sizeBytes()).isEqualTo(CONTENT.length);
          assertThat(stored.contentType()).isEqualTo("image/jpeg");
        });
    assertThat(storage.sha256(key))
        .isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(CONTENT)));

    URI download = storage.presignDownload(key, Duration.ofMinutes(5));
    HttpResponse<byte[]> get =
        http.send(
            HttpRequest.newBuilder(download).build(), HttpResponse.BodyHandlers.ofByteArray());
    assertThat(get.statusCode()).isEqualTo(200);
    assertThat(get.body()).isEqualTo(CONTENT);

    storage.delete(key);
    assertThat(storage.stat(key)).isEmpty();
  }

  @Test
  void anUploadWithADifferentContentTypeThanSignedIsRefused() throws Exception {
    String key = "test/" + UUID.randomUUID();

    HttpResponse<String> put =
        http.send(
            HttpRequest.newBuilder(storage.presignUpload(key, "image/jpeg", Duration.ofMinutes(5)))
                .header("Content-Type", "application/pdf")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(CONTENT))
                .build(),
            HttpResponse.BodyHandlers.ofString());

    assertThat(put.statusCode()).isEqualTo(403);
    assertThat(storage.stat(key)).isEmpty();
  }
}
