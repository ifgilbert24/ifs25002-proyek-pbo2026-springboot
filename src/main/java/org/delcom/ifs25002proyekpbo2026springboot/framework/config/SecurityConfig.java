package org.delcom.ifs25002proyekpbo2026springboot.framework.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.Siagap3kAuthenticationProvider;
import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.Siagap3kPrincipal;
import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.Siagap3kUserDetailsService;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.AuthUseCase;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.security.web.authentication.rememberme.JdbcTokenRepositoryImpl;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;

import javax.sql.DataSource;
import java.util.UUID;

@Configuration
public class SecurityConfig {
    private static final String LOGIN_PATH = "/login";
    public static final String LOGIN_ERROR_ATTR = "LOGIN_ERROR";
    public static final String LOGIN_LOCKED_ATTR = "LOGIN_LOCKED";
    public static final String LOGIN_LAST_USER_ATTR = "LOGIN_LAST_USER";

    @Bean
    public PersistentTokenRepository persistentTokenRepository(DataSource dataSource) {
        JdbcTokenRepositoryImpl repo = new JdbcTokenRepositoryImpl();
        repo.setDataSource(dataSource);
        return repo;
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            Siagap3kAuthenticationProvider authenticationProvider,
            Siagap3kUserDetailsService userDetailsService,
            PersistentTokenRepository persistentTokenRepository,
            SecurityContextRepository securityContextRepository,
            Siagap3kProperties properties,
            AuthUseCase authUseCase
    ) throws Exception {
        SavedRequestAwareAuthenticationSuccessHandler successHandler = new SavedRequestAwareAuthenticationSuccessHandler();
        successHandler.setDefaultTargetUrl("/");
        successHandler.setAlwaysUseDefaultTargetUrl(false);

        HttpSessionRequestCache requestCache = new HttpSessionRequestCache();
        requestCache.setMatchingRequestParameterName(null);

        String rememberMeKey = (properties.getRememberMeKey() == null || properties.getRememberMeKey().isBlank())
                ? UUID.randomUUID().toString()
                : properties.getRememberMeKey();

        http
                .authenticationProvider(authenticationProvider)
                .requestCache(rc -> rc.requestCache(requestCache))
                .securityContext(sc -> sc.securityContextRepository(securityContextRepository))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(LOGIN_PATH, "/register", "/login/demo", "/css/**", "/js/**", "/favicon.svg", "/error").permitAll()
                        .requestMatchers("/users/**").hasRole("ADMIN")
                        .requestMatchers("/actions/procurement/**").hasRole("PEMBINA")
                        .requestMatchers("/actions/task-resolve", "/actions/sample-data/**").hasAnyRole("ADMIN", "PETUGAS")
                        .anyRequest().authenticated()
                )
                .formLogin(form -> form
                        .loginPage(LOGIN_PATH)
                        .loginProcessingUrl(LOGIN_PATH)
                        .successHandler(successHandler)
                        .failureHandler(buildFailureHandler())
                        .permitAll()
                )
                .rememberMe(rm -> rm
                        .key(rememberMeKey)
                        .rememberMeParameter("rememberMe")
                        .tokenRepository(persistentTokenRepository)
                        .userDetailsService(userDetailsService)
                        .tokenValiditySeconds(7 * 24 * 60 * 60)
                )
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessHandler(buildLogoutSuccessHandler(authUseCase))
                        .deleteCookies("JSESSIONID", "remember-me")
                        .permitAll()
                )
                .sessionManagement(sm -> sm.sessionFixation().migrateSession())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(buildEntryPoint())
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.setStatus(403);
                            request.getRequestDispatcher("/akses-ditolak").forward(request, response);
                        })
                )
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                        .referrerPolicy(ref -> ref.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; "
                                        + "font-src 'self'; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'"
                        ))
                );

        return http.build();
    }

    private LoginUrlAuthenticationEntryPoint buildEntryPoint() {
        return new LoginUrlAuthenticationEntryPoint(LOGIN_PATH) {
            @Override
            protected String determineUrlToUseForThisRequest(
                    HttpServletRequest request,
                    HttpServletResponse response,
                    AuthenticationException exception
            ) {
                if (request.getRequestedSessionId() != null && !request.isRequestedSessionIdValid()) {
                    return LOGIN_PATH + "?expired=1";
                }
                return LOGIN_PATH;
            }
        };
    }

    private AuthenticationFailureHandler buildFailureHandler() {
        return (request, response, exception) -> {
            HttpSession session = request.getSession(true);
            session.setAttribute(LOGIN_ERROR_ATTR, exception.getMessage());
            String submittedUser = request.getParameter("username");
            if (submittedUser != null && !submittedUser.isBlank()) {
                session.setAttribute(LOGIN_LAST_USER_ATTR, submittedUser.trim());
            }
            if (exception instanceof LockedException) {
                session.setAttribute(LOGIN_LOCKED_ATTR, Boolean.TRUE);
            }
            response.sendRedirect(LOGIN_PATH + "?error=1");
        };
    }

    private LogoutSuccessHandler buildLogoutSuccessHandler(AuthUseCase authUseCase) {
        return (request, response, authentication) -> {
            if (authentication != null && authentication.getPrincipal() instanceof Siagap3kPrincipal principal) {
                authUseCase.recordLogout(principal.username(), principal.role());
            }
            response.sendRedirect(LOGIN_PATH + "?loggedout=1");
        };
    }
}
