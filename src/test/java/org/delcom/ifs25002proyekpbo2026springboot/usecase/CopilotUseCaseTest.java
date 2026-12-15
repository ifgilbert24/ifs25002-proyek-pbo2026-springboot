package org.delcom.ifs25002proyekpbo2026springboot.usecase;

import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AiAnswer;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AuditLog;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Batch;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Box;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.BoxStandard;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Item;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.ProcurementRequest;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.StockTransaction;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AiGateway;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AuditLogRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.InventoryRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.service.AiGuardrail;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CopilotUseCaseTest {

    @Test
    void blocksMedicalQuestionsWithoutCallingExternalGateway() {
        StubInventory repo = new StubInventory();
        List<AuditLog> audits = new ArrayList<>();
        AtomicReference<String> calledPrompt = new AtomicReference<>();
        AiGateway gateway = (sys, usr) -> {
            calledPrompt.set(usr);
            return Optional.of("Tidak boleh dipanggil");
        };

        CopilotUseCase useCase = new CopilotUseCase(repo, auditRepo(audits), gateway, () -> true);
        User petugas = new User(1L, "petugas", null, "Petugas", "hash", Role.PETUGAS, true, Instant.now());

        AiAnswer answer = useCase.ask(petugas, "Berapa dosis paracetamol untuk demam tinggi?");

        assertThat(answer.blockedMedical()).isTrue();
        assertThat(answer.aiGenerated()).isFalse();
        assertThat(answer.answer()).contains("tidak dapat memberi saran medis");
        assertThat(calledPrompt.get()).isNull();
        assertThat(audits).extracting(AuditLog::action).containsExactly("AI_ASK_MEDICAL_BLOCK");
    }

    @Test
    void sanitizesPiiAndDegradesGracefullyOnHallucinatedNumbers() {
        StubInventory repo = new StubInventory();
        List<AuditLog> audits = new ArrayList<>();
        AtomicReference<String> capturedUserPrompt = new AtomicReference<>();
        AiGateway hallucinatingGateway = (sys, usr) -> {
            capturedUserPrompt.set(usr);
            // 999999 is not in verified context, so AiGuardrail must reject and fall back to deterministic answer.
            return Optional.of("Ada 999999 kotak yang harus dibeli.");
        };

        CopilotUseCase useCase = new CopilotUseCase(repo, auditRepo(audits), hallucinatingGateway, () -> true);
        User petugas = new User(1L, "petugas", null, "Petugas", "hash", Role.PETUGAS, true, Instant.now());

        AiAnswer answer = useCase.ask(petugas, "Hubungi budi@asrama.ac.id atau 081234567890, obat apa yang segera kedaluwarsa?");

        assertThat(capturedUserPrompt.get()).doesNotContain("budi@asrama.ac.id").doesNotContain("081234567890");
        assertThat(answer.aiGenerated()).isFalse();
        assertThat(answer.answer()).contains("Plester").contains("A1");
        assertThat(answer.basis()).contains("1 kotak");
        // Audit log must never store raw prompt text (PRD 7.5).
        assertThat(audits.getFirst().detail()).doesNotContain("budi@asrama.ac.id");
    }

    @Test
    void acceptsValidGroundedLlmResponseAndHidesPricesFromPenghuni() {
        StubInventory repo = new StubInventory();
        List<AuditLog> audits = new ArrayList<>();
        AiGateway validGateway = (sys, usr) -> Optional.of("Kotak A1 saat ini 100% lengkap dengan 1 dari 1 item wajib aman.");

        CopilotUseCase useCase = new CopilotUseCase(repo, auditRepo(audits), validGateway, () -> true);
        User penghuni = new User(2L, "penghuni", null, "Penghuni", "hash", Role.PENGHUNI, true, Instant.now());

        AiAnswer residentAi = useCase.ask(penghuni, "Kotak mana yang stoknya aman?");
        assertThat(residentAi.aiGenerated()).isTrue();
        assertThat(residentAi.answer()).contains("A1");

        CopilotUseCase deterministicOnly = new CopilotUseCase(repo, auditRepo(audits), validGateway, () -> false);
        AiAnswer residentProcurement = deterministicOnly.ask(penghuni, "Berapa biaya pengadaan?");
        assertThat(residentProcurement.answer()).doesNotContain("Rp ").contains("hanya tersedia untuk Petugas");
        assertThat(AiGuardrail.sanitize("Test  08123456789  a@b.com")).isEqualTo("Test [nomor] [email]");
    }

    @Test
    void stripsMarkdownAndAcceptsSafeListCountsFromLlm() {
        List<AuditLog> audits = new ArrayList<>();
        StubInventory repo = new StubInventory();
        AiGateway markdownGateway = (sys, usr) -> Optional.of(
                "### Ringkasan\n**Kotak A1** punya 5 item, **1** batch segera kedaluwarsa di tahun 2026."
        );

        CopilotUseCase useCase = new CopilotUseCase(repo, auditRepo(audits), markdownGateway, () -> true);
        User petugas = new User(1L, "petugas", null, "Petugas", "hash", Role.PETUGAS, true, Instant.now());

        AiAnswer answer = useCase.ask(petugas, "Obat apa yang segera kedaluwarsa?");
        assertThat(answer.aiGenerated()).isTrue();
        assertThat(answer.answer()).doesNotContain("**").doesNotContain("###");
        assertThat(answer.answer()).contains("Kotak A1");
    }

    @Test
    void coversAllIntentsValidationRateLimitAndEmptyInventory() {
        List<AuditLog> audits = new ArrayList<>();
        StubInventory repo = new StubInventory();
        AiGateway emptyGateway = (sys, usr) -> Optional.empty();

        CopilotUseCase useCase = new CopilotUseCase(repo, auditRepo(audits), emptyGateway, () -> false);
        User petugas = new User(1L, "petugas", null, "Petugas", "hash", Role.PETUGAS, true, Instant.now());
        User pembina = new User(3L, "pembina", null, "Pembina", "hash", Role.PEMBINA, true, Instant.now());

        assertThatThrownBy(() -> useCase.ask(null, "Apa kabar?"))
                .isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> useCase.ask(petugas, "   "))
                .isInstanceOf(DomainValidationException.class);

        String longQuestion = "Bagaimana status P3K sekarang? ".repeat(15);
        assertThat(useCase.ask(petugas, longQuestion).answer()).contains("Kesehatan stok saat ini");
        assertThat(useCase.ask(petugas, "Bagaimana anggaran pengadaan?").answer()).contains("Rekomendasi pengadaan");
        assertThat(useCase.ask(petugas, "Item paling sering dipakai?").answer()).contains("Belum ada catatan pemakaian");
        assertThat(useCase.ask(petugas, "Kotak mana yang kurang?").answer()).contains("Semua kotak P3K dalam kondisi aman");
        assertThat(useCase.ask(petugas, "Obat yang habis?").answer()).contains("Semua kotak P3K dalam kondisi aman");
        assertThat(useCase.suggestionsFor(Role.PEMBINA)).hasSize(3);
        assertThat(useCase.suggestionsFor(Role.ADMIN)).hasSize(3);
        assertThat(useCase.ask(pembina, "Ada pengajuan menunggu persetujuan?").answer()).contains("Rekomendasi pengadaan");

        // Reject LLM reply containing forbidden medical phrasing and fall back safely.
        AiGateway medicalLlm = (sys, usr) -> Optional.of("Sebaiknya minumlah paracetamol 3x1.");
        CopilotUseCase unsafeAi = new CopilotUseCase(repo, auditRepo(audits), medicalLlm, () -> true);
        AiAnswer safeFallback = unsafeAi.ask(petugas, "Ringkasan stok?");
        assertThat(safeFallback.aiGenerated()).isFalse();

        // Empty inventory response.
        StubInventory emptyRepo = new StubInventory() {
            @Override public List<Box> findAllBoxes() { return List.of(); }
            @Override public List<BoxStandard> findAllBoxStandards() { return List.of(); }
            @Override public List<Batch> findAllBatches() { return List.of(); }
        };
        CopilotUseCase emptyUseCase = new CopilotUseCase(emptyRepo, auditRepo(audits), emptyGateway, () -> false);
        assertThat(emptyUseCase.ask(petugas, "Ringkasan?").answer()).contains("Belum ada data");

        // Rate limit after 20 questions in a minute.
        for (int i = 0; i < 20; i++) {
            emptyUseCase.ask(pembina, "Cek stok?");
        }
        assertThatThrownBy(() -> emptyUseCase.ask(pembina, "Pertanyaan ke 21"))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void guardrailHandlesNullsAndFormatting() {
        assertThat(AiGuardrail.sanitize(null)).isEmpty();
        assertThat(AiGuardrail.isMedicalQuestion(null)).isFalse();
        assertThat(AiGuardrail.containsMedicalAdvice(null)).isFalse();
        assertThat(AiGuardrail.containsMedicalAdvice("minumlah ini")).isTrue();
        assertThat(AiGuardrail.hasUngroundedNumbers(null, "1")).isFalse();
        assertThat(AiGuardrail.stripMarkdownFormatting(null)).isEmpty();
        assertThat(AiGuardrail.stripMarkdownFormatting("__Tebal__ `kode` \u2014\n* butir")).isEqualTo("Tebal kode , \n- butir");
    }

    private AuditLogRepository auditRepo(List<AuditLog> store) {
        return new AuditLogRepository() {
            @Override
            public AuditLog append(AuditLog entry) {
                store.add(entry);
                return entry;
            }

            @Override
            public List<AuditLog> findRecent(int limit) {
                return store;
            }

            @Override
            public List<AuditLog> findRecentByActor(String username, int limit) {
                return store;
            }
        };
    }

    static class StubInventory implements InventoryRepository {
        private final LocalDate today = LocalDate.now();
        private final Item item = new Item(1L, "PLS", "Plester", "Luka", "lembar", 10, 1500L, 5, true);
        private final Box box = new Box(1L, "A1", "Kotak A1", "Putra", "Lt.1");
        private final Batch batch = new Batch(1L, 1L, 1L, "B1", today.minusDays(10), today.plusDays(10), 6, false);

        @Override public List<Item> findAllItems() { return List.of(item); }
        @Override public List<Box> findAllBoxes() { return List.of(box); }
        @Override public List<BoxStandard> findAllBoxStandards() { return List.of(new BoxStandard(1L, 1L, 5)); }
        @Override public List<Batch> findAllBatches() { return List.of(batch); }
        @Override public List<Batch> findBatchesByBoxAndItem(Long boxId, Long itemId) { return List.of(batch); }
        @Override public Optional<Batch> findBatchById(Long batchId) { return Optional.of(batch); }
        @Override public Optional<Item> findItemById(Long itemId) { return Optional.of(item); }
        @Override public Optional<Box> findBoxById(Long boxId) { return Optional.of(box); }
        @Override public List<StockTransaction> findTransactionsSince(Instant since) { return List.of(); }
        @Override public List<StockTransaction> findRecentTransactions(int limit) { return List.of(); }
        @Override public List<ProcurementRequest> findAllProcurements() { return List.of(); }
        @Override public Optional<ProcurementRequest> findProcurementById(Long id) { return Optional.empty(); }
        @Override public void updateBatchQuantity(Long batchId, int qtyRemaining) { /* no-op stub */ }
        @Override public Batch saveBatch(Batch b) { return b; }
        @Override public StockTransaction saveTransaction(StockTransaction tx) { return tx; }
        @Override public ProcurementRequest saveProcurement(ProcurementRequest request) { return request; }
        @Override public void updateProcurementDecision(Long id, String status, String approverUsername, String reason) { /* no-op stub */ }
        @Override public void saveAiFeedback(String feature, boolean helpful, String actorUsername, Instant createdAt) { /* no-op stub */ }
        @Override public long countSampleBatches() { return 0L; }
        @Override public long countFailedLoginsSince(Instant since) { return 0L; }
        @Override public boolean hasAnyInventoryData() { return true; }
        @Override public void deleteAllSampleData() { /* no-op stub */ }
        @Override public Item saveItemIfAbsent(Item i) { return i; }
        @Override public Box saveBoxIfAbsent(Box b) { return b; }
        @Override public void saveBoxStandardIfAbsent(BoxStandard standard) { /* no-op stub */ }
    }
}
