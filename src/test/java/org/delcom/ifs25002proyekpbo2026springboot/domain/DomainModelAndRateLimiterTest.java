package org.delcom.ifs25002proyekpbo2026springboot.domain;

import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.InMemoryLoginRateLimiter;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DomainModelAndRateLimiterTest {

    @Test
    void normalizesUsernameEmailAndEnforcesTenCharPassword() {
        assertThat(User.normalizeUsername("  Petugas.Putra_1  ")).isEqualTo("petugas.putra_1");
        assertThat(User.normalizeEmail("  Rina@Asrama.AC.ID ")).isEqualTo("rina@asrama.ac.id");
        assertThat(User.normalizeEmail("  ")).isNull();

        assertThatThrownBy(() -> User.normalizeEmail("bukan-email"))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> User.normalizeUsername("ab"))
                .isInstanceOf(DomainValidationException.class);

        User.validateRawPassword("sandikuat1");
        assertThatThrownBy(() -> User.validateRawPassword("9karakter"))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void roleLabelsAreDefinedWithoutEmDash() {
        for (Role role : Role.values()) {
            assertThat(role.label()).isNotBlank().doesNotContain("\u2014");
            assertThat(role.summary()).isNotBlank().doesNotContain("\u2014");
        }
    }

    @Test
    void rateLimiterLocksAfterFiveAccountFailuresOrTwentyIpFailuresForFifteenMinutes() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-15T08:00:00Z"));
        Clock clock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneId.of("UTC");
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };

        InMemoryLoginRateLimiter limiter = new InMemoryLoginRateLimiter(clock);
        String account = "petugas";
        String ip = "10.0.0.1";

        for (int i = 0; i < 4; i++) {
            limiter.recordFailure(account, ip);
            assertThat(limiter.isLocked(account, ip)).isFalse();
        }
        limiter.recordFailure(account, ip);
        assertThat(limiter.isLocked(account, ip)).isTrue();
        assertThat(limiter.remainingLockSeconds(account, ip)).isEqualTo(900L);

        now.set(now.get().plusSeconds(901));
        assertThat(limiter.isLocked(account, ip)).isFalse();

        // 20 failures across distinct accounts from same IP locks IP too
        String sharedIp = "10.0.0.99";
        for (int i = 0; i < 19; i++) {
            limiter.recordFailure("user" + i, sharedIp);
            assertThat(limiter.isLocked("other", sharedIp)).isFalse();
        }
        limiter.recordFailure("user19", sharedIp);
        assertThat(limiter.isLocked("other", sharedIp)).isTrue();
    }
}
