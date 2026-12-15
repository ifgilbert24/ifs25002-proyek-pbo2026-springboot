package org.delcom.ifs25002proyekpbo2026springboot.adapter.security;

import org.delcom.ifs25002proyekpbo2026springboot.domain.port.LoginRateLimiter;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

// shortcut: rate limit disimpan di memori proses; pindahkan ke Redis/DB jika dijalankan multi-instance
@Component
public class InMemoryLoginRateLimiter implements LoginRateLimiter {
    private static final int MAX_ACCOUNT_ATTEMPTS = 5;
    private static final int MAX_IP_ATTEMPTS = 20;
    private static final Duration WINDOW = Duration.ofMinutes(15);

    private record AttemptState(int failures, Instant windowStart, Instant lockedUntil) {
    }

    private final ConcurrentHashMap<String, AttemptState> accountAttempts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AttemptState> ipAttempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemoryLoginRateLimiter() {
        this(Clock.systemUTC());
    }

    public InMemoryLoginRateLimiter(Clock clock) {
        this.clock = clock;
    }

    @Override
    public boolean isLocked(String accountKey, String ipKey) {
        return remainingLockSeconds(accountKey, ipKey) > 0;
    }

    @Override
    public long remainingLockSeconds(String accountKey, String ipKey) {
        long accWait = remainingFor(accountAttempts, accountKey);
        long ipWait = remainingFor(ipAttempts, ipKey);
        return Math.max(accWait, ipWait);
    }

    @Override
    public void recordFailure(String accountKey, String ipKey) {
        Instant now = clock.instant();
        if (accountKey != null && !accountKey.isBlank()) {
            recordBucketFailure(accountAttempts, accountKey, MAX_ACCOUNT_ATTEMPTS, now);
        }
        if (ipKey != null && !ipKey.isBlank()) {
            recordBucketFailure(ipAttempts, ipKey, MAX_IP_ATTEMPTS, now);
        }
    }

    @Override
    public void recordSuccess(String accountKey) {
        if (accountKey != null && !accountKey.isBlank()) {
            accountAttempts.remove(accountKey);
        }
    }

    private long remainingFor(ConcurrentHashMap<String, AttemptState> map, String key) {
        if (key == null || key.isBlank()) {
            return 0;
        }
        AttemptState state = map.get(key);
        if (state == null || state.lockedUntil() == null) {
            return 0;
        }
        Instant now = clock.instant();
        if (now.isBefore(state.lockedUntil())) {
            return Math.max(1L, Duration.between(now, state.lockedUntil()).getSeconds());
        }
        map.remove(key, state);
        return 0;
    }

    private void recordBucketFailure(
            ConcurrentHashMap<String, AttemptState> map,
            String key,
            int limit,
            Instant now
    ) {
        map.compute(key, (k, existing) -> {
            if (existing == null) {
                return new AttemptState(1, now, null);
            }
            if (existing.lockedUntil() != null) {
                if (now.isBefore(existing.lockedUntil())) {
                    return existing;
                }
                return new AttemptState(1, now, null);
            }
            if (Duration.between(existing.windowStart(), now).compareTo(WINDOW) >= 0) {
                return new AttemptState(1, now, null);
            }
            int nextFailures = existing.failures() + 1;
            if (nextFailures >= limit) {
                return new AttemptState(nextFailures, existing.windowStart(), now.plus(WINDOW));
            }
            return new AttemptState(nextFailures, existing.windowStart(), null);
        });
    }
}
