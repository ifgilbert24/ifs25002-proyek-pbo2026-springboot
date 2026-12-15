package org.delcom.ifs25002proyekpbo2026springboot.usecase;

import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.ForbiddenActionException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AuditLog;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserAdminUseCaseTest {

    @Test
    void onlyAdminCanManageUsers() {
        AuthUseCaseTest.InMemoryRepos repos = new AuthUseCaseTest.InMemoryRepos();
        UserAdminUseCase useCase = new UserAdminUseCase(repos, repos, repos.hasher);

        User admin = repos.save(new User(null, "admin", "admin@siagap3k.local", "Admin", "HASH:admin", Role.ADMIN, true, Instant.now()));
        User petugas = repos.save(new User(null, "petugas", "petugas@siagap3k.local", "Petugas", "HASH:petugas1234", Role.PETUGAS, true, Instant.now()));

        assertThatThrownBy(() -> useCase.listUsers(Role.PETUGAS)).isInstanceOf(ForbiddenActionException.class);
        assertThatThrownBy(() -> useCase.listUsers(Role.PENGHUNI)).isInstanceOf(ForbiddenActionException.class);
        assertThatThrownBy(() -> useCase.listUsers(Role.PEMBINA)).isInstanceOf(ForbiddenActionException.class);
        assertThatThrownBy(() -> useCase.createUser(petugas, "baru", null, "Baru", "password1234", Role.PENGHUNI))
                .isInstanceOf(ForbiddenActionException.class);

        User created = useCase.createUser(admin, "pembina.baru", "pembina.baru@asrama.ac.id", "Pembina Baru", "password1234", Role.PEMBINA);
        assertThat(created.role()).isEqualTo(Role.PEMBINA);
        assertThat(useCase.listUsers(Role.ADMIN)).hasSize(3);
    }

    @Test
    void adminCannotDisableSelfButCanToggleOtherUser() {
        AuthUseCaseTest.InMemoryRepos repos = new AuthUseCaseTest.InMemoryRepos();
        UserAdminUseCase useCase = new UserAdminUseCase(repos, repos, repos.hasher);

        User admin = repos.save(new User(null, "admin", null, "Admin", "HASH:admin", Role.ADMIN, true, Instant.now()));
        User penghuni = repos.save(new User(null, "warga", null, "Warga", "HASH:warga12345", Role.PENGHUNI, true, Instant.now()));

        assertThatThrownBy(() -> useCase.toggleUserActive(admin, admin.id()))
                .isInstanceOf(DomainValidationException.class);

        User deactivated = useCase.toggleUserActive(admin, penghuni.id());
        assertThat(deactivated.active()).isFalse();

        User reactivated = useCase.toggleUserActive(admin, penghuni.id());
        assertThat(reactivated.active()).isTrue();
    }

    @Test
    void auditVisibilityRespectsRoleScope() {
        AuthUseCaseTest.InMemoryRepos repos = new AuthUseCaseTest.InMemoryRepos();
        UserAdminUseCase useCase = new UserAdminUseCase(repos, repos, repos.hasher);

        User admin = new User(1L, "admin", null, "Admin", "h", Role.ADMIN, true, Instant.now());
        User pembina = new User(2L, "pembina", null, "Pembina", "h", Role.PEMBINA, true, Instant.now());
        User penghuni = new User(3L, "penghuni", null, "Penghuni", "h", Role.PENGHUNI, true, Instant.now());

        repos.append(AuditLog.of("AUTH_LOGIN_SUCCESS", "admin", "ADMIN", "Session", "admin", "Masuk"));
        repos.append(AuditLog.of("AUTH_LOGIN_SUCCESS", "penghuni", "PENGHUNI", "Session", "penghuni", "Masuk"));

        List<AuditLog> adminFeed = useCase.listRecentAudit(admin, 10);
        List<AuditLog> pembinaFeed = useCase.listRecentAudit(pembina, 10);
        List<AuditLog> penghuniFeed = useCase.listRecentAudit(penghuni, 10);

        assertThat(adminFeed).hasSize(2);
        assertThat(pembinaFeed).hasSize(2);
        assertThat(penghuniFeed).hasSize(1);
        assertThat(penghuniFeed.getFirst().actorUsername()).isEqualTo("penghuni");
    }
}
