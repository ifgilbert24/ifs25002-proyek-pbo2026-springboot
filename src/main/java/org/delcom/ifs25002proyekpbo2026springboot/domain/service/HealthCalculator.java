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
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class HealthCalculator {
    private static final Locale ID_LOCALE = Locale.forLanguageTag("id-ID");
    private static final DateTimeFormatter BASIS_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", ID_LOCALE);
    private static final DateTimeFormatter WEEK_LABEL = DateTimeFormatter.ofPattern("d/M", ID_LOCALE);
    private static final DateTimeFormatter ACTIVITY_TIME = DateTimeFormatter.ofPattern("dd MMM, HH:mm", ID_LOCALE);

    private static final String SEVERITY_KRITIS = "KRITIS";
    private static final String TX_PAKAI = "PAKAI";
    private static final String ACTION_ORDER = "ORDER";
    private static final String LABEL_ORDER = "Pesan";

    public record MetricContext(
            LocalDate today,
            ZoneId zoneId,
            int requestedWeeks,
            String categoryFilter,
            boolean aiConfigured,
            long activeUsers,
            long failedLogins24h
    ) {
    }

    public record InventoryData(
            List<Item> items,
            List<Box> boxes,
            List<BoxStandard> standards,
            List<Batch> batches,
            List<StockTransaction> periodTransactions,
            List<StockTransaction> recentTransactions,
            List<ProcurementRequest> procurements
    ) {
    }

    private record PairKey(Long boxId, Long itemId) {
    }

    private record SnapshotCounts(int out, int low, int expiringSoon) {
    }

    private record StandardEvaluation(int totalMandatory, int safeMandatory, int outCount, int lowCount) {
    }

    private HealthCalculator() {
    }

    public static DashboardSummary calculate(MetricContext ctx, InventoryData data, long sampleBatches) {
        int weeks = (ctx.requestedWeeks() == 4 || ctx.requestedWeeks() == 26) ? ctx.requestedWeeks() : 12;
        Map<Long, Item> itemById = data.items().stream().collect(Collectors.toMap(Item::id, Function.identity()));
        Map<Long, Box> boxById = data.boxes().stream().collect(Collectors.toMap(Box::id, Function.identity()));

        boolean emptyInventory = data.boxes().isEmpty() || data.standards().isEmpty();
        boolean sampleMode = sampleBatches > 0;

        Map<PairKey, Integer> usableQty = new HashMap<>();
        Map<PairKey, Boolean> hasExpired = new HashMap<>();
        int expiringSoonBatches = indexBatches(ctx.today(), data.batches(), usableQty, hasExpired);

        Map<Long, Integer> neededUnitsByItem = new HashMap<>();
        List<DashboardTask> tasks = new ArrayList<>();
        StandardEvaluation eval = evaluateStandards(
                data.standards(), itemById, boxById, usableQty, hasExpired, neededUnitsByItem, tasks
        );
        appendExpiryTasks(ctx.today(), data.batches(), itemById, boxById, tasks);

        tasks.sort(Comparator.comparingInt(t -> severityRank(t.severity())));
        List<DashboardTask> topTasks = tasks.size() > 6 ? tasks.subList(0, 6) : tasks;

        HealthMetric health = resolveHealthMetric(emptyInventory, eval);
        SnapshotCounts sevenDaysAgo = computeSevenDaysAgo(ctx.today().minusDays(7), ctx.zoneId(), itemById, data);
        KpiSet kpis = new KpiSet(
                new KpiMetric(eval.outCount(), eval.outCount() - sevenDaysAgo.out()),
                new KpiMetric(eval.lowCount(), eval.lowCount() - sevenDaysAgo.low()),
                new KpiMetric(expiringSoonBatches, expiringSoonBatches - sevenDaysAgo.expiringSoon()),
                computeProcurementKpi(neededUnitsByItem, itemById)
        );

        List<WeeklyUsagePoint> usageWeekly = computeWeeklyUsage(
                ctx.today(), ctx.zoneId(), weeks, ctx.categoryFilter(), itemById, data.periodTransactions()
        );
        List<BoxHealthTile> boxTiles = computeBoxTiles(data.boxes(), data.standards(), usableQty, hasExpired);
        List<TopItemMetric> topItems = computeTopItems(
                ctx.today().minusWeeks(weeks), ctx.zoneId(), ctx.categoryFilter(), itemById, data.periodTransactions()
        );
        List<ActivityItem> activityItems = buildActivityItems(
                ctx.zoneId(), itemById, boxById, data.recentTransactions()
        );
        List<PendingApprovalItem> pendingApprovals = extractPendingApprovals(data.procurements());
        BudgetOverview budgetOverview = buildBudgetOverview(data.procurements());
        AiSummaryBlock aiBlock = buildAiSummaryBlock(
                ctx, emptyInventory, eval, expiringSoonBatches, data.boxes().size()
        );
        SystemStatusBlock systemStatus = new SystemStatusBlock(
                ctx.aiConfigured(), ctx.activeUsers(), ctx.failedLogins24h(), sampleBatches
        );

        boolean allSafe = !emptyInventory && topTasks.isEmpty() && eval.outCount() == 0 && eval.lowCount() == 0;
        return new DashboardSummary(
                Instant.now(),
                Role.PETUGAS,
                sampleMode,
                emptyInventory,
                allSafe,
                topTasks.size() + pendingApprovals.size(),
                health,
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

    private static final class EvalState {
        int totalMandatory;
        int safeMandatory;
        int outCount;
        int lowCount;
        final Map<Long, Integer> neededUnitsByItem;
        final List<DashboardTask> tasks;

        EvalState(Map<Long, Integer> neededUnitsByItem, List<DashboardTask> tasks) {
            this.neededUnitsByItem = neededUnitsByItem;
            this.tasks = tasks;
        }
    }

    private static int indexBatches(
            LocalDate today,
            List<Batch> batches,
            Map<PairKey, Integer> usableQty,
            Map<PairKey, Boolean> hasExpired
    ) {
        int expiringSoon = 0;
        LocalDate warningLimit = today.plusDays(30);
        for (Batch b : batches) {
            if (b.qtyRemaining() > 0) {
                PairKey key = new PairKey(b.boxId(), b.itemId());
                if (b.expiryDate().isBefore(today)) {
                    hasExpired.put(key, Boolean.TRUE);
                } else {
                    usableQty.merge(key, b.qtyRemaining(), Integer::sum);
                    if (!b.expiryDate().isAfter(warningLimit)) {
                        expiringSoon++;
                    }
                }
            }
        }
        return expiringSoon;
    }

    private static StandardEvaluation evaluateStandards(
            List<BoxStandard> standards,
            Map<Long, Item> itemById,
            Map<Long, Box> boxById,
            Map<PairKey, Integer> usableQty,
            Map<PairKey, Boolean> hasExpired,
            Map<Long, Integer> neededUnitsByItem,
            List<DashboardTask> tasks
    ) {
        EvalState state = new EvalState(neededUnitsByItem, tasks);
        for (BoxStandard std : standards) {
            Item item = itemById.get(std.itemId());
            Box box = boxById.get(std.boxId());
            if (item != null && box != null) {
                PairKey key = new PairKey(std.boxId(), std.itemId());
                int qty = usableQty.getOrDefault(key, 0);
                boolean expiredInside = hasExpired.getOrDefault(key, Boolean.FALSE);
                evaluateSingleStandard(std, box, item, qty, expiredInside, state);
            }
        }
        return new StandardEvaluation(state.totalMandatory, state.safeMandatory, state.outCount, state.lowCount);
    }

    private static void evaluateSingleStandard(
            BoxStandard std,
            Box box,
            Item item,
            int qty,
            boolean expiredInside,
            EvalState state
    ) {
        if (item.mandatory()) {
            state.totalMandatory++;
            if (qty >= std.parLevel() && !expiredInside) {
                state.safeMandatory++;
            }
        }
        if (qty == 0) {
            state.outCount += item.mandatory() ? 1 : 0;
            recordLowOrOutTask(box, item, std.parLevel(), 0, true, state.neededUnitsByItem, state.tasks);
        } else if (qty <= std.parLevel()) {
            state.lowCount += item.mandatory() ? 1 : 0;
            recordLowOrOutTask(box, item, std.parLevel(), qty, false, state.neededUnitsByItem, state.tasks);
        }
    }

    private static void recordLowOrOutTask(
            Box box,
            Item item,
            int parLevel,
            int qty,
            boolean isOut,
            Map<Long, Integer> neededUnitsByItem,
            List<DashboardTask> tasks
    ) {
        int need = isOut
                ? Math.max(parLevel * 2, parLevel + 2)
                : Math.max(1, (parLevel * 2) - qty);
        neededUnitsByItem.merge(item.id(), need, Integer::sum);
        if (!item.mandatory()) {
            return;
        }
        String taskId = (isOut ? "OUT-" : "LOW-") + box.id() + "-" + item.id();
        String severity = isOut ? SEVERITY_KRITIS : "PERHATIAN";
        String reason = isOut
                ? "Stok habis, segera pesan ulang"
                : "Sisa " + qty + " " + item.unit() + " (par " + parLevel + ")";
        tasks.add(new DashboardTask(
                taskId,
                severity,
                item.id(),
                item.name(),
                box.id(),
                box.code(),
                null,
                roundToPack(need, item.packSize()),
                reason,
                ACTION_ORDER,
                LABEL_ORDER
        ));
    }

    private static void appendExpiryTasks(
            LocalDate today,
            List<Batch> batches,
            Map<Long, Item> itemById,
            Map<Long, Box> boxById,
            List<DashboardTask> tasks
    ) {
        LocalDate soonLimit = today.plusDays(14);
        for (Batch b : batches) {
            if (b.qtyRemaining() > 0) {
                Item item = itemById.get(b.itemId());
                Box box = boxById.get(b.boxId());
                if (item != null && box != null) {
                    appendSingleBatchExpiryTask(today, soonLimit, b, item, box, tasks);
                }
            }
        }
    }

    private static void appendSingleBatchExpiryTask(
            LocalDate today,
            LocalDate soonLimit,
            Batch b,
            Item item,
            Box box,
            List<DashboardTask> tasks
    ) {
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
        } else if (!b.expiryDate().isAfter(soonLimit)) {
            long daysLeft = Math.max(0L, ChronoUnit.DAYS.between(today, b.expiryDate()));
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

    private static HealthMetric resolveHealthMetric(boolean emptyInventory, StandardEvaluation eval) {
        int total = eval.totalMandatory();
        int safe = eval.safeMandatory();
        int percent = (emptyInventory || total == 0) ? 0 : (int) Math.round((safe * 100.0) / total);
        if (emptyInventory) {
            return new HealthMetric(percent, safe, total, "KOSONG", "Belum ada data");
        }
        if (percent >= 90) {
            return new HealthMetric(percent, safe, total, "BAIK", "Baik");
        }
        if (percent >= 70) {
            return new HealthMetric(percent, safe, total, "PERLU_PERHATIAN", "Perlu perhatian");
        }
        return new HealthMetric(percent, safe, total, SEVERITY_KRITIS, "Kritis");
    }

    private static ProcurementKpi computeProcurementKpi(
            Map<Long, Integer> neededUnitsByItem,
            Map<Long, Item> itemById
    ) {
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
        return new ProcurementKpi(procurementItems, procurementCost);
    }

    private static List<ActivityItem> buildActivityItems(
            ZoneId zoneId,
            Map<Long, Item> itemById,
            Map<Long, Box> boxById,
            List<StockTransaction> recentTransactions
    ) {
        return recentTransactions.stream()
                .limit(8)
                .map(tx -> toActivityItem(zoneId, itemById, boxById, tx))
                .toList();
    }

    private static ActivityItem toActivityItem(
            ZoneId zoneId,
            Map<Long, Item> itemById,
            Map<Long, Box> boxById,
            StockTransaction tx
    ) {
        Item item = itemById.get(tx.itemId());
        Box box = boxById.get(tx.boxId());
        String itemName = item != null ? item.name() : "Item";
        String boxCode = box != null ? box.code() : "-";
        String verb = switch (tx.txType()) {
            case TX_PAKAI -> "Pemakaian " + tx.qty() + " " + itemName + " di " + boxCode;
            case "TERIMA" -> "Penerimaan " + tx.qty() + " " + itemName + " ke " + boxCode;
            case "MUSNAH" -> "Pemusnahan " + tx.qty() + " " + itemName + " kedaluwarsa di " + boxCode;
            case "LAPOR" -> "Laporan kondisi " + itemName + " di " + boxCode;
            default -> tx.txType() + " " + tx.qty() + " " + itemName + " di " + boxCode;
        };
        return new ActivityItem(ACTIVITY_TIME.withZone(zoneId).format(tx.createdAt()), verb, tx.actorUsername());
    }

    private static List<PendingApprovalItem> extractPendingApprovals(List<ProcurementRequest> procurements) {
        return procurements.stream()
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
    }

    private static BudgetOverview buildBudgetOverview(List<ProcurementRequest> procurements) {
        long monthlyBudget = procurements.stream()
                .mapToLong(ProcurementRequest::budgetAmount)
                .max()
                .orElse(2500000L);
        long committed = procurements.stream()
                .filter(p -> "DISETUJUI".equalsIgnoreCase(p.status()) || "DIAJUKAN".equalsIgnoreCase(p.status()))
                .mapToLong(ProcurementRequest::totalAmount)
                .sum();
        int budgetPercent = monthlyBudget <= 0 ? 0 : (int) Math.min(100, Math.round((committed * 100.0) / monthlyBudget));
        return new BudgetOverview(monthlyBudget, committed, budgetPercent);
    }

    private static AiSummaryBlock buildAiSummaryBlock(
            MetricContext ctx,
            boolean emptyInventory,
            StandardEvaluation eval,
            int expiringSoonBatches,
            int boxCount
    ) {
        String aiText;
        if (emptyInventory) {
            aiText = "Belum ada data kotak atau stok yang tercatat. Muat data contoh atau tambahkan kotak pertama untuk mulai memantau.";
        } else if (eval.outCount() == 0 && eval.lowCount() == 0 && expiringSoonBatches == 0) {
            aiText = "Seluruh " + boxCount + " kotak P3K dalam kondisi aman. Tidak ada item wajib yang habis atau mendekati kedaluwarsa dalam 30 hari.";
        } else {
            aiText = eval.safeMandatory() + " dari " + eval.totalMandatory() + " pasangan item wajib aman. Terdapat "
                    + eval.outCount() + " item habis, " + eval.lowCount() + " menipis, dan " + expiringSoonBatches
                    + " batch kedaluwarsa dalam 30 hari. Prioritaskan pengadaan item kritis lebih dulu.";
        }
        return new AiSummaryBlock(
                ctx.aiConfigured(),
                aiText,
                "Data " + ctx.today().format(BASIS_DATE) + ", " + boxCount + " kotak"
        );
    }

    public static DashboardSummary sliceForRole(DashboardSummary full, Role role, String actorUsername) {
        if (role == Role.PENGHUNI) {
            List<ActivityItem> ownActivity = full.activity().stream()
                    .filter(a -> a.actorUsername().equalsIgnoreCase(actorUsername))
                    .toList();
            return new DashboardSummary(
                    full.generatedAt(), role, full.sampleMode(), full.emptyInventory(), full.allSafe(),
                    0, full.health(), null, List.of(), List.of(), full.boxes(), List.of(),
                    ownActivity, null, List.of(), null, null
            );
        }
        if (role == Role.PEMBINA) {
            return new DashboardSummary(
                    full.generatedAt(), role, full.sampleMode(), full.emptyInventory(), full.allSafe(),
                    full.pendingApprovals().size(), full.health(), full.kpis(), List.of(),
                    full.usageWeekly(), full.boxes(), full.topItems(), full.activity(),
                    full.ai(), full.pendingApprovals(), full.budgetOverview(), null
            );
        }
        if (role == Role.ADMIN) {
            return new DashboardSummary(
                    full.generatedAt(), role, full.sampleMode(), full.emptyInventory(), full.allSafe(),
                    full.tasks().size(), full.health(), full.kpis(), full.tasks(),
                    full.usageWeekly(), full.boxes(), full.topItems(), full.activity(),
                    full.ai(), List.of(), null, full.systemStatus()
            );
        }
        return new DashboardSummary(
                full.generatedAt(), Role.PETUGAS, full.sampleMode(), full.emptyInventory(), full.allSafe(),
                full.tasks().size(), full.health(), full.kpis(), full.tasks(),
                full.usageWeekly(), full.boxes(), full.topItems(), full.activity(),
                full.ai(), List.of(), null, null
        );
    }

    private static SnapshotCounts computeSevenDaysAgo(
            LocalDate pastDate,
            ZoneId zoneId,
            Map<Long, Item> itemById,
            InventoryData data
    ) {
        Map<PairKey, Integer> netChangeAfterPast = computeNetChangeAfter(pastDate, zoneId, data.periodTransactions());
        Map<PairKey, Integer> pastUsable = new HashMap<>();
        int pastExpiring = collectPastBatches(pastDate, data.batches(), pastUsable);

        int pastOut = 0;
        int pastLow = 0;
        for (BoxStandard std : data.standards()) {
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

    private static Map<PairKey, Integer> computeNetChangeAfter(
            LocalDate pastDate,
            ZoneId zoneId,
            List<StockTransaction> txs
    ) {
        Map<PairKey, Integer> netChange = new HashMap<>();
        for (StockTransaction tx : txs) {
            if (!tx.createdAt().atZone(zoneId).toLocalDate().isAfter(pastDate)) {
                continue;
            }
            PairKey key = new PairKey(tx.boxId(), tx.itemId());
            int delta = switch (tx.txType()) {
                case TX_PAKAI, "MUSNAH" -> tx.qty();
                case "TERIMA" -> -tx.qty();
                default -> 0;
            };
            netChange.merge(key, delta, Integer::sum);
        }
        return netChange;
    }

    private static int collectPastBatches(
            LocalDate pastDate,
            List<Batch> batches,
            Map<PairKey, Integer> pastUsable
    ) {
        int pastExpiring = 0;
        LocalDate limit = pastDate.plusDays(30);
        for (Batch b : batches) {
            if (b.receivedDate().isAfter(pastDate) || b.expiryDate().isBefore(pastDate) || b.qtyRemaining() <= 0) {
                continue;
            }
            PairKey key = new PairKey(b.boxId(), b.itemId());
            pastUsable.merge(key, b.qtyRemaining(), Integer::sum);
            if (!b.expiryDate().isAfter(limit)) {
                pastExpiring++;
            }
        }
        return pastExpiring;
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
            if (!matchesUsageFilter(tx, categoryFilter, itemById)) {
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
                .map(box -> buildBoxTile(box, standardsByBox.getOrDefault(box.id(), List.of()), usableQty, hasExpired))
                .toList();
    }

    private static BoxHealthTile buildBoxTile(
            Box box,
            List<BoxStandard> boxStandards,
            Map<PairKey, Integer> usableQty,
            Map<PairKey, Boolean> hasExpired
    ) {
        if (boxStandards.isEmpty()) {
            return new BoxHealthTile(box.id(), box.code(), box.name(), box.building(), box.floor(), 0, "WARN", "Belum diatur");
        }
        int ok = 0;
        boolean anyExpired = false;
        for (BoxStandard std : boxStandards) {
            PairKey key = new PairKey(box.id(), std.itemId());
            boolean expired = hasExpired.getOrDefault(key, Boolean.FALSE);
            anyExpired = anyExpired || expired;
            if (usableQty.getOrDefault(key, 0) >= std.parLevel() && !expired) {
                ok++;
            }
        }
        int pct = (int) Math.round((ok * 100.0) / boxStandards.size());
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
            if (matchesUsageFilter(tx, categoryFilter, itemById)
                    && !tx.createdAt().atZone(zoneId).toLocalDate().isBefore(sinceDate)) {
                unitsByItem.merge(tx.itemId(), tx.qty(), Integer::sum);
            }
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

    private static boolean matchesUsageFilter(
            StockTransaction tx,
            String categoryFilter,
            Map<Long, Item> itemById
    ) {
        if (!TX_PAKAI.equals(tx.txType())) {
            return false;
        }
        Item item = itemById.get(tx.itemId());
        if (item == null) {
            return false;
        }
        return categoryFilter == null
                || categoryFilter.isBlank()
                || categoryFilter.equalsIgnoreCase(item.category());
    }

    private static int roundToPack(int qty, int packSize) {
        int safePack = Math.max(1, packSize);
        int packs = (int) Math.ceil((double) qty / safePack);
        return Math.max(safePack, packs * safePack);
    }

    private static int severityRank(String severity) {
        return switch (severity) {
            case SEVERITY_KRITIS -> 0;
            case "KEDALUWARSA" -> 1;
            case "SEGERA" -> 2;
            default -> 3;
        };
    }
}
