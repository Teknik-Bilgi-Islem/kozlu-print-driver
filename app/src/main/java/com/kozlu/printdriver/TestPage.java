package com.kozlu.printdriver;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import java.io.ByteArrayOutputStream;

/**
 * Gerçek baskı genişliğini ve çözünürlüğü ölçmek için test sayfası.
 * Sağ kenarı görünen en geniş kutu, satır başına basılabilen nokta sayısını verir.
 */
final class TestPage {

    private static final int[] WIDTHS = {576, 640, 720, 800, 832, 848, 864, 880};

    private TestPage() {
    }

    static byte[] build() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        append(out, EscPos.INIT);
        append(out, EscPos.raster(header()));
        for (int width : WIDTHS) {
            append(out, EscPos.raster(box(width)));
        }
        append(out, EscPos.FEED_AND_CUT);
        return out.toByteArray();
    }

    private static Bitmap header() {
        Bitmap bitmap = blank(576, 280);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = paint(44);
        canvas.drawText("KOZLU YAZICI TEST", 10, 50, paint);
        paint.setTextSize(36);
        canvas.drawText("Türkçe: ÇĞİÖŞÜ çğıöşü", 10, 105, paint);
        paint.setTextSize(28);
        canvas.drawText("Siyah çubuk 300 nokta:", 10, 160, paint);
        canvas.drawRect(10, 175, 310, 205, paint);
        canvas.drawText("25,4 mm ise 300 dpi, 37,5 mm ise 203 dpi", 10, 250, paint);
        return bitmap;
    }

    private static Bitmap box(int width) {
        Bitmap bitmap = blank(width, 64);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = paint(32);
        canvas.drawText(width + " nokta", 20, 42, paint);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(String.valueOf(width), width - 20, 42, paint);
        canvas.drawRect(0, 4, width, 8, paint);
        canvas.drawRect(0, 56, width, 60, paint);
        canvas.drawRect(0, 4, 6, 60, paint);
        canvas.drawRect(width - 6, 4, width, 60, paint);
        return bitmap;
    }

    private static Bitmap blank(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.WHITE);
        return bitmap;
    }

    private static Paint paint(float textSize) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.BLACK);
        paint.setTextSize(textSize);
        return paint;
    }

    private static void append(ByteArrayOutputStream out, byte[] data) {
        out.write(data, 0, data.length);
    }
}
