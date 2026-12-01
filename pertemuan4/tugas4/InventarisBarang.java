import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Aplikasi Inventaris Barang (Swing + JDBC).
 *
 * VERSI 2.0 (Tugas 4): penyimpanan utama = basis data MySQL/MariaDB lewat JDBC.
 * VERSI 1.0 (Tugas 3): penyimpanan di memori (disimpan terpisah: git tag v1.0).
 *
 * Persiapan   : 1) jalankan schema.sql pada database
 *               2) salin db.properties.example -> db.properties, lalu isi
 *               3) taruh mysql-connector-j-x.x.x.jar di folder ini
 * Kompilasi   : javac InventarisBarang.java
 * Jalankan    : java -cp ".;mysql-connector-j-9.5.0.jar" InventarisBarang      (Linux/macOS: ganti ; dengan :)
 * Uji skenario: java -cp ".;mysql-connector-j-9.5.0.jar" InventarisBarang --uji (bukti Bagian 2, tanpa GUI)
 *
 * Konfigurasi koneksi dibaca dari db.properties (atau variabel lingkungan
 * DB_URL, DB_USER, DB_PASSWORD). Tidak ada kata sandi di dalam kode ini.
 */
public class InventarisBarang extends JFrame {

    // =====================================================================
    // 1. MODEL DATA DAN VALIDASI (dilanjutkan dari Tugas 3)
    // =====================================================================

    static class Barang {
        // Batas ini harus sama dengan definisi kolom di schema.sql
        static final int MAKS_KODE = 20;
        static final int MAKS_NAMA = 100;
        static final int MAKS_KATEGORI = 50;
        static final double MAKS_HARGA = 9_999_999_999_999.99; // DECIMAL(15,2)

        private static final Pattern ANGKA = Pattern.compile("-?\\d+(\\.\\d+)?");

        private final String kode;
        private final String nama;
        private final String kategori;
        private final int jumlah;
        private final double harga;

        Barang(String kode, String nama, String kategori, int jumlah, double harga) {
            this.kode = wajib(kode, "Kode", MAKS_KODE);
            this.nama = wajib(nama, "Nama", MAKS_NAMA);
            this.kategori = wajib(kategori, "Kategori", MAKS_KATEGORI);
            if (jumlah < 0) {
                throw new IllegalArgumentException("Jumlah tidak boleh negatif.");
            }
            if (Double.isNaN(harga) || Double.isInfinite(harga)) {
                throw new IllegalArgumentException("Harga bukan angka yang valid.");
            }
            if (harga < 0) {
                throw new IllegalArgumentException("Harga tidak boleh negatif.");
            }
            if (harga > MAKS_HARGA) {
                throw new IllegalArgumentException("Harga terlalu besar (maksimal 9.999.999.999.999,99).");
            }
            this.jumlah = jumlah;
            this.harga = harga;
        }

        /** Membuat Barang dari teks form; melempar IllegalArgumentException bila tidak valid. */
        static Barang dariTeks(String kode, String nama, String kategori,
                               String jumlahTeks, String hargaTeks) {
            return new Barang(kode, nama, kategori, bacaJumlah(jumlahTeks), bacaHarga(hargaTeks));
        }

        static int bacaJumlah(String teks) {
            try {
                return Integer.parseInt(teks == null ? "" : teks.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Jumlah harus berupa bilangan bulat (contoh: 10).");
            }
        }

        static double bacaHarga(String teks) {
            String t = teks == null ? "" : teks.trim();
            if (!ANGKA.matcher(t).matches()) {   // menolak huruf, NaN, Infinity, 1e3, 1f, dsb.
                throw new IllegalArgumentException("Harga harus berupa angka (contoh: 15000 atau 15000.50).");
            }
            BigDecimal bd = new BigDecimal(t);
            if (bd.stripTrailingZeros().scale() > 2) {
                throw new IllegalArgumentException("Harga maksimal 2 angka di belakang titik desimal.");
            }
            double h = bd.doubleValue();
            if (Double.isInfinite(h)) {
                throw new IllegalArgumentException("Harga terlalu besar.");
            }
            return h;
        }

        private static String wajib(String teks, String label, int maks) {
            if (teks == null || teks.trim().isEmpty()) {
                throw new IllegalArgumentException(label + " tidak boleh kosong.");
            }
            String t = teks.trim();
            if (t.length() > maks) {
                throw new IllegalArgumentException(label + " maksimal " + maks + " karakter.");
            }
            return t;
        }

        String getKode() { return kode; }
        String getNama() { return nama; }
        String getKategori() { return kategori; }
        int getJumlah() { return jumlah; }
        double getHarga() { return harga; }

        /** Nilai persediaan = jumlah x harga. */
        double getNilaiPersediaan() { return jumlah * harga; }
    }

    // =====================================================================
    // 2. KONFIGURASI KONEKSI DAN AKSES DATA (JDBC)
    // =====================================================================

