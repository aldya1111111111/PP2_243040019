import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;

/*
 * TUGAS REFAKTOR DAO - VERSI SATU FILE
 * Simpan dengan nama: TugasDAO.java
 *
 * Kompilasi:
 *   javac -cp ".;mysql-connector-j-9.5.0.jar" TugasDAO.java
 *
 * Jalankan (satu perintah per tujuan):
 *   java -cp ".;mysql-connector-j-9.5.0.jar" TugasDAO uji      -> Bagian 2: perbandingan JDBC vs memori
 *   java -cp ".;mysql-connector-j-9.5.0.jar" TugasDAO jdbc     -> Bagian 1: GUI + DAO JDBC
 *   java -cp ".;mysql-connector-j-9.5.0.jar" TugasDAO memori   -> Bagian 1: GUI + DAO memori
 * Tanpa argumen (mis. tombol Run) = muncul kotak pilihan mode. (Linux/Mac: ganti ; dengan :)
 *
 * Sebelum dijalankan, isi USER dan PASSWORD MySQL di class KoneksiDatabase.
 */
public class TugasDAO {
    public static void main(String[] args) {
        String mode;
        if (args.length > 0) {
            mode = args[0].trim().toLowerCase();
        } else {
            // Dijalankan tanpa argumen (mis. tombol Run): tampilkan kotak pilihan
            String[] pilihan = {"GUI - JDBC (MySQL)", "GUI - Memori", "Uji perbandingan (teks)"};
            int p = JOptionPane.showOptionDialog(null, "Pilih yang ingin dijalankan:",
                    "Tugas DAO", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                    null, pilihan, pilihan[1]);
            if (p < 0) return;
            mode = (p == 0) ? "jdbc" : (p == 1) ? "memori" : "uji";
        }
        if (mode.equals("uji")) {
            UjiSkenario.main(new String[0]);
        } else {
            Aplikasi.main(new String[]{mode});
        }
    }
}

// ===================== Barang =====================

/** Model data barang. Immutable dan memvalidasi dirinya sendiri. */
final class Barang {
    private final String kode;
    private final String nama;
    private final int stok;

    public Barang(String kode, String nama, int stok) {
        if (kode == null || kode.trim().isEmpty()) {
            throw new IllegalArgumentException("Kode wajib diisi.");
        }
        if (kode.trim().length() > 20) {
            throw new IllegalArgumentException("Kode maksimal 20 karakter.");
        }
        if (nama == null || nama.trim().isEmpty()) {
            throw new IllegalArgumentException("Nama wajib diisi.");
        }
        if (nama.trim().length() > 100) {
            throw new IllegalArgumentException("Nama maksimal 100 karakter.");
        }
        if (stok < 0) {
            throw new IllegalArgumentException("Stok tidak boleh negatif.");
        }
        this.kode = kode.trim();
        this.nama = nama.trim();
        this.stok = stok;
    }

    public String getKode() { return kode; }
    public String getNama() { return nama; }
    public int getStok()    { return stok; }

    @Override
    public String toString() {
        return kode + " | " + nama + " | " + stok;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Barang)) return false;
        Barang b = (Barang) o;
        return stok == b.stok && kode.equals(b.kode) && nama.equals(b.nama);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kode, nama, stok);
    }
}

// ===================== DaoException =====================
/** Kegagalan akses data. Tidak membocorkan detail SQL ke lapisan GUI. */
class DaoException extends Exception {
    public DaoException(String pesan) { super(pesan); }
    public DaoException(String pesan, Throwable sebab) { super(pesan, sebab); }
}

// ===================== DuplikatException =====================
/** Kode barang sudah ada. */
class DuplikatException extends DaoException {
    public DuplikatException(String kode) {
        super("Kode sudah ada: " + kode);
    }
}

// ===================== TidakDitemukanException =====================
/** Kode barang tidak ditemukan pada operasi ubah/hapus. */
class TidakDitemukanException extends DaoException {
    public TidakDitemukanException(String kode) {
        super("Kode tidak ditemukan: " + kode);
    }
}

// ===================== BarangDAO =====================

