package org.delcom.ifs25002proyekpbo2026springboot.adapter.web;

import jakarta.servlet.http.HttpServletResponse;
import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.Siagap3kPrincipal;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.ForbiddenActionException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AuditLog;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.InventoryRepository;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.AuthUseCase;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.DashboardUseCase;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.UserAdminUseCase;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

@Controller
public class ProfileController {
    private static final String REDIRECT_PROFILE = "redirect:/profile";
    private static final String ATTR_TOAST_SUCCESS = "toastSuccess";
    private static final String ATTR_TOAST_ERROR = "toastError";
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter
            .ofPattern("dd MMM yyyy, HH:mm", Locale.forLanguageTag("id-ID"))
            .withZone(ZoneId.systemDefault());

    public record AuditRowView(String actionLabel, String actorUsername, String detail, String timestampText) {
    }

    private final AuthUseCase authUseCase;
    private final UserAdminUseCase userAdminUseCase;
    private final DashboardUseCase dashboardUseCase;
    private final InventoryRepository inventoryRepository;

    public ProfileController(
            AuthUseCase authUseCase,
            UserAdminUseCase userAdminUseCase,
            DashboardUseCase dashboardUseCase,
            InventoryRepository inventoryRepository
    ) {
        this.authUseCase = authUseCase;
        this.userAdminUseCase = userAdminUseCase;
        this.dashboardUseCase = dashboardUseCase;
        this.inventoryRepository = inventoryRepository;
    }

    @GetMapping("/profile")
    public String profile(Authentication authentication, Model model) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        List<AuditLog> logs = userAdminUseCase.listRecentAudit(principal.toDomainUser(), 10);
        List<AuditRowView> auditViews = logs.stream()
                .map(l -> new AuditRowView(l.action(), l.actorUsername(), l.detail(), TIME_FORMATTER.format(l.createdAt())))
                .toList();

        model.addAttribute("allRoles", Role.values());
        model.addAttribute("sampleBatchesCount", inventoryRepository.countSampleBatches());
        model.addAttribute("auditLogs", auditViews);
        return "profile/index";
    }

    @PostMapping("/profile/password")
    public String changePassword(
            Authentication authentication,
            @RequestParam(defaultValue = "") String currentPassword,
            @RequestParam(defaultValue = "") String newPassword,
            @RequestParam(defaultValue = "") String confirmPassword,
            RedirectAttributes redirectAttributes
    ) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        if (!newPassword.equals(confirmPassword)) {
            redirectAttributes.addFlashAttribute(ATTR_TOAST_ERROR, "Konfirmasi kata sandi baru tidak cocok.");
            return REDIRECT_PROFILE;
        }
        try {
            authUseCase.changePassword(
                    principal.id(),
                    principal.username(),
                    principal.role(),
                    currentPassword,
                    newPassword
            );
            redirectAttributes.addFlashAttribute(ATTR_TOAST_SUCCESS, "Kata sandi berhasil diperbarui.");
        } catch (DomainValidationException ex) {
            redirectAttributes.addFlashAttribute(ATTR_TOAST_ERROR, ex.getMessage());
        }
        return REDIRECT_PROFILE;
    }

    @PostMapping("/actions/sample-data/reset")
    public String resetSampleData(Authentication authentication, RedirectAttributes redirectAttributes) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        try {
            dashboardUseCase.resetSampleData(principal.toDomainUser());
            redirectAttributes.addFlashAttribute(ATTR_TOAST_SUCCESS, "Data contoh P3K berhasil dibuat ulang.");
        } catch (ForbiddenActionException ex) {
            redirectAttributes.addFlashAttribute(ATTR_TOAST_ERROR, ex.getMessage());
        }
        return REDIRECT_PROFILE;
    }

    @PostMapping("/actions/sample-data/clear")
    public String clearSampleData(Authentication authentication, RedirectAttributes redirectAttributes) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        try {
            dashboardUseCase.clearSampleData(principal.toDomainUser());
            redirectAttributes.addFlashAttribute(ATTR_TOAST_SUCCESS, "Seluruh data contoh berhasil dihapus.");
        } catch (ForbiddenActionException ex) {
            redirectAttributes.addFlashAttribute(ATTR_TOAST_ERROR, ex.getMessage());
        }
        return REDIRECT_PROFILE;
    }

    @GetMapping("/akses-ditolak")
    public String accessDenied(HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        return "error/403";
    }
}
