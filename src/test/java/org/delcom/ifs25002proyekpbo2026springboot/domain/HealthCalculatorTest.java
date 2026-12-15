package org.delcom.ifs25002proyekpbo2026springboot.domain;

import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Batch;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Box;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.BoxStandard;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.DashboardSummary;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Item;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.ProcurementRequest;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Role;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.StockTransaction;
import org.delcom.ifs25002proyekpbo2026springboot.domain.service.FefoAllocator;
import org.delcom.ifs25002proyekpbo2026springboot.domain.service.HealthCalculator;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HealthCalculatorTest {

    @Test
    void fefoAllocatorDeductsEarliestNonExpiredBatchFirstAndRejectsShortage() {
        LocalDate today = LocalDate.of(2026, 12, 15);
        List<Batch> batches = List.of(
                new Batch(1L, 1L, 1L, "EXP", today.minusDays(2), today.minusDays(1), 5, false),
                new Batch(2L, 1L, 1L, "LATE", today.minusDays(10), today.plusDays(90), 4, false),
                new Batch(3L, 1L, 1L, "SOON", today.minusDays(20), today.plusDays(15), 3, false)
        );

        List<FefoAllocator.Allocation> allocations = FefoAllocator.allocate(batches, today, 5, "Plester", "A1");
        assertThat(allocations).hasSize(2);
        assertThat(allocations.get(0)).isEqualTo(new FefoAllocator.Allocation(3L, 3, 0));
        assertThat(allocations.get(1)).isEqualTo(new FefoAllocator.Allocation(2L, 2, 2));

        assertThatThrownBy(() -> FefoAllocator.allocate(batches, today, 8, "Plester", "A1"))
                .isInstanceOf(DomainValidationException.class)
                .hasMessageContaining("hanya sisa 7");
    }

    @Test
    void healthCalculatorComputesDeterministicMetricsAndSlicesByRole() {
        LocalDate today = LocalDate.of(2026, 12, 15);
        ZoneId zone = ZoneId.of("Asia/Jakarta");

        Item plester = new Item(1L, "PLS", "Plester", "Luka", "lembar", 10, 1500L, 5, true);
        Item antiseptik = new Item(2L, "ANT", "Antiseptik", "Luka", "botol", 2, 18000L, 2, true);
        Box a1 = new Box(1L, "A1", "Kotak A1", "Putra", "Lt.1");

        List<BoxStandard> standards = List.of(
                new BoxStandard(1L, 1L, 5),
                new BoxStandard(1L, 2L, 2)
        );
        // Plester has 0 (out), Antiseptik has 2 usable + 1 expired batch (so not safe!)
        List<Batch> batches = List.of(
                new Batch(10L, 2L, 1L, "B-OK", today.minusDays(20), today.plusDays(12), 2, false),
                new Batch(11L, 2L, 1L, "B-EXP", today.minusDays(90), today.minusDays(3), 1, false)
        );
        List<StockTransaction> txs = List.of(
                new StockTransaction(1L, "PAKAI", 1L, 1L, null, 3, "Luka", "penghuni",
                        today.minusDays(2).atTime(10, 0).atZone(zone).toInstant(), false)
        );
        List<ProcurementRequest> reqs = List.of(
                new ProcurementRequest(1L, "DIAJUKAN", "Desember", 1000000L, 30000L, 1, "petugas", null, "Isi ulang", Instant.now(), false)
        );

        DashboardSummary full = HealthCalculator.calculate(
                today, zone, 12, "",
                List.of(plester, antiseptik),
                List.of(a1),
                standards,
                batches,
                txs,
                txs,
                reqs,
                false,
                4L,
                1L,
                0L
        );

        assertThat(full.health().safePairs()).isZero();
        assertThat(full.health().totalPairs()).isEqualTo(2);
        assertThat(full.health().percent()).isZero();
        assertThat(full.kpis().out().value()).isEqualTo(1);
        assertThat(full.kpis().low().value()).isEqualTo(1);
        assertThat(full.kpis().expiringSoon().value()).isEqualTo(1);
        assertThat(full.tasks()).extracting(DashboardSummary.DashboardTask::action)
                .containsExactly("ORDER", "DISPOSE", "TRANSFER", "ORDER");
        assertThat(full.ai().enabled()).isFalse();
        assertThat(full.ai().basis()).contains("1 kotak");

        DashboardSummary resident = HealthCalculator.sliceForRole(full, Role.PENGHUNI, "penghuni");
        assertThat(resident.kpis()).isNull();
        assertThat(resident.tasks()).isEmpty();
        assertThat(resident.ai()).isNull();
        assertThat(resident.boxes()).hasSize(1);
        assertThat(resident.activity()).hasSize(1);

        DashboardSummary pembina = HealthCalculator.sliceForRole(full, Role.PEMBINA, "pembina");
        assertThat(pembina.tasks()).isEmpty();
        assertThat(pembina.pendingApprovals()).hasSize(1);
        assertThat(pembina.systemStatus()).isNull();
    }
}
