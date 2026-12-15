package org.delcom.ifs25002proyekpbo2026springboot.usecase;

import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.ForbiddenActionException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AuditLog;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Batch;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Box;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.BoxStandard;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Item;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.ProcurementRequest;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.StockTransaction;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AuditLogRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.InventoryRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.UserRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.service.FefoAllocator;
import org.delcom.ifs25002proyekpbo2026springboot.domain.service.HealthCalculator;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

public class DashboardUseCase {
    private static final Duration CACHE_TTL = Duration.ofSeconds(30);

    private record CachedSummary(DashboardSummary summary, Instant expiresAt) {
    }

    private final InventoryRepository inventoryRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final ConcurrentHashMap<String, CachedSummary> cache = new ConcurrentHashMap<>();

    public DashboardUseCase(
            InventoryRepository inventoryRepository,
            UserRepository userRepository,
            AuditLogRepository auditLogRepository
    ) {
        this.inventoryRepository = Objects.requireNonNull(inventoryRepository);
        this.userRepository = Objects.requireNonNull(userRepository);
        this.auditLogRepository = Objects.requireNonNull(auditLogRepository);
    }

    public DashboardSummary getDashboard(
            User actor,
            int requestedWeeks,
            String categoryFilter,
            boolean aiConfigured,
            boolean forceRefresh
    ) {
        int weeks = (requestedWeeks == 4 || requestedWeeks == 26) ? requestedWeeks : 12;
        String safeCategory = categoryFilter == null ? "" : categoryFilter.trim();
        String cacheKey = actor.role().name()
                + "|" + (actor.role() == Role.PENGHUNI ? actor.username() : "*")
                + "|" + weeks
                + "|" + safeCategory.toLowerCase();

        Instant now = Instant.now();
        if (!forceRefresh) {
            CachedSummary cached = cache.get(cacheKey);
            if (cached != null && now.isBefore(cached.expiresAt())) {
                return cached.summary();
            }
        }

        ZoneId zoneId = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zoneId);
        Instant since = today.minusWeeks(26).atStartOfDay(zoneId).toInstant();

        DashboardSummary full = HealthCalculator.calculate(
                today,
                zoneId,
                weeks,
                safeCategory,
                inventoryRepository.findAllItems(),
                inventoryRepository.findAllBoxes(),
                inventoryRepository.findAllBoxStandards(),
                inventoryRepository.findAllBatches(),
                inventoryRepository.findTransactionsSince(since),
                inventoryRepository.findRecentTransactions(20),
                inventoryRepository.findAllProcurements(),
                aiConfigured,
                userRepository.countActive(),
                inventoryRepository.countFailedLoginsSince(now.minus(24, ChronoUnit.HOURS)),
                inventoryRepository.countSampleBatches()
        );

