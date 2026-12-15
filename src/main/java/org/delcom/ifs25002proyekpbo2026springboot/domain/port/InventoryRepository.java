package org.delcom.ifs25002proyekpbo2026springboot.domain.port;

import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Batch;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Box;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.BoxStandard;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Item;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.ProcurementRequest;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.StockTransaction;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface InventoryRepository {
    List<Item> findAllItems();

    List<Box> findAllBoxes();

    List<BoxStandard> findAllBoxStandards();

    List<Batch> findAllBatches();

    List<Batch> findBatchesByBoxAndItem(Long boxId, Long itemId);

    Optional<Batch> findBatchById(Long batchId);

    Optional<Item> findItemById(Long itemId);

    Optional<Box> findBoxById(Long boxId);

    List<StockTransaction> findTransactionsSince(Instant since);

    List<StockTransaction> findRecentTransactions(int limit);

    List<ProcurementRequest> findAllProcurements();

    Optional<ProcurementRequest> findProcurementById(Long id);

    void updateBatchQuantity(Long batchId, int qtyRemaining);

    Batch saveBatch(Batch batch);

    StockTransaction saveTransaction(StockTransaction tx);

    ProcurementRequest saveProcurement(ProcurementRequest request);

    void updateProcurementDecision(Long id, String status, String approverUsername, String reason);

    void saveAiFeedback(String feature, boolean helpful, String actorUsername, Instant createdAt);

    long countSampleBatches();

    long countFailedLoginsSince(Instant since);

    boolean hasAnyInventoryData();

    void deleteAllSampleData();

    Item saveItemIfAbsent(Item item);

    Box saveBoxIfAbsent(Box box);

    void saveBoxStandardIfAbsent(BoxStandard standard);
}
