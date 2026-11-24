package com.kozlu.printdriver;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.pdf.PrintedPdfDocument;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/** Yazdırma zincirini denemek için uydurma verili tek sayfalık fatura. */
class SampleInvoiceAdapter extends PrintDocumentAdapter {

    private static final String[][] ROWS = {
            {"Örnek ürün A  2 x 50,00", "100,00"},
            {"Örnek ürün B  1 x 75,50", "75,50"},
            {"Çığöşü İĞÜŞÖÇ  1 x 24,50", "24,50"},
            {"Ara toplam", "200,00"},
            {"KDV %20", "40,00"},
            {"GENEL TOPLAM", "240,00"},
    };

    private final Context context;
    private PrintAttributes attributes;

    SampleInvoiceAdapter(Context context) {
        this.context = context;
    }

    @Override
    public void onLayout(PrintAttributes oldAttributes, PrintAttributes newAttributes,
            CancellationSignal signal, LayoutResultCallback callback, Bundle extras) {
        if (signal.isCanceled()) {
            callback.onLayoutCancelled();
            return;
        }
        attributes = newAttributes;
        PrintDocumentInfo info = new PrintDocumentInfo.Builder("ornek-fatura.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(1)
                .build();
        callback.onLayoutFinished(info, !newAttributes.equals(oldAttributes));
    }

    @Override
    public void onWrite(PageRange[] pages, ParcelFileDescriptor destination,
            CancellationSignal signal, WriteResultCallback callback) {
        PrintedPdfDocument document = new PrintedPdfDocument(context, attributes);
        try (OutputStream out = new FileOutputStream(destination.getFileDescriptor())) {
            PdfDocument.Page page = document.startPage(0);
            draw(page.getCanvas(), page.getInfo().getContentRect().width());
            document.finishPage(page);
            document.writeTo(out);
            callback.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
        } catch (IOException e) {
            callback.onWriteFailed(e.getMessage());
        } finally {
            document.close();
        }
    }

    /** Ölçüler punto (1/72 inç) cinsindendir. */
    private void draw(Canvas canvas, int width) {
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setTextSize(14);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("ÖRNEK FATURA", width / 2f, 20, text);

        text.setTextSize(9);
        text.setTypeface(Typeface.DEFAULT);
        canvas.drawText("TEST - MALİ DEĞERİ YOKTUR", width / 2f, 34, text);
        canvas.drawLine(0, 42, width, 42, text);

        float y = 58;
        for (String[] row : ROWS) {
            text.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(row[0], 0, y, text);
            text.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(row[1], width, y, text);
            y += 15;
        }
        canvas.drawLine(0, y - 8, width, y - 8, text);
    }
}
