package org.delcom.ifs25002proyekpbo2026springboot.adapter.security;

import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class Siagap3kUserDetailsService implements UserDetailsService {
    private final UserRepository userRepository;

    public Siagap3kUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String identifier) throws UsernameNotFoundException {
        String normalized = identifier == null ? "" : identifier.trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByUsernameOrEmail(normalized)
                .orElseThrow(() -> new UsernameNotFoundException("Pengguna tidak ditemukan."));
        if (!user.active()) {
            throw new UsernameNotFoundException("Pengguna tidak aktif.");
        }
        return new Siagap3kPrincipal(user.id(), user.username(), user.email(), user.displayName(), user.role());
    }
}
