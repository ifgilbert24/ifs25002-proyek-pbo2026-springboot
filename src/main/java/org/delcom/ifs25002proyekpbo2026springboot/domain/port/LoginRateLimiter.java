package org.delcom.ifs25002proyekpbo2026springboot.domain.port;

public interface LoginRateLimiter {
    boolean isLocked(String accountKey, String ipKey);

    long remainingLockSeconds(String accountKey, String ipKey);

    void recordFailure(String accountKey, String ipKey);

    void recordSuccess(String accountKey);
}