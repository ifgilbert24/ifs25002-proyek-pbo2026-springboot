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
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DashboardUseCaseTest {
    private static final User PETUGAS = new User(1L, "petugas", null, "Rina", "h", Role.PETUGAS, true, Instant.now());
    private static final User PEMBINA = new User(2L, "pembina", null, "Budi", "h", Role.PEMBINA, true, Instant.now());
    private static final User PENGHUNI = new User(3L, "penghuni", null, "Ali", "h", Role.PENGHUNI, true, Instant.now());

    @Test
    void seedDashboardCachingAndListOperationsWork() {
        InMemoryStore store = new InMemoryStore();
        DashboardUseCase useCase = new DashboardUseCase(store, store, store);

        useCase.seedSampleInventoryIfEmpty(false);
        assertThat(store.boxes).isEmpty();

        useCase.seedSampleInventoryIfEmpty(true);
        assertThat(useCase.listBoxes()).hasSize(6);
        assertThat(useCase.listItems()).hasSize(8);

        // Second seed when already populated is a no-op.
        int beforeBatches = store.batches.size();
        useCase.seedSampleInventoryIfEmpty(true);
        assertThat(store.batches).hasSize(beforeBatches);

        DashboardSummary first = useCase.getDashboard(PETUGAS, 99, null, true, false);
        assertThat(first.usageWeekly()).hasSize(12);
        // Cache hit keeps the same instance.
        DashboardSummary cached = useCase.getDashboard(PETUGAS, 12, " ", true, false);
        assertThat(cached).isSameAs(first);

        DashboardSummary forced = useCase.getDashboard(PENGHUNI, 4, "Luka", false, true);
        assertThat(forced.role()).isEqualTo(Role.PENGHUNI);

        DashboardSummary w26 = useCase.getDashboard(PETUGAS, 26, "Luka", false, true);
        assertThat(w26.usageWeekly()).hasSize(26);

        useCase.resetSampleData(PETUGAS);
        assertThat(store.countSampleBatches()).isPositive();

        useCase.clearSampleData(PETUGAS);
        assertThat(store.countSampleBatches()).isZero();

        assertThatThrownBy(() -> useCase.clearSampleData(PENGHUNI))
                .isInstanceOf(ForbiddenActionException.class);
        assertThatThrownBy(() -> useCase.resetSampleData(null))
                .isInstanceOf(ForbiddenActionException.class);
    }

    @Test
    void usageIssueTasksProcurementAndFeedbackCoverAllBranches() {
        InMemoryStore store = new InMemoryStore();
        DashboardUseCase useCase = new DashboardUseCase(store, store, store);
        useCase.seedSampleInventoryIfEmpty(true);

        Box firstBox = useCase.listBoxes().getFirst();
        Item firstItem = useCase.listItems().getFirst();

        // Quick usage happy path + validation/auth checks.
        useCase.recordQuickUsage(PENGHUNI, firstBox.id(), firstItem.id(), 1, "");
        assertThat(store.audits).anyMatch(a -> "STOCK_USAGE".equals(a.action()));
        assertThatThrownBy(() -> useCase.recordQuickUsage(PEMBINA, firstBox.id(), firstItem.id(), 1, "Demam"))
                .isInstanceOf(ForbiddenActionException.class);
        assertThatThrownBy(() -> useCase.recordQuickUsage(null, firstBox.id(), firstItem.id(), 1, "Demam"))
                .isInstanceOf(ForbiddenActionException.class);
        assertThatThrownBy(() -> useCase.recordQuickUsage(PETUGAS, 999L, firstItem.id(), 1, "Luka"))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> useCase.recordQuickUsage(PETUGAS, firstBox.id(), 999L, 1, "Luka"))
                .isInstanceOf(DomainValidationException.class);

        // Issue report happy path + validation.
        useCase.reportIssue(PENGHUNI, firstBox.id(), firstItem.id(), "   ");
        useCase.reportIssue(PETUGAS, firstBox.id(), firstItem.id(), "Kemasan sobek");
        assertThatThrownBy(() -> useCase.reportIssue(null, firstBox.id(), firstItem.id(), "Rusak"))
                .isInstanceOf(ForbiddenActionException.class);
        assertThatThrownBy(() -> useCase.reportIssue(PENGHUNI, 999L, firstItem.id(), "Rusak"))
                .isInstanceOf(DomainValidationException.class);

        // Task actions: ORDER, DISPOSE, TRANSFER + error paths.
        Batch targetBatch = store.batches.stream().filter(b -> b.qtyRemaining() >= 2).findFirst().orElseThrow();
        String orderMsg = useCase.executeTaskAction(PETUGAS, "order", firstItem.id(), firstBox.id(), null, 5);
        assertThat(orderMsg).contains("diajukan");

        String transferMsg = useCase.executeTaskAction(PETUGAS, "TRANSFER", targetBatch.itemId(), targetBatch.boxId(), targetBatch.id(), 1);
        assertThat(transferMsg).contains("dipindahkan");

        String disposeMsg = useCase.executeTaskAction(PETUGAS, "DISPOSE", targetBatch.itemId(), targetBatch.boxId(), targetBatch.id(), 1);
        assertThat(disposeMsg).contains("dimusnahkan");

        assertThatThrownBy(() -> useCase.executeTaskAction(PENGHUNI, "ORDER", firstItem.id(), firstBox.id(), null, 1))
                .isInstanceOf(ForbiddenActionException.class);
        assertThatThrownBy(() -> useCase.executeTaskAction(PETUGAS, "DISPOSE", firstItem.id(), firstBox.id(), null, 1))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> useCase.executeTaskAction(PETUGAS, "TRANSFER", firstItem.id(), firstBox.id(), null, 1))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> useCase.executeTaskAction(PETUGAS, "DISPOSE", firstItem.id(), firstBox.id(), 99999L, 1))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> useCase.executeTaskAction(PETUGAS, "TRANSFER", firstItem.id(), firstBox.id(), 99999L, 1))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> useCase.executeTaskAction(PETUGAS, "UNKNOWN", firstItem.id(), firstBox.id(), null, 1))
                .isInstanceOf(DomainValidationException.class);

        // Procurement decisions: self-approval blocked, non-PEMBINA blocked, approve + reject.
        ProcurementRequest pending = store.procurements.stream()
                .filter(p -> "DIAJUKAN".equals(p.status()))
                .findFirst().orElseThrow();
        assertThatThrownBy(() -> useCase.decideProcurement(PETUGAS, pending.id(), true, ""))
                .isInstanceOf(ForbiddenActionException.class);
        assertThatThrownBy(() -> useCase.decideProcurement(null, pending.id(), true, ""))
                .isInstanceOf(ForbiddenActionException.class);
        assertThatThrownBy(() -> useCase.decideProcurement(PEMBINA, 99999L, true, ""))
                .isInstanceOf(DomainValidationException.class);
        ProcurementRequest selfReq = store.saveProcurement(new ProcurementRequest(
                null, "DIAJUKAN", "Mandiri", 100000L, 50000L, 1, PEMBINA.username(), null, "Uji", Instant.now(), false
        ));
        assertThatThrownBy(() -> useCase.decideProcurement(PEMBINA, selfReq.id(), true, ""))
                .isInstanceOf(ForbiddenActionException.class);

        assertThat(useCase.decideProcurement(PEMBINA, pending.id(), true, "")).contains("disetujui");
        assertThat(useCase.decideProcurement(PEMBINA, pending.id(), false, "Tunda dulu")).contains("ditolak");

        // AI feedback.
        useCase.submitAiFeedback(PETUGAS, true);
        useCase.submitAiFeedback(PEMBINA, false);
        assertThat(store.feedbackCount).isEqualTo(2);
        assertThatThrownBy(() -> useCase.submitAiFeedback(null, true))
                .isInstanceOf(ForbiddenActionException.class);
    }

    static class InMemoryStore implements InventoryRepository, UserRepository, AuditLogRepository {
        final AtomicLong seq = new AtomicLong(1);
        final List<Item> items = new ArrayList<>();
        final List<Box> boxes = new ArrayList<>();
        final List<BoxStandard> standards = new ArrayList<>();
        final List<Batch> batches = new ArrayList<>();
        final List<StockTransaction> txs = new ArrayList<>();
        final List<ProcurementRequest> procurements = new ArrayList<>();
        final List<AuditLog> audits = new ArrayList<>();
        int feedbackCount = 0;

        @Override public List<Item> findAllItems() { return List.copyOf(items); }
        @Override public List<Box> findAllBoxes() { return List.copyOf(boxes); }
        @Override public List<BoxStandard> findAllBoxStandards() { return List.copyOf(standards); }
        @Override public List<Batch> findAllBatches() { return List.copyOf(batches); }

        @Override
        public List<Batch> findBatchesByBoxAndItem(Long boxId, Long itemId) {
            return batches.stream().filter(b -> b.boxId().equals(boxId) && b.itemId().equals(itemId)).toList();
        }

        @Override
        public Optional<Batch> findBatchById(Long batchId) {
            return batches.stream().filter(b -> b.id().equals(batchId)).findFirst();
        }

        @Override
        public Optional<Item> findItemById(Long itemId) {
            return items.stream().filter(i -> i.id().equals(itemId)).findFirst();
        }

        @Override
        public Optional<Box> findBoxById(Long boxId) {
            return boxes.stream().filter(b -> b.id().equals(boxId)).findFirst();
        }

        @Override
        public List<StockTransaction> findTransactionsSince(Instant since) {
            return txs.stream().filter(t -> !t.createdAt().isBefore(since)).toList();
        }

        @Override
        public List<StockTransaction> findRecentTransactions(int limit) {
            return txs.stream().limit(limit).toList();
        }

        @Override
        public List<ProcurementRequest> findAllProcurements() {
            return List.copyOf(procurements);
        }

        @Override
        public Optional<ProcurementRequest> findProcurementById(Long id) {
            return procurements.stream().filter(p -> p.id().equals(id)).findFirst();
        }

        @Override
        public void updateBatchQuantity(Long batchId, int qtyRemaining) {
            for (int i = 0; i < batches.size(); i++) {
                Batch b = batches.get(i);
                if (b.id().equals(batchId)) {
                    batches.set(i, new Batch(b.id(), b.itemId(), b.boxId(), b.batchNo(),
                            b.receivedDate(), b.expiryDate(), qtyRemaining, b.sample()));
                    return;
                }
            }
        }

        @Override
        public Batch saveBatch(Batch b) {
            Batch saved = new Batch(seq.getAndIncrement(), b.itemId(), b.boxId(), b.batchNo(),
                    b.receivedDate(), b.expiryDate(), b.qtyRemaining(), b.sample());
            batches.add(saved);
            return saved;
        }

        @Override
        public StockTransaction saveTransaction(StockTransaction tx) {
            StockTransaction saved = new StockTransaction(seq.getAndIncrement(), tx.txType(), tx.itemId(), tx.boxId(),
                    tx.batchId(), tx.qty(), tx.reasonCategory(), tx.actorUsername(), tx.createdAt(), tx.sample());
            txs.add(saved);
            return saved;
        }

        @Override
        public ProcurementRequest saveProcurement(ProcurementRequest r) {
            ProcurementRequest saved = new ProcurementRequest(seq.getAndIncrement(), r.status(), r.periodLabel(),
                    r.budgetAmount(), r.totalAmount(), r.itemCount(), r.requesterUsername(),
                    r.approverUsername(), r.reason(), r.createdAt(), r.sample());
            procurements.add(saved);
            return saved;
        }

        @Override
        public void updateProcurementDecision(Long id, String status, String approverUsername, String reason) {
            for (int i = 0; i < procurements.size(); i++) {
                ProcurementRequest r = procurements.get(i);
                if (r.id().equals(id)) {
                    procurements.set(i, new ProcurementRequest(r.id(), status, r.periodLabel(), r.budgetAmount(),
                            r.totalAmount(), r.itemCount(), r.requesterUsername(), approverUsername,
                            reason, r.createdAt(), r.sample()));
                    return;
                }
            }
        }

        @Override
        public void saveAiFeedback(String feature, boolean helpful, String actorUsername, Instant createdAt) {
            feedbackCount++;
        }

        @Override
        public long countSampleBatches() {
            return batches.stream().filter(Batch::sample).count();
        }

        @Override
        public long countFailedLoginsSince(Instant since) {
            return 0L;
        }

        @Override
        public boolean hasAnyInventoryData() {
            return !boxes.isEmpty() || !batches.isEmpty();
        }

        @Override
        public void deleteAllSampleData() {
            txs.removeIf(StockTransaction::sample);
            batches.removeIf(Batch::sample);
            procurements.removeIf(ProcurementRequest::sample);
        }

        @Override
        public Item saveItemIfAbsent(Item item) {
            return items.stream().filter(i -> i.code().equals(item.code())).findFirst().orElseGet(() -> {
                Item saved = new Item(seq.getAndIncrement(), item.code(), item.name(), item.category(),
                        item.unit(), item.packSize(), item.unitPrice(), item.parLevel(), item.mandatory());
                items.add(saved);
                return saved;
            });
        }

        @Override
        public Box saveBoxIfAbsent(Box box) {
            return boxes.stream().filter(b -> b.code().equals(box.code())).findFirst().orElseGet(() -> {
                Box saved = new Box(seq.getAndIncrement(), box.code(), box.name(), box.building(), box.floor());
                boxes.add(saved);
                return saved;
            });
        }

        @Override
        public void saveBoxStandardIfAbsent(BoxStandard standard) {
            boolean exists = standards.stream()
                    .anyMatch(s -> s.boxId().equals(standard.boxId()) && s.itemId().equals(standard.itemId()));
            if (!exists) {
                standards.add(standard);
            }
        }

        @Override public AuditLog append(AuditLog entry) { audits.add(entry); return entry; }
        @Override public List<AuditLog> findRecent(int limit) { return List.copyOf(audits); }
        @Override public List<AuditLog> findRecentByActor(String username, int limit) { return List.copyOf(audits); }
        @Override public Optional<User> findByUsername(String username) { return Optional.empty(); }
        @Override public Optional<User> findByUsernameOrEmail(String identifier) { return Optional.empty(); }
        @Override public Optional<User> findById(Long id) { return Optional.empty(); }
        @Override public List<User> findAllOrderByCreatedAtDesc() { return List.of(); }
        @Override public boolean existsByUsername(String username) { return false; }
        @Override public boolean existsByEmail(String email) { return false; }
        @Override public User save(User user) { return user; }
        @Override public void updateActive(Long id, boolean active) { /* not used in DashboardUseCaseTest */ }
        @Override public void updatePasswordHash(Long id, String passwordHash) { /* not used in DashboardUseCaseTest */ }
        @Override public long countActive() { return 3L; }
    }
}
