package com.prashant.field_service_platform.identity.domain;

import com.prashant.field_service_platform.identity.enums.UserStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;
import org.jspecify.annotations.Nullable;

/** A staff account that can log in. Admins create and disable them; the dev seed adds some too. */
@Entity
@Table(name = "identity_user")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {

  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private UUID id;

  private String email;

  @Column(name = "password_hash")
  private String passwordHash;

  @Column(name = "full_name")
  private String fullName;

  private @Nullable String phone;

  @Enumerated(EnumType.STRING)
  private UserStatus status;

  @Column(name = "failed_login_count")
  private int failedLoginCount;

  @Column(name = "locked_until")
  private Instant lockedUntil;

  @Column(name = "last_login_at")
  private Instant lastLoginAt;

  @Column(name = "updated_at")
  private Instant updatedAt;

  @Version private long version;

  @Builder(access = AccessLevel.PRIVATE)
  private User(
      String email, String passwordHash, String fullName, @Nullable String phone, Instant now) {
    this.email = email;
    this.passwordHash = passwordHash;
    this.fullName = fullName;
    this.phone = phone;
    this.status = UserStatus.ACTIVE;
    this.updatedAt = now;
  }

  /** A new active account; the password arrives already hashed. */
  public static User create(
      String email, String passwordHash, String fullName, @Nullable String phone, Instant now) {
    return User.builder()
        .email(email)
        .passwordHash(passwordHash)
        .fullName(fullName)
        .phone(phone)
        .now(now)
        .build();
  }

  /** The person can no longer sign in; their history stays. */
  public void disable(Instant now) {
    status = UserStatus.DISABLED;
    updatedAt = now;
  }

  /** Back to active, and any login lock is cleared so they can sign in straight away. */
  public void enable(Instant now) {
    status = UserStatus.ACTIVE;
    failedLoginCount = 0;
    lockedUntil = null;
    updatedAt = now;
  }

  public boolean isActive() {
    return status == UserStatus.ACTIVE;
  }

  public boolean isLockedOut(Instant now) {
    return lockedUntil != null && lockedUntil.isAfter(now);
  }

  public void loginSucceeded(Instant now) {
    failedLoginCount = 0;
    lockedUntil = null;
    lastLoginAt = now;
    updatedAt = now;
  }

  /** Counts a failure; at the limit the account locks and the counter starts again afterwards. */
  public void loginFailed(Instant now, int maxFailures, Duration lockFor) {
    failedLoginCount++;
    if (failedLoginCount >= maxFailures) {
      lockedUntil = now.plus(lockFor);
      failedLoginCount = 0;
    }
    updatedAt = now;
  }
}
