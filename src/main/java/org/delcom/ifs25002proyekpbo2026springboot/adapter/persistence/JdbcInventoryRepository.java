package org.delcom.ifs25002proyekpbo2026springboot.adapter.persistence;

import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Batch;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Box;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.BoxStandard;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Item;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.ProcurementRequest;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.StockTransaction;
import org.delcom.ifs25002proyekpbo2026springboot.domain.port.InventoryRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcInventoryRepository implements InventoryRepository {
    private static final String COL_BOX_ID = "box_id";
    private static final String COL_ITEM_ID = "item_id";
    private static final String COL_IS_SAMPLE = "is_sample";
    private static final String COL_STATUS = "status";
    private static final String COL_REASON = "reason";
    private static final String COL_CREATED_AT = "created_at";
    private static final String PARAM_BOX_ID = "boxId";
    private static final String PARAM_ITEM_ID = "itemId";
    private static final String PARAM_SAMPLE = "sample";
    private static final String PARAM_CREATED_AT = "createdAt";

    private static final RowMapper<Item> ITEM_MAPPER = (rs, rowNum) -> new Item(
            rs.getLong("id"),
            rs.getString("code"),
            rs.getString("name"),
            rs.getString("category"),
            rs.getString("unit"),
            rs.getInt("pack_size"),
            rs.getLong("unit_price"),
            rs.getInt("par_level"),
            rs.getBoolean("mandatory")
    );

    private static final RowMapper<Box> BOX_MAPPER = (rs, rowNum) -> new Box(
            rs.getLong("id"),
            rs.getString("code"),
            rs.getString("name"),
            rs.getString("building"),
            rs.getString("floor")
    );

    private static final RowMapper<BoxStandard> BOX_STANDARD_MAPPER = (rs, rowNum) -> new BoxStandard(
            rs.getLong(COL_BOX_ID),
            rs.getLong(COL_ITEM_ID),
            rs.getInt("par_level")
    );

    private static final RowMapper<Batch> BATCH_MAPPER = (rs, rowNum) -> new Batch(
            rs.getLong("id"),
            rs.getLong(COL_ITEM_ID),
            rs.getLong(COL_BOX_ID),
            rs.getString("batch_no"),
            rs.getDate("received_date").toLocalDate(),
            rs.getDate("expiry_date").toLocalDate(),
            rs.getInt("qty_remaining"),
            rs.getBoolean(COL_IS_SAMPLE)
    );

    private static final RowMapper<StockTransaction> TX_MAPPER = (rs, rowNum) -> {
        Long batchId = rs.getObject("batch_id") != null ? rs.getLong("batch_id") : null;
        Timestamp ts = rs.getTimestamp(COL_CREATED_AT);
        return new StockTransaction(
                rs.getLong("id"),
                rs.getString("tx_type"),
                rs.getLong(COL_ITEM_ID),
                rs.getLong(COL_BOX_ID),
                batchId,
                rs.getInt("qty"),
                rs.getString("reason_category"),
                rs.getString("actor_username"),
                ts != null ? ts.toInstant() : Instant.now(),
                rs.getBoolean(COL_IS_SAMPLE)
        );
    };

    private static final RowMapper<ProcurementRequest> PROCUREMENT_MAPPER = (rs, rowNum) -> {
        Timestamp ts = rs.getTimestamp(COL_CREATED_AT);
        return new ProcurementRequest(
                rs.getLong("id"),
                rs.getString(COL_STATUS),
                rs.getString("period_label"),
                rs.getLong("budget_amount"),
                rs.getLong("total_amount"),
                rs.getInt("item_count"),
                rs.getString("requester_username"),
                rs.getString("approver_username"),
                rs.getString(COL_REASON),
                ts != null ? ts.toInstant() : Instant.now(),
                rs.getBoolean(COL_IS_SAMPLE)
        );
    };

    private final JdbcClient jdbcClient;

    public JdbcInventoryRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public List<Item> findAllItems() {
        return jdbcClient.sql("SELECT id, code, name, category, unit, pack_size, unit_price, par_level, mandatory FROM items ORDER BY name")
                .query(ITEM_MAPPER)
                .list();
    }

    @Override
    public List<Box> findAllBoxes() {
        return jdbcClient.sql("SELECT id, code, name, building, floor FROM boxes ORDER BY code")
                .query(BOX_MAPPER)
                .list();
    }

    @Override
    public List<BoxStandard> findAllBoxStandards() {
        return jdbcClient.sql("SELECT box_id, item_id, par_level FROM box_standards")
                .query(BOX_STANDARD_MAPPER)
                .list();
    }

    @Override
    public List<Batch> findAllBatches() {
        return jdbcClient.sql("SELECT id, item_id, box_id, batch_no, received_date, expiry_date, qty_remaining, is_sample FROM batches ORDER BY expiry_date, id")
                .query(BATCH_MAPPER)
                .list();
    }

    @Override
    public List<Batch> findBatchesByBoxAndItem(Long boxId, Long itemId) {
        return jdbcClient.sql("""
                SELECT id, item_id, box_id, batch_no, received_date, expiry_date, qty_remaining, is_sample
                FROM batches
                WHERE box_id = :boxId AND item_id = :itemId
                ORDER BY expiry_date, id
                """)
                .param(PARAM_BOX_ID, boxId)
                .param(PARAM_ITEM_ID, itemId)
                .query(BATCH_MAPPER)
                .list();
    }

    @Override
    public Optional<Batch> findBatchById(Long batchId) {
        return jdbcClient.sql("""
                SELECT id, item_id, box_id, batch_no, received_date, expiry_date, qty_remaining, is_sample
                FROM batches WHERE id = :id
                """)
                .param("id", batchId)
                .query(BATCH_MAPPER)
                .optional();
    }

    @Override
    public Optional<Item> findItemById(Long itemId) {
        return jdbcClient.sql("SELECT id, code, name, category, unit, pack_size, unit_price, par_level, mandatory FROM items WHERE id = :id")
                .param("id", itemId)
                .query(ITEM_MAPPER)
                .optional();
    }

    @Override
    public Optional<Box> findBoxById(Long boxId) {
        return jdbcClient.sql("SELECT id, code, name, building, floor FROM boxes WHERE id = :id")
                .param("id", boxId)
                .query(BOX_MAPPER)
                .optional();
    }

    @Override
    public List<StockTransaction> findTransactionsSince(Instant since) {
        return jdbcClient.sql("""
                SELECT id, tx_type, item_id, box_id, batch_id, qty, reason_category, actor_username, created_at, is_sample
                FROM stock_transactions
                WHERE created_at >= :since
                ORDER BY created_at DESC, id DESC
                """)
                .param("since", Timestamp.from(since))
                .query(TX_MAPPER)
                .list();
    }

    @Override
    public List<StockTransaction> findRecentTransactions(int limit) {
        return jdbcClient.sql("""
                SELECT id, tx_type, item_id, box_id, batch_id, qty, reason_category, actor_username, created_at, is_sample
                FROM stock_transactions
                ORDER BY created_at DESC, id DESC
                LIMIT :limit
                """)
                .param("limit", limit)
                .query(TX_MAPPER)
                .list();
    }

    @Override
    public List<ProcurementRequest> findAllProcurements() {
        return jdbcClient.sql("""
                SELECT id, status, period_label, budget_amount, total_amount, item_count,
                       requester_username, approver_username, reason, created_at, is_sample
                FROM procurement_requests
                ORDER BY created_at DESC, id DESC
                """)
                .query(PROCUREMENT_MAPPER)
                .list();
    }

    @Override
    public Optional<ProcurementRequest> findProcurementById(Long id) {
        return jdbcClient.sql("""
                SELECT id, status, period_label, budget_amount, total_amount, item_count,
                       requester_username, approver_username, reason, created_at, is_sample
                FROM procurement_requests WHERE id = :id
                """)
                .param("id", id)
                .query(PROCUREMENT_MAPPER)
                .optional();
    }

    @Override
    public void updateBatchQuantity(Long batchId, int qtyRemaining) {
        jdbcClient.sql("UPDATE batches SET qty_remaining = :qty WHERE id = :id")
                .param("qty", qtyRemaining)
                .param("id", batchId)
                .update();
    }

    @Override
    public Batch saveBatch(Batch batch) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcClient.sql("""
                INSERT INTO batches (item_id, box_id, batch_no, received_date, expiry_date, qty_remaining, is_sample)
                VALUES (:itemId, :boxId, :batchNo, :receivedDate, :expiryDate, :qtyRemaining, :sample)
                """)
                .param(PARAM_ITEM_ID, batch.itemId())
                .param(PARAM_BOX_ID, batch.boxId())
                .param("batchNo", batch.batchNo())
                .param("receivedDate", Date.valueOf(batch.receivedDate()))
                .param("expiryDate", Date.valueOf(batch.expiryDate()))
                .param("qtyRemaining", batch.qtyRemaining())
                .param(PARAM_SAMPLE, batch.sample())
                .update(keyHolder, "id");
        Number key = keyHolder.getKey();
        return new Batch(key != null ? key.longValue() : batch.id(), batch.itemId(), batch.boxId(),
                batch.batchNo(), batch.receivedDate(), batch.expiryDate(), batch.qtyRemaining(), batch.sample());
    }

    @Override
    public StockTransaction saveTransaction(StockTransaction tx) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcClient.sql("""
                INSERT INTO stock_transactions (tx_type, item_id, box_id, batch_id, qty, reason_category, actor_username, created_at, is_sample)
                VALUES (:txType, :itemId, :boxId, :batchId, :qty, :reasonCategory, :actorUsername, :createdAt, :sample)
                """)
                .param("txType", tx.txType())
                .param(PARAM_ITEM_ID, tx.itemId())
                .param(PARAM_BOX_ID, tx.boxId())
                .param("batchId", tx.batchId())
                .param("qty", tx.qty())
                .param("reasonCategory", tx.reasonCategory())
                .param("actorUsername", tx.actorUsername())
                .param(PARAM_CREATED_AT, Timestamp.from(tx.createdAt()))
                .param(PARAM_SAMPLE, tx.sample())
                .update(keyHolder, "id");
        Number key = keyHolder.getKey();
        return new StockTransaction(key != null ? key.longValue() : tx.id(), tx.txType(), tx.itemId(), tx.boxId(),
                tx.batchId(), tx.qty(), tx.reasonCategory(), tx.actorUsername(), tx.createdAt(), tx.sample());
    }

    @Override
    public ProcurementRequest saveProcurement(ProcurementRequest request) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcClient.sql("""
                INSERT INTO procurement_requests (status, period_label, budget_amount, total_amount, item_count, requester_username, approver_username, reason, created_at, is_sample)
                VALUES (:status, :periodLabel, :budgetAmount, :totalAmount, :itemCount, :requesterUsername, :approverUsername, :reason, :createdAt, :sample)
                """)
                .param(COL_STATUS, request.status())
                .param("periodLabel", request.periodLabel())
                .param("budgetAmount", request.budgetAmount())
                .param("totalAmount", request.totalAmount())
                .param("itemCount", request.itemCount())
                .param("requesterUsername", request.requesterUsername())
                .param("approverUsername", request.approverUsername())
                .param(COL_REASON, request.reason())
                .param(PARAM_CREATED_AT, Timestamp.from(request.createdAt()))
                .param(PARAM_SAMPLE, request.sample())
                .update(keyHolder, "id");
        Number key = keyHolder.getKey();
        return new ProcurementRequest(key != null ? key.longValue() : request.id(), request.status(), request.periodLabel(),
                request.budgetAmount(), request.totalAmount(), request.itemCount(), request.requesterUsername(),
                request.approverUsername(), request.reason(), request.createdAt(), request.sample());
    }

    @Override
    public void updateProcurementDecision(Long id, String status, String approverUsername, String reason) {
        jdbcClient.sql("""
                UPDATE procurement_requests
                SET status = :status, approver_username = :approver, reason = :reason
                WHERE id = :id
                """)
                .param(COL_STATUS, status)
                .param("approver", approverUsername)
                .param(COL_REASON, reason)
                .param("id", id)
                .update();
    }

    @Override
    public void saveAiFeedback(String feature, boolean helpful, String actorUsername, Instant createdAt) {
        jdbcClient.sql("""
                INSERT INTO ai_feedback (feature, helpful, actor_username, created_at)
                VALUES (:feature, :helpful, :actor, :createdAt)
                """)
                .param("feature", feature)
                .param("helpful", helpful)
                .param("actor", actorUsername)
                .param(PARAM_CREATED_AT, Timestamp.from(createdAt))
                .update();
    }

    @Override
    public long countSampleBatches() {
        Long count = jdbcClient.sql("SELECT COUNT(*) FROM batches WHERE is_sample = TRUE")
                .query(Long.class)
                .single();
        return count == null ? 0L : count;
    }

    @Override
    public long countFailedLoginsSince(Instant since) {
        Long count = jdbcClient.sql("""
                SELECT COUNT(*) FROM audit_logs
                WHERE action IN ('AUTH_LOGIN_FAILURE', 'AUTH_LOGIN_LOCKED') AND created_at >= :since
                """)
                .param("since", Timestamp.from(since))
                .query(Long.class)
                .single();
        return count == null ? 0L : count;
    }

    @Override
    public boolean hasAnyInventoryData() {
        Long boxesCount = jdbcClient.sql("SELECT COUNT(*) FROM boxes").query(Long.class).single();
        Long batchesCount = jdbcClient.sql("SELECT COUNT(*) FROM batches").query(Long.class).single();
        return (boxesCount != null && boxesCount > 0) || (batchesCount != null && batchesCount > 0);
    }

    @Override
    public void deleteAllSampleData() {
        jdbcClient.sql("DELETE FROM stock_transactions WHERE is_sample = TRUE").update();
        jdbcClient.sql("DELETE FROM batches WHERE is_sample = TRUE").update();
        jdbcClient.sql("DELETE FROM procurement_requests WHERE is_sample = TRUE").update();
    }

    @Override
    public Item saveItemIfAbsent(Item item) {
        Optional<Item> existing = jdbcClient.sql("SELECT id, code, name, category, unit, pack_size, unit_price, par_level, mandatory FROM items WHERE code = :code")
                .param("code", item.code())
                .query(ITEM_MAPPER)
                .optional();
        return existing.orElseGet(() -> insertItem(item));
    }

    private Item insertItem(Item item) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcClient.sql("""
                INSERT INTO items (code, name, category, unit, pack_size, unit_price, par_level, mandatory)
                VALUES (:code, :name, :category, :unit, :packSize, :unitPrice, :parLevel, :mandatory)
                """)
                .param("code", item.code())
                .param("name", item.name())
                .param("category", item.category())
                .param("unit", item.unit())
                .param("packSize", item.packSize())
                .param("unitPrice", item.unitPrice())
                .param("parLevel", item.parLevel())
                .param("mandatory", item.mandatory())
                .update(keyHolder, "id");
        Number key = keyHolder.getKey();
        return new Item(key != null ? key.longValue() : item.id(), item.code(), item.name(), item.category(),
                item.unit(), item.packSize(), item.unitPrice(), item.parLevel(), item.mandatory());
    }

    @Override
    public Box saveBoxIfAbsent(Box box) {
        Optional<Box> existing = jdbcClient.sql("SELECT id, code, name, building, floor FROM boxes WHERE code = :code")
                .param("code", box.code())
                .query(BOX_MAPPER)
                .optional();
        return existing.orElseGet(() -> insertBox(box));
    }

    private Box insertBox(Box box) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcClient.sql("""
                INSERT INTO boxes (code, name, building, floor)
                VALUES (:code, :name, :building, :floor)
                """)
                .param("code", box.code())
                .param("name", box.name())
                .param("building", box.building())
                .param("floor", box.floor())
                .update(keyHolder, "id");
        Number key = keyHolder.getKey();
        return new Box(key != null ? key.longValue() : box.id(), box.code(), box.name(), box.building(), box.floor());
    }

    @Override
    public void saveBoxStandardIfAbsent(BoxStandard standard) {
        Long count = jdbcClient.sql("SELECT COUNT(*) FROM box_standards WHERE box_id = :boxId AND item_id = :itemId")
                .param(PARAM_BOX_ID, standard.boxId())
                .param(PARAM_ITEM_ID, standard.itemId())
                .query(Long.class)
                .single();
        if (count == null || count == 0) {
            jdbcClient.sql("INSERT INTO box_standards (box_id, item_id, par_level) VALUES (:boxId, :itemId, :parLevel)")
                    .param(PARAM_BOX_ID, standard.boxId())
                    .param(PARAM_ITEM_ID, standard.itemId())
                    .param("parLevel", standard.parLevel())
                    .update();
        }
    }
}