        DashboardSummary sliced = HealthCalculator.sliceForRole(full, actor.role(), actor.username());
        cache.put(cacheKey, new CachedSummary(sliced, now.plus(CACHE_TTL)));
        return sliced;
    }

    public List<Box> listBoxes() {
        return inventoryRepository.findAllBoxes();
    }

    public List<Item> listItems() {
        return inventoryRepository.findAllItems();
    }

    public void recordQuickUsage(User actor, Long boxId, Long itemId, int qty, String reasonCategory) {
        if (actor == null || actor.role() == Role.PEMBINA) {
            throw new ForbiddenActionException("Peran ini tidak mencatat pemakaian stok.");
        }
        Box box = inventoryRepository.findBoxById(boxId)
                .orElseThrow(() -> new DomainValidationException("Kotak P3K tidak ditemukan."));
        Item item = inventoryRepository.findItemById(itemId)
                .orElseThrow(() -> new DomainValidationException("Item P3K tidak ditemukan."));

        List<Batch> batches = inventoryRepository.findBatchesByBoxAndItem(boxId, itemId);
        List<FefoAllocator.Allocation> allocations = FefoAllocator.allocate(
                batches,
                LocalDate.now(),
                qty,
                item.name(),
                box.code()
        );

        String safeReason = (reasonCategory == null || reasonCategory.isBlank()) ? "Keperluan umum" : reasonCategory.trim();
        for (FefoAllocator.Allocation allocation : allocations) {
            inventoryRepository.updateBatchQuantity(allocation.batchId(), allocation.remainingAfter());
            inventoryRepository.saveTransaction(new StockTransaction(
                    null,
                    "PAKAI",
                    itemId,
                    boxId,
                    allocation.batchId(),
                    allocation.deductedQty(),
                    safeReason,
                    actor.username(),
                    Instant.now(),
                    false
            ));
        }

        auditLogRepository.append(AuditLog.of(
                "STOCK_USAGE",
                actor.username(),
                actor.role().name(),
                "Box",
                box.code(),
                "Catat pemakaian " + qty + " " + item.unit() + " " + item.name() + " (" + safeReason + ")"
        ));
        invalidateCache();
    }

    public void reportIssue(User actor, Long boxId, Long itemId, String note) {
        if (actor == null) {
            throw new ForbiddenActionException("Autentikasi diperlukan.");
        }
        Box box = inventoryRepository.findBoxById(boxId)
                .orElseThrow(() -> new DomainValidationException("Kotak P3K tidak ditemukan."));
        Item item = inventoryRepository.findItemById(itemId)
                .orElseThrow(() -> new DomainValidationException("Item P3K tidak ditemukan."));
        String safeNote = (note == null || note.isBlank()) ? "Perlu pemeriksaan petugas" : note.trim();

        inventoryRepository.saveTransaction(new StockTransaction(
                null,
                "LAPOR",
                itemId,
                boxId,
                null,
                1,
                safeNote,
                actor.username(),
                Instant.now(),
                false
        ));
        auditLogRepository.append(AuditLog.of(
                "ISSUE_REPORT",
                actor.username(),
                actor.role().name(),
                "Box",
                box.code(),
                "Laporan " + item.name() + " di " + box.code() + ": " + safeNote
        ));
        invalidateCache();
    }

    public String executeTaskAction(User actor, String action, Long itemId, Long boxId, Long batchId, int qty) {
        if (actor == null || (actor.role() != Role.PETUGAS && actor.role() != Role.ADMIN)) {
            throw new ForbiddenActionException("Hanya Petugas P3K atau Admin yang dapat menindaklanjuti tugas stok.");
        }
        Box box = inventoryRepository.findBoxById(boxId)
                .orElseThrow(() -> new DomainValidationException("Kotak P3K tidak ditemukan."));
        Item item = inventoryRepository.findItemById(itemId)
                .orElseThrow(() -> new DomainValidationException("Item P3K tidak ditemukan."));

        String normalizedAction = action == null ? "" : action.trim().toUpperCase();
        String message;

        switch (normalizedAction) {
            case "DISPOSE" -> {
                if (batchId == null) {
                    throw new DomainValidationException("Batch kedaluwarsa tidak valid.");
                }
                Batch batch = inventoryRepository.findBatchById(batchId)
                        .orElseThrow(() -> new DomainValidationException("Batch tidak ditemukan."));
                int disposedQty = Math.max(1, batch.qtyRemaining());
                inventoryRepository.updateBatchQuantity(batch.id(), 0);
                inventoryRepository.saveTransaction(new StockTransaction(
                        null,
                        "MUSNAH",
                        itemId,
                        boxId,
                        batch.id(),
                        disposedQty,
                        "Kedaluwarsa",
                        actor.username(),
                        Instant.now(),
                        batch.sample()
                ));
                auditLogRepository.append(AuditLog.of(
                        "BATCH_DISPOSE",
                        actor.username(),
                        actor.role().name(),
                        "Batch",
                        batch.batchNo(),
                        "Pemusnahan " + disposedQty + " " + item.name() + " di " + box.code()
                ));
                message = "Batch kedaluwarsa " + item.name() + " di Kotak " + box.code() + " sudah dicatat untuk dimusnahkan.";
            }
            case "ORDER" -> {
                int safeQty = Math.max(item.packSize(), qty);
                long estCost = safeQty * item.unitPrice();
                inventoryRepository.saveProcurement(new ProcurementRequest(
                        null,
                        "DIAJUKAN",
                        "Tindak lanjut " + box.code(),
                        2500000L,
                        estCost,
                        1,
                        actor.username(),
                        null,
                        "Pengadaan ulang " + item.name() + " (" + safeQty + " " + item.unit() + ") untuk " + box.code(),
                        Instant.now(),
                        false
                ));
                auditLogRepository.append(AuditLog.of(
                        "PROCUREMENT_SUBMIT",
                        actor.username(),
                        actor.role().name(),
                        "Item",
                        item.code(),
                        "Pengajuan pengadaan " + item.name() + " untuk " + box.code()
                ));
                message = "Permintaan pengadaan " + item.name() + " diajukan untuk persetujuan Pembina.";
            }
            case "TRANSFER" -> {
                if (batchId == null) {
                    throw new DomainValidationException("Batch untuk dipindahkan tidak valid.");
                }
                Batch sourceBatch = inventoryRepository.findBatchById(batchId)
                        .orElseThrow(() -> new DomainValidationException("Batch tidak ditemukan."));
                int moveQty = Math.max(1, Math.min(2, sourceBatch.qtyRemaining()));
                inventoryRepository.updateBatchQuantity(sourceBatch.id(), sourceBatch.qtyRemaining() - moveQty);
                Box targetBox = inventoryRepository.findAllBoxes().stream()
                        .filter(b -> !b.id().equals(boxId))
                        .findFirst()
                        .orElse(box);
                inventoryRepository.saveBatch(new Batch(
                        null,
                        itemId,
                        targetBox.id(),
                        sourceBatch.batchNo() + "-P",
                        sourceBatch.receivedDate(),
                        sourceBatch.expiryDate(),
                        moveQty,
                        sourceBatch.sample()
                ));
                inventoryRepository.saveTransaction(new StockTransaction(
                        null,
                        "PINDAH",
                        itemId,
                        targetBox.id(),
                        sourceBatch.id(),
                        moveQty,
                        "Prioritas pemakaian FEFO",
                        actor.username(),
                        Instant.now(),
                        sourceBatch.sample()
                ));
                auditLogRepository.append(AuditLog.of(
                        "BATCH_TRANSFER",
                        actor.username(),
                        actor.role().name(),
                        "Batch",
                        sourceBatch.batchNo(),
                        "Pindah " + moveQty + " " + item.name() + " ke " + targetBox.code() + " agar terpakai lebih dulu"
                ));
                message = moveQty + " " + item.name() + " dipindahkan ke Kotak " + targetBox.code() + " untuk pemakaian prioritas.";
            }
            default -> throw new DomainValidationException("Jenis tindakan tugas tidak dikenali.");
        }

        invalidateCache();
        return message;
    }

    public String decideProcurement(User actor, Long requestId, boolean approve, String note) {
        if (actor == null || actor.role() != Role.PEMBINA) {
            throw new ForbiddenActionException("Hanya Pembina Anggaran yang dapat menyetujui atau menolak pengadaan.");
        }
        ProcurementRequest req = inventoryRepository.findProcurementById(requestId)
                .orElseThrow(() -> new DomainValidationException("Permintaan pengadaan tidak ditemukan."));
        if (req.requesterUsername().equalsIgnoreCase(actor.username())) {
            throw new ForbiddenActionException("Pengaju tidak diperbolehkan menyetujui permintaannya sendiri.");
        }

        String nextStatus = approve ? "DISETUJUI" : "DITOLAK";
        String decisionNote = (note == null || note.isBlank())
                ? (approve ? "Disetujui sesuai kebutuhan prioritas." : "Ditunda untuk tinjauan ulang.")
                : note.trim();
        inventoryRepository.updateProcurementDecision(requestId, nextStatus, actor.username(), decisionNote);

        auditLogRepository.append(AuditLog.of(
                approve ? "PROCUREMENT_APPROVE" : "PROCUREMENT_REJECT",
                actor.username(),
                actor.role().name(),
                "ProcurementRequest",
                String.valueOf(requestId),
                (approve ? "Menyetujui" : "Menolak") + " pengadaan (" + req.periodLabel() + ")"
        ));
        invalidateCache();
        return "Permintaan pengadaan berhasil " + (approve ? "disetujui." : "ditolak.");
    }

    public void submitAiFeedback(User actor, boolean helpful) {
        if (actor == null) {
            throw new ForbiddenActionException("Autentikasi diperlukan.");
        }
        inventoryRepository.saveAiFeedback("DASHBOARD_SUMMARY", helpful, actor.username(), Instant.now());
        auditLogRepository.append(AuditLog.of(
                "AI_FEEDBACK",
                actor.username(),
                actor.role().name(),
                "Dashboard",
                "ai-summary",
                helpful ? "Umpan balik positif pada ringkasan" : "Umpan balik perbaikan pada ringkasan"
        ));
    }

    public void seedSampleInventoryIfEmpty(boolean demoEnabled) {
        if (!demoEnabled || inventoryRepository.hasAnyInventoryData()) {
            return;
        }
        seedDeterministicSample("system");
    }

    public void resetSampleData(User actor) {
        requireAdminOrPetugas(actor);
        inventoryRepository.deleteAllSampleData();
        seedDeterministicSample(actor.username());
        auditLogRepository.append(AuditLog.of(
                "SAMPLE_DATA_RESET",
                actor.username(),
                actor.role().name(),
                "SampleData",
                "default",
                "Membuat ulang data contoh P3K berbenih"
        ));
        invalidateCache();
    }

    public void clearSampleData(User actor) {
        requireAdminOrPetugas(actor);
        inventoryRepository.deleteAllSampleData();
        auditLogRepository.append(AuditLog.of(
                "SAMPLE_DATA_CLEAR",
                actor.username(),
                actor.role().name(),
                "SampleData",
                "default",
                "Menghapus seluruh data contoh bertanda is_sample"
        ));
        invalidateCache();
    }

    private void seedDeterministicSample(String actorUsername) {
        LocalDate today = LocalDate.now();
        ZoneId zoneId = ZoneId.systemDefault();

        Item plester = inventoryRepository.saveItemIfAbsent(new Item(null, "P3K-PLS", "Plester Luka", "Luka", "lembar", 10, 1500L, 10, true));
        Item kasa = inventoryRepository.saveItemIfAbsent(new Item(null, "P3K-KAS", "Kasa Steril", "Luka", "pak", 5, 8000L, 4, true));
        Item antiseptik = inventoryRepository.saveItemIfAbsent(new Item(null, "P3K-ANT", "Antiseptik Povidone", "Luka", "botol", 2, 18000L, 2, true));
        Item perban = inventoryRepository.saveItemIfAbsent(new Item(null, "P3K-PRB", "Perban Elastis", "Cedera", "gulung", 2, 14000L, 2, true));
        Item oralit = inventoryRepository.saveItemIfAbsent(new Item(null, "P3K-ORL", "Oralit", "Pencernaan", "saset", 10, 2500L, 6, true));
        Item paracetamol = inventoryRepository.saveItemIfAbsent(new Item(null, "P3K-PCT", "Paracetamol 500mg", "Demam", "strip", 2, 7000L, 4, false));
        Item salep = inventoryRepository.saveItemIfAbsent(new Item(null, "P3K-SLP", "Salep Luka Ringan", "Luka", "tube", 2, 16000L, 2, false));
        Item sarungTangan = inventoryRepository.saveItemIfAbsent(new Item(null, "P3K-SRG", "Sarung Tangan Nitril", "Perlindungan", "pasang", 5, 4500L, 5, true));

        List<Item> allItems = List.of(plester, kasa, antiseptik, perban, oralit, paracetamol, salep, sarungTangan);

        Box a1 = inventoryRepository.saveBoxIfAbsent(new Box(null, "A1", "Kotak Utama Putra Lt.1", "Asrama Putra", "Lantai 1"));
        Box a2 = inventoryRepository.saveBoxIfAbsent(new Box(null, "A2", "Kotak Putra Lt.2", "Asrama Putra", "Lantai 2"));
        Box b1 = inventoryRepository.saveBoxIfAbsent(new Box(null, "B1", "Kotak Utama Putri Lt.1", "Asrama Putri", "Lantai 1"));
        Box b2 = inventoryRepository.saveBoxIfAbsent(new Box(null, "B2", "Kotak Putri Lt.2", "Asrama Putri", "Lantai 2"));
        Box c1 = inventoryRepository.saveBoxIfAbsent(new Box(null, "C1", "Kotak Pos Jaga", "Pos Keamanan", "Lantai 1"));
        Box c2 = inventoryRepository.saveBoxIfAbsent(new Box(null, "C2", "Kotak Ruang Bersama", "Gedung Serbaguna", "Lantai 1"));

        List<Box> allBoxes = List.of(a1, a2, b1, b2, c1, c2);
        for (Box box : allBoxes) {
            for (Item item : allItems) {
                inventoryRepository.saveBoxStandardIfAbsent(new BoxStandard(box.id(), item.id(), item.parLevel()));
            }
        }

        // Seed batches with realistic operational statuses (deterministic, zero personal data).
        for (Box box : allBoxes) {
            for (Item item : allItems) {
                if (box.code().equals("A2") && item.code().equals("P3K-PLS")) {
                    // Habis (0 usable)
                    continue;
                }
                if (box.code().equals("B1") && item.code().equals("P3K-ANT")) {
                    inventoryRepository.saveBatch(new Batch(null, item.id(), box.id(), "ANT-EXP-01",
                            today.minusDays(180), today.minusDays(4), 2, true));
                    inventoryRepository.saveBatch(new Batch(null, item.id(), box.id(), "ANT-OK-02",
                            today.minusDays(30), today.plusDays(180), 2, true));
                    continue;
                }
                if (box.code().equals("C1") && item.code().equals("P3K-ORL")) {
                    inventoryRepository.saveBatch(new Batch(null, item.id(), box.id(), "ORL-SOON-01",
                            today.minusDays(90), today.plusDays(6), 3, true));
                    continue;
                }
                if (box.code().equals("A2") && item.code().equals("P3K-PCT")) {
                    inventoryRepository.saveBatch(new Batch(null, item.id(), box.id(), "PCT-LOW-01",
                            today.minusDays(40), today.plusDays(95), 2, true));
                    continue;
                }
                if (box.code().equals("B2") && item.code().equals("P3K-KAS")) {
                    inventoryRepository.saveBatch(new Batch(null, item.id(), box.id(), "KAS-LOW-01",
                            today.minusDays(45), today.plusDays(25), 2, true));
                    continue;
                }
                inventoryRepository.saveBatch(new Batch(
                        null,
                        item.id(),
                        box.id(),
                        item.code() + "-" + box.code(),
                        today.minusDays(30),
                        today.plusDays(160),
                        item.parLevel() + 2,
                        true
                ));
            }
        }

        // Deterministic 12-week usage history with fixed seed 20261215L.
        Random rng = new Random(20261215L);
        List<String> categories = List.of("Luka ringan", "Demam", "Sakit perut", "Pekan olahraga");
        for (int week = 11; week >= 0; week--) {
            int eventsInWeek = 3 + rng.nextInt(4);
            for (int e = 0; e < eventsInWeek; e++) {
                Item item = allItems.get(rng.nextInt(5));
                Box box = allBoxes.get(rng.nextInt(allBoxes.size()));
                int qty = 1 + rng.nextInt(3);
                LocalDate txDate = today.minusWeeks(week).minusDays(rng.nextInt(6));
                Instant ts = txDate.atTime(9 + rng.nextInt(10), 15).atZone(zoneId).toInstant();
                inventoryRepository.saveTransaction(new StockTransaction(
                        null,
                        "PAKAI",
                        item.id(),
                        box.id(),
                        null,
                        qty,
                        categories.get(rng.nextInt(categories.size())),
                        actorUsername,
                        ts,
                        true
                ));
            }
        }

        inventoryRepository.saveProcurement(new ProcurementRequest(
                null,
                "DIAJUKAN",
                "Pengadaan Rutin Desember 2026",
                2500000L,
                420000L,
                4,
                "petugas",
                null,
                "Isi ulang plester, kasa steril, dan oralit untuk A2 dan B2",
                Instant.now().minus(1, ChronoUnit.DAYS),
                true
        ));
        inventoryRepository.saveProcurement(new ProcurementRequest(
                null,
                "DISETUJUI",
                "Pengadaan November 2026",
                2500000L,
                680000L,
                5,
                "petugas",
                "pembina",
                "Pengisian awal semester",
                Instant.now().minus(18, ChronoUnit.DAYS),
                true
        ));
    }

    private void requireAdminOrPetugas(User actor) {
        if (actor == null || (actor.role() != Role.ADMIN && actor.role() != Role.PETUGAS)) {
            throw new ForbiddenActionException("Hanya Admin atau Petugas yang dapat mengelola data contoh.");
        }
    }

    public void invalidateCache() {
        cache.clear();
    }
}
