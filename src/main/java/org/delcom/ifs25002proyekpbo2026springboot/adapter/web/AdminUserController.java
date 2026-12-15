package org.delcom.ifs25002proyekpbo2026springboot.adapter.web;

import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.Siagap3kPrincipal;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DuplicateUsernameException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.UserAdminUseCase;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

@Controller
@RequestMapping("/users")
public class AdminUserController {
    private static final String REDIRECT_USERS = "redirect:/users";
    private static final String ATTR_TOAST_SUCCESS = "toastSuccess";
    private static final String ATTR_TOAST_ERROR = "toastError";
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter
            .ofPattern("dd MMM yyyy", Locale.forLanguageTag("id-ID"))
            .withZone(ZoneId.systemDefault());

    public record UserRowView(
            Long id,
            String username,
            String email,
            String displayName,
            Role role,
            boolean active,
            String createdDateText,
            boolean self
    ) {
    }

    private final UserAdminUseCase userAdminUseCase;

    public AdminUserController(UserAdminUseCase userAdminUseCase) {
        this.userAdminUseCase = userAdminUseCase;
    }

    @GetMapping
    public String listUsers(Authentication authentication, Model model) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        List<UserRowView> users = userAdminUseCase.listUsers(principal.role()).stream()
                .map(u -> new UserRowView(
                        u.id(),
                        u.username(),
                        u.email(),
                        u.displayName(),
                        u.role(),
                        u.active(),
                        DATE_FORMATTER.format(u.createdAt()),
                        u.id().equals(principal.id())
                ))
                .toList();

        model.addAttribute("users", users);
        model.addAttribute("roles", Role.values());
        return "admin/users";
    }

    @PostMapping
    public String createUser(
            Authentication authentication,
            @RequestParam(defaultValue = "") String username,
            @RequestParam(defaultValue = "") String email,
            @RequestParam(defaultValue = "") String displayName,
            @RequestParam(defaultValue = "") String password,
            @RequestParam(defaultValue = "") String role,
            RedirectAttributes redirectAttributes
    ) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        try {
            Role targetRole = parseRole(role);
            User created = userAdminUseCase.createUser(
                    principal.toDomainUser(),
                    username,
                    email,
                    displayName,
                    password,
                    targetRole
            );
            redirectAttributes.addFlashAttribute(
                    ATTR_TOAST_SUCCESS,
                    "Akun '" + created.username() + "' (" + created.role().label() + ") berhasil dibuat."
            );
        } catch (DomainValidationException | DuplicateUsernameException ex) {
            redirectAttributes.addFlashAttribute(ATTR_TOAST_ERROR, ex.getMessage());
            redirectAttributes.addFlashAttribute("formOpen", true);
            redirectAttributes.addFlashAttribute("draftUsername", username);
            redirectAttributes.addFlashAttribute("draftEmail", email);
            redirectAttributes.addFlashAttribute("draftDisplayName", displayName);
            redirectAttributes.addFlashAttribute("draftRole", role);
        }
        return REDIRECT_USERS;
    }

    @PostMapping("/{id}/status")
    public String toggleUserStatus(
            Authentication authentication,
            @PathVariable Long id,
            RedirectAttributes redirectAttributes
    ) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        try {
            User updated = userAdminUseCase.toggleUserActive(principal.toDomainUser(), id);
            redirectAttributes.addFlashAttribute(
                    ATTR_TOAST_SUCCESS,
                    "Status akun '" + updated.username() + "' diubah menjadi " + (updated.active() ? "Aktif." : "Nonaktif.")
            );
        } catch (DomainValidationException ex) {
            redirectAttributes.addFlashAttribute(ATTR_TOAST_ERROR, ex.getMessage());
        }
        return REDIRECT_USERS;
    }

    private Role parseRole(String raw) {
        try {
            return Role.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new DomainValidationException("Peran yang dipilih tidak valid.");
        }
    }
}
