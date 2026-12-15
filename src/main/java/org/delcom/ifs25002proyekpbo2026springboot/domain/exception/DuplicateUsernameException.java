package org.delcom.ifs25002proyekpbo2026springboot.domain.exception;

public class DuplicateUsernameException extends RuntimeException {
    public DuplicateUsernameException(String username) {
        super("Nama pengguna '" + username + "' sudah dipakai. Silakan pilih nama lain.");
    }
}
