import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * LAPORAN STOK MENIPIS
 * Menampilkan produk yang stoknya < ambang_stok (dibaca dari tabel konfigurasi).
 *
 * Kasus uji (sesuai soal):
 *  1. Seed stok 5 dan 2; ambang 5  -> Hanya Pensil 2
 *  2. Ambang 0                     -> Tidak ada baris
 *  3. Ambang 10                    -> Buku 5 dan Pensil 2
 *  4. Variabel konfigurasi hilang  -> Pesan "Konfigurasi belum diisi"
 *
 * Butuh MySQL Connector/J (.jar) di classpath. Satu file ini sudah lengkap.
 */
public class LaporanStok {

    // ===== PENGATURAN KONEKSI (sesuaikan bila perlu) =====
    private static final String DB_NAME = "latihan_p4_243040019";
    private static final String URL = "jdbc:mysql://localhost:3306/" + DB_NAME
            + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    private static final String USER = "root";
    private static final String PASS = "";
    // =====================================================

    private static final String PESAN_KONFIG_KOSONG = "Konfigurasi belum diisi";

    // ---------------------------------------------------------------
    // LOGIKA UTAMA
    // ---------------------------------------------------------------

    /** Baca ambang dari konfigurasi. Return null jika hilang/kosong/bukan angka. */
    static Integer ambilAmbang(Connection c) throws SQLException {
        String sql = "SELECT nilai FROM konfigurasi WHERE kunci = 'ambang_stok'";
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            if (!rs.next()) {
                return null; // variabel hilang
            }
            String nilai = rs.getString("nilai");
            if (nilai == null || nilai.trim().isEmpty()) {
                return null;
            }
            try {
                return Integer.parseInt(nilai.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** Hasil laporan: daftar baris "Nama Stok", atau satu pesan bila konfigurasi kosong. */
    static List<String> laporanStokMenipis(Connection c) throws SQLException {
        List<String> hasil = new ArrayList<>();

        Integer ambang = ambilAmbang(c);
        if (ambang == null) {
            hasil.add(PESAN_KONFIG_KOSONG);
            return hasil;
        }

        String sql = "SELECT nama, stok FROM produk WHERE stok < ? ORDER BY id";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, ambang);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    hasil.add(rs.getString("nama") + " " + rs.getInt("stok"));
                }
            }
        }
        return hasil;
    }

    // ---------------------------------------------------------------
    // HELPER DATABASE
    // ---------------------------------------------------------------

    static void siapkanTabelDanSeed(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS produk ("
                    + "id INT PRIMARY KEY, "
                    + "nama VARCHAR(100) NOT NULL, "
                    + "stok INT NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS konfigurasi ("
                    + "kunci VARCHAR(50) PRIMARY KEY, "
                    + "nilai VARCHAR(100))");

            // Seed stok 5 dan 2 (data produk direset tiap program dijalankan)
            st.executeUpdate("DELETE FROM produk");
            st.executeUpdate("INSERT INTO produk (id, nama, stok) "
                    + "VALUES (1, 'Buku', 5), (2, 'Pensil', 2)");
        }
    }

    static void setAmbang(Connection c, String nilai) throws SQLException {
        String sql = "INSERT INTO konfigurasi (kunci, nilai) VALUES ('ambang_stok', ?) "
                + "ON DUPLICATE KEY UPDATE nilai = VALUES(nilai)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, nilai);
            ps.executeUpdate();
        }
    }

    static void hapusAmbang(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.executeUpdate("DELETE FROM konfigurasi WHERE kunci = 'ambang_stok'");
        }
    }

    // ---------------------------------------------------------------
    // PENGUJIAN
    // ---------------------------------------------------------------

    static void uji(String kasus, List<String> aktual, List<String> diharapkan) {
        boolean lulus = aktual.equals(diharapkan);
        System.out.println((lulus ? "[LULUS] " : "[GAGAL] ") + kasus);
        System.out.println("   Hasil      : " + tampil(aktual));
        System.out.println("   Diharapkan : " + tampil(diharapkan));
        System.out.println();
    }

    static String tampil(List<String> baris) {
        return baris.isEmpty() ? "(tidak ada baris)" : baris.toString();
    }

    // ---------------------------------------------------------------
    // MAIN
    // ---------------------------------------------------------------

    public static void main(String[] args) {
        // 1. Pastikan driver MySQL ada di classpath
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            System.err.println("DRIVER MYSQL TIDAK DITEMUKAN di classpath.");
            System.err.println("File mysql-connector-j-x.x.x.jar belum terbaca oleh Java.");
            System.err.println();
            System.err.println("Classpath saat ini:");
            System.err.println("  " + System.getProperty("java.class.path"));
            System.err.println();
            System.err.println("Jalankan dengan:");
            System.err.println("  javac LaporanStok.java");
            System.err.println("  java -cp \".;lib/mysql-connector-j-9.5.0.jar\" LaporanStok");
            System.err.println("(Linux/macOS: ganti ';' dengan ':')");
            return;
        }

        // 2. Koneksi dan jalankan 4 kasus uji
        try (Connection c = DriverManager.getConnection(URL, USER, PASS)) {
            System.out.println("Terhubung ke database: " + DB_NAME);
            System.out.println();

            // Kasus 1: seed stok 5 dan 2; ambang 5 -> hanya Pensil 2
            siapkanTabelDanSeed(c);
            setAmbang(c, "5");
            uji("Seed stok 5 dan 2; ambang 5",
                    laporanStokMenipis(c),
                    Arrays.asList("Pensil 2"));

            // Kasus 2: ambang 0 -> tidak ada baris
            setAmbang(c, "0");
            uji("Ambang 0",
                    laporanStokMenipis(c),
                    new ArrayList<String>());

            // Kasus 3: ambang 10 -> Buku 5 dan Pensil 2
            setAmbang(c, "10");
            uji("Ambang 10",
                    laporanStokMenipis(c),
                    Arrays.asList("Buku 5", "Pensil 2"));

            // Kasus 4: variabel konfigurasi hilang -> pesan
            hapusAmbang(c);
            uji("Variabel konfigurasi hilang",
                    laporanStokMenipis(c),
                    Arrays.asList(PESAN_KONFIG_KOSONG));

        } catch (SQLException e) {
            System.err.println("Gagal terhubung/menjalankan query: " + e.getMessage());
            System.err.println("Pastikan MySQL (XAMPP) menyala dan database '" + DB_NAME + "' sudah ada.");
        }
    }
}