    /** Galat akses basis data dengan pesan yang siap ditampilkan ke pengguna. */
    static class DbException extends Exception {
        /** true bila basis data tidak dapat dijangkau (data di layar tidak dapat diverifikasi). */
        final boolean tidakTerhubung;

        DbException(String pesan, boolean tidakTerhubung) {
            super(pesan);
            this.tidakTerhubung = tidakTerhubung;
        }

        DbException(String pesan, Throwable sebab, boolean tidakTerhubung) {
            super(pesan, sebab);
            this.tidakTerhubung = tidakTerhubung;
        }
    }

    /** Membaca konfigurasi koneksi dari file db.properties dan/atau variabel lingkungan. */
    static class Konfigurasi {
        static Properties muat() throws DbException {
            Properties p = new Properties();
            File f = new File(System.getProperty("db.config", "db.properties"));
            if (f.isFile()) {
                try (InputStream in = new FileInputStream(f)) {
                    p.load(in);
                } catch (IOException e) {
                    throw new DbException("Gagal membaca file konfigurasi '" + f.getAbsolutePath()
                            + "': " + e.getMessage(), e, true);
                }
            }
            timpaDariLingkungan(p, "DB_URL", "db.url");
            timpaDariLingkungan(p, "DB_USER", "db.user");
            timpaDariLingkungan(p, "DB_PASSWORD", "db.password");
            periksa(p);
            return p;
        }

        static void periksa(Properties p) throws DbException {
            if (kosong(p.getProperty("db.url")) || kosong(p.getProperty("db.user"))) {
                throw new DbException("Konfigurasi koneksi belum diisi.\n"
                        + "Salin 'db.properties.example' menjadi 'db.properties' (di folder program) lalu isi "
                        + "db.url, db.user, dan db.password,\n"
                        + "atau set variabel lingkungan DB_URL, DB_USER, DB_PASSWORD.", true);
            }
        }

        private static void timpaDariLingkungan(Properties p, String env, String kunci) {
            String v = System.getenv(env);
            if (v != null) {
                p.setProperty(kunci, v);
            }
        }

        private static boolean kosong(String s) {
            return s == null || s.trim().isEmpty();
        }
    }

    /**
     * Seluruh akses ke tabel barang. Setiap perintah memakai PreparedStatement,
     * dan Connection/PreparedStatement/ResultSet ditutup dengan try-with-resources.
     */
    static class BarangDao {
        /** Konfigurasi tetap (dipakai pengujian); null = baca dari berkas/lingkungan tiap operasi. */
        private final Properties tetap;

        BarangDao(Properties tetap) {
            this.tetap = tetap;
        }

        Connection buka() throws DbException {
            Properties p = tetap != null ? tetap : Konfigurasi.muat();
            Konfigurasi.periksa(p);
            try {
                return DriverManager.getConnection(p.getProperty("db.url").trim(),
                        p.getProperty("db.user").trim(), p.getProperty("db.password", ""));
            } catch (SQLException e) {
                throw new DbException("Tidak dapat terhubung ke database.\n"
                        + "Periksa: MySQL menyala, isi db.properties benar, dan driver "
                        + "mysql-connector-j-*.jar ada di classpath.\n\nDetail: " + e.getMessage(), e, true);
            }
        }

        /** Memuat semua barang (kata kosong) atau mencari berdasarkan kode/nama. */
        List<Barang> cari(String kata) throws DbException {
            String k = kata == null ? "" : kata.trim();
            boolean pakaiFilter = !k.isEmpty();
            String sql = "SELECT kode, nama, kategori, jumlah, harga FROM barang";
            if (pakaiFilter) {
                sql += " WHERE kode LIKE ? ESCAPE '!' OR nama LIKE ? ESCAPE '!'";
            }
            sql += " ORDER BY kode";

            try (Connection c = buka(); PreparedStatement ps = c.prepareStatement(sql)) {
                if (pakaiFilter) {
                    String pola = "%" + escapeLike(k) + "%";
                    ps.setString(1, pola);
                    ps.setString(2, pola);
                }
                try (ResultSet rs = ps.executeQuery()) {
                    List<Barang> hasil = new ArrayList<>();
                    while (rs.next()) {
                        hasil.add(new Barang(rs.getString("kode"), rs.getString("nama"),
                                rs.getString("kategori"), rs.getInt("jumlah"),
                                rs.getBigDecimal("harga").doubleValue()));
                    }
                    return hasil;
                }
            } catch (SQLException e) {
                throw terjemah(e, "memuat data", "");
            } catch (IllegalArgumentException e) {
                throw new DbException("Ada data di database yang tidak valid: " + e.getMessage(), e, false);
            }
        }

        void tambah(Barang b) throws DbException {
            String sql = "INSERT INTO barang (kode, nama, kategori, jumlah, harga) VALUES (?, ?, ?, ?, ?)";
            try (Connection c = buka(); PreparedStatement ps = c.prepareStatement(sql)) {
                isiParameter(ps, b);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw terjemah(e, "menambah barang", b.getKode());
            }
        }