/**
 * Kontrak akses data barang. GUI hanya mengenal interface ini,
 * sehingga implementasi (JDBC / memori) dapat diganti tanpa mengubah GUI.
 */
interface BarangDAO {

    /** Simpan barang baru. Melempar DuplikatException jika kode sudah ada. */
    void simpan(Barang barang) throws DaoException;

    /** Ubah nama dan stok berdasarkan kode. Melempar TidakDitemukanException jika kode tidak ada. */
    void ubah(Barang barang) throws DaoException;

    /** Hapus berdasarkan kode. Melempar TidakDitemukanException jika kode tidak ada. */
    void hapus(String kode) throws DaoException;

    /** Cari satu barang berdasarkan kode. Optional kosong jika tidak ditemukan. */
    Optional<Barang> cariByKode(String kode) throws DaoException;

    /** Ambil semua barang, urut berdasarkan kode. */
    List<Barang> semua() throws DaoException;

    /** Cari barang yang kode atau namanya mengandung kata kunci (tidak peka huruf besar/kecil). */
    List<Barang> cari(String kataKunci) throws DaoException;
}

// ===================== KoneksiDatabase =====================

/** Pengelola koneksi. Satu-satunya tempat yang tahu URL, user, dan password. */
final class KoneksiDatabase {

    // EDIT nilai bawaan di bawah, atau isi environment variable
    // PP2_DB_URL, PP2_DB_USER, PP2_DB_PASSWORD.
    private static final String URL_BAWAAN  = "jdbc:mysql://localhost:3306/latihan_p4_243040019";
    private static final String USER_BAWAAN = "root";
    private static final String PASS_BAWAAN = "";

    private final String url;
    private final String user;
    private final String password;

    public KoneksiDatabase(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    public static KoneksiDatabase dariLingkungan() {
        return new KoneksiDatabase(
                env("PP2_DB_URL", URL_BAWAAN),
                env("PP2_DB_USER", USER_BAWAAN),
                env("PP2_DB_PASSWORD", PASS_BAWAAN));
    }

    private static String env(String nama, String bawaan) {
        String nilai = System.getenv(nama);
        return (nilai == null || nilai.trim().isEmpty()) ? bawaan : nilai;
    }

    public Connection buka() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }
}

// ===================== JdbcBarangDAO =====================

/** Implementasi BarangDAO memakai JDBC + MySQL. Semua SQL berada di kelas ini. */
class JdbcBarangDAO implements BarangDAO {

    private static final String PESAN_GAGAL = "Gagal mengakses basis data.";
    private static final String PILIH = "SELECT kode, nama, stok FROM barang";

    private final KoneksiDatabase koneksi;

    /** Constructor injection: pengelola koneksi diberikan dari luar. */
    public JdbcBarangDAO(KoneksiDatabase koneksi) {
        this.koneksi = Objects.requireNonNull(koneksi, "koneksi");
    }

    @Override
    public void simpan(Barang barang) throws DaoException {
        String cek = "SELECT 1 FROM barang WHERE kode = ?";
        String sql = "INSERT INTO barang (kode, nama, stok) VALUES (?, ?, ?)";
        try (Connection c = koneksi.buka()) {
            try (PreparedStatement p = c.prepareStatement(cek)) {
                p.setString(1, barang.getKode());
                try (ResultSet r = p.executeQuery()) {
                    if (r.next()) throw new DuplikatException(barang.getKode());
                }
            }
            try (PreparedStatement p = c.prepareStatement(sql)) {
                p.setString(1, barang.getKode());
                p.setString(2, barang.getNama());
                p.setInt(3, barang.getStok());
                if (p.executeUpdate() != 1) {
                    throw new DaoException("Penambahan bukan satu baris.");
                }
            }
        } catch (SQLIntegrityConstraintViolationException e) {
            // perlindungan tambahan jika dua permintaan menyimpan kode yang sama bersamaan
            throw new DuplikatException(barang.getKode());
        } catch (SQLException e) {
            throw new DaoException(PESAN_GAGAL, e);
        }
    }

