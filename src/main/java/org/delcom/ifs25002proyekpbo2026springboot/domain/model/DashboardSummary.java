package org.delcom.ifs25002proyekpbo2026springboot.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record DashboardSummary(
        Instant generatedAt,
        Role role,
        boolean sampleMode,
        boolean emptyInventory,
        boolean allSafe,
        int actionableCount,
        HealthMetric health,
        KpiSet kpis,
        List<DashboardTask> tasks,
        List<WeeklyUsagePoint> usageWeekly,
        List<BoxHealthTile> boxes,
        List<TopItemMetric> topItems,
        List<ActivityItem> activity,
        AiSummaryBlock ai,
        List<PendingApprovalItem> pendingApprovals,
        BudgetOverview budgetOverview,
        SystemStatusBlock systemStatus
) {
    public record HealthMetric(int percent, int safePairs, int totalPairs, String level, String label) {
    }

    public record KpiMetric(int value, int deltaVs7d) {
        public String deltaDirection() {
            if (deltaVs7d > 0) {
                return "naik";
            }
            if (deltaVs7d < 0) {
                return "turun";
            }
            return "tetap";
        }
    }

    public record ProcurementKpi(int items, long estimatedCost) {
    }

    public record KpiSet(KpiMetric out, KpiMetric low, KpiMetric expiringSoon, ProcurementKpi procurement) {
    }

    public record DashboardTask(
            String id,
            String severity,
            Long itemId,
            String itemName,
            Long boxId,
            String boxCode,
            Long batchId,
            int suggestedQty,
            String reason,
            String action,
            String actionLabel
    ) {
    }

    public record WeeklyUsagePoint(LocalDate weekStart, String weekLabel, int units, int heightPercent) {
    }

    public record BoxHealthTile(
            Long boxId,
            String code,
            String name,
            String building,
            String floor,
            int completenessPercent,
            String status,
            String statusLabel
    ) {
    }

    public record TopItemMetric(Long itemId, String itemName, String category, int units, int barPercent) {
    }

    public record ActivityItem(String timestampText, String text, String actorUsername) {
    }

    public record AiSummaryBlock(boolean enabled, String summary, String basis) {
    }

    public record PendingApprovalItem(
            Long id,
            String periodLabel,
            int itemCount,
            long totalAmount,
            long budgetAmount,
            String requesterUsername,
            String reason,
            String status
    ) {
    }

    public record BudgetOverview(long monthlyBudget, long committedAmount, int percentUsed) {
    }

    public record SystemStatusBlock(boolean aiConfigured, long activeUsers, long failedLogins24h, long sampleBatches) {
    }
}
