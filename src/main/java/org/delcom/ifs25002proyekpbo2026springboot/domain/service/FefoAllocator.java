package org.delcom.ifs25002proyekpbo2026springboot.domain.service;

import org.delcom.ifs25002proyekpbo2026springboot.domain.exception.DomainValidationException;
import org.delcom.ifs25002proyekpbo2026springboot.domain.model.Batch;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class FefoAllocator {

    public record Allocation(Long batchId, int deductedQty, int remainingAfter) {
    }

    private FefoAllocator() {
    }

    public static List<Allocation> allocate(
            List<Batch> batches,
            LocalDate today,
            int requestedQty,
            String itemName,
            String boxCode
    ) {
        if (requestedQty <= 0) {
            throw new DomainValidationException("Jumlah pemakaian harus minimal 1.");
        }

        List<Batch> usable = batches.stream()
                .filter(b -> b.qtyRemaining() > 0 && !b.expiryDate().isBefore(today))
                .sorted(Comparator.comparing(Batch::expiryDate).thenComparing(Batch::id))
                .toList();

        int available = usable.stream().mapToInt(Batch::qtyRemaining).sum();
        if (available < requestedQty) {
            throw new DomainValidationException(
                    "Stok " + itemName + " di Kotak " + boxCode + " hanya sisa " + available
                            + ". Catat selisih atau pilih kotak lain."
            );
        }

        List<Allocation> result = new ArrayList<>();
        int remainingToTake = requestedQty;
        for (Batch batch : usable) {
            if (remainingToTake == 0) {
                break;
            }
            int take = Math.min(batch.qtyRemaining(), remainingToTake);
            result.add(new Allocation(batch.id(), take, batch.qtyRemaining() - take));
            remainingToTake -= take;
        }
        return result;
    }
}
