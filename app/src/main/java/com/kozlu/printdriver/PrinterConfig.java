package com.kozlu.printdriver;

import android.content.Context;
import android.print.PrintAttributes;

/** Yazıcı donanımına ait sabitler. Değiştirilebilir değerler {@link PrinterSettings} içindedir. */
final class PrinterConfig {

    static final String NAME = "Gainscha GA-F3300";

    /** Test sayfasıyla ölçüldü: 300 nokta 25,4 mm, en geniş tam satır 864 nokta. */
    static final int DPI = 300;
    static final int PRINT_WIDTH_DOTS = 864;
    static final int ROW_BYTES = PRINT_WIDTH_DOTS / 8;

    /** 80 mm kağıdın nokta karşılığı. */
    static final int PAPER_WIDTH_DOTS = Math.round(80 * DPI / 25.4f);

    /** arrays.xml içindeki paper_length_values ile aynı olmalıdır. */
    static final int[] PAPER_LENGTHS_MM = {200, 297, 600};

    /** 72 mm içerik bırakır; 73,15 mm'lik baskı alanına küçük bir payla sığar. */
    private static final int SIDE_MARGIN_MM = 4;

    private PrinterConfig() {
    }

    static PrintAttributes.MediaSize mediaSize(Context context, int lengthMm) {
        return new PrintAttributes.MediaSize("kozlu_80x" + lengthMm,
                context.getString(R.string.media_label, lengthMm), mils(80), mils(lengthMm));
    }

    static PrintAttributes.Resolution resolution() {
        return new PrintAttributes.Resolution("300dpi", "300 dpi", DPI, DPI);
    }

    static PrintAttributes.Margins margins() {
        return new PrintAttributes.Margins(mils(SIDE_MARGIN_MM), 0, mils(SIDE_MARGIN_MM), 0);
    }

    /** Yazdırma API'si ölçüleri inçin binde biri (mil) olarak ister. */
    private static int mils(int mm) {
        return Math.round(mm * 1000f / 25.4f);
    }
}