        /** Mengubah barang berkode kodeLama menjadi data baru (kode boleh ikut berubah). */
        void ubah(String kodeLama, Barang b) throws DbException {
            String sql = "UPDATE barang SET kode = ?, nama = ?, kategori = ?, jumlah = ?, harga = ? "
                    + "WHERE kode = ?";
            try (Connection c = buka(); PreparedStatement ps = c.prepareStatement(sql)) {
                isiParameter(ps, b);
                ps.setString(6, kodeLama);
                if (ps.executeUpdate() != 1) {
                    throw new DbException("Barang '" + kodeLama
                            + "' tidak ditemukan di database (mungkin sudah dihapus).", false);
                }
            } catch (SQLException e) {
                throw terjemah(e, "mengubah barang", b.getKode());
            }
        }

        void hapus(String kode) throws DbException {
            String sql = "DELETE FROM barang WHERE kode = ?";
            try (Connection c = buka(); PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, kode);
                if (ps.executeUpdate() != 1) {
                    throw new DbException("Barang '" + kode
                            + "' tidak ditemukan di database (mungkin sudah dihapus).", false);
                }
            } catch (SQLException e) {
                throw terjemah(e, "menghapus barang", kode);
            }
        }

        private static void isiParameter(PreparedStatement ps, Barang b) throws SQLException {
            ps.setString(1, b.getKode());
            ps.setString(2, b.getNama());
            ps.setString(3, b.getKategori());
            ps.setInt(4, b.getJumlah());
            ps.setBigDecimal(5, BigDecimal.valueOf(b.getHarga()).setScale(2, RoundingMode.HALF_UP));
        }

        /** Agar '%' dan '_' yang diketik pengguna dicari apa adanya, bukan sebagai wildcard. */
        private static String escapeLike(String s) {
            return s.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        }

        private static DbException terjemah(SQLException e, String aksi, String kode) {
            int no = e.getErrorCode();
            String state = e.getSQLState() == null ? "" : e.getSQLState();
            if (no == 1062) {
                return new DbException("Kode '" + kode + "' sudah dipakai barang lain.", e, false);
            }
            if (no == 3819 || no == 4025) {
                return new DbException("Data melanggar batasan tabel (jumlah/harga tidak boleh negatif, "
                        + "teks tidak boleh kosong).", e, false);
            }
            if (no == 1146) {
                return new DbException("Tabel 'barang' belum ada di database.\n"
                        + "Jalankan schema.sql terlebih dahulu.", e, true);
            }
            if (no == 1406 || no == 1264) {
                return new DbException("Data terlalu panjang atau di luar jangkauan kolom.", e, false);
            }
            if (state.startsWith("08")) {
                return new DbException("Koneksi ke database terputus saat " + aksi + ".\n"
                        + e.getMessage(), e, true);
            }
            return new DbException("Gagal " + aksi + ": " + e.getMessage(), e, false);
        }
    }

    // =====================================================================
    // 3. TABLEMODEL (menampung hasil terakhir yang dimuat dari database)
    // =====================================================================

    static class BarangTableModel extends AbstractTableModel {
        private static final String[] KOLOM =
                {"Kode", "Nama", "Kategori", "Jumlah", "Harga", "Nilai Persediaan"};

        private List<Barang> data = new ArrayList<>();

        @Override public int getRowCount() { return data.size(); }
        @Override public int getColumnCount() { return KOLOM.length; }
        @Override public String getColumnName(int c) { return KOLOM[c]; }

        @Override
        public Class<?> getColumnClass(int c) {
            switch (c) {
                case 3:  return Integer.class;
                case 4:
                case 5:  return Double.class;
                default: return String.class;
            }
        }

        @Override
        public Object getValueAt(int r, int c) {
            Barang b = data.get(r);
            switch (c) {
                case 0:  return b.getKode();
                case 1:  return b.getNama();
                case 2:  return b.getKategori();
                case 3:  return b.getJumlah();
                case 4:  return b.getHarga();
                default: return b.getNilaiPersediaan();
            }
        }

        @Override public boolean isCellEditable(int r, int c) { return false; }

        /** Mengganti isi tabel dengan hasil dari database (refresh). */
        void setData(List<Barang> baru) {
            data = new ArrayList<>(baru);
            fireTableDataChanged();
        }

        void kosongkan() {
            setData(new ArrayList<Barang>());
        }

        Barang ambil(int indeks) {
            if (indeks < 0 || indeks >= data.size()) {
                throw new IllegalArgumentException("Tidak ada baris yang dipilih.");
            }
            return data.get(indeks);
        }

        double totalNilai() {
            double total = 0;
            for (Barang b : data) {
                total += b.getNilaiPersediaan();
            }
            return total;
        }

        long totalUnit() {
            long total = 0;
            for (Barang b : data) {
                total += b.getJumlah();
            }
            return total;
        }
    }

    // =====================================================================
    // 4. FORM DAN INTERAKSI TABEL
    // =====================================================================

