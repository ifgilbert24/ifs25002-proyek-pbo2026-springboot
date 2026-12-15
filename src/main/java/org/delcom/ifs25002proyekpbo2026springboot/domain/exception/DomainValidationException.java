package org.delcom.ifs25002proyekpbo2026springboot.domain.exception;

public class DomainValidationException extends RuntimeException {
    public DomainValidationException(String message) {
        super(message);
    }
}
