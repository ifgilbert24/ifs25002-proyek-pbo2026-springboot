package org.delcom.ifs25002proyekpbo2026springboot.usecase;

import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DuplicateUsernameException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AuditLog;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AuditLogRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.PasswordHasher;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.UserRepository;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public class AuthUseCase {
    private static final String ENTITY_SESSION = "Session";
    private static final String UNKNOWN_ACTOR = "tidak-diketahui";

    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final PasswordHasher passwordHasher;

    public AuthUseCase(
            UserRepository userRepository,
            AuditLogRepository auditLogRepository,
            PasswordHasher passwordHasher
    ) {
        this.userRepository = Objects.requireNonNull(userRepository);
        this.auditLogRepository = Objects.requireNonNull(auditLogRepository);
        this.passwordHasher = Objects.requireNonNull(passwordHasher);
    }

    public User registerResident(String username, String email, String displayName, String rawPassword) {
        String normalizedUsername = User.normalizeUsername(username);
        String normalizedEmail = User.normalizeEmail(email);
        String normalizedDisplayName = User.normalizeDisplayName(displayName);
        User.validateRawPassword(rawPassword);

        if (userRepository.existsByUsername(normalizedUsername)) {
            throw new DuplicateUsernameException(normalizedUsername);
        }
        if (normalizedEmail != null && userRepository.existsByEmail(normalizedEmail)) {
            throw new DomainValidationException("Email tersebut sudah terdaftar pada akun lain.");
        }

        // Self-registration is fixed to PENGHUNI to prevent privilege escalation.
        User saved = userRepository.save(new User(
                null,
                normalizedUsername,
                normalizedEmail,
                normalizedDisplayName,
                passwordHasher.hash(rawPassword),
                Role.PENGHUNI,
                true,
                Instant.now()
        ));

        auditLogRepository.append(AuditLog.of(
                "USER_REGISTER",
                saved.username(),
                saved.role().name(),
                "User",
                String.valueOf(saved.id()),
                "Pendaftaran akun penghuni baru"
        ));
        return saved;
    }

    public void changePassword(
            Long userId,
            String actorUsername,
            Role actorRole,
            String currentPassword,
            String newPassword
    ) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new DomainValidationException("Akun tidak ditemukan."));
        if (currentPassword == null || !passwordHasher.matches(currentPassword, user.passwordHash())) {
            throw new DomainValidationException("Kata sandi saat ini tidak cocok.");
        }
        User.validateRawPassword(newPassword);
        userRepository.updatePasswordHash(userId, passwordHasher.hash(newPassword));
        auditLogRepository.append(AuditLog.of(
                "PASSWORD_CHANGE",
                actorUsername,
                actorRole.name(),
                "User",
                String.valueOf(userId),
                "Pembaruan kata sandi akun"
        ));
    }

    public void seedDefaultUsers(String rootUsername, String rootPassword, boolean demoEnabled) {
        seedDefaultUsers(rootUsername, rootPassword, demoEnabled, "");
    }

    public void seedDefaultUsers(
            String rootUsername,
            String rootPassword,
            boolean demoEnabled,
            String demoAccessCode
    ) {
        String normalizedRoot = User.normalizeUsername(rootUsername);
        if (rootPassword != null && !rootPassword.isBlank() && !userRepository.existsByUsername(normalizedRoot)) {
            String rootEmail = userRepository.existsByEmail("admin@siagap3k.local") ? null : "admin@siagap3k.local";
            User root = userRepository.save(new User(
                    null,
                    normalizedRoot,
                    rootEmail,
                    "Pengelola Utama",
                    passwordHasher.hash(rootPassword),
                    Role.ADMIN,
                    true,
                    Instant.now()
            ));
            auditLogRepository.append(AuditLog.of(
                    "SYSTEM_SEED",
                    "system",
                    Role.ADMIN.name(),
                    "User",
                    String.valueOf(root.id()),
                    "Inisialisasi akun admin utama"
            ));
        }

        if (!demoEnabled) {
            return;
        }

        String suffix = (demoAccessCode == null || demoAccessCode.isBlank())
                ? UUID.randomUUID().toString()
                : demoAccessCode.trim();
        seedIfMissing("petugas", "petugas@siagap3k.local", "Rina (Petugas P3K)", "petugas" + suffix, Role.PETUGAS);
        seedIfMissing("penghuni", "penghuni@siagap3k.local", "Perwakilan Penghuni", "penghuni" + suffix, Role.PENGHUNI);
        seedIfMissing("pembina", "pembina@siagap3k.local", "Pembina Anggaran Asrama", "pembina" + suffix, Role.PEMBINA);
    }

    private void seedIfMissing(
            String username,
            String email,
            String displayName,
            String rawPassword,
            Role role
    ) {
        if (userRepository.existsByUsername(username)) {
            return;
        }
        String safeEmail = userRepository.existsByEmail(email) ? null : email;
        User saved = userRepository.save(new User(
                null,
                username,
                safeEmail,
                displayName,
                passwordHasher.hash(rawPassword),
                role,
                true,
                Instant.now()
        ));
        auditLogRepository.append(AuditLog.of(
                "SYSTEM_SEED",
                "system",
                Role.ADMIN.name(),
                "User",
                String.valueOf(saved.id()),
                "Inisialisasi akun demo peran " + role.label()
        ));
    }

    public void recordLoginSuccess(String username, Role role, String clientIp) {
        auditLogRepository.append(AuditLog.of(
                "AUTH_LOGIN_SUCCESS",
                username,
                role.name(),
                ENTITY_SESSION,
                username,
                "Masuk ke sistem dari IP " + safeIp(clientIp)
        ));
    }

    public void recordLoginFailure(String identifier, String clientIp) {
        String safeName = (identifier == null || identifier.isBlank()) ? UNKNOWN_ACTOR : identifier.trim();
        auditLogRepository.append(AuditLog.of(
                "AUTH_LOGIN_FAILURE",
                safeName,
                "ANONYMOUS",
                ENTITY_SESSION,
                safeName,
                "Percobaan masuk gagal dari IP " + safeIp(clientIp)
        ));
    }

    public void recordLoginLocked(String identifier, String clientIp) {
        String safeName = (identifier == null || identifier.isBlank()) ? UNKNOWN_ACTOR : identifier.trim();
        auditLogRepository.append(AuditLog.of(
                "AUTH_LOGIN_LOCKED",
                safeName,
                "ANONYMOUS",
                ENTITY_SESSION,
                safeName,
                "Login dikunci sementara dari IP " + safeIp(clientIp)
        ));
    }

    public void recordLogout(String username, Role role) {
        auditLogRepository.append(AuditLog.of(
                "AUTH_LOGOUT",
                username,
                role.name(),
                ENTITY_SESSION,
                username,
                "Keluar dari sistem"
        ));
    }

    private String safeIp(String ip) {
        return (ip == null || ip.isBlank()) ? "lokal" : ip.trim();
    }
}