    private static final String[] KATEGORI = {"Elektronik", "ATK", "Perabot"};

    private final BarangDao dao = new BarangDao(null);
    private final BarangTableModel model = new BarangTableModel();
    private final JTable table = new JTable(model);

    private final JTextField tfKode = new JTextField(14);
    private final JTextField tfNama = new JTextField(14);
    private final JComboBox<String> cbKategori = new JComboBox<>(KATEGORI);
    private final JTextField tfJumlah = new JTextField(14);
    private final JTextField tfHarga = new JTextField(14);
    private final JTextField tfCari = new JTextField(22);
    private final JLabel lblNilai = new JLabel("-");
    private final JLabel lblTotal = new JLabel();
    private final JLabel lblStatus = new JLabel(" ");

    static String rp(double nilai) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID"));
        f.setMinimumFractionDigits(0);
        f.setMaximumFractionDigits(2);
        return "Rp " + f.format(nilai);
    }

    static class RupiahRenderer extends DefaultTableCellRenderer {
        RupiahRenderer() { setHorizontalAlignment(RIGHT); }

        @Override
        protected void setValue(Object v) {
            setText(v instanceof Number ? rp(((Number) v).doubleValue()) : "");
        }
    }

    public InventarisBarang() {
        super("Inventaris Barang v2.0 (JDBC)");
        cbKategori.setEditable(true);

        table.setAutoCreateRowSorter(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setDefaultRenderer(Double.class, new RupiahRenderer());
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                isiFormDariBaris();
            }
        });
        model.addTableModelListener(e -> perbaruiTotal());

        DocumentListener pantau = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { perbaruiPratinjau(); }
            public void removeUpdate(DocumentEvent e) { perbaruiPratinjau(); }
            public void changedUpdate(DocumentEvent e) { perbaruiPratinjau(); }
        };
        tfJumlah.getDocument().addDocumentListener(pantau);
        tfHarga.getDocument().addDocumentListener(pantau);

        setLayout(new BorderLayout(6, 6));
        JPanel atas = new JPanel(new BorderLayout());
        atas.add(buatForm(), BorderLayout.NORTH);
        atas.add(buatPencarian(), BorderLayout.SOUTH);
        add(atas, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel bawah = new JPanel(new GridLayout(2, 1));
        bawah.setBorder(BorderFactory.createEmptyBorder(2, 8, 6, 8));
        bawah.add(lblTotal);
        bawah.add(lblStatus);
        add(bawah, BorderLayout.SOUTH);

        perbaruiTotal();
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(940, 640);
        setLocationRelativeTo(null);
    }

    private JPanel buatForm() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createTitledBorder("Form Barang"));

        tambahBaris(p, 0, "Kode", tfKode, "Kategori", cbKategori);
        tambahBaris(p, 1, "Nama", tfNama, "Jumlah", tfJumlah);
        tambahBaris(p, 2, "Harga (Rp)", tfHarga, "Nilai persediaan", lblNilai);

        JButton btnTambah = new JButton("Tambah");
        JButton btnUbah = new JButton("Ubah");
        JButton btnHapus = new JButton("Hapus");
        JButton btnBersih = new JButton("Bersihkan");
        btnTambah.addActionListener(e -> aksiTambah());
        btnUbah.addActionListener(e -> aksiUbah());
        btnHapus.addActionListener(e -> aksiHapus());
        btnBersih.addActionListener(e -> bersihkan());

        JPanel tombol = new JPanel(new FlowLayout(FlowLayout.LEFT));
        tombol.add(btnTambah);
        tombol.add(btnUbah);
        tombol.add(btnHapus);
        tombol.add(btnBersih);

        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.gridy = 3;
        g.gridwidth = 4;
        g.anchor = GridBagConstraints.WEST;
        p.add(tombol, g);
        return p;
    }

    private JPanel buatPencarian() {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT));
        p.setBorder(BorderFactory.createTitledBorder("Pencarian (kode atau nama)"));
        JButton btnCari = new JButton("Cari");
        JButton btnSemua = new JButton("Tampilkan Semua");
        btnCari.addActionListener(e -> aksiCari());
        tfCari.addActionListener(e -> aksiCari());
        btnSemua.addActionListener(e -> aksiSemua());
        p.add(new JLabel("Kata kunci"));
        p.add(tfCari);
        p.add(btnCari);
        p.add(btnSemua);
        return p;
    }

    private void tambahBaris(JPanel p, int baris, String l1, JComponent c1, String l2, JComponent c2) {
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 6, 4, 6);
        g.anchor = GridBagConstraints.WEST;
        g.gridy = baris;

        g.gridx = 0; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        p.add(new JLabel(l1), g);
        g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
        p.add(c1, g);
        g.gridx = 2; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        p.add(new JLabel(l2), g);
        g.gridx = 3; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
        p.add(c2, g);
    }

    private String teksKategori() {
        Object o = cbKategori.getEditor().getItem();
        return o == null ? "" : o.toString();
    }

    private Barang bacaForm() {
        return Barang.dariTeks(tfKode.getText(), tfNama.getText(), teksKategori(),
                tfJumlah.getText(), tfHarga.getText());
    }

    /** Indeks baris pada model (setelah sorting) atau -1 jika tidak ada yang dipilih. */
    private int indeksModelTerpilih() {
        int v = table.getSelectedRow();
        return v < 0 ? -1 : table.convertRowIndexToModel(v);
    }

    // ---------- Aksi CRUD ----------
    // Pola: validasi form -> operasi database -> HANYA jika berhasil: tampilkan pesan
    // berhasil dan muat ulang tabel dari database. Jika gagal: tidak ada pesan berhasil,
    // form tetap terisi, dan tabel tidak pernah memuat data yang belum tersimpan.

    private void aksiTambah() {
        Barang b;
        try {
            b = bacaForm();
        } catch (IllegalArgumentException ex) {
            peringatan(ex.getMessage());
            return;
        }
        try {
            dao.tambah(b);
        } catch (DbException ex) {
            gagal("Tambah barang", ex);
            return;
        }
        berhasil("Barang " + b.getKode() + " ditambahkan.");
    }

    private void aksiUbah() {
        int idx = indeksModelTerpilih();
        if (idx < 0) {
            peringatan("Pilih baris yang akan diubah terlebih dahulu.");
            return;
        }
        Barang asli = model.ambil(idx);
        Barang baru;
        try {
            baru = bacaForm();
        } catch (IllegalArgumentException ex) {
            peringatan(ex.getMessage());
            return;
        }
        try {
            dao.ubah(asli.getKode(), baru);
        } catch (DbException ex) {
            gagal("Ubah barang", ex);
            return;
        }
        berhasil("Barang " + baru.getKode() + " diubah.");
    }

    private void aksiHapus() {
        int idx = indeksModelTerpilih();
        if (idx < 0) {
            peringatan("Pilih baris yang akan dihapus terlebih dahulu.");
            return;
        }
        Barang b = model.ambil(idx);
        int jawab = JOptionPane.showConfirmDialog(this,
                "Hapus barang " + b.getKode() + " - " + b.getNama() + "?",
                "Konfirmasi Hapus", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (jawab != JOptionPane.YES_OPTION) {
            return;
        }
        try {
            dao.hapus(b.getKode());
        } catch (DbException ex) {
            gagal("Hapus barang", ex);
            return;
        }
        berhasil("Barang " + b.getKode() + " dihapus.");
    }

    private void aksiCari() {
        String kata = tfCari.getText().trim();
        if (kata.isEmpty()) {
            aksiSemua();
            return;
        }
        try {
            List<Barang> hasil = dao.cari(kata);
            model.setData(hasil);
            lblStatus.setText(hasil.isEmpty()
                    ? "Tidak ada barang yang cocok dengan '" + kata + "'."
                    : "Ditemukan " + hasil.size() + " barang untuk '" + kata + "'.");
        } catch (DbException ex) {
            gagal("Pencarian", ex);
        }
    }

    /** Memuat semua data dari database (juga dipakai saat aplikasi dibuka). */
    private void aksiSemua() {
        tfCari.setText("");
        try {
            List<Barang> hasil = dao.cari("");
            model.setData(hasil);
            lblStatus.setText("Terhubung ke database. " + hasil.size() + " barang dimuat.");
        } catch (DbException ex) {
            gagal("Memuat data", ex);
        }
    }

    /** Dipanggil hanya setelah operasi database benar-benar sukses. */
    private void berhasil(String pesan) {
        bersihkan();
        tfCari.setText("");
        try {
            model.setData(dao.cari(""));          // refresh JTable dari basis data
            lblStatus.setText(pesan);
        } catch (DbException ex) {
            gagal("Memuat ulang tabel (perubahan sudah tersimpan di database)", ex);
        }
    }

    private void gagal(String judul, DbException ex) {
        String status = "GAGAL: " + judul + ".";
        if (ex.tidakTerhubung) {
            model.kosongkan();   // data di layar tidak bisa diverifikasi -> jangan tampilkan seolah tersimpan
            status += " Tabel dikosongkan; klik 'Tampilkan Semua' setelah koneksi pulih.";
        }
        lblStatus.setText(status);
        JOptionPane.showMessageDialog(this, ex.getMessage(), "Gagal: " + judul, JOptionPane.ERROR_MESSAGE);
    }

    private void isiFormDariBaris() {
        int idx = indeksModelTerpilih();
        if (idx < 0) {
            return;
        }
        Barang b = model.ambil(idx);
        tfKode.setText(b.getKode());
        tfNama.setText(b.getNama());
        cbKategori.setSelectedItem(b.getKategori());
        tfJumlah.setText(String.valueOf(b.getJumlah()));
        tfHarga.setText(hargaTeks(b.getHarga()));
    }

    private static String hargaTeks(double h) {
        return BigDecimal.valueOf(h).stripTrailingZeros().toPlainString();
    }

    private void bersihkan() {
        table.clearSelection();
        tfKode.setText("");
        tfNama.setText("");
        cbKategori.setSelectedIndex(0);
        tfJumlah.setText("");
        tfHarga.setText("");
        tfKode.requestFocusInWindow();
    }

    private void perbaruiPratinjau() {
        try {
            int j = Barang.bacaJumlah(tfJumlah.getText());
            double h = Barang.bacaHarga(tfHarga.getText());
            lblNilai.setText(j < 0 || h < 0 ? "-" : rp(j * h));
        } catch (IllegalArgumentException e) {
            lblNilai.setText("-");
        }
    }

    private void perbaruiTotal() {
        lblTotal.setText("Jenis barang (ditampilkan): " + model.getRowCount()
                + "   |   Total unit: " + model.totalUnit()
                + "   |   Total nilai persediaan: " + rp(model.totalNilai()));
    }

    private void peringatan(String pesan) {
        lblStatus.setText(" ");
        JOptionPane.showMessageDialog(this, pesan, "Data tidak valid", JOptionPane.WARNING_MESSAGE);
    }

    // =====================================================================
    // 5. PENGUJIAN SKENARIO (Bagian 2) - java ... InventarisBarang --uji
    //    Memakai database yang sama (baris uji berkode UJI-xxx, dibersihkan di akhir).
    // =====================================================================
    private static int jmlLulus = 0;
    private static int jmlGagal = 0;

    private interface Aksi {
        void jalan() throws Exception;
    }

    private static void cek(String kasus, boolean ok, String bukti) {
        if (ok) { jmlLulus++; } else { jmlGagal++; }
        System.out.printf("[%s] %s%n        bukti: %s%n", ok ? "LULUS" : "GAGAL", kasus,
                bukti == null ? "-" : bukti.replace("\n", " "));
    }

    /** Menjalankan aksi; mengembalikan pesan galat bila ditolak, atau null bila diterima. */
    private static String galat(Aksi aksi) {
        try {
            aksi.jalan();
            return null;
        } catch (Exception e) {
            return e.getMessage() == null ? e.toString() : e.getMessage();
        }
    }

    private static boolean ada(List<Barang> daftar, String kode) {
        for (Barang b : daftar) {
            if (b.getKode().equalsIgnoreCase(kode)) {
                return true;
            }
        }
        return false;
    }

    private static boolean sama(Barang a, Barang b) {
        return a.getKode().equals(b.getKode()) && a.getNama().equals(b.getNama())
                && a.getKategori().equals(b.getKategori()) && a.getJumlah() == b.getJumlah()
                && Math.abs(a.getHarga() - b.getHarga()) < 0.001;
    }

    private static String ringkas(List<Barang> daftar) {
        if (daftar.isEmpty()) {
            return "(tidak ada baris)";
        }
        StringBuilder sb = new StringBuilder();
        for (Barang b : daftar) {
            if (sb.length() > 0) { sb.append("; "); }
            sb.append(b.getKode()).append('|').append(b.getNama()).append('|').append(b.getKategori())
              .append('|').append(b.getJumlah()).append('|').append(b.getHarga());
        }
        return sb.toString();
    }

    private static void bersihUji(BarangDao dao, String[] kodeUji) {
        for (String k : kodeUji) {
            try {
                dao.hapus(k);
            } catch (DbException e) {
                // tidak ada / sudah bersih
            }
        }
    }

    private static void ujiSkenario() {
        BarangDao dao = new BarangDao(null);
        String[] kodeUji = {"UJI-001", "UJI-002", "UJI-003", "UJI-004", "UJI-005", "UJI-NEG", "UJI-NEG2"};
        int dasar = -1;

        try {
            dasar = dao.cari("").size();
        } catch (DbException e) {
            cek("Terhubung ke database dan memuat data", false, e.getMessage());
            System.out.println();
            System.out.println("Pengujian dihentikan: perbaiki koneksi/konfigurasi terlebih dahulu.");
            System.exit(1);
            return;
        }
        cek("Terhubung ke database dan memuat data awal", true, dasar + " barang dimuat dari database");

        try {
            bersihUji(dao, kodeUji);
            dasar = dao.cari("").size();

            // ---- INSERT + persistensi ----
            Barang b1 = new Barang("UJI-001", "Barang Uji", "ATK", 10, 15000.5);
            dao.tambah(b1);
            List<Barang> r = dao.cari("UJI-001");
            cek("INSERT: barang valid tersimpan di database",
                    r.size() == 1 && sama(r.get(0), b1), "dibaca ulang: " + ringkas(r));

            r = new BarangDao(null).cari("UJI-001");   // koneksi baru = bukan dari memori
            cek("Persistensi: data terbaca lewat koneksi baru (bukan dari memori program)",
                    r.size() == 1 && sama(r.get(0), b1), ringkas(r));

            // ---- UPDATE ----
            dao.ubah("UJI-001", new Barang("UJI-001", "Barang Uji Diubah", "Perabot", 20, 85000));
            r = dao.cari("UJI-001");
            cek("UPDATE: nama, kategori, jumlah, harga berubah di database",
                    r.size() == 1 && r.get(0).getNama().equals("Barang Uji Diubah")
                            && r.get(0).getKategori().equals("Perabot") && r.get(0).getJumlah() == 20
                            && r.get(0).getHarga() == 85000.0, ringkas(r));

            dao.ubah("UJI-001", new Barang("UJI-002", "Barang Uji Diubah", "Perabot", 20, 85000));
            cek("UPDATE: kode boleh diganti (kode lama hilang, kode baru ada)",
                    dao.cari("UJI-001").isEmpty() && dao.cari("UJI-002").size() == 1,
                    "UJI-001 -> UJI-002");

            // ---- Kode duplikat ----
            int sebelum = dao.cari("").size();
            String p1 = galat(() -> dao.tambah(new Barang("UJI-002", "Duplikat", "ATK", 1, 1)));
            cek("Tolak kode duplikat", p1 != null && dao.cari("").size() == sebelum, "pesan: " + p1);

            String p2 = galat(() -> dao.tambah(new Barang("uji-002", "Duplikat huruf kecil", "ATK", 1, 1)));
            cek("Tolak kode duplikat (tidak peduli huruf besar/kecil)",
                    p2 != null && dao.cari("").size() == sebelum, "pesan: " + p2);

            // ---- Apostrof, tanda kutip, SQL injection ----
            String namaAneh = "O'Brien's \"Pensil\"; DROP TABLE barang; --";
            Barang b3 = new Barang("UJI-003", namaAneh, "ATK", 5, 2500);
            dao.tambah(b3);
            r = dao.cari("UJI-003");
            cek("Teks berisi apostrof/kutip/SQL injection tersimpan apa adanya",
                    r.size() == 1 && r.get(0).getNama().equals(namaAneh), ringkas(r));
            cek("Cari dengan apostrof (O'Brien) menemukan barang",
                    ada(dao.cari("O'Brien"), "UJI-003"), ringkas(dao.cari("O'Brien")));
            cek("Cari dengan teks injeksi tidak merusak query",
                    ada(dao.cari("'; DROP TABLE barang; --"), "UJI-003"), "query tetap berjalan");
            cek("Tabel barang masih utuh setelah teks injeksi",
                    dao.cari("").size() >= sebelum + 1, dao.cari("").size() + " baris");

            String p3 = galat(() -> dao.ubah("UJI-002", new Barang("UJI-003", "Rebut kode", "ATK", 1, 1)));
            cek("Tolak ubah ke kode milik barang lain", p3 != null && ada(dao.cari("UJI-002"), "UJI-002"),
                    "pesan: " + p3);

            // ---- Pencarian ----
            cek("Cari berdasarkan kode (tidak peduli huruf besar/kecil)",
                    ada(dao.cari("uji-00"), "UJI-002") && ada(dao.cari("uji-00"), "UJI-003"),
                    ringkas(dao.cari("uji-00")));
            cek("Cari berdasarkan nama (sebagian kata)",
                    ada(dao.cari("Diubah"), "UJI-002"), ringkas(dao.cari("Diubah")));
            cek("Cari kata yang tidak ada -> tidak ada baris",
                    dao.cari("zzz-tidak-ada-zzz").isEmpty(), "(tidak ada baris)");

            dao.tambah(new Barang("UJI-004", "Diskon 50% Pulpen_Gel", "ATK", 3, 1000));
            int harapPersen = 0;
            int harapGaris = 0;
            for (Barang x : dao.cari("")) {
                if (x.getKode().contains("%") || x.getNama().contains("%")) { harapPersen++; }
                if (x.getKode().contains("_") || x.getNama().contains("_")) { harapGaris++; }
            }
            int nPersen = dao.cari("%").size();
            int nGaris = dao.cari("_").size();
            cek("Pencarian '%' diperlakukan sebagai karakter biasa, bukan wildcard",
                    nPersen == harapPersen && nPersen >= 1, nPersen + " baris (harapan " + harapPersen + ")");
            cek("Pencarian '_' diperlakukan sebagai karakter biasa, bukan wildcard",
                    nGaris == harapGaris && nGaris >= 1, nGaris + " baris (harapan " + harapGaris + ")");

            // ---- DELETE ----
            dao.hapus("UJI-003");
            cek("DELETE: barang terhapus dari database", dao.cari("UJI-003").isEmpty(), "(tidak ada baris)");
            String ph = galat(() -> dao.hapus("UJI-999"));
            cek("DELETE barang yang tidak ada ditolak (tanpa pesan berhasil)", ph != null, "pesan: " + ph);

            // ---- Validasi aplikasi (sebelum menyentuh database) ----
            String[][] salah = {
                    {"-5", "1000", "jumlah negatif"},
                    {"abc", "1000", "jumlah bukan angka"},
                    {"3.5", "1000", "jumlah desimal"},
                    {"", "1000", "jumlah kosong"},
                    {"5", "-100", "harga negatif"},
                    {"5", "abc", "harga bukan angka"},
                    {"5", "1e3", "harga notasi ilmiah"},
                    {"5", "10.123", "harga 3 angka desimal"},
                    {"5", "99999999999999999", "harga melebihi kolom DECIMAL(15,2)"},
            };
            for (String[] a : salah) {
                String pesan = galat(() -> Barang.dariTeks("UJI-005", "Uji", "ATK", a[0], a[1]));
                cek("Validasi: tolak " + a[2], pesan != null,
                        "jumlah='" + a[0] + "', harga='" + a[1] + "' -> " + pesan);
            }
            String pk1 = galat(() -> Barang.dariTeks("   ", "Nama", "ATK", "1", "1"));
            cek("Validasi: tolak kode kosong", pk1 != null, "pesan: " + pk1);
            String pk2 = galat(() -> Barang.dariTeks("ABCDEFGHIJKLMNOPQRSTU", "Nama", "ATK", "1", "1"));
            cek("Validasi: tolak kode lebih dari 20 karakter", pk2 != null, "pesan: " + pk2);

            // ---- Batasan di basis data (dicoba langsung, melewati validasi aplikasi) ----
            String[] sqlLangsung = {
                    "INSERT INTO barang (kode, nama, kategori, jumlah, harga) VALUES ('UJI-NEG','x','y',-1,1)",
                    "INSERT INTO barang (kode, nama, kategori, jumlah, harga) VALUES ('UJI-NEG2','x','y',1,-1)",
            };
            String[] label = {"jumlah negatif", "harga negatif"};
            for (int i = 0; i < sqlLangsung.length; i++) {
                boolean masuk = false;
                String pesan = "-";
                try (Connection c = dao.buka(); Statement st = c.createStatement()) {
                    st.executeUpdate(sqlLangsung[i]);
                    masuk = true;
                } catch (SQLException | DbException e) {
                    pesan = e.getMessage();
                }
                cek("Batasan database (CHECK) menolak " + label[i] + " walau lewat SQL langsung",
                        !masuk, masuk ? "TERSIMPAN - butuh MySQL 8.0.16+/MariaDB 10.2.1+" : pesan);
            }

            // ---- Konfigurasi hilang & koneksi gagal ----
            String pcfg = galat(() -> Konfigurasi.periksa(new Properties()));
            cek("Konfigurasi koneksi kosong ditolak dengan pesan jelas", pcfg != null, "pesan: " + pcfg);

            Properties salahCfg = new Properties();
            salahCfg.setProperty("db.url", "jdbc:mysql://localhost:1/tidak_ada?useSSL=false");
            salahCfg.setProperty("db.user", "root");
            salahCfg.setProperty("db.password", "");
            BarangDao rusak = new BarangDao(salahCfg);

            int n0 = dao.cari("").size();
            String pm = galat(() -> rusak.tambah(new Barang("UJI-005", "Tidak Boleh Tersimpan", "ATK", 1, 1)));
            cek("Koneksi gagal: INSERT ditolak dengan pesan galat", pm != null, "pesan: " + pm);
            cek("Koneksi gagal: tidak ada data yang tersimpan di database",
                    dao.cari("").size() == n0 && dao.cari("UJI-005").isEmpty(), "jumlah baris tetap " + n0);
            boolean ditandai = false;
            try {
                rusak.cari("");
            } catch (DbException e) {
                ditandai = e.tidakTerhubung;
            }
            cek("Koneksi gagal: dikenali sebagai 'tidak terhubung' (tabel di layar akan dikosongkan)",
                    ditandai, "tidakTerhubung = " + ditandai);

        } catch (Exception e) {
            cek("Pengujian terhenti karena galat tak terduga", false, e.toString());
        }

        // ---- Bersihkan data uji ----
        bersihUji(dao, kodeUji);
        try {
            int akhir = dao.cari("").size();
            cek("Data uji dibersihkan; jumlah barang kembali seperti semula",
                    akhir == dasar, dasar + " -> " + akhir + " baris");
        } catch (DbException e) {
            cek("Data uji dibersihkan", false, e.getMessage());
        }

        System.out.println();
        System.out.println("Ringkasan: " + jmlLulus + " lulus, " + jmlGagal + " gagal");
        System.exit(jmlGagal == 0 ? 0 : 1);
    }

    public static void main(String[] args) {
        DriverManager.setLoginTimeout(5);   // detik; agar koneksi yang tidak terjangkau tidak menggantung lama
        if (args.length > 0 && args[0].equals("--uji")) {
            ujiSkenario();
            return;
        }
        SwingUtilities.invokeLater(() -> {
            InventarisBarang app = new InventarisBarang();
            app.setVisible(true);
            SwingUtilities.invokeLater(app::aksiSemua);   // muat data dari database saat dibuka
        });
    }
}