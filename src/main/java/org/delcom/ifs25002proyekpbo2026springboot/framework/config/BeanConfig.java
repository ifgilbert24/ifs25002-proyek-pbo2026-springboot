package org.delcom.ifs25002proyekpbo2026springboot.framework.config;

import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AiGateway;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AuditLogRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.InventoryRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.PasswordHasher;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.UserRepository;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.AuthUseCase;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.CopilotUseCase;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.DashboardUseCase;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.UserAdminUseCase;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(Siagap3kProperties.class)
public class BeanConfig {

    @Bean
    public AuthUseCase authUseCase(
            UserRepository userRepository,
            AuditLogRepository auditLogRepository,
            PasswordHasher passwordHasher
    ) {
        return new AuthUseCase(userRepository, auditLogRepository, passwordHasher);
    }

    @Bean
    public UserAdminUseCase userAdminUseCase(
            UserRepository userRepository,
            AuditLogRepository auditLogRepository,
            PasswordHasher passwordHasher
    ) {
        return new UserAdminUseCase(userRepository, auditLogRepository, passwordHasher);
    }

    @Bean
    public DashboardUseCase dashboardUseCase(
            InventoryRepository inventoryRepository,
            UserRepository userRepository,
            AuditLogRepository auditLogRepository
    ) {
        return new DashboardUseCase(inventoryRepository, userRepository, auditLogRepository);
    }

    @Bean
    public CopilotUseCase copilotUseCase(
            InventoryRepository inventoryRepository,
            AuditLogRepository auditLogRepository,
            AiGateway aiGateway,
            Siagap3kProperties properties
    ) {
        return new CopilotUseCase(inventoryRepository, auditLogRepository, aiGateway, properties::isAiConfigured);
    }
}