    @Override
    public void ubah(Barang barang) throws DaoException {
        String sql = "UPDATE barang SET nama = ?, stok = ? WHERE kode = ?";
        try (Connection c = koneksi.buka();
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, barang.getNama());
            p.setInt(2, barang.getStok());
            p.setString(3, barang.getKode());
            int n = p.executeUpdate();
            if (n == 0) throw new TidakDitemukanException(barang.getKode());
            if (n > 1) throw new DaoException("Lebih dari satu baris terpengaruh; kode harus unik.");
        } catch (SQLException e) {
            throw new DaoException(PESAN_GAGAL, e);
        }
    }

    @Override
    public void hapus(String kode) throws DaoException {
        String sql = "DELETE FROM barang WHERE kode = ?";
        String kodeBersih = (kode == null) ? "" : kode.trim();
        try (Connection c = koneksi.buka();
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, kodeBersih);
            int n = p.executeUpdate();
            if (n == 0) throw new TidakDitemukanException(kodeBersih);
            if (n > 1) throw new DaoException("Lebih dari satu baris terhapus; kode harus unik.");
        } catch (SQLException e) {
            throw new DaoException(PESAN_GAGAL, e);
        }
    }

    @Override
    public Optional<Barang> cariByKode(String kode) throws DaoException {
        if (kode == null || kode.trim().isEmpty()) return Optional.empty();
        String sql = PILIH + " WHERE kode = ?";
        try (Connection c = koneksi.buka();
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, kode.trim());
            try (ResultSet r = p.executeQuery()) {
                if (r.next()) return Optional.of(petakan(r));
                return Optional.empty();
            }
        } catch (SQLException | IllegalArgumentException e) {
            throw new DaoException(PESAN_GAGAL, e);
        }
    }

    @Override
    public List<Barang> semua() throws DaoException {
        return ambilDaftar(PILIH + " ORDER BY kode");
    }

    @Override
    public List<Barang> cari(String kataKunci) throws DaoException {
        if (kataKunci == null || kataKunci.trim().isEmpty()) return semua();
        String aman = kataKunci.trim()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        String pola = "%" + aman + "%";
        return ambilDaftar(PILIH + " WHERE kode LIKE ? OR nama LIKE ? ORDER BY kode",
                pola, pola);
    }

    private List<Barang> ambilDaftar(String sql, String... parameter) throws DaoException {
        List<Barang> hasil = new ArrayList<>();
        try (Connection c = koneksi.buka();
             PreparedStatement p = c.prepareStatement(sql)) {
            for (int i = 0; i < parameter.length; i++) {
                p.setString(i + 1, parameter[i]);
            }
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) hasil.add(petakan(r));
            }
        } catch (SQLException | IllegalArgumentException e) {
            throw new DaoException(PESAN_GAGAL, e);
        }
        return hasil;
    }

    private static Barang petakan(ResultSet r) throws SQLException {
        return new Barang(r.getString("kode"), r.getString("nama"), r.getInt("stok"));
    }
}

// ===================== BarangMemoriDAO =====================

/**
 * Implementasi BarangDAO di memori (pengganti JDBC).
 * Kunci tidak peka huruf besar/kecil agar perilakunya sama dengan MySQL
 * (collation bawaan) sehingga hasil kedua implementasi dapat dibandingkan.
 */
class BarangMemoriDAO implements BarangDAO {

    private final Map<String, Barang> data = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    @Override
    public synchronized void simpan(Barang barang) throws DaoException {
        if (data.containsKey(barang.getKode())) {
            throw new DuplikatException(barang.getKode());
        }
        data.put(barang.getKode(), barang);
    }

    @Override
    public synchronized void ubah(Barang barang) throws DaoException {
        if (!data.containsKey(barang.getKode())) {
            throw new TidakDitemukanException(barang.getKode());
        }
        data.put(barang.getKode(), barang);
    }

    @Override
    public synchronized void hapus(String kode) throws DaoException {
        String kodeBersih = (kode == null) ? "" : kode.trim();
        if (data.remove(kodeBersih) == null) {
            throw new TidakDitemukanException(kodeBersih);
        }
    }

