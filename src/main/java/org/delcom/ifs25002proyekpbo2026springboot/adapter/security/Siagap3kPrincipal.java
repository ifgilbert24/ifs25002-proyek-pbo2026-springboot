package org.delcom.ifs25002proyekpbo2026springboot.adapter.security;

import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serial;
import java.io.Serializable;
import java.security.Principal;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

public record Siagap3kPrincipal(
        Long id,
        String username,
        String email,
        String displayName,
        Role role
) implements Principal, UserDetails, Serializable {
    @Serial
    private static final long serialVersionUID = 2L;

    @Override
    public String getName() {
        return username;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getPassword() {
        return "";
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    public String initials() {
        String[] parts = (displayName == null ? "" : displayName).trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) {
            return "SP";
        }
        if (parts.length == 1) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(Locale.ROOT);
        }
        return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
    }

    public User toDomainUser() {
        return toDomainUser("session-placeholder");
    }

    public User toDomainUser(String placeholderHash) {
        return new User(id, username, email, displayName, placeholderHash, role, true, null);
    }
}
