package org.delcom.ifs25002proyekpbo2026springboot.usecase;

import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DuplicateUsernameException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AuditLog;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AuditLogRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.PasswordHasher;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.UserRepository;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthUseCaseTest {

    @Test
    void registerResidentAlwaysAssignsPenghuniRoleAndWritesAudit() {
        InMemoryRepos repos = new InMemoryRepos();
        AuthUseCase useCase = new AuthUseCase(repos, repos, repos.hasher);

        User created = useCase.registerResident("Warga.Baru", "warga@asrama.ac.id", "Warga Asrama", "rahasia12345");

        assertThat(created.username()).isEqualTo("warga.baru");
        assertThat(created.email()).isEqualTo("warga@asrama.ac.id");
        assertThat(created.role()).isEqualTo(Role.PENGHUNI);
        assertThat(created.active()).isTrue();
        assertThat(created.passwordHash()).isEqualTo("HASH:rahasia12345");
        assertThat(repos.audits).hasSize(1);
        assertThat(repos.audits.get(0).action()).isEqualTo("USER_REGISTER");
    }

    @Test
    void registerRejectsDuplicateUsernameAndShortPasswordAndChangePasswordWorks() {
        InMemoryRepos repos = new InMemoryRepos();
        AuthUseCase useCase = new AuthUseCase(repos, repos, repos.hasher);

        User created = useCase.registerResident("penghuni1", "p1@asrama.ac.id", "Penghuni Satu", "rahasia12345");

        assertThatThrownBy(() -> useCase.registerResident("PENGHUNI1", null, "Duplikat", "rahasia12345"))
                .isInstanceOf(DuplicateUsernameException.class);
        assertThatThrownBy(() -> useCase.registerResident("penghuni2", null, "Pendek", "123456789"))
                .isInstanceOf(DomainValidationException.class);

        assertThatThrownBy(() -> useCase.changePassword(created.id(), created.username(), created.role(), "salah", "barukuat1234"))
                .isInstanceOf(DomainValidationException.class);
        useCase.changePassword(created.id(), created.username(), created.role(), "rahasia12345", "barukuat1234");
        assertThat(repos.findById(created.id()).orElseThrow().passwordHash()).isEqualTo("HASH:barukuat1234");
    }

    @Test
    void seedDefaultUsersIsIdempotentAndRespectsDemoFlag() {
        InMemoryRepos repos = new InMemoryRepos();
        AuthUseCase useCase = new AuthUseCase(repos, repos, repos.hasher);

        useCase.seedDefaultUsers("admin", "admin", false);
        assertThat(repos.countActive()).isEqualTo(1);

        useCase.seedDefaultUsers("admin", "admin", true);
        assertThat(repos.countActive()).isEqualTo(4);

        useCase.seedDefaultUsers("admin", "admin", true);
        assertThat(repos.countActive()).isEqualTo(4);
    }

    static class InMemoryRepos implements UserRepository, AuditLogRepository {
        final Map<Long, User> users = new LinkedHashMap<>();
        final List<AuditLog> audits = new ArrayList<>();
        final AtomicLong seq = new AtomicLong(1);
        final PasswordHasher hasher = new PasswordHasher() {
            @Override
            public String hash(String rawPassword) {
                return "HASH:" + rawPassword;
            }

            @Override
            public boolean matches(String rawPassword, String hashedPassword) {
                return ("HASH:" + rawPassword).equals(hashedPassword);
            }
        };

        @Override
        public Optional<User> findByUsername(String username) {
            return users.values().stream().filter(u -> u.username().equals(username)).findFirst();
        }

        @Override
        public Optional<User> findByUsernameOrEmail(String identifier) {
            return users.values().stream()
                    .filter(u -> u.username().equals(identifier) || (u.email() != null && u.email().equals(identifier)))
                    .findFirst();
        }

        @Override
        public Optional<User> findById(Long id) {
            return Optional.ofNullable(users.get(id));
        }

        @Override
        public List<User> findAllOrderByCreatedAtDesc() {
            return reversedCopy(users.values());
        }

        @Override
        public boolean existsByUsername(String username) {
            return findByUsername(username).isPresent();
        }

        @Override
        public boolean existsByEmail(String email) {
            return email != null && users.values().stream().anyMatch(u -> email.equals(u.email()));
        }

        @Override
        public User save(User user) {
            long id = user.id() == null ? seq.getAndIncrement() : user.id();
            User stored = new User(id, user.username(), user.email(), user.displayName(), user.passwordHash(), user.role(), user.active(), user.createdAt());
            users.put(id, stored);
            return stored;
        }

        @Override
        public void updateActive(Long id, boolean active) {
            User existing = users.get(id);
            if (existing != null) {
                users.put(id, new User(existing.id(), existing.username(), existing.email(), existing.displayName(), existing.passwordHash(), existing.role(), active, existing.createdAt()));
            }
        }

        @Override
        public void updatePasswordHash(Long id, String passwordHash) {
            User existing = users.get(id);
            if (existing != null) {
                users.put(id, new User(existing.id(), existing.username(), existing.email(), existing.displayName(), passwordHash, existing.role(), existing.active(), existing.createdAt()));
            }
        }

        @Override
        public long countActive() {
            return users.values().stream().filter(User::active).count();
        }

        @Override
        public AuditLog append(AuditLog entry) {
            AuditLog stored = new AuditLog((long) (audits.size() + 1), entry.action(), entry.actorUsername(), entry.actorRole(), entry.entityType(), entry.entityId(), entry.detail(), entry.createdAt());
            audits.add(stored);
            return stored;
        }

        @Override
        public List<AuditLog> findRecent(int limit) {
            return reversedCopy(audits).stream().limit(limit).toList();
        }

        @Override
        public List<AuditLog> findRecentByActor(String username, int limit) {
            return reversedCopy(audits).stream().filter(a -> a.actorUsername().equals(username)).limit(limit).toList();
        }

        private static <T> List<T> reversedCopy(Collection<T> source) {
            List<T> copy = new ArrayList<>(source);
            Collections.reverse(copy);
            return copy;
        }
    }
}