    @Override
    public synchronized Optional<Barang> cariByKode(String kode) {
        if (kode == null || kode.trim().isEmpty()) return Optional.empty();
        return Optional.ofNullable(data.get(kode.trim()));
    }

    @Override
    public synchronized List<Barang> semua() {
        return new ArrayList<>(data.values());
    }

    @Override
    public synchronized List<Barang> cari(String kataKunci) {
        if (kataKunci == null || kataKunci.trim().isEmpty()) return semua();
        String kata = kataKunci.trim().toLowerCase(Locale.ROOT);
        List<Barang> hasil = new ArrayList<>();
        for (Barang b : data.values()) {
            if (b.getKode().toLowerCase(Locale.ROOT).contains(kata)
                    || b.getNama().toLowerCase(Locale.ROOT).contains(kata)) {
                hasil.add(b);
            }
        }
        return hasil;
    }
}

// ===================== BarangFrame =====================

/**
 * Lapisan GUI. Hanya mengenal interface BarangDAO (constructor injection).
 * Tidak ada SQL dan tidak membuka koneksi di sini.
 * Kelas ini TIDAK berubah ketika DAO diganti dari JDBC ke memori.
 */
class BarangFrame extends JFrame {

    private final BarangDAO dao;
    private final ModelTabel model = new ModelTabel();
    private final JTable tabel = new JTable(model);

    private final JTextField tfKode = new JTextField(10);
    private final JTextField tfNama = new JTextField(20);
    private final JTextField tfStok = new JTextField(6);
    private final JTextField tfCari = new JTextField(14);
    private final JLabel lblStatus = new JLabel("Siap.");

    private final JButton btnSimpan   = new JButton("Simpan");
    private final JButton btnUbah     = new JButton("Ubah");
    private final JButton btnHapus    = new JButton("Hapus");
    private final JButton btnCariKode = new JButton("Cari Kode");
    private final JButton btnCari     = new JButton("Cari");
    private final JButton btnSemua    = new JButton("Muat Semua");

    public BarangFrame(BarangDAO dao) {
        super("Persediaan Barang - " + Objects.requireNonNull(dao, "dao").getClass().getSimpleName());
        this.dao = dao;
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        susunTampilan();
        pasangAksi();
        setSize(780, 470);
        setLocationRelativeTo(null);
        muatSemua("Siap.");
    }

    // ---------------------------------------------------------------- tampilan

    private void susunTampilan() {
        JPanel baris1 = new JPanel(new FlowLayout(FlowLayout.LEFT));
        baris1.add(new JLabel("Kode"));
        baris1.add(tfKode);
        baris1.add(new JLabel("Nama"));
        baris1.add(tfNama);
        baris1.add(new JLabel("Stok"));
        baris1.add(tfStok);

        JPanel baris2 = new JPanel(new FlowLayout(FlowLayout.LEFT));
        baris2.add(btnSimpan);
        baris2.add(btnUbah);
        baris2.add(btnHapus);
        baris2.add(btnCariKode);
        baris2.add(new JLabel("  Kata kunci"));
        baris2.add(tfCari);
        baris2.add(btnCari);
        baris2.add(btnSemua);

        JPanel atas = new JPanel(new GridLayout(2, 1));
        atas.add(baris1);
        atas.add(baris2);

        lblStatus.setBorder(new EmptyBorder(6, 10, 6, 10));
        tabel.setAutoCreateRowSorter(true);

        setLayout(new BorderLayout());
        add(atas, BorderLayout.NORTH);
        add(new JScrollPane(tabel), BorderLayout.CENTER);
        add(lblStatus, BorderLayout.SOUTH);
    }

