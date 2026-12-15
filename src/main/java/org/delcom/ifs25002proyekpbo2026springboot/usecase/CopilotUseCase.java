package org.delcom.ifs25002proyekpbo2026springboot.usecase;

import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AiAnswer;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.AuditLog;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Batch;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Box;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Item;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.User;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AiGateway;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AuditLogRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.InventoryRepository;
import org.delcom.ifs25002proyekpbo2026springboot.domain.service.AiGuardrail;
import org.delcom.ifs25002proyekpbo2026springboot.domain.service.HealthCalculator;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

public class CopilotUseCase {
    private static final int MAX_QUESTIONS_PER_MINUTE = 20;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter
            .ofPattern("d MMM yyyy", Locale.forLanguageTag("id-ID"));

    private static final String SYSTEM_PROMPT = """
            Anda adalah asisten persediaan kotak P3K asrama SiagaP3K.
            Aturan ketat:
            1. Jawab dalam bahasa Indonesia yang ramah, ringkas (maksimal 4 kalimat), tanpa karakter em dash.
            2. Gunakan HANYA angka dan fakta yang ada di konteks data. Jangan mengarang angka baru.
            3. DILARANG keras memberi saran medis, diagnosis, dosis, atau anjuran pengobatan.
            4. Jangan menyebut nama pribadi penghuni.
            5. Tulis teks polos saja tanpa format Markdown (jangan pakai **, __, #, atau backtick).
            """;

    private final InventoryRepository inventoryRepository;
    private final AuditLogRepository auditLogRepository;
    private final AiGateway aiGateway;
    private final BooleanSupplier aiEnabledSupplier;
    private final ConcurrentHashMap<String, Deque<Instant>> rateBuckets = new ConcurrentHashMap<>();

    public CopilotUseCase(
            InventoryRepository inventoryRepository,
            AuditLogRepository auditLogRepository,
            AiGateway aiGateway,
            BooleanSupplier aiEnabledSupplier
    ) {
        this.inventoryRepository = Objects.requireNonNull(inventoryRepository);
        this.auditLogRepository = Objects.requireNonNull(auditLogRepository);
        this.aiGateway = Objects.requireNonNull(aiGateway);
        this.aiEnabledSupplier = Objects.requireNonNull(aiEnabledSupplier);
    }

    public AiAnswer ask(User actor, String rawQuestion) {
        if (actor == null) {
            throw new DomainValidationException("Silakan masuk terlebih dahulu untuk bertanya.");
        }
        String sanitized = AiGuardrail.sanitize(rawQuestion);
        if (sanitized.isBlank()) {
            throw new DomainValidationException("Pertanyaan tidak boleh kosong.");
        }
        if (sanitized.length() > 300) {
            sanitized = sanitized.substring(0, 300);
        }

        enforceRateLimit(actor.username());

        List<String> suggestions = suggestionsFor(actor.role());
        if (AiGuardrail.isMedicalQuestion(sanitized)) {
            auditLogRepository.append(AuditLog.of(
                    "AI_ASK_MEDICAL_BLOCK",
                    actor.username(),
                    actor.role().name(),
                    "AiCopilot",
                    "guardrail",
                    "Pertanyaan mengarah ke saran medis ditolak"
            ));
            return new AiAnswer(
                    "SiagaP3K hanya mengelola persediaan kotak P3K dan tidak dapat memberi saran medis, diagnosis, atau dosis obat. "
                            + "Silakan hubungi petugas kesehatan asrama, klinik terdekat, atau layanan darurat untuk keluhan kesehatan.",
                    "Kebijakan keamanan SiagaP3K (non-medis)",
                    false,
                    true,
                    suggestions
            );
        }

        ZoneId zoneId = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zoneId);
        List<Item> items = inventoryRepository.findAllItems();
        List<Box> boxes = inventoryRepository.findAllBoxes();
        List<Batch> batches = inventoryRepository.findAllBatches();

