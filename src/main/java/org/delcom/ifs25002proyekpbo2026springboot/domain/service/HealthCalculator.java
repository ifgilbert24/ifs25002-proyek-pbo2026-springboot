package org.delcom.ifs25002proyekpbo2026springboot.domain.service;

import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Batch;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Box;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.BoxStandard;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.ActivityItem;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.AiSummaryBlock;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.BoxHealthTile;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.BudgetOverview;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.DashboardTask;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.HealthMetric;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.KpiMetric;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.KpiSet;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.PendingApprovalItem;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.ProcurementKpi;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.SystemStatusBlock;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.TopItemMetric;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary.WeeklyUsagePoint;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Item;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.ProcurementRequest;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.StockTransaction;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

public final class HealthCalculator {
    private static final DateTimeFormatter BASIS_DATE = DateTimeFormatter
            .ofPattern("d MMM yyyy", Locale.forLanguageTag("id-ID"));
    private static final DateTimeFormatter WEEK_LABEL = DateTimeFormatter
            .ofPattern("d/M", Locale.forLanguageTag("id-ID"));
    private static final DateTimeFormatter ACTIVITY_TIME = DateTimeFormatter
            .ofPattern("dd MMM, HH:mm", Locale.forLanguageTag("id-ID"));

    private record PairKey(Long boxId, Long itemId) {
    }

    private record SnapshotCounts(int out, int low, int expiringSoon) {
    }

    private HealthCalculator() {
    }

