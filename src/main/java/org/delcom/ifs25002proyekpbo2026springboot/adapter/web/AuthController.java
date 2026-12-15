package org.delcom.ifs25002proyekpbo2026springboot.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.Siagap3kPrincipal;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DuplicateUsernameException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.UserRepository;
import org.delcom.ifs25002proyekpbo2026springboot.framework.config.SecurityConfig;
import org.delcom.ifs25002proyekpbo2026springboot.framework.config.Siagap3kProperties;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.AuthUseCase;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class AuthController {
    private static final String REDIRECT_HOME = "redirect:/";

    private final AuthUseCase authUseCase;
    private final UserRepository userRepository;
    private final Siagap3kProperties properties;
    private final SecurityContextRepository securityContextRepository;

    public AuthController(
            AuthUseCase authUseCase,
            UserRepository userRepository,
            Siagap3kProperties properties,
            SecurityContextRepository securityContextRepository
    ) {
        this.authUseCase = authUseCase;
        this.userRepository = userRepository;
        this.properties = properties;
        this.securityContextRepository = securityContextRepository;
    }

    @GetMapping("/login")
    public String loginPage(
            Authentication authentication,
            HttpSession session,
            @RequestParam(required = false) String loggedout,
            @RequestParam(required = false) String registered,
            @RequestParam(required = false) String expired,
            Model model
    ) {
        if (isSignedIn(authentication)) {
            return REDIRECT_HOME;
        }

        Object loginError = session.getAttribute(SecurityConfig.LOGIN_ERROR_ATTR);
        if (loginError instanceof String message && !message.isBlank()) {
            model.addAttribute("errorMessage", message);
            session.removeAttribute(SecurityConfig.LOGIN_ERROR_ATTR);
        }

        Object lockedFlag = session.getAttribute(SecurityConfig.LOGIN_LOCKED_ATTR);
        boolean isLocked = Boolean.TRUE.equals(lockedFlag);
        session.removeAttribute(SecurityConfig.LOGIN_LOCKED_ATTR);
        model.addAttribute("loginLocked", isLocked);

        Object lastUser = session.getAttribute(SecurityConfig.LOGIN_LAST_USER_ATTR);
        model.addAttribute("lastUsername", lastUser instanceof String s ? s : "");
        session.removeAttribute(SecurityConfig.LOGIN_LAST_USER_ATTR);

        if (loggedout != null) {
            model.addAttribute("infoMessage", "Anda sudah keluar dari SiagaP3K.");
        }
        if (expired != null) {
            model.addAttribute("infoMessage", "Sesi berakhir, silakan masuk lagi.");
        }
        if (registered != null) {
            model.addAttribute("successMessage", "Akun penghuni berhasil dibuat. Silakan masuk.");
        }

        return "auth/login";
    }

    @PostMapping("/login/demo")
    public String demoLogin(HttpServletRequest request, HttpServletResponse response) {
        if (!properties.isDemoEnabled()) {
            return "redirect:/login";
        }

        User demoUser = userRepository.findByUsername("petugas").orElse(null);
        if (demoUser == null || !demoUser.active()) {
            return "redirect:/login?error=1";
        }

        Siagap3kPrincipal principal = new Siagap3kPrincipal(
                demoUser.id(),
                demoUser.username(),
                demoUser.email(),
                demoUser.displayName(),
                demoUser.role()
        );
        Authentication auth = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        authUseCase.recordLoginSuccess(demoUser.username(), demoUser.role(), request.getRemoteAddr());
        return REDIRECT_HOME;
    }

    @GetMapping("/register")
    public String registerPage(Authentication authentication, Model model) {
        if (isSignedIn(authentication)) {
            return REDIRECT_HOME;
        }
        model.addAttribute("username", "");
        model.addAttribute("email", "");
        model.addAttribute("displayName", "");
        return "auth/register";
    }

    @PostMapping("/register")
    public String registerSubmit(
            @RequestParam(defaultValue = "") String username,
            @RequestParam(defaultValue = "") String email,
            @RequestParam(defaultValue = "") String displayName,
            @RequestParam(defaultValue = "") String password,
            Model model
    ) {
        try {
            authUseCase.registerResident(username, email, displayName, password);
            return "redirect:/login?registered=1";
        } catch (DomainValidationException | DuplicateUsernameException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            model.addAttribute("username", username);
            model.addAttribute("email", email);
            model.addAttribute("displayName", displayName);
            return "auth/register";
        }
    }

    private boolean isSignedIn(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof Siagap3kPrincipal;
    }
}
