package org.delcom.ifs25002proyekpbo2026springboot.domain;

import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.BCryptPasswordHasher;
import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.InMemoryLoginRateLimiter;
import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.Siagap3kAuthenticationProvider;
import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.Siagap3kPrincipal;
import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.Siagap3kUserDetailsService;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AuditLog;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AuditLogRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.UserRepository;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.AuthUseCase;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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

    @Test
    void principalDetailsServiceAuthProviderAndHasherWork() {
        Siagap3kPrincipal oneWord = new Siagap3kPrincipal(1L, "rina", null, "Rina", Role.PETUGAS);
        assertThat(oneWord.initials()).isEqualTo("RI");
        assertThat(oneWord.getName()).isEqualTo("rina");
        assertThat(oneWord.getUsername()).isEqualTo("rina");
        assertThat(oneWord.getPassword()).isEmpty();
        assertThat(oneWord.isAccountNonExpired()).isTrue();
        assertThat(oneWord.isAccountNonLocked()).isTrue();
        assertThat(oneWord.isCredentialsNonExpired()).isTrue();
        assertThat(oneWord.isEnabled()).isTrue();
        assertThat(oneWord.getAuthorities()).hasSize(1);
        assertThat(oneWord.toDomainUser().username()).isEqualTo("rina");

        Siagap3kPrincipal blankName = new Siagap3kPrincipal(2L, "anon", null, " ", Role.PENGHUNI);
        assertThat(blankName.initials()).isEqualTo("SP");

        BCryptPasswordHasher hasher = new BCryptPasswordHasher();
        String hashed = hasher.hash("rahasia12345");
        assertThat(hasher.matches("rahasia12345", hashed)).isTrue();
        assertThat(hasher.matches(null, hashed)).isFalse();
        assertThat(hasher.matches("rahasia12345", null)).isFalse();

        User activeUser = new User(1L, "rina", "rina@asrama.ac.id", "Rina", hashed, Role.PETUGAS, true, Instant.now());
        User inactiveUser = new User(2L, "nonaktif", null, "Non", hashed, Role.PENGHUNI, false, Instant.now());
        List<AuditLog> audits = new ArrayList<>();
        UserRepository userRepo = new UserRepository() {
            @Override public Optional<User> findByUsername(String username) { return findByUsernameOrEmail(username); }
            @Override public Optional<User> findByUsernameOrEmail(String id) {
                if ("rina".equals(id)) {
                    return Optional.of(activeUser);
                }
                if ("nonaktif".equals(id)) {
                    return Optional.of(inactiveUser);
                }
                return Optional.empty();
            }
            @Override public Optional<User> findById(Long id) { return Optional.empty(); }
            @Override public List<User> findAllOrderByCreatedAtDesc() { return List.of(); }
            @Override public boolean existsByUsername(String username) { return false; }
            @Override public boolean existsByEmail(String email) { return false; }
            @Override public User save(User user) { return user; }
            @Override public void updateActive(Long id, boolean active) { /* no-op stub */ }
            @Override public void updatePasswordHash(Long id, String passwordHash) { /* no-op stub */ }
            @Override public long countActive() { return 1L; }
        };
        AuditLogRepository auditRepo = new AuditLogRepository() {
            @Override public AuditLog append(AuditLog entry) { audits.add(entry); return entry; }
            @Override public List<AuditLog> findRecent(int limit) { return audits; }
            @Override public List<AuditLog> findRecentByActor(String username, int limit) { return audits; }
        };

        Siagap3kUserDetailsService uds = new Siagap3kUserDetailsService(userRepo);
        UserDetails loaded = uds.loadUserByUsername("RINA");
        assertThat(loaded.getUsername()).isEqualTo("rina");
        assertThatThrownBy(() -> uds.loadUserByUsername("nonaktif")).isInstanceOf(UsernameNotFoundException.class);
        assertThatThrownBy(() -> uds.loadUserByUsername("tidakada")).isInstanceOf(UsernameNotFoundException.class);

        AuthUseCase authUseCase = new AuthUseCase(userRepo, auditRepo, hasher);
        Siagap3kAuthenticationProvider provider = new Siagap3kAuthenticationProvider(
                userRepo, hasher, new InMemoryLoginRateLimiter(), authUseCase
        );
        assertThat(provider.supports(UsernamePasswordAuthenticationToken.class)).isTrue();

        Authentication emptyCreds = new UsernamePasswordAuthenticationToken("", "");
        assertThatThrownBy(() -> provider.authenticate(emptyCreds)).isInstanceOf(BadCredentialsException.class);

        Authentication inactiveCreds = new UsernamePasswordAuthenticationToken("nonaktif", "rahasia12345");
        assertThatThrownBy(() -> provider.authenticate(inactiveCreds)).isInstanceOf(BadCredentialsException.class);

        Authentication okCreds = new UsernamePasswordAuthenticationToken("rina", "rahasia12345");
        Authentication auth = provider.authenticate(okCreds);
        assertThat(auth.isAuthenticated()).isTrue();
        assertThatThrownBy(() -> AuditLog.of("A", null, "PETUGAS", "Box", "A1", "ok"))
                .isInstanceOf(NullPointerException.class);
        assertThat(AuditLog.of("A", "petugas", "PETUGAS", "Box", "A1", "x".repeat(600)).detail()).hasSize(500);
    }
}
