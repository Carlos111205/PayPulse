package com.paypulse.backend.admin.web;

import com.paypulse.backend.admin.service.AdminUserService;
import com.paypulse.backend.identity.domain.Role;
import com.paypulse.backend.identity.domain.User;
import com.paypulse.backend.security.AppUserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * User management for the admin console (ADMIN only): list, create, change
 * role, activate/deactivate.
 */
@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    public record CreateUserRequest(@NotBlank String fullName, @NotBlank @Email String email,
                                    String phoneNumber, @NotNull Role role, @NotBlank String password) {
    }

    public record ChangeRoleRequest(@NotNull Role role, String reason) {
    }

    public record SetActiveRequest(boolean active, String reason) {
    }

    public record UserResponse(UUID id, String fullName, String email, String phoneNumber, String role,
                               boolean active) {
        static UserResponse of(User u) {
            return new UserResponse(u.getId(), u.getFullName(), u.getEmail(), u.getPhoneNumber(),
                    u.getRole().name(), u.isActive());
        }
    }

    @GetMapping
    public Page<UserResponse> list(@RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "25") int size) {
        return adminUserService.list(PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200),
                Sort.by(Sort.Direction.ASC, "fullName"))).map(UserResponse::of);
    }

    @PostMapping
    public UserResponse create(@AuthenticationPrincipal AppUserPrincipal principal,
                               @Valid @RequestBody CreateUserRequest request) {
        User user = adminUserService.create(new AdminUserService.CreateUserCommand(
                request.fullName(), request.email(), request.phoneNumber(), request.role(), request.password()),
                principal.id());
        return UserResponse.of(user);
    }

    @PutMapping("/{userId}/role")
    public UserResponse changeRole(@AuthenticationPrincipal AppUserPrincipal principal,
                                   @PathVariable UUID userId,
                                   @Valid @RequestBody ChangeRoleRequest request) {
        return UserResponse.of(adminUserService.changeRole(userId, request.role(), principal.id(),
                request.reason()));
    }

    @PutMapping("/{userId}/active")
    public UserResponse setActive(@AuthenticationPrincipal AppUserPrincipal principal,
                                  @PathVariable UUID userId,
                                  @RequestBody SetActiveRequest request) {
        return UserResponse.of(adminUserService.setActive(userId, request.active(), principal.id(),
                request.reason()));
    }
}
