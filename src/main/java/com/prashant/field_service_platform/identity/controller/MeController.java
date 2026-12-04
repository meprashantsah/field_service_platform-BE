package com.prashant.field_service_platform.identity.controller;

import com.prashant.field_service_platform.branch.BranchFacade;
import com.prashant.field_service_platform.branch.BranchView;
import com.prashant.field_service_platform.identity.dto.MeResponse;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
class MeController {

  private final BranchFacade branches;

  @GetMapping
  @PreAuthorize("isAuthenticated()")
  MeResponse me() {
    CurrentUser user = CurrentUser.current();
    Map<UUID, BranchView> byId =
        branches.findAllById(user.branches().keySet()).stream()
            .collect(Collectors.toMap(BranchView::id, Function.identity()));
    return MeResponse.from(user, byId);
  }
}
