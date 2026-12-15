package org.delcom.ifs25002proyekpbo2026springboot.usecase;

import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DuplicateUsernameException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.ForbiddenActionException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AuditLog;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AuditLogRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.PasswordHasher;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.UserRepository;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public class UserAdminUseCase {
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final PasswordHasher passwordHasher;

    public UserAdminUseCase(
            UserRepository userRepository,
            AuditLogRepository auditLogRepository,
            PasswordHasher passwordHasher
    ) {
        this.userRepository = Objects.requireNonNull(userRepository);
        this.auditLogRepository = Objects.requireNonNull(auditLogRepository);
        this.passwordHasher = Objects.requireNonNull(passwordHasher);
    }

    public List<User> listUsers(Role actorRole) {
        requireAdmin(actorRole);
        return userRepository.findAllOrderByCreatedAtDesc();
    }

    public User createUser(
            User actor,
            String username,
            String email,
            String displayName,
            String rawPassword,
            Role targetRole
    ) {
        if (actor == null) {
            throw new ForbiddenActionException("Hanya Admin yang dapat mengelola pengguna.");
        }
        requireAdmin(actor.role());
        String normalizedUsername = User.normalizeUsername(username);
        String normalizedEmail = User.normalizeEmail(email);
        String normalizedDisplayName = User.normalizeDisplayName(displayName);
        User.validateRawPassword(rawPassword);
        if (targetRole == null) {
            throw new DomainValidationException("Peran pengguna wajib dipilih.");
        }
        if (userRepository.existsByUsername(normalizedUsername)) {
            throw new DuplicateUsernameException(normalizedUsername);
        }
        if (normalizedEmail != null && userRepository.existsByEmail(normalizedEmail)) {
            throw new DomainValidationException("Email tersebut sudah terdaftar pada akun lain.");
        }

        User saved = userRepository.save(new User(
                null,
                normalizedUsername,
                normalizedEmail,
                normalizedDisplayName,
                passwordHasher.hash(rawPassword),
                targetRole,
                true,
                Instant.now()
        ));

        auditLogRepository.append(AuditLog.of(
                "USER_CREATE",
                actor.username(),
                actor.role().name(),
                "User",
                String.valueOf(saved.id()),
                "Membuat akun " + saved.username() + " dengan peran " + targetRole.label()
        ));
        return saved;
    }

    public User toggleUserActive(User actor, Long targetUserId) {
        if (actor == null) {
            throw new ForbiddenActionException("Hanya Admin yang dapat mengelola pengguna.");
        }
        requireAdmin(actor.role());
        if (targetUserId == null) {
            throw new DomainValidationException("ID pengguna wajib diisi.");
        }
        if (Objects.equals(actor.id(), targetUserId)) {
            throw new DomainValidationException("Akun admin yang sedang dipakai tidak dapat dinonaktifkan sendiri.");
        }

        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new DomainValidationException("Pengguna tidak ditemukan."));

        boolean nextActive = !target.active();
        userRepository.updateActive(targetUserId, nextActive);

        User updated = new User(
                target.id(),
                target.username(),
                target.email(),
                target.displayName(),
                target.passwordHash(),
                target.role(),
                nextActive,
                target.createdAt()
        );

        auditLogRepository.append(AuditLog.of(
                "USER_STATUS_CHANGE",
                actor.username(),
                actor.role().name(),
                "User",
                String.valueOf(targetUserId),
                (nextActive ? "Mengaktifkan" : "Menonaktifkan") + " akun " + target.username()
        ));
        return updated;
    }

    public List<AuditLog> listRecentAudit(User actor, int limit) {
        if (actor == null) {
            throw new ForbiddenActionException("Autentikasi diperlukan untuk melihat aktivitas.");
        }
        int boundedLimit = Math.max(1, Math.min(limit, 50));
        if (actor.role() == Role.ADMIN || actor.role() == Role.PEMBINA) {
            return auditLogRepository.findRecent(boundedLimit);
        }
        return auditLogRepository.findRecentByActor(actor.username(), boundedLimit);
    }

    public long countActiveUsers() {
        return userRepository.countActive();
    }

    private void requireAdmin(Role actorRole) {
        if (actorRole != Role.ADMIN) {
            throw new ForbiddenActionException("Hanya admin sistem yang dapat mengelola pengguna.");
        }
    }
}
