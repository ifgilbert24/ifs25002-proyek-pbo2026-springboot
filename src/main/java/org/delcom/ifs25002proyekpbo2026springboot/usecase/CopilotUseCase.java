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
import java.util.function.Function;
import java.util.stream.Collectors;

public class CopilotUseCase {
    private static final int MAX_QUESTIONS_PER_MINUTE = 20;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter
            .ofPattern("d MMM yyyy", Locale.forLanguageTag("id-ID"));
    private static final String INTENT_EXPIRY = "kedaluwarsa";
    private static final String INTENT_PROCUREMENT = "pengadaan";
    private static final String INTENT_USAGE = "pemakaian";
    private static final String INTENT_BOX = "kotak";
    private static final String WORD_FROM = " dari ";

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

        HealthCalculator.MetricContext ctx = new HealthCalculator.MetricContext(
                today,
                zoneId,
                12,
                "",
                aiEnabledSupplier.getAsBoolean(),
                0L,
                0L
        );
        HealthCalculator.InventoryData data = new HealthCalculator.InventoryData(
                items,
                boxes,
                inventoryRepository.findAllBoxStandards(),
                batches,
                inventoryRepository.findTransactionsSince(today.minusWeeks(12).atStartOfDay(zoneId).toInstant()),
                inventoryRepository.findRecentTransactions(10),
                inventoryRepository.findAllProcurements()
        );
        DashboardSummary full = HealthCalculator.calculate(ctx, data, inventoryRepository.countSampleBatches());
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
            String rawReply = aiGateway.complete(SYSTEM_PROMPT, userPrompt).orElse(null);
            if (rawReply != null) {
                String candidate = AiGuardrail.stripMarkdownFormatting(rawReply);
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
        if (containsAny(lower, INTENT_EXPIRY, "kadaluarsa", "expired")) {
            return INTENT_EXPIRY;
        }
        if (containsAny(lower, "setuju", "anggaran", "biaya", INTENT_PROCUREMENT)) {
            return INTENT_PROCUREMENT;
        }
        if (containsAny(lower, "sering", "terbanyak", "pakai", INTENT_USAGE)) {
            return INTENT_USAGE;
        }
        if (containsAny(lower, INTENT_BOX, "lokasi")) {
            return INTENT_BOX;
        }
        if (containsAny(lower, "habis", "menipis", "kurang", "isi")) {
            return "stok_kurang";
        }
        return "ringkasan";
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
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
                .append(summary.health().safePairs()).append(WORD_FROM)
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
                    .append(", segera ").append(INTENT_EXPIRY).append(" 30 hari=").append(summary.kpis().expiringSoon().value())
                    .append(", rekomendasi ").append(INTENT_PROCUREMENT).append("=").append(summary.kpis().procurement().items())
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

        Map<Long, Item> itemMap = items.stream().collect(Collectors.toMap(Item::id, Function.identity()));
        Map<Long, Box> boxMap = boxes.stream().collect(Collectors.toMap(Box::id, Function.identity()));
        List<String> expList = findExpiringBatchLines(today, batches, itemMap, boxMap);
        if (!expList.isEmpty()) {
            sb.append("Batch ").append(INTENT_EXPIRY).append("/segera (<=30 hari, total ").append(expList.size()).append("): ")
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
            return "Belum ada data " + INTENT_BOX + " atau batch stok P3K yang tersimpan saat ini.";
        }
        if (role == Role.PENGHUNI) {
            return buildResidentAnswer(intent, summary);
        }

        Map<Long, Item> itemMap = items.stream().collect(Collectors.toMap(Item::id, Function.identity()));
        Map<Long, Box> boxMap = boxes.stream().collect(Collectors.toMap(Box::id, Function.identity()));

        return switch (intent) {
            case INTENT_EXPIRY -> answerExpiry(today, batches, itemMap, boxMap);
            case INTENT_USAGE -> answerUsage(summary);
            case INTENT_PROCUREMENT -> answerProcurement(summary);
            case INTENT_BOX, "stok_kurang" -> answerBoxes(summary);
            default -> "Kesehatan stok saat ini " + summary.health().percent() + "% ("
                    + summary.health().safePairs() + WORD_FROM + summary.health().totalPairs() + " item wajib aman). "
                    + "Terdapat " + summary.kpis().out().value() + " item habis, "
                    + summary.kpis().low().value() + " menipis, dan "
                    + summary.kpis().expiringSoon().value() + " batch segera " + INTENT_EXPIRY + ".";
        };
    }

