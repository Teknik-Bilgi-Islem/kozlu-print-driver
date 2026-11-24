package com.kozlu.printdriver;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.io.ByteArrayOutputStream;

/** ESC/POS komut dizilerini oluşturur. */
final class EscPos {

    /** ESC @ : yazıcıyı varsayılan ayarlara döndürür. */
    static final byte[] INIT = {0x1B, 0x40};

    /** GS V 66 0 : kağıdı kesiciye kadar ilerletip kısmi keser. */
    static final byte[] FEED_AND_CUT = {0x1D, 0x56, 0x42, 0x00};

    /** ESC d 8 : kesme kapalıyken kağıdı koparılacak kadar ilerletir. */
    private static final byte[] FEED = {0x1B, 0x64, 0x08};

    /** Tek GS v 0 komutundaki satır sayısı. */
    private static final int BAND_ROWS = 64;

    private static final int DEFAULT_BLACK_THRESHOLD = 128;

    private EscPos() {
    }

    /** Test sayfası için: bitmap'i tek raster komutu olarak verir. */
    static byte[] raster(Bitmap bitmap) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] rows = pack(bitmap, DEFAULT_BLACK_THRESHOLD);
        writeRaster(out, rows, 0, bitmap.getWidth() / 8, bitmap.getHeight());
        return out.toByteArray();
    }

    /** Paketlenmiş satırlardan, sonunda kesme veya ilerletme olan tam bir fiş oluşturur. */
    static byte[] document(byte[] rows, int rowBytes, boolean cut) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(rows.length + rows.length / 64 + 64);
        append(out, INIT);
        int rowCount = rows.length / rowBytes;
        for (int row = 0; row < rowCount; row += BAND_ROWS) {
            writeRaster(out, rows, row * rowBytes, rowBytes, Math.min(BAND_ROWS, rowCount - row));
        }
        append(out, cut ? FEED_AND_CUT : FEED);
        return out.toByteArray();
    }

    /**
     * Önceki gönderim yarıda kaldıysa yazıcı hâlâ raster verisi bekliyor olabilir ve yeni işin
     * başını resim sanar. Bir bantlık sıfır bunu tamamlar; metin kipinde NUL etkisizdir.
     */
    static byte[] recovery(int rowBytes, boolean cut) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        append(out, new byte[BAND_ROWS * rowBytes + 8]);
        append(out, INIT);
        append(out, cut ? FEED_AND_CUT : FEED);
        return out.toByteArray();
    }

    /** Bitmap'i satır satır 1 bit/nokta biçimine çevirir. Genişlik 8'e tam bölünmelidir. */
    static byte[] pack(Bitmap bitmap, int blackThreshold) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        if (width % 8 != 0) {
            throw new IllegalArgumentException("Width must be a multiple of 8: " + width);
        }
        byte[] packed = new byte[width / 8 * height];
        int[] pixels = new int[width];
        int index = 0;
        for (int y = 0; y < height; y++) {
            bitmap.getPixels(pixels, 0, width, 0, y, width, 1);
            for (int x = 0; x < width; x += 8) {
                int value = 0;
                for (int bit = 0; bit < 8; bit++) {
                    value = (value << 1) | (isBlack(pixels[x + bit], blackThreshold) ? 1 : 0);
                }
                packed[index++] = (byte) value;
            }
        }
        return packed;
    }

    static boolean isBlack(int color, int blackThreshold) {
        int luminance = (299 * Color.red(color) + 587 * Color.green(color)
                + 114 * Color.blue(color)) / 1000;
        return luminance < blackThreshold;
    }

    /** GS v 0. */
    private static void writeRaster(ByteArrayOutputStream out, byte[] rows, int offset,
            int rowBytes, int rowCount) {
        out.write(0x1D);
        out.write(0x76);
        out.write(0x30);
        out.write(0x00);
        out.write(rowBytes & 0xFF);
        out.write(rowBytes >> 8);
        out.write(rowCount & 0xFF);
        out.write(rowCount >> 8);
        out.write(rows, offset, rowBytes * rowCount);
    }

    private static void append(ByteArrayOutputStream out, byte[] data) {
        out.write(data, 0, data.length);
    }
}
