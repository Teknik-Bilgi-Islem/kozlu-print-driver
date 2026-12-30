package com.kozlu.printdriver;

import android.graphics.Bitmap;
import android.graphics.Color;

import com.gprinter.command.EscCommand;
import com.gprinter.utils.SDKUtils;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * ESC/POS komut dizilerini oluşturur. Sabit komutlar Gainscha SDK'sının {@link EscCommand}'ından
 * alınır. Resim komutları burada üretilir: SDK'nın resim yöntemleri (drawImage, addRastBitImage,
 * writePDFToEsc) bir sayfayı tek bir dev GS v 0 komutu olarak ve gerçek zamanlı komut dizilerini
 * temizlemeden verir; anlamsız metin sorununa yol açan tam olarak budur.
 */
final class EscPos {

    /** 64 NUL ve ESC @ : yarım kalmış bir komutu tamamlar, yazıcıyı varsayılan ayarlara döndürür. */
    static final byte[] INIT = sdk(command -> command.addInitializePrinter());

    /** GS V 66 0 : kağıdı kesiciye kadar ilerletip kısmi keser. */
    static final byte[] FEED_AND_CUT = sdk(command -> command.addCutAndFeedPaper((byte) 0));

    /** ESC d 8 : kesme kapalıyken kağıdı koparılacak kadar ilerletir. */
    private static final byte[] FEED = sdk(command -> command.addPrintAndFeedLines((byte) 8));

    /**
     * Tek GS v 0 komutundaki satır sayısı. Yazıcı, komutun verisi gelirken akış 1 saniye
     * durursa komutu bırakıp kalan veriyi metin olarak basar; Wi-Fi'da böyle takılmalar olur.
     * 12 satırlık komut (8 + 108 x 12 + 32 + GS r 1 = 1339 bayt) tek ağ paketine (1460 bayt)
     * sığar, böylece takılma ancak iki komutun arasına düşebilir.
     */
    private static final int BAND_ROWS = 12;

    /**
     * Bir parçadaki bant sayısı. Her parça tek komut olmalıdır: iki bant tek yazmayla giderse
     * ikinci komut iki pakete bölünür.
     */
    private static final int CHUNK_BANDS = 1;

    /** {@link #recovery} dolgusunun satır sayısı; eski sürümlerin 64 satırlık bandını da kapatır. */
    private static final int RECOVERY_ROWS = 64;

    /**
     * Her resim bandının ardından gönderilen NUL sayısı. Aktarımda bayt kaybolursa yazıcı eksik
     * kalan resim baytlarını bu dolgudan tamamlar ve sonraki komutu doğru yerden okur: hata tek
     * bir bantta (12 satır, ~1 mm) kalır, faturanın geri kalanı metin olarak basılmaz. Metin
     * kipinde NUL etkisizdir. Bant başına bu kadar kayıp karşılanır.
     */
    private static final int RESYNC_PADDING = 32;

    private static final byte DLE = 0x10;
    private static final byte EOT = 0x04;
    private static final byte ENQ = 0x05;
    private static final byte DC4 = 0x14;

    private static final int DEFAULT_BLACK_THRESHOLD = 128;

    private EscPos() {
    }

    private interface Builder {
        void build(EscCommand command);
    }

    private static byte[] sdk(Builder builder) {
        EscCommand command = new EscCommand();
        builder.build(command);
        return SDKUtils.convertVectorByteToBytes(command.getCommand());
    }

    /** Test sayfası için: bitmap'i tek raster komutu olarak verir. */
    static byte[] raster(Bitmap bitmap) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] rows = pack(bitmap, DEFAULT_BLACK_THRESHOLD);
        breakRealtimeSequences(rows);
        writeRaster(out, rows, 0, bitmap.getWidth() / 8, bitmap.getHeight());
        return out.toByteArray();
    }

    /**
     * Paketlenmiş satırlardan, sonunda kesme veya ilerletme olan tam bir fiş oluşturur.
     *
     * @return komut sınırlarında bölünmüş parçalar; aralarına güvenle senkron komutu girebilir.
     * Parçalar art arda gönderildiğinde tek bir fiş oluşturur.
     */
    static List<byte[]> document(byte[] rows, int rowBytes, boolean cut) {
        breakRealtimeSequences(rows);
        List<byte[]> chunks = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        append(out, INIT);
        int rowCount = rows.length / rowBytes;
        int bands = 0;
        for (int row = 0; row < rowCount; row += BAND_ROWS) {
            writeRaster(out, rows, row * rowBytes, rowBytes, Math.min(BAND_ROWS, rowCount - row));
            if (++bands % CHUNK_BANDS == 0) {
                chunks.add(out.toByteArray());
                out.reset();
            }
        }
        append(out, cut ? FEED_AND_CUT : FEED);
        chunks.add(out.toByteArray());
        return chunks;
    }

    /**
     * Gerçek zamanlı komutlar (DLE EOT, DLE ENQ, DLE DC4) yazıcı tarafından resim verisinin
     * ortasında bile yorumlanır. Yazıcı bu baytları veriden çıkarırsa GS v 0'ın bayt sayısı
     * kayar ve kalan resim metin olarak basılır: faturanın ortasından itibaren metrelerce anlamsız
     * karakter. Hangi faturada olacağı içeriğe bağlıdır. Dizinin başındaki 0x10 baytı tek bir
     * nokta (00010000) olduğundan sıfırlanır; 300 DPI'da bu nokta görünmez.
     */
    static void breakRealtimeSequences(byte[] rows) {
        for (int i = 0; i + 1 < rows.length; i++) {
            if (rows[i] == DLE) {
                byte next = rows[i + 1];
                if (next == EOT || next == ENQ || next == DC4) {
                    rows[i] = 0;
                }
            }
        }
    }

    /**
     * Önceki gönderim yarıda kaldıysa yazıcı hâlâ raster verisi bekliyor olabilir ve yeni işin
     * başını resim sanar. Bir bantlık sıfır bunu tamamlar; metin kipinde NUL etkisizdir.
     */
    static byte[] recovery(int rowBytes, boolean cut) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        append(out, new byte[RECOVERY_ROWS * rowBytes + 8]);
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

    /** GS v 0, ardından {@link #RESYNC_PADDING} NUL. */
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
        out.write(new byte[RESYNC_PADDING], 0, RESYNC_PADDING);
    }

    private static void append(ByteArrayOutputStream out, byte[] data) {
        out.write(data, 0, data.length);
    }
}
