package com.prashant.field_service_platform.identity.controller;

import com.prashant.field_service_platform.identity.dto.AddGrantRequest;
import com.prashant.field_service_platform.identity.dto.CreateUserRequest;
import com.prashant.field_service_platform.identity.dto.EngineerResponse;
import com.prashant.field_service_platform.identity.dto.LoginRequest;
import com.prashant.field_service_platform.identity.dto.MeResponse;
import com.prashant.field_service_platform.identity.dto.RefreshRequest;
import com.prashant.field_service_platform.identity.dto.TokenResponse;
import com.prashant.field_service_platform.identity.dto.UserResponse;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;

/** API documentation of the User endpoints; UserController implements it. */
interface UserApi {

  @Operation(
      tags = "Auth",
      operationId = "login",
      summary = "Exchange credentials for tokens",
      description = "Repeated failures lock the account for a while (`423`).",
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              content =
                  @Content(
                      examples =
                          @ExampleObject(
                              value =
                                  """
                                  {"email": "engineer1@example.test", "password": "<password>"}
                                  """))))
  @ApiResponse(responseCode = "200", description = "Tokens issued")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(
      responseCode = "401",
      description = "Invalid email or password (`INVALID_CREDENTIALS`)")
  @ApiResponse(responseCode = "423", description = "Account temporarily locked (`ACCOUNT_LOCKED`)")
  @SecurityRequirements
  TokenResponse login(LoginRequest request);

  @Operation(
      tags = "Auth",
      operationId = "refreshToken",
      summary = "Rotate the refresh token",
      description =
          "The old refresh token is revoked; presenting an old one again revokes the whole family.")
  @ApiResponse(responseCode = "200", description = "New token pair")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "401", description = "Unknown, expired or reused refresh token")
  @SecurityRequirements
  TokenResponse refresh(RefreshRequest request);

  @Operation(
      tags = "Auth",
      operationId = "logout",
      summary = "Revoke all of the caller's refresh tokens")
  @ApiResponse(responseCode = "204", description = "Logged out")
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  void logout();

  @Operation(
      tags = "Auth",
      operationId = "getCurrentUser",
      summary = "Current user, roles per branch and permissions")
  @ApiResponse(responseCode = "200", description = "Current user")
  @ApiResponse(responseCode = "401", description = ApiDocs.UNAUTHENTICATED)
  MeResponse me();

  @Operation(
      tags = "Users",
      operationId = "listUsers",
      summary = "Staff in the caller's branches (permission `user:manage`)",
      description =
          "Only people holding a grant in a branch the caller administers; only those grants are"
              + " shown.")
  @ApiResponse(responseCode = "200", description = "A page of users")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  PageResponse<UserResponse> list(@Nullable Integer page, @Nullable Integer size);

  @Operation(
      tags = "Installation",
      operationId = "listEngineersForBranch",
      summary = "Engineers who can be assigned in a branch (permission `installation:manage`)",
      description =
          "For the assign picker: active users holding `installation:complete` in the branch, by"
              + " name (at most 200). A branch the caller cannot manage is `404`.")
  @ApiResponse(responseCode = "200", description = "Engineers")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  List<EngineerResponse> engineers(UUID branchId);

  @Operation(
      tags = "Users",
      operationId = "createUser",
      summary = "Create a staff account with one role in one branch (permission `user:manage`)",
      description =
          """
          The administrator types a temporary password. `branchId` must be one of the caller's \
          administered branches, otherwise `404`. Email is unique, ignoring case \
          (`409 EMAIL_ALREADY_USED`).\
          """,
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              content =
                  @Content(
                      examples =
                          @ExampleObject(
                              value =
                                  """
                                  {
                                    "email": "new.engineer@example.test",
                                    "fullName": "Ravi Kumar",
                                    "phone": "+919800000099",
                                    "password": "TempPass#2026",
                                    "branchId": "0b9a4c52-6f4e-4c61-9d0c-4a1c2f6a1b01",
                                    "role": "FIELD_ENGINEER"
                                  }
                                  """))))
  @Parameter(
      name = ApiDocs.IDEMPOTENCY_KEY,
      in = ParameterIn.HEADER,
      description = ApiDocs.IDEMPOTENCY_KEY_HELP)
  @ApiResponse(responseCode = "201", description = "Created; `Location` is the new user's URL")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(responseCode = "409", description = "Email already used (`EMAIL_ALREADY_USED`)")
  ResponseEntity<UserResponse> create(CreateUserRequest request);

  @Operation(
      tags = "Users",
      operationId = "addUserGrant",
      summary = "Give a person a staff role (permission `user:manage`)",
      description =
          """
          Manager, office staff and field engineer each have exactly one branch, so this only works \
          for a person who has no staff role yet (for example an administrator); otherwise \
          `409 STAFF_ROLE_ALREADY_ASSIGNED`. Change the existing role instead.\
          """)
  @ApiResponse(responseCode = "201", description = "The updated user")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(responseCode = "409", description = ApiDocs.CONFLICT)
  ResponseEntity<UserResponse> addGrant(UUID userId, AddGrantRequest request);

  @Operation(
      tags = "Users",
      operationId = "changeUserGrant",
      summary = "Change a role's branch and/or role (permission `user:manage`)",
      description =
          """
          Sends the wanted branch and role; either or both may differ from today. Sending the \
          current values changes nothing. An administrator role and your own access cannot be \
          changed (`422`); the target branch must be one you administer (`404`). This is how a \
          person is moved to another branch, since a staff role has only one.\
          """)
  @ApiResponse(responseCode = "200", description = "The updated user")
  @ApiResponse(responseCode = "400", description = ApiDocs.BAD_REQUEST)
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(responseCode = "409", description = ApiDocs.CONFLICT)
  @ApiResponse(responseCode = "422", description = ApiDocs.UNPROCESSABLE)
  UserResponse changeGrant(UUID userId, UUID grantId, AddGrantRequest request);

  @Operation(
      tags = "Users",
      operationId = "removeUserGrant",
      summary = "Take a role away (permission `user:manage`)",
      description =
          "A person keeps at least one role (`409 LAST_GRANT_CANNOT_BE_REMOVED`); you cannot change"
              + " your own access (`422`).")
  @ApiResponse(responseCode = "204", description = "Removed")
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(responseCode = "409", description = ApiDocs.CONFLICT)
  @ApiResponse(responseCode = "422", description = ApiDocs.UNPROCESSABLE)
  ResponseEntity<Void> removeGrant(UUID userId, UUID grantId);

  @Operation(
      tags = "Users",
      operationId = "disableUser",
      summary = "Disable an account and sign it out everywhere (permission `user:manage`)",
      description = "Idempotent. You cannot disable yourself (`422 CANNOT_DISABLE_YOURSELF`).")
  @ApiResponse(responseCode = "200", description = "The updated user")
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  @ApiResponse(responseCode = "422", description = ApiDocs.UNPROCESSABLE)
  UserResponse disable(UUID userId);

  @Operation(
      tags = "Users",
      operationId = "enableUser",
      summary = "Re-enable a disabled account (permission `user:manage`)",
      description = "Idempotent. Also clears any failed-login lock.")
  @ApiResponse(responseCode = "200", description = "The updated user")
  @ApiResponse(responseCode = "403", description = ApiDocs.FORBIDDEN)
  @ApiResponse(responseCode = "404", description = ApiDocs.NOT_FOUND)
  UserResponse enable(UUID userId);
}
