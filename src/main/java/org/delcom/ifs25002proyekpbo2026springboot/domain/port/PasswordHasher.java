package org.delcom.ifs25002proyekpbo2026springboot.domain.port;

public interface PasswordHasher {
    String hash(String rawPassword);

    boolean matches(String rawPassword, String hashedPassword);
}