        DashboardSummary full = HealthCalculator.calculate(
                today,
                zoneId,
                12,
                "",
                items,
                boxes,
                inventoryRepository.findAllBoxStandards(),
                batches,
                inventoryRepository.findTransactionsSince(today.minusWeeks(12).atStartOfDay(zoneId).toInstant()),
                inventoryRepository.findRecentTransactions(10),
                inventoryRepository.findAllProcurements(),
                aiEnabledSupplier.getAsBoolean(),
                0L,
                0L,
                inventoryRepository.countSampleBatches()
        );
        DashboardSummary scoped = HealthCalculator.sliceForRole(full, actor.role(), actor.username());

        String intent = detectIntent(sanitized);
        String factsContext = buildFactsContext(actor.role(), today, scoped, items, boxes, batches);
        String deterministicAnswer = buildDeterministicAnswer(actor.role(), intent, today, scoped, items, boxes, batches);
        String basis = "Data " + today.format(DATE_FMT) + ", " + boxes.size() + " kotak";

        boolean usedLlm = false;
        String finalAnswer = deterministicAnswer;

        if (aiEnabledSupplier.getAsBoolean()) {
            String userPrompt = "Peran penanya: " + actor.role().label() + "\n"
                    + "Pertanyaan: " + sanitized + "\n\n"
                    + "Konteks data terverifikasi:\n" + factsContext;
            Optional<String> llmOpt = aiGateway.complete(SYSTEM_PROMPT, userPrompt);
            if (llmOpt.isPresent()) {
                String candidate = AiGuardrail.stripMarkdownFormatting(llmOpt.get());
                if (!AiGuardrail.containsMedicalAdvice(candidate)
                        && !AiGuardrail.hasUngroundedNumbers(candidate, factsContext)) {
                    finalAnswer = candidate;
                    usedLlm = true;
                }
            }
        }

        auditLogRepository.append(AuditLog.of(
                "AI_ASK",
                actor.username(),
                actor.role().name(),
                "AiCopilot",
                usedLlm ? "llm" : "deterministic",
                "Tanya jawab stok (" + intent + ")"
        ));

