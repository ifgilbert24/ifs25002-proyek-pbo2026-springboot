package org.delcom.ifs25002proyekpbo2026springboot.adapter.security;

import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.LoginRateLimiter;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.PasswordHasher;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.UserRepository;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.AuthUseCase;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.UUID;

@Component
public class Siagap3kAuthenticationProvider implements AuthenticationProvider {
    public static final String GENERIC_ERROR = "Nama pengguna atau kata sandi tidak cocok.";

    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;
    private final LoginRateLimiter rateLimiter;
    private final AuthUseCase authUseCase;
    private final String dummyHash;

    public Siagap3kAuthenticationProvider(
            UserRepository userRepository,
            PasswordHasher passwordHasher,
            LoginRateLimiter rateLimiter,
            AuthUseCase authUseCase
    ) {
        this.userRepository = userRepository;
        this.passwordHasher = passwordHasher;
        this.rateLimiter = rateLimiter;
        this.authUseCase = authUseCase;
        // Precomputed dummy hash keeps BCrypt work uniform when username does not exist (PRD 3.6).
        this.dummyHash = passwordHasher.hash(UUID.randomUUID().toString());
    }

    @Override
    public Authentication authenticate(Authentication authentication) throws AuthenticationException {
        String identifier = authentication.getName() == null ? "" : authentication.getName().trim().toLowerCase(Locale.ROOT);
        String rawPassword = authentication.getCredentials() == null ? "" : authentication.getCredentials().toString();
        String clientIp = "local";
        if (authentication.getDetails() instanceof WebAuthenticationDetails details && details.getRemoteAddress() != null) {
            clientIp = details.getRemoteAddress();
        }

        if (rateLimiter.isLocked(identifier, clientIp)) {
            long waitMinutes = Math.max(1L, (rateLimiter.remainingLockSeconds(identifier, clientIp) + 59) / 60);
            authUseCase.recordLoginLocked(identifier, clientIp);
            throw new LockedException(
                    "Terlalu banyak percobaan masuk gagal. Silakan tunggu " + waitMinutes + " menit lagi."
            );
        }

        if (identifier.isEmpty() || rawPassword.isEmpty()) {
            rateLimiter.recordFailure(identifier, clientIp);
            authUseCase.recordLoginFailure(identifier, clientIp);
            throw new BadCredentialsException(GENERIC_ERROR);
        }

        User user = userRepository.findByUsernameOrEmail(identifier).orElse(null);
        String hashToVerify = user != null ? user.passwordHash() : dummyHash;
        boolean passwordOk = passwordHasher.matches(rawPassword, hashToVerify);

        // Do not reveal whether the account exists or is disabled (LG-4).
        if (user == null || !passwordOk || !user.active()) {
            rateLimiter.recordFailure(identifier, clientIp);
            authUseCase.recordLoginFailure(identifier, clientIp);
            if (rateLimiter.isLocked(identifier, clientIp)) {
                long waitMinutes = Math.max(1L, (rateLimiter.remainingLockSeconds(identifier, clientIp) + 59) / 60);
                authUseCase.recordLoginLocked(identifier, clientIp);
                throw new LockedException(
                        "Terlalu banyak percobaan masuk gagal. Login dikunci sementara selama " + waitMinutes + " menit."
                );
            }
            throw new BadCredentialsException(GENERIC_ERROR);
        }

        rateLimiter.recordSuccess(identifier);
        authUseCase.recordLoginSuccess(user.username(), user.role(), clientIp);

        Siagap3kPrincipal principal = new Siagap3kPrincipal(
                user.id(),
                user.username(),
                user.email(),
                user.displayName(),
                user.role()
        );

        return new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