    public static DashboardSummary calculate(
            LocalDate today,
            ZoneId zoneId,
            int requestedWeeks,
            String categoryFilter,
            List<Item> items,
            List<Box> boxes,
            List<BoxStandard> standards,
            List<Batch> batches,
            List<StockTransaction> periodTransactions,
            List<StockTransaction> recentTransactions,
            List<ProcurementRequest> procurements,
            boolean aiConfigured,
            long activeUsers,
            long failedLogins24h,
            long sampleBatches
    ) {
        int weeks = (requestedWeeks == 4 || requestedWeeks == 26) ? requestedWeeks : 12;
        Map<Long, Item> itemById = items.stream().collect(Collectors.toMap(Item::id, i -> i));
        Map<Long, Box> boxById = boxes.stream().collect(Collectors.toMap(Box::id, b -> b));

        boolean emptyInventory = boxes.isEmpty() || standards.isEmpty();
        boolean sampleMode = sampleBatches > 0;

        Map<PairKey, Integer> usableQty = new HashMap<>();
        Map<PairKey, Boolean> hasExpired = new HashMap<>();
        int expiringSoonBatches = 0;

        for (Batch b : batches) {
            if (b.qtyRemaining() <= 0) {
                continue;
            }
            PairKey key = new PairKey(b.boxId(), b.itemId());
            if (b.expiryDate().isBefore(today)) {
                hasExpired.put(key, Boolean.TRUE);
            } else {
                usableQty.merge(key, b.qtyRemaining(), Integer::sum);
                if (!b.expiryDate().isAfter(today.plusDays(30))) {
                    expiringSoonBatches++;
                }
            }
        }

        int totalMandatory = 0;
        int safeMandatory = 0;
        int outCount = 0;
        int lowCount = 0;

        Map<Long, Integer> neededUnitsByItem = new HashMap<>();
        List<DashboardTask> tasks = new ArrayList<>();

        for (BoxStandard std : standards) {
            Item item = itemById.get(std.itemId());
            Box box = boxById.get(std.boxId());
            if (item == null || box == null) {
                continue;
            }
            PairKey key = new PairKey(std.boxId(), std.itemId());
            int qty = usableQty.getOrDefault(key, 0);
            boolean expiredInside = hasExpired.getOrDefault(key, Boolean.FALSE);

            if (item.mandatory()) {
                totalMandatory++;
                if (qty >= std.parLevel() && !expiredInside) {
                    safeMandatory++;
                }
            }

            if (qty == 0) {
                if (item.mandatory()) {
                    outCount++;
                }
                int need = Math.max(std.parLevel() * 2, std.parLevel() + 2);
                neededUnitsByItem.merge(item.id(), need, Integer::sum);
                if (item.mandatory()) {
                    tasks.add(new DashboardTask(
                            "OUT-" + box.id() + "-" + item.id(),
                            "KRITIS",
                            item.id(),
                            item.name(),
                            box.id(),
                            box.code(),
                            null,
                            roundToPack(need, item.packSize()),
                            "Stok habis, segera pesan ulang",
                            "ORDER",
                            "Pesan"
                    ));
                }
            } else if (qty <= std.parLevel()) {
                if (item.mandatory()) {
                    lowCount++;
                }
                int need = Math.max(1, (std.parLevel() * 2) - qty);
                neededUnitsByItem.merge(item.id(), need, Integer::sum);
                if (item.mandatory()) {
                    tasks.add(new DashboardTask(
                            "LOW-" + box.id() + "-" + item.id(),
                            "PERHATIAN",
                            item.id(),
                            item.name(),
                            box.id(),
                            box.code(),
                            null,
                            roundToPack(need, item.packSize()),
                            "Sisa " + qty + " " + item.unit() + " (par " + std.parLevel() + ")",
                            "ORDER",
                            "Pesan"
                    ));
                }
            }
        }

        for (Batch b : batches) {
            if (b.qtyRemaining() <= 0) {
                continue;
            }
            Item item = itemById.get(b.itemId());
            Box box = boxById.get(b.boxId());
            if (item == null || box == null) {
                continue;
            }
            if (b.expiryDate().isBefore(today)) {
                tasks.add(new DashboardTask(
                        "EXP-" + b.id(),
                        "KEDALUWARSA",
                        item.id(),
                        item.name(),
                        box.id(),
                        box.code(),
                        b.id(),
                        b.qtyRemaining(),
                        "Kedaluwarsa " + b.expiryDate().format(BASIS_DATE) + ", perlu dimusnahkan",
                        "DISPOSE",
                        "Musnahkan"
                ));
            } else if (!b.expiryDate().isAfter(today.plusDays(14))) {
                long daysLeft = Math.max(0L, java.time.temporal.ChronoUnit.DAYS.between(today, b.expiryDate()));
                tasks.add(new DashboardTask(
                        "SOON-" + b.id(),
                        "SEGERA",
                        item.id(),
                        item.name(),
                        box.id(),
                        box.code(),
                        b.id(),
                        b.qtyRemaining(),
                        "Kedaluwarsa " + daysLeft + " hari lagi",
                        "TRANSFER",
                        "Utamakan"
                ));
            }
        }

        tasks.sort(Comparator.comparingInt(t -> severityRank(t.severity())));
        List<DashboardTask> topTasks = tasks.size() > 6 ? tasks.subList(0, 6) : tasks;

        int healthPercent = emptyInventory || totalMandatory == 0
                ? 0
                : (int) Math.round((safeMandatory * 100.0) / totalMandatory);
        String healthLevel;
        String healthLabel;
        if (emptyInventory) {
            healthLevel = "KOSONG";
            healthLabel = "Belum ada data";
        } else if (healthPercent >= 90) {
            healthLevel = "BAIK";
            healthLabel = "Baik";
        } else if (healthPercent >= 70) {
            healthLevel = "PERLU_PERHATIAN";
            healthLabel = "Perlu perhatian";
        } else {
            healthLevel = "KRITIS";
            healthLabel = "Kritis";
        }

        SnapshotCounts sevenDaysAgo = computeSevenDaysAgo(
                today.minusDays(7), zoneId, itemById, standards, batches, periodTransactions
        );

        int procurementItems = 0;
        long procurementCost = 0L;
        for (Map.Entry<Long, Integer> entry : neededUnitsByItem.entrySet()) {
            Item item = itemById.get(entry.getKey());
            if (item == null || entry.getValue() <= 0) {
                continue;
            }
            int packs = (int) Math.ceil((double) entry.getValue() / Math.max(1, item.packSize()));
            procurementItems++;
            procurementCost += (long) packs * item.packSize() * item.unitPrice();
        }

        KpiSet kpis = new KpiSet(
                new KpiMetric(outCount, outCount - sevenDaysAgo.out()),
                new KpiMetric(lowCount, lowCount - sevenDaysAgo.low()),
                new KpiMetric(expiringSoonBatches, expiringSoonBatches - sevenDaysAgo.expiringSoon()),
                new ProcurementKpi(procurementItems, procurementCost)
        );

        List<WeeklyUsagePoint> usageWeekly = computeWeeklyUsage(
                today, zoneId, weeks, categoryFilter, itemById, periodTransactions
        );

        List<BoxHealthTile> boxTiles = computeBoxTiles(
                boxes, standards, usableQty, hasExpired
        );

        List<TopItemMetric> topItems = computeTopItems(
                today.minusWeeks(weeks), zoneId, categoryFilter, itemById, periodTransactions
        );

        List<ActivityItem> activityItems = recentTransactions.stream()
                .limit(8)
                .map(tx -> {
                    Item item = itemById.get(tx.itemId());
                    Box box = boxById.get(tx.boxId());
                    String itemName = item != null ? item.name() : "Item";
                    String boxCode = box != null ? box.code() : "-";
                    String verb = switch (tx.txType()) {
                        case "PAKAI" -> "Pemakaian " + tx.qty() + " " + itemName + " di " + boxCode;
                        case "TERIMA" -> "Penerimaan " + tx.qty() + " " + itemName + " ke " + boxCode;
                        case "MUSNAH" -> "Pemusnahan " + tx.qty() + " " + itemName + " kedaluwarsa di " + boxCode;
                        case "LAPOR" -> "Laporan kondisi " + itemName + " di " + boxCode;
                        default -> tx.txType() + " " + tx.qty() + " " + itemName + " di " + boxCode;
                    };
                    String tsText = ACTIVITY_TIME.withZone(zoneId).format(tx.createdAt());
                    return new ActivityItem(tsText, verb, tx.actorUsername());
                })
                .toList();

        List<PendingApprovalItem> pendingApprovals = procurements.stream()
                .filter(p -> "DIAJUKAN".equalsIgnoreCase(p.status()))
                .map(p -> new PendingApprovalItem(
                        p.id(),
                        p.periodLabel(),
                        p.itemCount(),
                        p.totalAmount(),
                        p.budgetAmount(),
                        p.requesterUsername(),
                        p.reason(),
                        p.status()
                ))
                .toList();

        long monthlyBudget = procurements.stream()
                .mapToLong(ProcurementRequest::budgetAmount)
                .max()
                .orElse(2500000L);
        long committed = procurements.stream()
                .filter(p -> "DISETUJUI".equalsIgnoreCase(p.status()) || "DIAJUKAN".equalsIgnoreCase(p.status()))
                .mapToLong(ProcurementRequest::totalAmount)
                .sum();
        int budgetPercent = monthlyBudget <= 0 ? 0 : (int) Math.min(100, Math.round((committed * 100.0) / monthlyBudget));
        BudgetOverview budgetOverview = new BudgetOverview(monthlyBudget, committed, budgetPercent);

        String aiText;
        if (emptyInventory) {
            aiText = "Belum ada data kotak atau stok yang tercatat. Muat data contoh atau tambahkan kotak pertama untuk mulai memantau.";
        } else if (outCount == 0 && lowCount == 0 && expiringSoonBatches == 0) {
            aiText = "Seluruh " + boxes.size() + " kotak P3K dalam kondisi aman. Tidak ada item wajib yang habis atau mendekati kedaluwarsa dalam 30 hari.";
        } else {
            aiText = safeMandatory + " dari " + totalMandatory + " pasangan item wajib aman. Terdapat "
                    + outCount + " item habis, " + lowCount + " menipis, dan " + expiringSoonBatches
                    + " batch kedaluwarsa dalam 30 hari. Prioritaskan pengadaan item kritis lebih dulu.";
        }
        AiSummaryBlock aiBlock = new AiSummaryBlock(
                aiConfigured,
                aiText,
                "Data " + today.format(BASIS_DATE) + ", " + boxes.size() + " kotak"
        );

        SystemStatusBlock systemStatus = new SystemStatusBlock(
                aiConfigured,
                activeUsers,
                failedLogins24h,
                sampleBatches
        );

        boolean allSafe = !emptyInventory && topTasks.isEmpty() && outCount == 0 && lowCount == 0;
        int actionableCount = topTasks.size() + pendingApprovals.size();

        return new DashboardSummary(
                Instant.now(),
                Role.PETUGAS,
                sampleMode,
                emptyInventory,
                allSafe,
                actionableCount,
                new HealthMetric(healthPercent, safeMandatory, totalMandatory, healthLevel, healthLabel),
                kpis,
                topTasks,
                usageWeekly,
                boxTiles,
                topItems,
                activityItems,
                aiBlock,
                pendingApprovals,
                budgetOverview,
                systemStatus
        );
    }

