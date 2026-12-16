package com.paypulse.backend.admin.service;

import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.identity.domain.Role;
import com.paypulse.backend.identity.domain.User;
import com.paypulse.backend.identity.repo.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * User administration (create, change role, activate/deactivate). Every
 * mutation writes an audit row. Only ADMIN reaches these endpoints.
 */
@Service
public class AdminUserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    public AdminUserService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                            AuditService auditService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    public record CreateUserCommand(String fullName, String email, String phoneNumber, Role role, String password) {
    }

    @Transactional(readOnly = true)
    public Page<User> list(Pageable pageable) {
        return userRepository.findAll(pageable);
    }

    @Transactional
    public User create(CreateUserCommand command, UUID actorId) {
        String email = command.email() == null ? null : command.email().trim().toLowerCase();
        if (email == null || email.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Email is required");
        }
        if (command.password() == null || command.password().length() < 8) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Password must be at least 8 characters");
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ApiException(ErrorCode.CONFLICT, "A user with that email already exists");
        }
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setFullName(command.fullName());
        user.setEmail(email);
        user.setPhoneNumber(command.phoneNumber());
        user.setPasswordHash(passwordEncoder.encode(command.password()));
        user.setRole(command.role());
        user.setActive(true);
        userRepository.save(user);

        auditService.record(actorId, "USER", "USER_CREATED", "USER", user.getId(), null, null,
                "{\"role\":\"" + user.getRole().name() + "\"}");
        return user;
    }

    @Transactional
    public User changeRole(UUID userId, Role role, UUID actorId, String reason) {
        User user = requireUser(userId);
        Role before = user.getRole();
        user.setRole(role);
        userRepository.save(user);
        auditService.record(actorId, "USER", "USER_ROLE_CHANGED", "USER", userId, reason,
                "{\"role\":\"" + before.name() + "\"}", "{\"role\":\"" + role.name() + "\"}");
        return user;
    }

    @Transactional
    public User setActive(UUID userId, boolean active, UUID actorId, String reason) {
        User user = requireUser(userId);
        boolean before = user.isActive();
        user.setActive(active);
        userRepository.save(user);
        auditService.record(actorId, "USER", active ? "USER_ACTIVATED" : "USER_DEACTIVATED", "USER", userId, reason,
                "{\"active\":" + before + "}", "{\"active\":" + active + "}");
        return user;
    }

    private User requireUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown user"));
    }
}
