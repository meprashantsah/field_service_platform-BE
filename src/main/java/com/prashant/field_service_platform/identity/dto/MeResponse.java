package com.prashant.field_service_platform.identity.dto;

import com.prashant.field_service_platform.branch.facade.BranchView;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record MeResponse(UUID id, String fullName, List<Grant> grants, List<String> permissions) {

  public record Grant(UUID branchId, String branchCode, String branchName, String role) {}

  public static MeResponse from(CurrentUser user, Map<UUID, BranchView> branchesById) {
    List<Grant> grants =
        user.branches().entrySet().stream()
            .flatMap(entry -> {
              BranchView branch = branchesById.get(entry.getKey());
              return entry.getValue().roles().stream()
                  .map(role ->
                      new Grant(
                          entry.getKey(),
                          branch == null ? null : branch.code(),
                          branch == null ? null : branch.name(),
                          role));
            })
            .sorted(Comparator.comparing(Grant::branchCode).thenComparing(Grant::role))
            .toList();
    return new MeResponse(
        user.userId(), user.fullName(), grants, user.permissions().stream().sorted().toList());
  }
}
