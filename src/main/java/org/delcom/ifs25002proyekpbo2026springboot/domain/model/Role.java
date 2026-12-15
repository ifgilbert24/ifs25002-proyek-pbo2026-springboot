package org.delcom.ifs25002proyekpbo2026springboot.domain.model;

public enum Role {
    ADMIN("Admin Sistem", "Kelola pengguna, lokasi kotak, dan pengaturan sistem"),
    PETUGAS("Petugas P3K", "Pantau stok, catat pemakaian, opname, dan ajukan pengadaan"),
    PENGHUNI("Penghuni Asrama", "Catat pemakaian cepat dan lapor barang habis atau rusak"),
    PEMBINA("Pembina Anggaran", "Tinjau laporan dan setujui permintaan pengadaan");

    private final String label;
    private final String summary;

    Role(String label, String summary) {
        this.label = label;
        this.summary = summary;
    }

    public String label() {
        return label;
    }

    public String summary() {
        return summary;
    }
}
