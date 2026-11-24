package com.kozlu.printdriver;

import android.content.Context;
import android.os.SystemClock;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

/** Yazıcının 9100 portuna ham TCP bağlantısı. Ana iş parçacığında kullanılmamalıdır. */
final class PrinterConnection implements Closeable {

    /** Wi-Fi kısa süreli koptuğunda bağlantı için beklenecek en uzun süre. */
    static final long MAX_CONNECT_WAIT_MS = 30000;

    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final int RETRY_DELAY_MS = 1000;
    private static final int STATUS_TIMEOUT_MS = 2000;
    private static final int DONE_TIMEOUT_MS = 20000;

    private final Socket socket;
    private final int attempts;

    private PrinterConnection(Socket socket, int attempts) {
        this.socket = socket;
        this.attempts = attempts;
    }

    /**
     * Bağlantıyı {@code maxWaitMs} dolana kadar yeniden dener. Yalnızca bağlantı kurma aşaması
     * tekrarlanır; veri gönderildikten sonra tekrar denemek aynı faturanın iki kez basılmasına
     * yol açabilir.
     */
    static PrinterConnection open(PrinterSettings settings, long maxWaitMs)
            throws IOException {
        long deadline = SystemClock.elapsedRealtime() + maxWaitMs;
        for (int attempt = 1; ; attempt++) {
            Socket socket = new Socket();
            try {
                socket.connect(new InetSocketAddress(settings.host, settings.port),
                        CONNECT_TIMEOUT_MS);
                return new PrinterConnection(socket, attempt);
            } catch (IOException e) {
                socket.close();
                if (SystemClock.elapsedRealtime() + RETRY_DELAY_MS >= deadline) {
                    throw e;
                }
                SystemClock.sleep(RETRY_DELAY_MS);
            }
        }
    }

    static String describeConnectError(Context context, PrinterSettings settings,
            IOException error) {
        if (error instanceof UnknownHostException) {
            return context.getString(R.string.printer_unknown_host, settings.host);
        }
        String message = String.valueOf(error.getMessage());
        int text = message.contains("ECONNREFUSED")
                ? R.string.printer_refused : R.string.printer_unreachable;
        return context.getString(text, settings.host, settings.port);
    }

    int attempts() {
        return attempts;
    }

    /**
     * ESC/POS anlık durumunu sorar (DLE EOT n).
     *
     * @return durum baytı; yazıcı yanıt vermezse -1
     */
    int queryStatus(int n) throws IOException {
        write(new byte[]{0x10, 0x04, (byte) n});
        return readMasked(STATUS_TIMEOUT_MS, 0x93, 0x12);
    }

    /**
     * Yazıcının basmaya hazır olup olmadığını sorar.
     *
     * @return sorunu açıklayan metin kaynağı; hazırsa 0
     */
    int findProblem() throws IOException {
        int offlineCause = queryStatus(2);
        int paper = queryStatus(4);
        if (offlineCause < 0 || paper < 0) {
            return R.string.printer_no_reply;
        }
        if ((paper & 0x60) != 0 || (offlineCause & 0x20) != 0) {
            return R.string.printer_no_paper;
        }
        if ((offlineCause & 0x04) != 0) {
            return R.string.printer_cover_open;
        }
        if ((offlineCause & 0x40) != 0) {
            return R.string.printer_error;
        }
        return 0;
    }

    /**
     * GS r 1 gönderip yanıtını bekler. Bu komut sırayla işlendiğinden yanıt,
     * önceki verinin yazıcı tarafından işlendiğini gösterir.
     */
    boolean awaitProcessed() throws IOException {
        write(new byte[]{0x1D, 0x72, 0x01});
        return readMasked(DONE_TIMEOUT_MS, 0x90, 0x00) != -1;
    }

    void write(byte[] data) throws IOException {
        OutputStream out = socket.getOutputStream();
        out.write(data);
        out.flush();
    }

    /**
     * Beklenen kalıba uyan ilk baytı okur. Resim verisi içinde rastlantısal bir DLE EOT dizisi
     * fazladan yanıt doğurabileceğinden uymayan baytlar atlanır.
     */
    private int readMasked(int timeoutMs, int mask, int expected) throws IOException {
        InputStream in = socket.getInputStream();
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        long remaining;
        while ((remaining = deadline - SystemClock.elapsedRealtime()) > 0) {
            socket.setSoTimeout((int) remaining);
            try {
                int value = in.read();
                if (value == -1 || (value & mask) == expected) {
                    return value;
                }
            } catch (SocketTimeoutException e) {
                return -1;
            }
        }
        return -1;
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
