package com.kozlu.printdriver;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;

/** PDF sayfalarını yazıcı genişliğinde siyah-beyaz satırlara çevirir. */
final class PdfRasterizer {

    private static final float POINTS_PER_INCH = 72f;
    private static final int BAND_ROWS = 1024;
    private static final int PAGE_GAP_ROWS = 24;

    /** Kenara taşan içerik taraması düşük çözünürlükte yapılır. */
    private static final int SCAN_DPI = 100;
    private static final int SCAN_TOLERANCE_PX = 1;

    private PdfRasterizer() {
    }

    /**
     * @return {@link PrinterConfig#ROW_BYTES} uzunluğunda satırlar. Her sayfanın üst ve altındaki
     * boşluk kırpılır; belge tümüyle boşsa dizi boştur.
     */
    static byte[] rasterize(File pdf, int blackThreshold) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ParcelFileDescriptor fd =
                     ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(fd)) {
            for (int i = 0; i < renderer.getPageCount(); i++) {
                try (PdfRenderer.Page page = renderer.openPage(i)) {
                    appendTrimmed(out, renderPage(page, blackThreshold));
                }
            }
        }
        return out.toByteArray();
    }

    private static byte[] renderPage(PdfRenderer.Page page, int blackThreshold) {
        float scale = PrinterConfig.DPI / POINTS_PER_INCH;
        float pageDots = page.getWidth() * scale;
        boolean fitsPaper = pageDots <= PrinterConfig.PAPER_WIDTH_DOTS + 8;
        if (!fitsPaper || hasInkOutsidePrintArea(page, blackThreshold)) {
            // Geniş sayfada veya kenara taşan içerikte kesmek yerine küçült: tutarlar kaybolmasın.
            scale = PrinterConfig.PRINT_WIDTH_DOTS / (float) page.getWidth();
            pageDots = PrinterConfig.PRINT_WIDTH_DOTS;
        }
        float left = (PrinterConfig.PRINT_WIDTH_DOTS - pageDots) / 2f;
        int height = (int) Math.ceil(page.getHeight() * scale);

        ByteArrayOutputStream rows = new ByteArrayOutputStream(height * PrinterConfig.ROW_BYTES);
        for (int top = 0; top < height; top += BAND_ROWS) {
            Matrix matrix = new Matrix();
            matrix.setScale(scale, scale);
            matrix.postTranslate(left, -top);
            Bitmap band = render(page, PrinterConfig.PRINT_WIDTH_DOTS,
                    Math.min(BAND_ROWS, height - top), matrix);
            byte[] packed = EscPos.pack(band, blackThreshold);
            band.recycle();
            rows.write(packed, 0, packed.length);
        }
        return rows.toByteArray();
    }

    private static boolean hasInkOutsidePrintArea(PdfRenderer.Page page,
            int blackThreshold) {
        float scale = SCAN_DPI / POINTS_PER_INCH;
        int width = (int) Math.ceil(page.getWidth() * scale);
        int height = (int) Math.ceil(page.getHeight() * scale);
        int printWidth = PrinterConfig.PRINT_WIDTH_DOTS * SCAN_DPI / PrinterConfig.DPI;
        int left = (width - printWidth) / 2 - SCAN_TOLERANCE_PX;
        int right = width - left;
        if (left <= 0) {
            return false;
        }
        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        Bitmap bitmap = render(page, width, height, matrix);
        int[] pixels = new int[width];
        boolean found = false;
        for (int y = 0; y < height && !found; y++) {
            bitmap.getPixels(pixels, 0, width, 0, y, width, 1);
            for (int x = 0; x < left && !found; x++) {
                found = EscPos.isBlack(pixels[x], blackThreshold);
            }
            for (int x = right; x < width && !found; x++) {
                found = EscPos.isBlack(pixels[x], blackThreshold);
            }
        }
        bitmap.recycle();
        return found;
    }

    private static Bitmap render(PdfRenderer.Page page, int width, int height, Matrix matrix) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.WHITE);
        page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
        return bitmap;
    }

    private static void appendTrimmed(ByteArrayOutputStream out, byte[] rows) {
        int first = 0;
        while (first < rows.length && rows[first] == 0) {
            first++;
        }
        if (first == rows.length) {
            return;
        }
        int last = rows.length - 1;
        while (rows[last] == 0) {
            last--;
        }
        int start = first / PrinterConfig.ROW_BYTES * PrinterConfig.ROW_BYTES;
        int end = (last / PrinterConfig.ROW_BYTES + 1) * PrinterConfig.ROW_BYTES;
        if (out.size() > 0) {
            byte[] gap = new byte[PAGE_GAP_ROWS * PrinterConfig.ROW_BYTES];
            out.write(gap, 0, gap.length);
        }
        out.write(rows, start, end - start);
    }
}