    private void pasangAksi() {
        btnSimpan.addActionListener(e -> simpan());
        btnUbah.addActionListener(e -> ubah());
        btnHapus.addActionListener(e -> hapus());
        btnCariKode.addActionListener(e -> cariKode());
        btnCari.addActionListener(e -> cari());
        btnSemua.addActionListener(e -> muatSemua("Daftar dimuat."));

        tabel.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            int barisView = tabel.getSelectedRow();
            if (barisView < 0) return;
            int barisModel = tabel.convertRowIndexToModel(barisView);
            Barang b = model.get(barisModel);
            tfKode.setText(b.getKode());
            tfNama.setText(b.getNama());
            tfStok.setText(String.valueOf(b.getStok()));
        });
    }

    // ------------------------------------------------------------------ aksi
    // Setiap aksi hanya membaca masukan, memanggil dao, lalu menampilkan hasil.

    private void simpan() {
        Barang b = bacaForm();
        if (b == null) return;
        try {
            dao.simpan(b);
        } catch (DuplikatException e) {
            status("Gagal: kode " + b.getKode() + " sudah ada.");
            return;
        } catch (DaoException e) {
            status("Gagal menyimpan: " + e.getMessage());
            return;
        }
        muatSemua("Tersimpan: " + b.getKode() + ".");
    }

    private void ubah() {
        Barang b = bacaForm();
        if (b == null) return;
        try {
            dao.ubah(b);
        } catch (TidakDitemukanException e) {
            status("Tidak ada perubahan: kode " + b.getKode() + " tidak ditemukan.");
            return;
        } catch (DaoException e) {
            status("Gagal mengubah: " + e.getMessage());
            return;
        }
        muatSemua("Diubah: " + b.getKode() + ".");
    }

    private void hapus() {
        String kode = tfKode.getText().trim();
        if (kode.isEmpty()) {
            status("Isi kode barang yang akan dihapus.");
            return;
        }
        int pilihan = JOptionPane.showConfirmDialog(this,
                "Hapus barang dengan kode " + kode + "?", "Konfirmasi",
                JOptionPane.YES_NO_OPTION);
        if (pilihan != JOptionPane.YES_OPTION) return;
        try {
            dao.hapus(kode);
        } catch (TidakDitemukanException e) {
            status("Tidak ada yang dihapus: kode " + kode + " tidak ditemukan.");
            return;
        } catch (DaoException e) {
            status("Gagal menghapus: " + e.getMessage());
            return;
        }
        kosongkanForm();
        muatSemua("Dihapus: " + kode + ".");
    }

    private void cariKode() {
        String kode = tfKode.getText().trim();
        if (kode.isEmpty()) {
            status("Isi kode yang dicari.");
            return;
        }
        try {
            Optional<Barang> hasil = dao.cariByKode(kode);
            if (hasil.isPresent()) {
                List<Barang> satu = new ArrayList<>();
                satu.add(hasil.get());
                model.ganti(satu);
                status("Ditemukan: " + kode + ".");
            } else {
                model.ganti(new ArrayList<>());
                status("Kode " + kode + " tidak ditemukan.");
            }
        } catch (DaoException e) {
            status("Gagal mencari: " + e.getMessage());
        }
    }

    private void cari() {
        try {
            List<Barang> hasil = dao.cari(tfCari.getText());
            model.ganti(hasil);
            status("Hasil pencarian: " + hasil.size() + " barang.");
        } catch (DaoException e) {
            status("Gagal mencari: " + e.getMessage());
        }
    }

    /** Muat ulang daftar. Kegagalan muat ulang dibedakan dari kegagalan penyimpanan. */
    private void muatSemua(String pesan) {
        try {
            model.ganti(dao.semua());
            status(pesan);
        } catch (DaoException e) {
            status(pesan + " (daftar gagal dimuat ulang: " + e.getMessage() + ")");
        }
    }

    // ----------------------------------------------------------------- bantu

    private Barang bacaForm() {
        int stok;
        try {
            stok = Integer.parseInt(tfStok.getText().trim());
        } catch (NumberFormatException e) {
            status("Stok harus berupa bilangan bulat.");
            return null;
        }
        try {
            return new Barang(tfKode.getText(), tfNama.getText(), stok);
        } catch (IllegalArgumentException e) {
            status(e.getMessage());
            return null;
        }
    }

    private void kosongkanForm() {
        tfKode.setText("");
        tfNama.setText("");
        tfStok.setText("");
    }

    private void status(String pesan) {
        lblStatus.setText(pesan);
    }

    // ----------------------------------------------------------- model tabel

    private static class ModelTabel extends AbstractTableModel {
        private static final String[] KOLOM = {"Kode", "Nama", "Stok"};
        private List<Barang> data = new ArrayList<>();

        void ganti(List<Barang> baru) {
            data = new ArrayList<>(baru);
            fireTableDataChanged();
        }

        Barang get(int baris) { return data.get(baris); }

        @Override public int getRowCount()    { return data.size(); }
        @Override public int getColumnCount() { return KOLOM.length; }
        @Override public String getColumnName(int k) { return KOLOM[k]; }

        @Override
        public Class<?> getColumnClass(int k) {
            return (k == 2) ? Integer.class : String.class;
        }

        @Override
        public Object getValueAt(int baris, int kolom) {
            Barang b = data.get(baris);
            switch (kolom) {
                case 0:  return b.getKode();
                case 1:  return b.getNama();
                default: return b.getStok();
            }
        }
    }
}

