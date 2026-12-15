package org.delcom.ifs25002proyekpbo2026springboot.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.Siagap3kPrincipal;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.ForbiddenActionException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AiAnswer;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Item;
import org.delcom.ifs25002proyekpbo2026springboot.framework.config.Siagap3kProperties;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.CopilotUseCase;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.DashboardUseCase;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Controller
public class DashboardController {
    private static final String REDIRECT_HOME = "redirect:/";
    private static final String ATTR_TOAST_SUCCESS = "toastSuccess";
    private static final String ATTR_TOAST_ERROR = "toastError";
    private static final Locale ID_LOCALE = Locale.forLanguageTag("id-ID");
    private static final DateTimeFormatter TODAY_FORMATTER = DateTimeFormatter
            .ofPattern("EEEE, d MMMM yyyy", ID_LOCALE);

    private final DashboardUseCase dashboardUseCase;
    private final CopilotUseCase copilotUseCase;
    private final Siagap3kProperties properties;

    public DashboardController(
            DashboardUseCase dashboardUseCase,
            CopilotUseCase copilotUseCase,
            Siagap3kProperties properties
    ) {
        this.dashboardUseCase = dashboardUseCase;
        this.copilotUseCase = copilotUseCase;
        this.properties = properties;
    }

    @GetMapping("/")
    public String dashboard(
            Authentication authentication,
            @RequestParam(defaultValue = "12") int weeks,
            @RequestParam(defaultValue = "") String category,
            @RequestParam(required = false) String refresh,
            Model model
    ) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        int normalizedWeeks = (weeks == 4 || weeks == 26) ? weeks : 12;

        DashboardSummary summary = dashboardUseCase.getDashboard(
                principal.toDomainUser(),
                normalizedWeeks,
                category,
                properties.isAiConfigured(),
                refresh != null
        );

        List<String> categories = dashboardUseCase.listItems().stream()
                .map(Item::category)
                .distinct()
                .sorted()
                .toList();

