package org.delcom.ifs25002proyekpbo2026springboot.framework.config;

import org.delcom.ifs25002proyekpbo2026springboot.usecase.AuthUseCase;
import org.delcom.ifs25002proyekpbo2026springboot.usecase.DashboardUseCase;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class BootstrapRunner implements ApplicationRunner {
    private final AuthUseCase authUseCase;
    private final DashboardUseCase dashboardUseCase;
    private final Siagap3kProperties properties;

    public BootstrapRunner(
            AuthUseCase authUseCase,
            DashboardUseCase dashboardUseCase,
            Siagap3kProperties properties
    ) {
        this.authUseCase = authUseCase;
        this.dashboardUseCase = dashboardUseCase;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        authUseCase.seedDefaultUsers(
                properties.getRootUsername(),
                properties.getRootPassword(),
                properties.isDemoEnabled(),
                properties.getDemoAccessCode()
        );
        dashboardUseCase.seedSampleInventoryIfEmpty(properties.isDemoEnabled());
    }
}
