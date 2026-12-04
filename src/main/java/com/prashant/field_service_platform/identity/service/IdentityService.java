package com.prashant.field_service_platform.identity.service;

import com.prashant.field_service_platform.identity.IdentityFacade;
import com.prashant.field_service_platform.identity.UserView;
import com.prashant.field_service_platform.identity.domain.User;
import com.prashant.field_service_platform.identity.repository.GrantLookup;
import com.prashant.field_service_platform.identity.repository.UserRepository;
import com.prashant.field_service_platform.shared.security.CurrentUser.BranchAccess;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class IdentityService implements IdentityFacade {

  private final UserRepository users;
  private final GrantLookup grants;

  @Override
  public boolean holdsPermission(UUID userId, UUID branchId, String permission) {
    if (!users.findById(userId).filter(User::isActive).isPresent()) {
      return false;
    }
    BranchAccess access = grants.findBranchAccess(userId).get(branchId);
    return access != null && access.permissions().contains(permission);
  }

  @Override
  public List<UserView> findUsersWith(UUID branchId, String permission) {
    return grants.findUsersHolding(branchId, permission);
  }
}