    public static DashboardSummary sliceForRole(DashboardSummary full, Role role, String actorUsername) {
        if (role == Role.PENGHUNI) {
            List<ActivityItem> ownActivity = full.activity().stream()
                    .filter(a -> a.actorUsername().equalsIgnoreCase(actorUsername))
                    .toList();
            return new DashboardSummary(
                    full.generatedAt(),
                    role,
                    full.sampleMode(),
                    full.emptyInventory(),
                    full.allSafe(),
                    0,
                    full.health(),
                    null,
                    List.of(),
                    List.of(),
                    full.boxes(),
                    List.of(),
                    ownActivity,
                    null,
                    List.of(),
                    null,
                    null
            );
        }
        if (role == Role.PEMBINA) {
            return new DashboardSummary(
                    full.generatedAt(),
                    role,
                    full.sampleMode(),
                    full.emptyInventory(),
                    full.allSafe(),
                    full.pendingApprovals().size(),
                    full.health(),
                    full.kpis(),
                    List.of(),
                    full.usageWeekly(),
                    full.boxes(),
                    full.topItems(),
                    full.activity(),
                    full.ai(),
                    full.pendingApprovals(),
                    full.budgetOverview(),
                    null
            );
        }
        if (role == Role.ADMIN) {
            return new DashboardSummary(
                    full.generatedAt(),
                    role,
                    full.sampleMode(),
                    full.emptyInventory(),
                    full.allSafe(),
                    full.tasks().size(),
                    full.health(),
                    full.kpis(),
                    full.tasks(),
                    full.usageWeekly(),
                    full.boxes(),
                    full.topItems(),
                    full.activity(),
                    full.ai(),
                    List.of(),
                    null,
                    full.systemStatus()
            );
        }
        return new DashboardSummary(
                full.generatedAt(),
                Role.PETUGAS,
                full.sampleMode(),
                full.emptyInventory(),
                full.allSafe(),
                full.tasks().size(),
                full.health(),
                full.kpis(),
                full.tasks(),
                full.usageWeekly(),
                full.boxes(),
                full.topItems(),
                full.activity(),
                full.ai(),
                List.of(),
                null,
                null
        );
    }

