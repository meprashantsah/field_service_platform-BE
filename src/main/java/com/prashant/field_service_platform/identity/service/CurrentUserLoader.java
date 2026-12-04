package com.prashant.field_service_platform.identity.service;

import com.prashant.field_service_platform.identity.domain.User;
import com.prashant.field_service_platform.identity.repository.GrantLookup;
import com.prashant.field_service_platform.identity.repository.UserRepository;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Builds the {@link CurrentUser} for a request from the database (user must be active). */
@Service
@RequiredArgsConstructor
public class CurrentUserLoader {

  private final UserRepository users;
  private final GrantLookup grants;

  @Transactional(readOnly = true)
  public Optional<CurrentUser> load(UUID userId) {
    return users
        .findById(userId)
        .filter(User::isActive)
        .map(user ->
            new CurrentUser(user.getId(), user.getFullName(), grants.findBranchAccess(userId)));
  }
}
