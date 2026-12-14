package Tugas6;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class BarangDao {
    private final Connection conn;

    public BarangDao(Connection conn) {
        this.conn = conn;
    }

    public void pastikanTabelAda() throws SQLException {
        String sql = "CREATE TABLE IF NOT EXISTS barang ("
                + "kode VARCHAR(30) PRIMARY KEY,"
                + "nama VARCHAR(120) NOT NULL,"
                + "kategori VARCHAR(60) NOT NULL,"
                + "jumlah INT NOT NULL,"
                + "harga DECIMAL(15,2) NOT NULL"
                + ")";
        try (Statement st = conn.createStatement()) {
            st.execute(sql);
        }
    }

    public List<String> getDaftarKategori() throws SQLException {
        String sql = "SELECT DISTINCT kategori FROM barang WHERE kategori IS NOT NULL AND TRIM(kategori) <> '' ORDER BY kategori ASC";
        List<String> hasil = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                hasil.add(rs.getString("kategori"));
            }
        }
        return hasil;
    }

    public List<Barang> findByKategori(String kategori) throws SQLException {
        boolean semua = (kategori == null || kategori.isBlank() || kategori.equalsIgnoreCase("SEMUA"));
        String sql = semua
                ? "SELECT kode, nama, kategori, jumlah, harga FROM barang ORDER BY kode ASC"
                : "SELECT kode, nama, kategori, jumlah, harga FROM barang WHERE kategori = ? ORDER BY kode ASC";

        List<Barang> hasil = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            if (!semua) {
                ps.setString(1, kategori);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    hasil.add(new Barang(
                            rs.getString("kode"),
                            rs.getString("nama"),
                            rs.getString("kategori"),
                            rs.getInt("jumlah"),
                            rs.getBigDecimal("harga")
                    ));
                }
            }
        }
        return hasil;
    }

    public void simpanAtauUpdate(Barang b) throws SQLException {
        pastikanTabelAda();
        String sql = "INSERT INTO barang (kode, nama, kategori, jumlah, harga) VALUES (?, ?, ?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE nama = VALUES(nama), kategori = VALUES(kategori), "
                + "jumlah = VALUES(jumlah), harga = VALUES(harga)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, b.getKode());
            ps.setString(2, b.getNama());
            ps.setString(3, b.getKategori());
            ps.setInt(4, b.getJumlah());
            ps.setBigDecimal(5, b.getHarga());
            ps.executeUpdate();
        }
    }

    public int seedMinimal65Barang() throws SQLException {
        pastikanTabelAda();
        String[] kategoriPool = {"Elektronik", "ATK", "Peralatan", "Konsumsi", "Kebersihan"};
        String sql = "INSERT INTO barang (kode, nama, kategori, jumlah, harga) VALUES (?, ?, ?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE nama = VALUES(nama), kategori = VALUES(kategori), "
                + "jumlah = VALUES(jumlah), harga = VALUES(harga)";

        int count = 0;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 1; i <= 65; i++) {
                String kode = String.format("BRG-%03d", i);
                String kat = kategoriPool[i % kategoriPool.length];
                String nama = "Barang " + i + " (" + kat + ")";
                int jml = (i % 12) + 1;
                BigDecimal harga = BigDecimal.valueOf(5000L * ((i % 8) + 1));

                ps.setString(1, kode);
                ps.setString(2, nama);
                ps.setString(3, kat);
                ps.setInt(4, jml);
                ps.setBigDecimal(5, harga);
                ps.addBatch();
                count++;
            }
            ps.executeBatch();
        }
        return count;
    }
}