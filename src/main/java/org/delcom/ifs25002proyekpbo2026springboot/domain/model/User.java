package org.delcom.ifs25002proyekpbo2026springboot.domain.model;

import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

public record User(
        Long id,
        String username,
        String email,
        String displayName,
        String passwordHash,
        Role role,
        boolean active,
        Instant createdAt
) {
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-z0-9._-]{3,60}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[^@\\s]{1,64}@[^@\\s.]{1,63}(?:\\.[^@\\s.]{1,63}){0,6}\\.[^@\\s.]{2,10}$"
    );

    public User {
        username = normalizeUsername(username);
        email = normalizeEmail(email);
        displayName = normalizeDisplayName(displayName);
        if (passwordHash == null || passwordHash.isBlank()) {
            throw new DomainValidationException("Hash kata sandi tidak boleh kosong.");
        }
        Objects.requireNonNull(role, "Peran pengguna wajib diisi.");
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public static String normalizeUsername(String raw) {
        if (raw == null) {
            throw new DomainValidationException("Nama pengguna wajib diisi.");
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (!USERNAME_PATTERN.matcher(normalized).matches()) {
            throw new DomainValidationException(
                    "Nama pengguna harus 3 sampai 60 karakter (huruf kecil, angka, titik, garis bawah, atau tanda hubung)."
            );
        }
        return normalized;
    }

    public static String normalizeEmail(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() > 120 || !EMAIL_PATTERN.matcher(normalized).matches()) {
            throw new DomainValidationException("Format email tidak valid.");
        }
        return normalized;
    }

    public static String normalizeDisplayName(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new DomainValidationException("Nama tampilan wajib diisi.");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 120) {
            throw new DomainValidationException("Nama tampilan maksimal 120 karakter.");
        }
        return trimmed;
    }

    public static void validateRawPassword(String rawPassword) {
        if (rawPassword == null || rawPassword.length() < 10) {
            throw new DomainValidationException("Kata sandi minimal 10 karakter.");
        }
        if (rawPassword.length() > 120) {
            throw new DomainValidationException("Kata sandi maksimal 120 karakter.");
        }
    }
}
