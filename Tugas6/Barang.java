package Tugas6;

import java.math.BigDecimal;

public class Barang {
    private final String kode;
    private final String nama;
    private final String kategori;
    private final int jumlah;
    private final BigDecimal harga;

    public Barang(String kode, String nama, String kategori, int jumlah, BigDecimal harga) {
        this.kode = kode;
        this.nama = nama;
        this.kategori = kategori;
        this.jumlah = jumlah;
        this.harga = (harga != null) ? harga : BigDecimal.ZERO;
    }

    public String getKode() {
        return kode;
    }

    public String getNama() {
        return nama;
    }

    public String getKategori() {
        return kategori;
    }

    public int getJumlah() {
        return jumlah;
    }

    public BigDecimal getHarga() {
        return harga;
    }

    public BigDecimal getNilaiPersediaan() {
        return harga.multiply(BigDecimal.valueOf(jumlah));
    }
}