import java.sql.*;
import java.util.*;

/*
 * VERSI SATU FILE: semua class (Database, BarangDAO, LatihanPengujian) ada di sini.
 * Simpan dengan nama LatihanPengujianSatuFile.java
 * Kompilasi : javac -cp ".;mysql-connector-j-8.4.0.jar" LatihanPengujianSatuFile.java
 * Jalankan  : java  -cp ".;mysql-connector-j-8.4.0.jar" LatihanPengujianSatuFile
 * (Linux/Mac: ganti ; dengan :)
 */



/** Class koneksi dari kode sebelumnya (sudah diperbaiki), kini di package p12. */
class Database {
    private Database() {}

    public static Connection getConnection() throws SQLException {
        String url = "jdbc:mysql://localhost:3306/latihan_p4_243040019";
        String user = "root";
        String password = "";

        return DriverManager.getConnection(url, user, password);
    }
}



/** DAO barang: tambah, semua, ubah, hapus, dan simulasi rollback. */
class BarangDAO {

    // Validasi masukan sebelum SQL dijalankan
    private void valid(String nama, int stok) {
        if (nama == null || nama.isBlank() || nama.length() > 100
                || stok < 0) throw new IllegalArgumentException("Data salah");
    }

    /** Tambah barang, kembalikan ID yang dibentuk database. */
    public int tambah(String nama, int stok) throws SQLException {
        valid(nama, stok);
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(
                "INSERT INTO barang(nama,stok) VALUES (?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            p.setString(1, nama.trim()); p.setInt(2, stok);
            p.executeUpdate();
            try (ResultSet r = p.getGeneratedKeys()) {
                if (r.next()) return r.getInt(1);
                throw new SQLException("ID tidak tersedia");
            }
        }
    }

    /** Baca semua barang sebagai {id, nama, stok}. */
    public List<Object[]> semua() throws SQLException {
        List<Object[]> hasil = new ArrayList<>();
        try (Connection c = Database.getConnection();
             PreparedStatement p = c.prepareStatement(
                "SELECT id,nama,stok FROM barang ORDER BY id");
             ResultSet r = p.executeQuery()) {
            while (r.next()) hasil.add(new Object[]{r.getInt(1),
                    r.getString(2), r.getInt(3)});
        }
        return hasil;
    }

    /** Ubah barang berdasarkan ID. Ditolak jika baris yang terpengaruh bukan 1. */
    public void ubah(int id, String nama, int stok) throws SQLException {
        valid(nama, stok);
        try (Connection c = Database.getConnection(); PreparedStatement p = c.prepareStatement(
                "UPDATE barang SET nama=?,stok=? WHERE id=?")) {
            p.setString(1, nama.trim()); p.setInt(2, stok); p.setInt(3, id);
            if (p.executeUpdate() != 1) throw new SQLException("ID tidak ada");
        }
    }

    /** Hapus barang berdasarkan ID. Ditolak jika ID tidak ada. */
    public void hapus(int id) throws SQLException {
        try (Connection c = Database.getConnection(); PreparedStatement p = c.prepareStatement(
                "DELETE FROM barang WHERE id=?")) {
            p.setInt(1, id);
            if (p.executeUpdate() != 1) throw new SQLException("ID tidak ada");
        }
    }

    /** Ubah stok di dalam transaksi lalu rollback (tidak pernah commit). */
    public void simulasiRollback(int id) throws SQLException {
        try (Connection c = Database.getConnection()) {
            c.setAutoCommit(false);
            try (PreparedStatement p = c.prepareStatement(
                    "UPDATE barang SET stok=stok+1 WHERE id=?")) {
                p.setInt(1, id);
                if (p.executeUpdate() != 1) throw new SQLException("ID tidak ada");
            } finally {
                c.rollback(); // latihan pembatalan, tidak melakukan commit
            }
        }
    }
}



/**
 * Latihan modul 12: 4 kasus pemeriksaan.
 * Hasil aktual dan bukti dicetak terpisah untuk disalin ke laporan.
 */
public class LatihanPengujianSatuFile {

    private static final BarangDAO dao = new BarangDAO();
    private static int lulus = 0, total = 0;

    /** Bukti: baca baris dari database lewat dao.semua(). Null jika tidak ada. */
    private static Object[] bacaBaris(int id) throws SQLException {
        for (Object[] b : dao.semua()) {
            if ((Integer) b[0] == id) return b;
        }
        return null;
    }

