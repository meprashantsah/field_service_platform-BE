package com.prashant.field_service_platform.branch.service;

import com.prashant.field_service_platform.branch.facade.BranchFacade;
import com.prashant.field_service_platform.branch.facade.BranchView;
import com.prashant.field_service_platform.branch.repository.BranchRepository;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class BranchService implements BranchFacade {

  private final BranchRepository branches;

  @Override
  public List<BranchView> findAllById(Collection<UUID> ids) {
    return branches.findAllById(ids).stream()
        .map(b -> new BranchView(b.getId(), b.getCode(), b.getName(), b.getCity()))
        .toList();
  }
}