    private static SnapshotCounts computeSevenDaysAgo(
            LocalDate pastDate,
            ZoneId zoneId,
            Map<Long, Item> itemById,
            List<BoxStandard> standards,
            List<Batch> batches,
            List<StockTransaction> txs
    ) {
        Map<PairKey, Integer> netChangeAfterPast = new HashMap<>();
        for (StockTransaction tx : txs) {
            LocalDate txDate = tx.createdAt().atZone(zoneId).toLocalDate();
            if (!txDate.isAfter(pastDate)) {
                continue;
            }
            PairKey key = new PairKey(tx.boxId(), tx.itemId());
            int delta = switch (tx.txType()) {
                case "PAKAI", "MUSNAH" -> tx.qty();
                case "TERIMA" -> -tx.qty();
                default -> 0;
            };
            netChangeAfterPast.merge(key, delta, Integer::sum);
        }

        Map<PairKey, Integer> pastUsable = new HashMap<>();
        int pastExpiring = 0;
        for (Batch b : batches) {
            if (b.receivedDate().isAfter(pastDate)) {
                continue;
            }
            if (!b.expiryDate().isBefore(pastDate) && b.qtyRemaining() > 0) {
                PairKey key = new PairKey(b.boxId(), b.itemId());
                pastUsable.merge(key, b.qtyRemaining(), Integer::sum);
                if (!b.expiryDate().isAfter(pastDate.plusDays(30))) {
                    pastExpiring++;
                }
            }
        }

        int pastOut = 0;
        int pastLow = 0;
        for (BoxStandard std : standards) {
            Item item = itemById.get(std.itemId());
            if (item == null || !item.mandatory()) {
                continue;
            }
            PairKey key = new PairKey(std.boxId(), std.itemId());
            int estQty = Math.max(0, pastUsable.getOrDefault(key, 0) + netChangeAfterPast.getOrDefault(key, 0));
            if (estQty == 0) {
                pastOut++;
            } else if (estQty <= std.parLevel()) {
                pastLow++;
            }
        }
        return new SnapshotCounts(pastOut, pastLow, pastExpiring);
    }