// ===================== Aplikasi =====================

/**
 * Titik masuk aplikasi. Satu-satunya tempat yang memilih implementasi DAO.
 *   java Aplikasi          -> JDBC (bawaan)
 *   java Aplikasi jdbc     -> JDBC
 *   java Aplikasi memori   -> DAO di memori
 */
class Aplikasi {

    static BarangDAO buatDao(String mode) {
        switch (mode) {
            case "jdbc":
                return new JdbcBarangDAO(KoneksiDatabase.dariLingkungan());
            case "memori":
                return new BarangMemoriDAO();
            default:
                return null;
        }
    }

    public static void main(String[] args) {
        String mode = (args.length > 0) ? args[0].trim().toLowerCase() : "jdbc";
        BarangDAO dao = buatDao(mode);
        if (dao == null) {
            System.out.println("Mode tidak dikenal: " + mode);
            System.out.println("Pakai: java Aplikasi [jdbc|memori]");
            return;
        }
        SwingUtilities.invokeLater(() -> new BarangFrame(dao).setVisible(true));
    }
}

// ===================== UjiSkenario =====================

/**
 * Bagian 2: menjalankan skenario YANG SAMA pada DAO JDBC dan DAO memori,
 * lalu membandingkan hasilnya langkah demi langkah.
 * Langkah-langkah memanggil metode DAO yang sama dengan yang dipanggil
 * aksi GUI, tanpa mengubah kode GUI.
 */
class UjiSkenario {

    private static final String K1 = "UJI-001";
    private static final String K2 = "UJI-002";
    private static final String TIDAK_ADA = "UJI-TIDAK-ADA";

    @FunctionalInterface
    private interface Aksi {
        String jalankan() throws Exception;
    }

    /** Ubah hasil/exception menjadi kode hasil yang bisa dibandingkan. */
    private static String aksi(Aksi a) {
        try {
            return a.jalankan();
        } catch (DuplikatException e) {
            return "DUPLIKAT";
        } catch (TidakDitemukanException e) {
            return "TIDAK_DITEMUKAN";
        } catch (DaoException e) {
            return "ERROR_AKSES_DATA";
        } catch (IllegalArgumentException e) {
            return "DATA_TIDAK_VALID";
        } catch (Exception e) {
            return "ERROR_LAIN: " + e.getClass().getSimpleName();
        }
    }

    private static String tampil(Optional<Barang> o) {
        return o.isPresent() ? "DITEMUKAN " + o.get() : "TIDAK_DITEMUKAN";
    }

    /** Ringkas daftar: hanya kode berawalan UJI- (agar data lain di DB tidak mengganggu). */
    private static String kodeUji(List<Barang> daftar) {
        List<String> kode = new ArrayList<>();
        for (Barang b : daftar) {
            if (b.getKode().toUpperCase(Locale.ROOT).startsWith("UJI-")) kode.add(b.getKode());
        }
        Collections.sort(kode);
        return "KODE=" + kode;
    }

    private static void bersihkan(BarangDAO dao) {
        try { dao.hapus(K1); } catch (Exception ignored) { }
        try { dao.hapus(K2); } catch (Exception ignored) { }
    }

