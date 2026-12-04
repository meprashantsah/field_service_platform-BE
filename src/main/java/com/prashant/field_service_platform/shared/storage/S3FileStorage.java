package com.prashant.field_service_platform.shared.storage;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/** FileStorage on any S3-compatible store (RustFS in docker-compose, or AWS S3). */
@Slf4j
@Component
@EnableConfigurationProperties(StorageProperties.class)
class S3FileStorage implements FileStorage {

  private final String bucket;
  private final S3Client client;
  private final S3Presigner presigner;
  private final AtomicBoolean bucketReady = new AtomicBoolean();

  S3FileStorage(StorageProperties properties) {
    this.bucket = properties.bucket();
    var credentials =
        StaticCredentialsProvider.create(
            AwsBasicCredentials.create(properties.accessKey(), properties.secretKey()));
    var region = Region.of(properties.region());
    // Path-style URLs and no extra checksums: what S3-compatible stores handle most reliably.
    var s3Config = S3Configuration.builder().pathStyleAccessEnabled(true).build();
    this.client =
        S3Client.builder()
            .endpointOverride(URI.create(properties.endpoint()))
            .region(region)
            .credentialsProvider(credentials)
            .serviceConfiguration(s3Config)
            .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
            .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
            .httpClient(UrlConnectionHttpClient.create())
            .build();
    this.presigner =
        S3Presigner.builder()
            .endpointOverride(URI.create(properties.clientEndpoint()))
            .region(region)
            .credentialsProvider(credentials)
            .serviceConfiguration(s3Config)
            .build();
  }

  @Override
  public URI presignUpload(String key, String contentType, Duration validFor) {
    ensureBucket();
    var put = PutObjectRequest.builder().bucket(bucket).key(key).contentType(contentType).build();
    var request =
        PutObjectPresignRequest.builder().signatureDuration(validFor).putObjectRequest(put).build();
    return toUri(presigner.presignPutObject(request).url());
  }

  @Override
  public URI presignDownload(String key, Duration validFor) {
    var get = GetObjectRequest.builder().bucket(bucket).key(key).build();
    var request =
        GetObjectPresignRequest.builder().signatureDuration(validFor).getObjectRequest(get).build();
    return toUri(presigner.presignGetObject(request).url());
  }

  @Override
  public Optional<StoredObject> stat(String key) {
    try {
      HeadObjectResponse head = client.headObject(b -> b.bucket(bucket).key(key));
      return Optional.of(new StoredObject(head.contentLength(), head.contentType()));
    } catch (NoSuchKeyException e) {
      return Optional.empty();
    } catch (S3Exception e) {
      if (e.statusCode() == 404) {
        return Optional.empty();
      }
      throw e;
    }
  }

  @Override
  public String sha256(String key) {
    try (InputStream in =
        client.getObject(b -> b.bucket(bucket).key(key), ResponseTransformer.toInputStream())) {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] buffer = new byte[64 * 1024];
      for (int read = in.read(buffer); read != -1; read = in.read(buffer)) {
        digest.update(buffer, 0, read);
      }
      return HexFormat.of().formatHex(digest.digest());
    } catch (IOException | NoSuchAlgorithmException e) {
      throw new IllegalStateException("Could not read " + key + " from storage", e);
    }
  }

  @Override
  public void delete(String key) {
    client.deleteObject(b -> b.bucket(bucket).key(key));
  }

  /** The bucket is made on first use so the app starts even when storage is still booting. */
  private void ensureBucket() {
    if (bucketReady.get()) {
      return;
    }
    try {
      client.headBucket(b -> b.bucket(bucket));
    } catch (NoSuchBucketException e) {
      createBucket();
    } catch (S3Exception e) {
      if (e.statusCode() != 404) {
        throw e;
      }
      createBucket();
    }
    bucketReady.set(true);
  }

  private void createBucket() {
    client.createBucket(b -> b.bucket(bucket));
    log.info("Created storage bucket {}", bucket);
  }

  private static URI toUri(URL url) {
    return URI.create(url.toString());
  }
}
