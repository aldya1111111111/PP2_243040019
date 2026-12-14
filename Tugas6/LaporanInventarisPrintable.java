package Tugas6;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.print.PageFormat;
import java.awt.print.Printable;
import java.awt.print.PrinterException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class LaporanInventarisPrintable implements Printable {
    private final String judul;
    private final String parameterKategori;
    private final String tanggalCetak;
    private final List<Barang> items;
    private final BigDecimal totalNilai;

    private final Locale localeID = Locale.of("id", "ID");
    private final NumberFormat formatRupiah = NumberFormat.getCurrencyInstance(localeID);
    private final NumberFormat formatAngka = NumberFormat.getIntegerInstance(localeID);

    private PageFormat cachedPageFormat;
    private List<List<Barang>> pages;

    public LaporanInventarisPrintable(String judul, String parameterKategori, List<Barang> items) {
        this.judul = (judul == null || judul.isBlank()) ? "LAPORAN INVENTARIS" : judul;
        this.parameterKategori = (parameterKategori == null || parameterKategori.isBlank())
                ? "Semua Kategori" : parameterKategori;
        this.tanggalCetak = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"));
        this.items = (items != null) ? items : List.of();
        this.totalNilai = this.items.stream()
                .map(Barang::getNilaiPersediaan)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public boolean isDataKosong() {
        return items.isEmpty();
    }

    public BigDecimal getTotalNilai() {
        return totalNilai;
    }

    public int getTotalPages(PageFormat pf) {
        siapkanHalaman(pf);
        return pages.size();
    }

    private void siapkanHalaman(PageFormat pf) {
        if (pages != null && cachedPageFormat != null
                && Math.abs(cachedPageFormat.getImageableWidth() - pf.getImageableWidth()) < 0.5
                && Math.abs(cachedPageFormat.getImageableHeight() - pf.getImageableHeight()) < 0.5) {
            return;
        }
        cachedPageFormat = pf;
        pages = new ArrayList<>();

        if (items.isEmpty()) {
            pages.add(List.of());
            return;
        }

        double usableH = pf.getImageableHeight();
        double topInfoHeight = 62;
        double tableHeaderHeight = 20;
        double bottomSpace = 44;
        double rowHeight = 18;

        int barisPerHalaman = Math.max(1,
                (int) Math.floor((usableH - topInfoHeight - tableHeaderHeight - bottomSpace) / rowHeight));

        for (int i = 0; i < items.size(); i += barisPerHalaman) {
            pages.add(items.subList(i, Math.min(i + barisPerHalaman, items.size())));
        }
    }

    @Override
    public int print(Graphics graphics, PageFormat pageFormat, int pageIndex) throws PrinterException {
        siapkanHalaman(pageFormat);
        if (pageIndex < 0 || pageIndex >= pages.size()) {
            return NO_SUCH_PAGE;
        }

        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            double x = pageFormat.getImageableX();
            double y = pageFormat.getImageableY();
            double w = pageFormat.getImageableWidth();
            double h = pageFormat.getImageableHeight();

            g2.setColor(Color.BLACK);
            g2.setFont(new Font("SansSerif", Font.BOLD, 14));
            g2.drawString(judul, (float) x, (float) (y + 16));

            g2.setFont(new Font("SansSerif", Font.PLAIN, 10));
            g2.drawString("Tanggal Cetak   : " + tanggalCetak, (float) x, (float) (y + 32));
            g2.drawString("Filter Kategori : " + parameterKategori, (float) x, (float) (y + 45));

            if (items.isEmpty()) {
                g2.setFont(new Font("SansSerif", Font.ITALIC, 11));
                g2.drawString("Data inventaris kosong (tidak ada baris yang sesuai filter).", (float) x, (float) (y + 82));
                gambarNomorHalaman(g2, x, y, w, h, pageIndex, pages.size());
                return PAGE_EXISTS;
            }

            double[] proporsi = {0.13, 0.35, 0.10, 0.19, 0.23};
            String[] kolom = {"Kode", "Nama", "Jumlah", "Harga", "Nilai Persediaan"};
            double[] colX = new double[kolom.length];
            double[] colW = new double[kolom.length];

            double cursorX = x;
            for (int i = 0; i < kolom.length; i++) {
                colX[i] = cursorX;
                colW[i] = w * proporsi[i];
                cursorX += colW[i];
            }

            double headerY = y + 56;
            double rowH = 18;
            g2.setColor(new Color(230, 236, 245));
            g2.fillRect((int) Math.round(x), (int) Math.round(headerY), (int) Math.round(w), (int) Math.round(rowH));
            g2.setColor(Color.DARK_GRAY);
            g2.drawRect((int) Math.round(x), (int) Math.round(headerY), (int) Math.round(w), (int) Math.round(rowH));

            g2.setColor(Color.BLACK);
            g2.setFont(new Font("SansSerif", Font.BOLD, 10));
            for (int i = 0; i < kolom.length; i++) {
                gambarTeksSel(g2, kolom[i], colX[i], colW[i], headerY, rowH, i >= 2);
            }

            List<Barang> barisHalamanIni = pages.get(pageIndex);
            double currentY = headerY + rowH;
            g2.setFont(new Font("SansSerif", Font.PLAIN, 9));

            for (Barang b : barisHalamanIni) {
                g2.setColor(Color.LIGHT_GRAY);
                g2.drawRect((int) Math.round(x), (int) Math.round(currentY), (int) Math.round(w), (int) Math.round(rowH));
                g2.setColor(Color.BLACK);

                String[] nilaiSel = {
                        b.getKode(),
                        b.getNama(),
                        formatAngka.format(b.getJumlah()),
                        formatRupiah.format(b.getHarga()),
                        formatRupiah.format(b.getNilaiPersediaan())
                };

                for (int i = 0; i < nilaiSel.length; i++) {
                    String teksAman = potongJikaLebih(g2, nilaiSel[i], colW[i] - 8);
                    gambarTeksSel(g2, teksAman, colX[i], colW[i], currentY, rowH, i >= 2);
                }
                currentY += rowH;
            }

            if (pageIndex == pages.size() - 1) {
                g2.setFont(new Font("SansSerif", Font.BOLD, 10));
                String totalStr = "Total Nilai: " + formatRupiah.format(totalNilai);
                int tw = g2.getFontMetrics().stringWidth(totalStr);
                g2.drawString(totalStr, (float) (x + w - tw), (float) (currentY + 16));
            }

            gambarNomorHalaman(g2, x, y, w, h, pageIndex, pages.size());
            return PAGE_EXISTS;
        } finally {
            g2.dispose();
        }
    }

    private void gambarTeksSel(Graphics2D g2, String teks, double colX, double colW,
                              double rowY, double rowH, boolean rataKanan) {
        FontMetrics fm = g2.getFontMetrics();
        int baselineY = (int) Math.round(rowY + (rowH + fm.getAscent() - fm.getDescent()) / 2.0);
        int padding = 4;

        if (rataKanan) {
            int tw = fm.stringWidth(teks);
            g2.drawString(teks, (float) (colX + colW - padding - tw), baselineY);
        } else {
            g2.drawString(teks, (float) (colX + padding), baselineY);
        }
    }

    private String potongJikaLebih(Graphics2D g2, String teks, double maxWidth) {
        if (teks == null) return "";
        FontMetrics fm = g2.getFontMetrics();
        if (fm.stringWidth(teks) <= maxWidth) return teks;

        String dots = "...";
        int dotsW = fm.stringWidth(dots);
        StringBuilder sb = new StringBuilder();
        for (char c : teks.toCharArray()) {
            if (fm.stringWidth(sb.toString() + c) + dotsW > maxWidth) break;
            sb.append(c);
        }
        return sb.append(dots).toString();
    }

    private void gambarNomorHalaman(Graphics2D g2, double x, double y, double w, double h,
                                    int pageIndex, int totalPages) {
        g2.setColor(Color.BLACK);
        g2.setFont(new Font("SansSerif", Font.PLAIN, 9));
        String infoHal = "Halaman " + (pageIndex + 1) + " dari " + totalPages;
        int tw = g2.getFontMetrics().stringWidth(infoHal);
        g2.drawString(infoHal, (float) (x + (w - tw) / 2.0), (float) (y + h - 4));
    }
}