    private static String teks(Object[] b) {
        return (b == null) ? "baris tidak ditemukan"
                : "id=" + b[0] + ", nama=" + b[1] + ", stok=" + b[2];
    }

    private static void catat(int no, String kasus, String diharapkan,
                              String aktual, String bukti, boolean ok) {
        total++;
        if (ok) lulus++;
        System.out.println("------------------------------------------------------------");
        System.out.println("KASUS " + no + "     : " + kasus);
        System.out.println("DIHARAPKAN  : " + diharapkan);
        System.out.println("HASIL AKTUAL: " + aktual);
        System.out.println("BUKTI       : " + bukti);
        System.out.println("STATUS      : " + (ok ? "LULUS" : "GAGAL"));
    }

    public static void main(String[] args) {
        String nama = "Uji-" + System.currentTimeMillis();
        int id = -1;
        boolean sudahDihapus = false;

        try {
            // KASUS 1: Tambah barang uji stok 4
            id = dao.tambah(nama, 4);
            Object[] baris1 = bacaBaris(id);
            catat(1, "Tambah barang uji stok 4",
                    "ID baru > 0, baris dapat dibaca",
                    "ID baru = " + id,
                    "SELECT -> " + teks(baris1),
                    id > 0 && baris1 != null);

            // KASUS 2: Ubah ID uji menjadi stok 9
            String aktual2;
            boolean ok2;
            try {
                dao.ubah(id, nama, 9);   // melempar SQLException jika baris != 1
                aktual2 = "Tepat 1 baris berubah (tidak ada penolakan)";
                ok2 = true;
            } catch (SQLException e) {
                aktual2 = "Ditolak: " + e.getMessage();
                ok2 = false;
            }
            Object[] baris2 = bacaBaris(id);
            ok2 = ok2 && baris2 != null && (Integer) baris2[2] == 9;
            catat(2, "Ubah ID uji menjadi stok 9",
                    "Tepat satu baris berubah",
                    aktual2,
                    "SELECT -> " + teks(baris2),
                    ok2);

            // KASUS 3: simulasiRollback pada ID uji
            Object[] sebelum = bacaBaris(id);
            dao.simulasiRollback(id);
            Object[] sesudah = bacaBaris(id);
            int stokSebelum = (sebelum == null) ? -1 : (Integer) sebelum[2];
            int stokSesudah = (sesudah == null) ? -1 : (Integer) sesudah[2];
            catat(3, "simulasiRollback pada ID uji",
                    "Stok tetap 9 sesudah metode selesai",
                    "Stok sesudah metode selesai = " + stokSesudah,
                    "Stok sebelum = " + stokSebelum + "; stok sesudah = " + stokSesudah,
                    stokSebelum == 9 && stokSesudah == 9);

            // KASUS 4: Hapus ID uji, lalu hapus lagi
            String aktualPertama, aktualKedua;
            boolean berhasilPertama, ditolakKedua;
            try {
                dao.hapus(id);
                aktualPertama = "berhasil";
                berhasilPertama = true;
                sudahDihapus = true;
            } catch (SQLException e) {
                aktualPertama = "ditolak: " + e.getMessage();
                berhasilPertama = false;
            }
            try {
                dao.hapus(id);
                aktualKedua = "berhasil (tidak seharusnya)";
                ditolakKedua = false;
            } catch (SQLException e) {
                aktualKedua = "ditolak: " + e.getMessage();
                ditolakKedua = true;
            }
            Object[] sisa = bacaBaris(id);
            catat(4, "Hapus ID uji, lalu hapus lagi",
                    "Pertama berhasil; kedua ditolak",
                    "Hapus pertama = " + aktualPertama + "; hapus kedua = " + aktualKedua,
                    "SELECT setelah hapus -> " + teks(sisa),
                    berhasilPertama && ditolakKedua && sisa == null);

        } catch (Exception e) {
            System.out.println("Pengujian berhenti karena kesalahan: " + e.getMessage());
            e.printStackTrace();
        } finally {
            // Bersihkan data uji jika pengujian berhenti sebelum kasus 4
            if (id > 0 && !sudahDihapus) {
                try { dao.hapus(id); } catch (SQLException ignored) { }
            }
        }

        System.out.println("============================================================");
        System.out.println("RINGKASAN: " + lulus + " dari " + total + " kasus LULUS");
    }
}