        return new AiAnswer(finalAnswer, basis, usedLlm, false, suggestions);
    }

    public List<String> suggestionsFor(Role role) {
        if (role == Role.PENGHUNI) {
            return List.of(
                    "Kotak mana yang stoknya aman?",
                    "Kotak mana yang perlu dicek petugas?",
                    "Berapa persen kesiapan kotak P3K?"
            );
        }
        if (role == Role.PEMBINA) {
            return List.of(
                    "Pengadaan apa yang menunggu persetujuan?",
                    "Bagaimana pemakaian anggaran saat ini?",
                    "Item apa yang paling sering dipakai?"
            );
        }
        return List.of(
                "Kotak mana yang paling butuh diisi?",
                "Obat apa yang segera kedaluwarsa?",
                "Item apa yang paling sering dipakai?"
        );
    }

    private void enforceRateLimit(String username) {
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(60);
        Deque<Instant> timestamps = rateBuckets.computeIfAbsent(username, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= MAX_QUESTIONS_PER_MINUTE) {
                throw new DomainValidationException("Terlalu banyak pertanyaan dalam 1 menit. Tunggu sebentar lalu coba lagi.");
            }
            timestamps.addLast(now);
        }
    }

    private String detectIntent(String question) {
        String lower = question.toLowerCase(Locale.ROOT);
        if (lower.contains("kedaluwarsa") || lower.contains("kadaluarsa") || lower.contains("expired")) {
            return "kedaluwarsa";
        }
        if (lower.contains("setuju") || lower.contains("anggaran") || lower.contains("biaya") || lower.contains("pengadaan")) {
            return "pengadaan";
        }
        if (lower.contains("sering") || lower.contains("terbanyak") || lower.contains("pakai") || lower.contains("pemakaian")) {
            return "pemakaian";
        }
        if (lower.contains("kotak") || lower.contains("lokasi")) {
            return "kotak";
        }
        if (lower.contains("habis") || lower.contains("menipis") || lower.contains("kurang") || lower.contains("isi")) {
            return "stok_kurang";
        }
        return "ringkasan";
    }

    private String buildFactsContext(
            Role role,
            LocalDate today,
            DashboardSummary summary,
            List<Item> items,
            List<Box> boxes,
            List<Batch> batches
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("Kesehatan stok: ").append(summary.health().percent()).append("% (")
                .append(summary.health().safePairs()).append(" dari ")
                .append(summary.health().totalPairs()).append(" item wajib aman).\n");

        sb.append("Kondisi kotak: ");
        sb.append(summary.boxes().stream()
                .map(b -> b.code() + " " + b.completenessPercent() + "% (" + b.statusLabel() + ")")
                .collect(Collectors.joining(", ")));
        sb.append(".\n");

        if (role == Role.PENGHUNI) {
            return sb.toString();
        }

        if (summary.kpis() != null) {
            sb.append("KPI: habis=").append(summary.kpis().out().value())
                    .append(", menipis=").append(summary.kpis().low().value())
                    .append(", segera kedaluwarsa 30 hari=").append(summary.kpis().expiringSoon().value())
                    .append(", rekomendasi pengadaan=").append(summary.kpis().procurement().items())
                    .append(" item (estimasi Rp ").append(summary.kpis().procurement().estimatedCost()).append(").\n");
        }

        if (!summary.tasks().isEmpty()) {
            sb.append("Tugas prioritas: ");
            sb.append(summary.tasks().stream()
                    .limit(4)
                    .map(t -> t.itemName() + " di " + t.boxCode() + " [" + t.severity() + ": " + t.reason() + "]")
                    .collect(Collectors.joining("; ")));
            sb.append(".\n");
        }

        Map<Long, Item> itemMap = items.stream().collect(Collectors.toMap(Item::id, i -> i));
        Map<Long, Box> boxMap = boxes.stream().collect(Collectors.toMap(Box::id, b -> b));
        List<String> expList = batches.stream()
                .filter(b -> b.qtyRemaining() > 0 && !b.expiryDate().isAfter(today.plusDays(30)))
                .limit(5)
                .map(b -> {
                    Item it = itemMap.get(b.itemId());
                    Box bx = boxMap.get(b.boxId());
                    return (it != null ? it.name() : "Item") + " di " + (bx != null ? bx.code() : "-")
                            + " (sisa " + b.qtyRemaining() + ", kedaluwarsa " + b.expiryDate().format(DATE_FMT) + ")";
                })
                .toList();
        if (!expList.isEmpty()) {
            sb.append("Batch kedaluwarsa/segera (<=30 hari, total ").append(expList.size()).append("): ")
                    .append(String.join("; ", expList)).append(".\n");
        }

        if (!summary.topItems().isEmpty()) {
            sb.append("Item paling sering dipakai: ");
            sb.append(summary.topItems().stream()
                    .map(t -> t.itemName() + " (" + t.units() + " unit)")
                    .collect(Collectors.joining(", ")));
            sb.append(".\n");
        }

        if (!summary.pendingApprovals().isEmpty()) {
            sb.append("Menunggu persetujuan Pembina: ");
            sb.append(summary.pendingApprovals().stream()
                    .map(p -> p.periodLabel() + " (" + p.itemCount() + " item, Rp " + p.totalAmount() + ")")
                    .collect(Collectors.joining("; ")));
            sb.append(".\n");
        }
        return sb.toString();
    }

    private String buildDeterministicAnswer(
            Role role,
            String intent,
            LocalDate today,
            DashboardSummary summary,
            List<Item> items,
            List<Box> boxes,
            List<Batch> batches
    ) {
        if (summary.emptyInventory()) {
            return "Belum ada data kotak atau batch stok P3K yang tersimpan saat ini.";
        }
        if (role == Role.PENGHUNI) {
            if ("pengadaan".equals(intent)) {
                return "Informasi biaya dan pengadaan hanya tersedia untuk Petugas P3K, Pembina, dan Admin. "
                        + "Sebagai penghuni, Anda dapat memantau kesiapan kotak atau melaporkan obat yang habis.";
            }
            String boxList = summary.boxes().stream()
                    .map(b -> b.code() + " (" + b.statusLabel() + ", " + b.completenessPercent() + "%)")
                    .collect(Collectors.joining(", "));
            return "Kesiapan kotak P3K saat ini " + summary.health().percent() + "% ("
                    + summary.health().safePairs() + " dari " + summary.health().totalPairs() + " item wajib aman). "
                    + "Kondisi kotak: " + boxList + ".";
        }

        Map<Long, Item> itemMap = items.stream().collect(Collectors.toMap(Item::id, i -> i));
        Map<Long, Box> boxMap = boxes.stream().collect(Collectors.toMap(Box::id, b -> b));

        return switch (intent) {
            case "kedaluwarsa" -> {
                List<String> exp = batches.stream()
                        .filter(b -> b.qtyRemaining() > 0 && !b.expiryDate().isAfter(today.plusDays(30)))
                        .limit(5)
                        .map(b -> {
                            Item it = itemMap.get(b.itemId());
                            Box bx = boxMap.get(b.boxId());
                            String tag = b.expiryDate().isBefore(today) ? "sudah kedaluwarsa" : "kedaluwarsa " + b.expiryDate().format(DATE_FMT);
                            return (it != null ? it.name() : "Item") + " di " + (bx != null ? bx.code() : "-")
                                    + " (sisa " + b.qtyRemaining() + ", " + tag + ")";
                        })
                        .toList();
                yield exp.isEmpty()
                        ? "Tidak ada batch yang kedaluwarsa atau mendekati kedaluwarsa dalam 30 hari ke depan."
                        : "Ada " + exp.size() + " batch yang perlu diperhatikan dalam 30 hari: " + String.join("; ", exp) + ".";
            }
            case "pemakaian" -> summary.topItems().isEmpty()
                    ? "Belum ada catatan pemakaian dalam 12 minggu terakhir."
                    : "Item paling sering dipakai dalam 12 minggu terakhir: "
                    + summary.topItems().stream()
                    .map(t -> t.itemName() + " (" + t.units() + " unit)")
                    .collect(Collectors.joining(", ")) + ".";
            case "pengadaan" -> {
                if (!summary.pendingApprovals().isEmpty()) {
                    yield "Ada " + summary.pendingApprovals().size() + " pengajuan menunggu persetujuan Pembina: "
                            + summary.pendingApprovals().stream()
                            .map(p -> p.periodLabel() + " (" + p.itemCount() + " item, Rp " + p.totalAmount() + ")")
                            .collect(Collectors.joining("; ")) + ".";
                }
                yield "Rekomendasi pengadaan saat ini mencakup " + summary.kpis().procurement().items()
                        + " item dengan estimasi biaya Rp " + summary.kpis().procurement().estimatedCost() + ".";
            }
            case "kotak", "stok_kurang" -> {
                List<String> needyBoxes = summary.boxes().stream()
                        .filter(b -> !"OK".equals(b.status()))
                        .map(b -> b.code() + " (" + b.completenessPercent() + "%, " + b.statusLabel() + ")")
                        .toList();
                String boxMsg = needyBoxes.isEmpty()
                        ? "Semua kotak P3K dalam kondisi aman."
                        : "Kotak yang perlu perhatian: " + String.join(", ", needyBoxes) + ".";
                String taskMsg = summary.tasks().isEmpty()
                        ? ""
                        : " Prioritas terdekat: " + summary.tasks().getFirst().itemName()
                        + " di " + summary.tasks().getFirst().boxCode()
                        + " (" + summary.tasks().getFirst().reason() + ").";
                yield boxMsg + taskMsg;
            }
            default -> "Kesehatan stok saat ini " + summary.health().percent() + "% ("
                    + summary.health().safePairs() + " dari " + summary.health().totalPairs() + " item wajib aman). "
                    + "Terdapat " + summary.kpis().out().value() + " item habis, "
                    + summary.kpis().low().value() + " menipis, dan "
                    + summary.kpis().expiringSoon().value() + " batch segera kedaluwarsa.";
        };
    }
}