    private String buildResidentAnswer(String intent, DashboardSummary summary) {
        if (INTENT_PROCUREMENT.equals(intent)) {
            return "Informasi biaya dan " + INTENT_PROCUREMENT + " hanya tersedia untuk Petugas P3K, Pembina, dan Admin. "
                    + "Sebagai penghuni, Anda dapat memantau kesiapan " + INTENT_BOX + " atau melaporkan obat yang habis.";
        }
        String boxList = summary.boxes().stream()
                .map(b -> b.code() + " (" + b.statusLabel() + ", " + b.completenessPercent() + "%)")
                .collect(Collectors.joining(", "));
        return "Kesiapan " + INTENT_BOX + " P3K saat ini " + summary.health().percent() + "% ("
                + summary.health().safePairs() + WORD_FROM + summary.health().totalPairs() + " item wajib aman). "
                + "Kondisi " + INTENT_BOX + ": " + boxList + ".";
    }

    private String answerExpiry(LocalDate today, List<Batch> batches, Map<Long, Item> itemMap, Map<Long, Box> boxMap) {
        List<String> exp = findExpiringBatchLines(today, batches, itemMap, boxMap);
        return exp.isEmpty()
                ? "Tidak ada batch yang " + INTENT_EXPIRY + " atau mendekati " + INTENT_EXPIRY + " dalam 30 hari ke depan."
                : "Ada " + exp.size() + " batch yang perlu diperhatikan dalam 30 hari: " + String.join("; ", exp) + ".";
    }

    private List<String> findExpiringBatchLines(
            LocalDate today,
            List<Batch> batches,
            Map<Long, Item> itemMap,
            Map<Long, Box> boxMap
    ) {
        LocalDate warningLimit = today.plusDays(30);
        return batches.stream()
                .filter(b -> b.qtyRemaining() > 0 && !b.expiryDate().isAfter(warningLimit))
                .limit(5)
                .map(b -> formatBatchLine(today, b, itemMap.get(b.itemId()), boxMap.get(b.boxId())))
                .toList();
    }

    private String formatBatchLine(LocalDate today, Batch batch, Item item, Box box) {
        String itemName = item != null ? item.name() : "Item";
        String boxCode = box != null ? box.code() : "-";
        String tag = batch.expiryDate().isBefore(today)
                ? "sudah " + INTENT_EXPIRY
                : INTENT_EXPIRY + " " + batch.expiryDate().format(DATE_FMT);
        return itemName + " di " + boxCode + " (sisa " + batch.qtyRemaining() + ", " + tag + ")";
    }

    private String answerUsage(DashboardSummary summary) {
        if (summary.topItems().isEmpty()) {
            return "Belum ada catatan " + INTENT_USAGE + " dalam 12 minggu terakhir.";
        }
        String items = summary.topItems().stream()
                .map(t -> t.itemName() + " (" + t.units() + " unit)")
                .collect(Collectors.joining(", "));
        return "Item paling sering dipakai dalam 12 minggu terakhir: " + items + ".";
    }

    private String answerProcurement(DashboardSummary summary) {
        if (!summary.pendingApprovals().isEmpty()) {
            String approvals = summary.pendingApprovals().stream()
                    .map(p -> p.periodLabel() + " (" + p.itemCount() + " item, Rp " + p.totalAmount() + ")")
                    .collect(Collectors.joining("; "));
            return "Ada " + summary.pendingApprovals().size() + " pengajuan menunggu persetujuan Pembina: " + approvals + ".";
        }
        return "Rekomendasi " + INTENT_PROCUREMENT + " saat ini mencakup " + summary.kpis().procurement().items()
                + " item dengan estimasi biaya Rp " + summary.kpis().procurement().estimatedCost() + ".";
    }

    private String answerBoxes(DashboardSummary summary) {
        List<String> needyBoxes = summary.boxes().stream()
                .filter(b -> !"OK".equals(b.status()))
                .map(b -> b.code() + " (" + b.completenessPercent() + "%, " + b.statusLabel() + ")")
                .toList();
        String boxMsg = needyBoxes.isEmpty()
                ? "Semua " + INTENT_BOX + " P3K dalam kondisi aman."
                : "Kotak yang perlu perhatian: " + String.join(", ", needyBoxes) + ".";
        if (summary.tasks().isEmpty()) {
            return boxMsg;
        }
        DashboardSummary.DashboardTask first = summary.tasks().getFirst();
        return boxMsg + " Prioritas terdekat: " + first.itemName() + " di " + first.boxCode() + " (" + first.reason() + ").";
    }
}