        model.addAttribute("summary", summary);
        model.addAttribute("selectedWeeks", normalizedWeeks);
        model.addAttribute("selectedCategory", category);
        model.addAttribute("categories", categories);
        model.addAttribute("boxes", dashboardUseCase.listBoxes());
        model.addAttribute("items", dashboardUseCase.listItems());
        model.addAttribute("aiSuggestions", copilotUseCase.suggestionsFor(principal.role()));
        model.addAttribute("greeting", greetingFor(LocalTime.now()));
        model.addAttribute("todayFormatted", LocalDate.now().format(TODAY_FORMATTER));
        model.addAttribute("rupiahHelper", NumberFormat.getCurrencyInstance(ID_LOCALE));
        return "dashboard/index";
    }

    @PostMapping("/actions/usage")
    public String recordUsage(
            Authentication authentication,
            @RequestParam Long boxId,
            @RequestParam Long itemId,
            @RequestParam int qty,
            @RequestParam(defaultValue = "Luka ringan") String reasonCategory,
            RedirectAttributes redirectAttributes
    ) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        try {
            dashboardUseCase.recordQuickUsage(
                    principal.toDomainUser(),
                    boxId,
                    itemId,
                    qty,
                    reasonCategory
            );
            redirectAttributes.addFlashAttribute(ATTR_TOAST_SUCCESS, "Pemakaian berhasil dicatat dengan aturan FEFO.");
        } catch (DomainValidationException | ForbiddenActionException ex) {
            redirectAttributes.addFlashAttribute(ATTR_TOAST_ERROR, ex.getMessage());
        }
        return REDIRECT_HOME;
    }

    @PostMapping("/actions/report-issue")
    public String reportIssue(
            Authentication authentication,
            @RequestParam Long boxId,
            @RequestParam Long itemId,
            @RequestParam(defaultValue = "") String note,
            RedirectAttributes redirectAttributes
    ) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        try {
            dashboardUseCase.reportIssue(
                    principal.toDomainUser(),
                    boxId,
                    itemId,
                    note
            );
            redirectAttributes.addFlashAttribute(ATTR_TOAST_SUCCESS, "Laporan kondisi kotak terkirim ke petugas.");
        } catch (DomainValidationException | ForbiddenActionException ex) {
            redirectAttributes.addFlashAttribute(ATTR_TOAST_ERROR, ex.getMessage());
        }
        return REDIRECT_HOME;
    }

    @PostMapping("/actions/task-resolve")
    public String resolveTask(
            Authentication authentication,
            @RequestParam String action,
            @RequestParam Long itemId,
            @RequestParam Long boxId,
            @RequestParam(required = false) Long batchId,
            @RequestParam(defaultValue = "1") int qty,
            RedirectAttributes redirectAttributes
    ) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        try {
            String message = dashboardUseCase.executeTaskAction(
                    principal.toDomainUser(),
                    action,
                    itemId,
                    boxId,
                    batchId,
                    qty
            );
            redirectAttributes.addFlashAttribute(ATTR_TOAST_SUCCESS, message);
        } catch (DomainValidationException | ForbiddenActionException ex) {
            redirectAttributes.addFlashAttribute(ATTR_TOAST_ERROR, ex.getMessage());
        }
        return REDIRECT_HOME;
    }

    @PostMapping("/actions/procurement/{id}/decide")
    public String decideProcurement(
            Authentication authentication,
            @PathVariable Long id,
            @RequestParam boolean approve,
            @RequestParam(defaultValue = "") String note,
            RedirectAttributes redirectAttributes
    ) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        try {
            String msg = dashboardUseCase.decideProcurement(
                    principal.toDomainUser(),
                    id,
                    approve,
                    note
            );
            redirectAttributes.addFlashAttribute(ATTR_TOAST_SUCCESS, msg);
        } catch (DomainValidationException | ForbiddenActionException ex) {
            redirectAttributes.addFlashAttribute(ATTR_TOAST_ERROR, ex.getMessage());
        }
        return REDIRECT_HOME;
    }

    @PostMapping("/actions/ai-feedback")
    public String submitAiFeedback(
            Authentication authentication,
            @RequestParam boolean helpful,
            RedirectAttributes redirectAttributes
    ) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        dashboardUseCase.submitAiFeedback(principal.toDomainUser(), helpful);
        redirectAttributes.addFlashAttribute(ATTR_TOAST_SUCCESS, "Terima kasih atas masukan Anda.");
        return REDIRECT_HOME;
    }

    @PostMapping("/actions/ai-ask")
    public Object askAi(
            Authentication authentication,
            @RequestParam(defaultValue = "") String question,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes
    ) {
        Siagap3kPrincipal principal = (Siagap3kPrincipal) authentication.getPrincipal();
        String accept = request.getHeader("Accept");
        String requestedWith = request.getHeader("X-Requested-With");
        boolean expectsJson = (accept != null && accept.contains("application/json"))
                || "fetch".equalsIgnoreCase(requestedWith);
        try {
            AiAnswer answer = copilotUseCase.ask(principal.toDomainUser(), question);
            if (expectsJson) {
                return ResponseEntity.ok(answer);
            }
            redirectAttributes.addFlashAttribute("aiLastQuestion", question.trim());
            redirectAttributes.addFlashAttribute("aiLastAnswer", answer);
            redirectAttributes.addFlashAttribute("aiOpen", true);
            return REDIRECT_HOME;
        } catch (DomainValidationException ex) {
            if (expectsJson) {
                return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
            }
            redirectAttributes.addFlashAttribute("aiError", ex.getMessage());
            redirectAttributes.addFlashAttribute("aiOpen", true);
            return REDIRECT_HOME;
        }
    }

    public static String formatRupiah(long amount) {
        NumberFormat nf = NumberFormat.getIntegerInstance(ID_LOCALE);
        return "Rp " + nf.format(amount);
    }

    private String greetingFor(LocalTime now) {
        int hour = now.getHour();
        if (hour >= 4 && hour < 11) {
            return "Selamat pagi";
        }
        if (hour >= 11 && hour < 15) {
            return "Selamat siang";
        }
        if (hour >= 15 && hour < 18) {
            return "Selamat sore";
        }
        return "Selamat malam";
    }
}