    private static List<WeeklyUsagePoint> computeWeeklyUsage(
            LocalDate today,
            ZoneId zoneId,
            int weeks,
            String categoryFilter,
            Map<Long, Item> itemById,
            List<StockTransaction> txs
    ) {
        LocalDate currentWeekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate firstWeekStart = currentWeekStart.minusWeeks(weeks - 1L);

        Map<LocalDate, Integer> unitsByWeek = new HashMap<>();
        for (StockTransaction tx : txs) {
            if (!"PAKAI".equals(tx.txType())) {
                continue;
            }
            Item item = itemById.get(tx.itemId());
            if (categoryFilter != null && !categoryFilter.isBlank()
                    && (item == null || !categoryFilter.equalsIgnoreCase(item.category()))) {
                continue;
            }
            LocalDate weekStart = tx.createdAt().atZone(zoneId).toLocalDate()
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            if (!weekStart.isBefore(firstWeekStart) && !weekStart.isAfter(currentWeekStart)) {
                unitsByWeek.merge(weekStart, tx.qty(), Integer::sum);
            }
        }

        int maxUnits = Math.max(1, unitsByWeek.values().stream().mapToInt(Integer::intValue).max().orElse(1));
        List<WeeklyUsagePoint> points = new ArrayList<>();
        for (int i = 0; i < weeks; i++) {
            LocalDate ws = firstWeekStart.plusWeeks(i);
            int units = unitsByWeek.getOrDefault(ws, 0);
            int heightPercent = units == 0 ? 4 : Math.max(10, (int) Math.round((units * 100.0) / maxUnits));
            points.add(new WeeklyUsagePoint(ws, ws.format(WEEK_LABEL), units, heightPercent));
        }
        return points;
    }

    private static List<BoxHealthTile> computeBoxTiles(
            List<Box> boxes,
            List<BoxStandard> standards,
            Map<PairKey, Integer> usableQty,
            Map<PairKey, Boolean> hasExpired
    ) {
        Map<Long, List<BoxStandard>> standardsByBox = standards.stream()
                .collect(Collectors.groupingBy(BoxStandard::boxId));

        return boxes.stream()
                .limit(12)
                .map(box -> {
                    List<BoxStandard> boxStandards = standardsByBox.getOrDefault(box.id(), List.of());
                    if (boxStandards.isEmpty()) {
                        return new BoxHealthTile(box.id(), box.code(), box.name(), box.building(), box.floor(), 0, "WARN", "Belum diatur");
                    }
                    int total = boxStandards.size();
                    int ok = 0;
                    boolean anyExpired = false;
                    for (BoxStandard std : boxStandards) {
                        PairKey key = new PairKey(box.id(), std.itemId());
                        int qty = usableQty.getOrDefault(key, 0);
                        boolean expired = hasExpired.getOrDefault(key, Boolean.FALSE);
                        if (expired) {
                            anyExpired = true;
                        }
                        if (qty >= std.parLevel() && !expired) {
                            ok++;
                        }
                    }
                    int pct = (int) Math.round((ok * 100.0) / total);
                    String status;
                    String label;
                    if (pct >= 85 && !anyExpired) {
                        status = "OK";
                        label = "Aman";
                    } else if (pct >= 50) {
                        status = "WARN";
                        label = "Perhatian";
                    } else {
                        status = "DANGER";
                        label = "Kritis";
                    }
                    return new BoxHealthTile(box.id(), box.code(), box.name(), box.building(), box.floor(), pct, status, label);
                })
                .toList();
    }

    private static List<TopItemMetric> computeTopItems(
            LocalDate sinceDate,
            ZoneId zoneId,
            String categoryFilter,
            Map<Long, Item> itemById,
            List<StockTransaction> txs
    ) {
        Map<Long, Integer> unitsByItem = new HashMap<>();
        for (StockTransaction tx : txs) {
            if (!"PAKAI".equals(tx.txType())) {
                continue;
            }
            LocalDate txDate = tx.createdAt().atZone(zoneId).toLocalDate();
            if (txDate.isBefore(sinceDate)) {
                continue;
            }
            Item item = itemById.get(tx.itemId());
            if (item == null) {
                continue;
            }
            if (categoryFilter != null && !categoryFilter.isBlank()
                    && !categoryFilter.equalsIgnoreCase(item.category())) {
                continue;
            }
            unitsByItem.merge(item.id(), tx.qty(), Integer::sum);
        }

        int max = Math.max(1, unitsByItem.values().stream().mapToInt(Integer::intValue).max().orElse(1));
        return unitsByItem.entrySet().stream()
                .sorted(Map.Entry.<Long, Integer>comparingByValue().reversed())
                .limit(5)
                .map(e -> {
                    Item item = itemById.get(e.getKey());
                    int pct = Math.max(12, (int) Math.round((e.getValue() * 100.0) / max));
                    return new TopItemMetric(item.id(), item.name(), item.category(), e.getValue(), pct);
                })
                .toList();
    }

    private static int roundToPack(int qty, int packSize) {
        int safePack = Math.max(1, packSize);
        int packs = (int) Math.ceil((double) qty / safePack);
        return Math.max(safePack, packs * safePack);
    }

    private static int severityRank(String severity) {
        return switch (severity) {
            case "KRITIS" -> 0;
            case "KEDALUWARSA" -> 1;
            case "SEGERA" -> 2;
            default -> 3;
        };
    }
}
