package org.delcom.ifs25002proyekpbo2026springboot.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import org.delcom.ifs25002proyekpbo2026springboot.adapter.security.Siagap3kPrincipal;
import org.delcom.ifs25002proyekpbo2026springboot.framework.config.Siagap3kProperties;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class GlobalModelAdvice {
    private final Siagap3kProperties properties;

    public GlobalModelAdvice(Siagap3kProperties properties) {
        this.properties = properties;
    }

    @ModelAttribute("currentUser")
    public Siagap3kPrincipal currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Siagap3kPrincipal principal) {
            return principal;
        }
        return null;
    }

    @ModelAttribute("currentPath")
    public String currentPath(HttpServletRequest request) {
        return request.getRequestURI();
    }

    @ModelAttribute("demoEnabled")
    public boolean demoEnabled() {
        return properties.isDemoEnabled();
    }

    @ModelAttribute("aiConfigured")
    public boolean aiConfigured() {
        return properties.isAiConfigured();
    }

    @ModelAttribute("dbMode")
    public String dbMode() {
        return properties.dbModeLabel();
    }
}