    static Map<String, String> jalankan(BarangDAO dao) {
        Map<String, String> h = new LinkedHashMap<>();
        bersihkan(dao);

        h.put("01 Simpan UJI-001 (stok 10)", aksi(() -> {
            dao.simpan(new Barang(K1, "Pensil Uji", 10)); return "OK"; }));
        h.put("02 Simpan UJI-002 (stok 5)", aksi(() -> {
            dao.simpan(new Barang(K2, "Buku Uji", 5)); return "OK"; }));
        h.put("03 Cari kode UJI-001", aksi(() -> tampil(dao.cariByKode(K1))));
        h.put("04 Ubah UJI-001 menjadi stok 20", aksi(() -> {
            dao.ubah(new Barang(K1, "Pensil Uji", 20)); return "OK"; }));
        h.put("05 Cari kode UJI-001 setelah ubah", aksi(() -> tampil(dao.cariByKode(K1))));
        h.put("06 Cari kata 'uji' (kode UJI-* saja)", aksi(() -> kodeUji(dao.cari("uji"))));
        h.put("07 Daftar semua (kode UJI-* saja)", aksi(() -> kodeUji(dao.semua())));
        h.put("08 Cari kode yang tidak ada", aksi(() -> tampil(dao.cariByKode(TIDAK_ADA))));
        h.put("09 Ubah kode yang tidak ada", aksi(() -> {
            dao.ubah(new Barang(TIDAK_ADA, "X", 1)); return "OK"; }));
        h.put("10 Hapus kode yang tidak ada", aksi(() -> {
            dao.hapus(TIDAK_ADA); return "OK"; }));
        h.put("11 Simpan duplikat UJI-001", aksi(() -> {
            dao.simpan(new Barang(K1, "Duplikat", 1)); return "OK"; }));
        h.put("12 Simpan data tidak valid (stok -1)", aksi(() -> {
            dao.simpan(new Barang("UJI-003", "Salah", -1)); return "OK"; }));
        h.put("13 Hapus UJI-001", aksi(() -> { dao.hapus(K1); return "OK"; }));
        h.put("14 Hapus UJI-002", aksi(() -> { dao.hapus(K2); return "OK"; }));
        h.put("15 Cari UJI-001 setelah dihapus", aksi(() -> tampil(dao.cariByKode(K1))));
        h.put("16 Hapus UJI-001 sekali lagi", aksi(() -> { dao.hapus(K1); return "OK"; }));

        bersihkan(dao);
        return h;
    }

    /** Uji kesalahan koneksi: DAO JDBC dengan konfigurasi yang sengaja salah. */
    private static String ujiKoneksiJdbc() {
        BarangDAO rusak = new JdbcBarangDAO(new KoneksiDatabase(
                "jdbc:mysql://localhost:1/tidak_ada", "tidak_ada", "salah"));
        try {
            rusak.semua();
            return "TIDAK_ADA_ERROR (tidak sesuai harapan)";
        } catch (DaoException e) {
            return "ERROR_AKSES_DATA | pesan ke GUI: " + e.getMessage();
        }
    }

    public static void main(String[] args) {
        Map<String, String> jdbc = jalankan(new JdbcBarangDAO(KoneksiDatabase.dariLingkungan()));
        Map<String, String> memori = jalankan(new BarangMemoriDAO());

        System.out.println("================ PERBANDINGAN DAO JDBC vs MEMORI ================");
        int sama = 0;
        for (String langkah : jdbc.keySet()) {
            String a = jdbc.get(langkah);
            String b = memori.get(langkah);
            boolean identik = a.equals(b);
            if (identik) sama++;
            System.out.println("[" + langkah + "]");
            System.out.println("   JDBC   : " + a);
            System.out.println("   Memori : " + b);
            System.out.println("   Status : " + (identik ? "SAMA" : "BEDA"));
        }
        System.out.println("-----------------------------------------------------------------");
        System.out.println("RINGKASAN: " + sama + " dari " + jdbc.size() + " langkah hasilnya identik");
        System.out.println();
        System.out.println("UJI KESALAHAN KONEKSI");
        System.out.println("   JDBC   : " + ujiKoneksiJdbc());
        System.out.println("   Memori : TIDAK_BERLAKU (tidak memakai koneksi)");
    }
}