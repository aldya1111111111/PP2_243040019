package Tugas6;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.print.PageFormat;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

public class AppLaporanInventaris extends JFrame {
    private final JComboBox<String> cmbKategori = new JComboBox<>();
    private final JLabel lblStatusData = new JLabel("Siap");
    private final JLabel lblHalaman = new JLabel("Halaman 1 / 1");
    private final JButton btnMuatUlang = new JButton("Muat / Refresh");
    private final JButton btnSeed65 = new JButton("Isi 65 Data Uji");
    private final JButton btnUbahBarang = new JButton("Ubah Barang Uji");
    private final JButton btnPrev = new JButton("< Prev");
    private final JButton btnNext = new JButton("Next >");
    private final JButton btnCetak = new JButton("Cetak...");

    private LaporanInventarisPrintable printableAktif;
    private PageFormat pageFormatAktif;
    private int halamanSaatIni = 0;

    private final JPanel panelPratinjau = new JPanel() {
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setColor(new Color(110, 115, 120));
                g2.fillRect(0, 0, getWidth(), getHeight());

                if (printableAktif == null || pageFormatAktif == null) return;

                double pw = pageFormatAktif.getWidth();
                double ph = pageFormatAktif.getHeight();
                double scale = Math.min((getWidth() - 36) / pw, (getHeight() - 36) / ph);
                scale = Math.max(0.25, scale);

                double drawW = pw * scale;
                double drawH = ph * scale;
                double offX = (getWidth() - drawW) / 2.0;
                double offY = (getHeight() - drawH) / 2.0;

                g2.translate(offX, offY);
                g2.setColor(Color.WHITE);
                g2.fillRect(0, 0, (int) Math.round(pw), (int) Math.round(ph));
                g2.setColor(Color.DARK_GRAY);
                g2.drawRect(0, 0, (int) Math.round(pw), (int) Math.round(ph));

                g2.scale(scale, scale);
                printableAktif.print(g2, pageFormatAktif, halamanSaatIni);
            } catch (PrinterException ex) {
                g2.setColor(Color.RED);
                g2.drawString("Error render: " + ex.getMessage(), 20, 20);
            } finally {
                g2.dispose();
            }
        }
    };

    public AppLaporanInventaris() {
        super("Tugas 6 - Laporan Inventaris");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(860, 920);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout(8, 8));

        PrinterJob job = PrinterJob.getPrinterJob();
        this.pageFormatAktif = job.defaultPage();

        JPanel topPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 8));
        topPanel.add(new JLabel("Kategori:"));
        topPanel.add(cmbKategori);
        topPanel.add(btnMuatUlang);
        topPanel.add(btnSeed65);
        topPanel.add(btnUbahBarang);
        topPanel.add(btnCetak);

        JPanel bottomPanel = new JPanel(new BorderLayout(8, 4));
        JPanel navPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 4));
        navPanel.add(btnPrev);
        navPanel.add(lblHalaman);
        navPanel.add(btnNext);

        lblStatusData.setBorder(BorderFactory.createEmptyBorder(0, 10, 6, 10));
        bottomPanel.add(navPanel, BorderLayout.CENTER);
        bottomPanel.add(lblStatusData, BorderLayout.SOUTH);

        add(topPanel, BorderLayout.NORTH);
        add(panelPratinjau, BorderLayout.CENTER);
        add(bottomPanel, BorderLayout.SOUTH);

        cmbKategori.addActionListener(e -> muatLaporanDariDB());
        btnMuatUlang.addActionListener(e -> {
            isiPilihanKategori();
            muatLaporanDariDB();
        });
        btnSeed65.addActionListener(e -> seedDataUji());
        btnUbahBarang.addActionListener(e -> ubahBarangUji());
        btnPrev.addActionListener(e -> {
            if (halamanSaatIni > 0) {
                halamanSaatIni--;
                perbaruiNavigasi();
            }
        });
        btnNext.addActionListener(e -> {
            int totalHal = (printableAktif != null) ? printableAktif.getTotalPages(pageFormatAktif) : 1;
            if (halamanSaatIni < totalHal - 1) {
                halamanSaatIni++;
                perbaruiNavigasi();
            }
        });
        btnCetak.addActionListener(e -> prosesCetak());

        isiPilihanKategori();
        muatLaporanDariDB();
    }

    private void isiPilihanKategori() {
        String pilihanSebelumnya = (String) cmbKategori.getSelectedItem();
        cmbKategori.removeAllItems();
        cmbKategori.addItem("Semua Kategori");
        cmbKategori.addItem("KategoriKosong_Uji");

        try (Connection conn = KoneksiDB.getConnection()) {
            BarangDao dao = new BarangDao(conn);
            dao.pastikanTabelAda();
            for (String kat : dao.getDaftarKategori()) {
                cmbKategori.addItem(kat);
            }
        } catch (SQLException ex) {
            lblStatusData.setText("Peringatan koneksi DB: " + ex.getMessage());
        }

        if (pilihanSebelumnya != null) {
            cmbKategori.setSelectedItem(pilihanSebelumnya);
        }
    }

    private void muatLaporanDariDB() {
        String terpilih = (String) cmbKategori.getSelectedItem();
        String filterDao = "Semua Kategori".equalsIgnoreCase(terpilih) ? "SEMUA" : terpilih;
        String labelKategori = (terpilih == null || terpilih.isBlank()) ? "Semua Kategori" : terpilih;

        try (Connection conn = KoneksiDB.getConnection()) {
            BarangDao dao = new BarangDao(conn);
            dao.pastikanTabelAda();
            List<Barang> items = dao.findByKategori(filterDao);

            printableAktif = new LaporanInventarisPrintable(
                    "LAPORAN INVENTARIS BARANG",
                    labelKategori,
                    items
            );
            halamanSaatIni = 0;
            perbaruiNavigasi();

            if (items.isEmpty()) {
                lblStatusData.setText("Data kosong untuk filter: " + labelKategori);
            } else {
                lblStatusData.setText("Baris: " + items.size() + " | Total Nilai: Rp " + printableAktif.getTotalNilai());
            }
        } catch (SQLException ex) {
            printableAktif = new LaporanInventarisPrintable("LAPORAN INVENTARIS BARANG", labelKategori, List.of());
            halamanSaatIni = 0;
            perbaruiNavigasi();
            lblStatusData.setText("Gagal ambil data DAO: " + ex.getMessage());
            JOptionPane.showMessageDialog(this,
                    "Gagal mengambil data dari database:\n" + ex.getMessage(),
                    "Kesalahan DB", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void seedDataUji() {
        try (Connection conn = KoneksiDB.getConnection()) {
            BarangDao dao = new BarangDao(conn);
            int jumlah = dao.seedMinimal65Barang();
            isiPilihanKategori();
            cmbKategori.setSelectedItem("Semua Kategori");
            muatLaporanDariDB();
            JOptionPane.showMessageDialog(this,
                    jumlah + " baris data uji berhasil disimpan ke database.",
                    "Seed Selesai", JOptionPane.INFORMATION_MESSAGE);
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this,
                    "Gagal mengisi data uji:\n" + ex.getMessage(),
                    "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void ubahBarangUji() {
        try (Connection conn = KoneksiDB.getConnection()) {
            BarangDao dao = new BarangDao(conn);
            Barang diubah = new Barang("BRG-001", "Barang 1 (Diperbarui)", "Elektronik", 25, BigDecimal.valueOf(20000));
            dao.simpanAtauUpdate(diubah);
            isiPilihanKategori();
            muatLaporanDariDB();
            JOptionPane.showMessageDialog(this,
                    "BRG-001 diperbarui (Jumlah: 25, Harga: 20000). Silakan pratinjau/cetak ulang.",
                    "Perubahan Tersimpan", JOptionPane.INFORMATION_MESSAGE);
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(this,
                    "Gagal mengubah barang:\n" + ex.getMessage(),
                    "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void perbaruiNavigasi() {
        int totalHal = (printableAktif != null) ? printableAktif.getTotalPages(pageFormatAktif) : 1;
        if (halamanSaatIni >= totalHal) halamanSaatIni = Math.max(0, totalHal - 1);

        lblHalaman.setText("Halaman " + (halamanSaatIni + 1) + " / " + totalHal);
        btnPrev.setEnabled(halamanSaatIni > 0);
        btnNext.setEnabled(halamanSaatIni < totalHal - 1);
        panelPratinjau.repaint();
    }

    private void prosesCetak() {
        if (printableAktif == null) return;

        if (printableAktif.isDataKosong()) {
            int jawab = JOptionPane.showConfirmDialog(this,
                    "Data inventaris kosong. Tetap buka dialog cetak untuk keterangan data kosong?",
                    "Data Kosong", JOptionPane.YES_NO_OPTION);
            if (jawab != JOptionPane.YES_OPTION) {
                return;
            }
        }

        PrinterJob job = PrinterJob.getPrinterJob();
        job.setJobName("Laporan Inventaris");
        job.setPrintable(printableAktif, pageFormatAktif);

        boolean lanjutCetak = job.printDialog();
        if (!lanjutCetak) {
            lblStatusData.setText("Pencetakan dibatalkan oleh pengguna.");
            JOptionPane.showMessageDialog(this,
                    "Proses cetak dibatalkan.",
                    "Cetak Dibatalkan", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        try {
            job.print();
            lblStatusData.setText("Laporan dikirim ke printer/PDF.");
            JOptionPane.showMessageDialog(this,
                    "Laporan berhasil diproses cetak.",
                    "Sukses", JOptionPane.INFORMATION_MESSAGE);
        } catch (PrinterException ex) {
            lblStatusData.setText("Gagal mencetak: " + ex.getMessage());
            JOptionPane.showMessageDialog(this,
                    "Gagal mencetak laporan:\n" + ex.getMessage(),
                    "Kesalahan Cetak", JOptionPane.ERROR_MESSAGE);
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new AppLaporanInventaris().setVisible(true));
    }
}