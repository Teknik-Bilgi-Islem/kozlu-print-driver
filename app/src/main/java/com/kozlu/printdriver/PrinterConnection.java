package com.kozlu.printdriver;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import com.gprinter.bean.PrinterDevices;
import com.gprinter.io.EthernetPort;
import com.gprinter.utils.CallbackListener;
import com.gprinter.utils.Command;
import com.gprinter.utils.ConnMethod;
import com.gprinter.utils.LogUtils;

import java.io.Closeable;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.util.ArrayDeque;

/**
 * Yazıcıya Gainscha SDK'sının {@link EthernetPort} sınıfıyla bağlanır. Ana iş parçacığında
 * kullanılmamalıdır; yazıcının yanıtları SDK tarafından ana iş parçacığına iletildiği için o
 * iş parçacığı da meşgul tutulmamalıdır.
 */
final class PrinterConnection implements Closeable {

    /** Wi-Fi kısa süreli koptuğunda bağlantı için beklenecek en uzun süre. */
    static final long MAX_CONNECT_WAIT_MS = 30000;

    private static final int RETRY_DELAY_MS = 1000;
    private static final int DONE_TIMEOUT_MS = 20000;
    /** Raster baskı için temkinli alt sınır; gerçek hız genelde bunun birkaç katıdır. */
    private static final int MIN_PRINT_SPEED_MM_PER_S = 40;
    private static final int MAX_DONE_TIMEOUT_MS = 300000;

    /** GS r 1: yazıcı önündeki her şeyi işleyince kağıt durumunu yanıtlar. */
    private static final byte[] SYNC = {0x1D, 0x72, 0x01};
    private static final int MAX_PENDING_SYNCS = 2;
    /** Bir parçanın onayı için; kağıt bitip değiştirilirken de beklenebilsin diye uzun tutulur. */
    private static final int SYNC_TIMEOUT_MS = 60000;

    /** SDK durum sorgusunun sonuçları (PrinterState.resolveData, ESC). */
    private static final int STATUS_NO_REPLY = -1;
    private static final int STATUS_NO_PAPER = -2;
    private static final int STATUS_COVER_OPEN = -3;
    private static final int STATUS_ERROR = -4;

    private static final String TAG = "PrinterConnection";

    static {
        // SDK her okumayı ve her saniyeki ping'i loglar; kendi loglarımız yeterli.
        LogUtils.init(false);
    }

    private final EthernetPort port;
    /** SDK'nın soketi; alınamadıysa null. */
    private final Socket socket;
    private final Replies replies;
    private final int attempts;
    /** writePaced ile gönderilip yanıtı henüz okunmamış GS r 1 sayısı. */
    private int pendingSyncs;

    private PrinterConnection(EthernetPort port, Socket socket, Replies replies, int attempts) {
        this.port = port;
        this.socket = socket;
        this.replies = replies;
        this.attempts = attempts;
    }

    /**
     * Bağlantıyı {@code maxWaitMs} dolana kadar yeniden dener. Yalnızca bağlantı kurma aşaması
     * tekrarlanır; veri gönderildikten sonra tekrar denemek aynı faturanın iki kez basılmasına
     * yol açabilir.
     */
    static PrinterConnection open(PrinterSettings settings, long maxWaitMs)
            throws IOException {
        // SDK bağlantı hatasının nedenini döndürmez; adresi çözülemeyen yazıcıyı burada ayırırız.
        InetAddress.getByName(settings.host);
        long deadline = SystemClock.elapsedRealtime() + maxWaitMs;
        for (int attempt = 1; ; attempt++) {
            Replies replies = new Replies();
            // Komut dili baştan verilir: verilmezse SDK yazıcıya TSC, CPCL ve ZPL sorguları da
            // gönderir ve ESC/POS yazıcı bunları metin olarak basabilir.
            PrinterDevices device = new PrinterDevices.Build()
                    .setConnMethod(ConnMethod.WIFI)
                    .setIp(settings.host)
                    .setPort(settings.port)
                    .setCommand(Command.ESC)
                    .setCallbackListener(replies)
                    .build();
            EthernetPort port = new EthernetPort(device);
            if (port.openPort()) {
                PrinterConnection connection =
                        new PrinterConnection(port, tune(port), replies, attempt);
                replies.owner = connection;
                return connection;
            }
            port.closePort();
            if (SystemClock.elapsedRealtime() + RETRY_DELAY_MS >= deadline) {
                throw new IOException("Could not connect to " + settings.host + ":"
                        + settings.port);
            }
            SystemClock.sleep(RETRY_DELAY_MS);
        }
    }

    /**
     * SDK'nın iki varsayılanını değiştirir; SDK bunlar için ayar sunmadığından yansıma kullanılır.
     * Başarısız olursa baskı yine yapılır, yalnızca kesintilere karşı daha savunmasız kalır.
     * <ul>
     * <li>Nagle kapatılır: her raster komutu tek ağ paketinde gitmelidir (bkz. EscPos#BAND_ROWS).
     * <li>Ping izleyicisi durdurulur: SDK yazıcıya her saniye ping atar ve iki saniye yanıt
     * alamazsa bağlantıyı kapatır. Baskının ortasındaki kısa bir Wi-Fi kesintisinde bu, yazıcıyı
     * bir resim komutunun ortasında bırakır; TCP ise böyle bir kesintiyi kayıpsız atlatır.
     * </ul>
     *
     * @return SDK'nın soketi; alınamazsa null
     */
    private static Socket tune(EthernetPort port) {
        Socket socket = null;
        try {
            Field socketField = EthernetPort.class.getDeclaredField("mSocket");
            socketField.setAccessible(true);
            socket = (Socket) socketField.get(port);
            socket.setTcpNoDelay(true);
        } catch (ReflectiveOperationException | RuntimeException | IOException e) {
            Log.w(TAG, "Could not disable Nagle in the SDK socket", e);
        }
        try {
            Field pingField = EthernetPort.class.getDeclaredField("pingReader");
            pingField.setAccessible(true);
            Thread ping = (Thread) pingField.get(port);
            if (ping != null) {
                Method cancel = ping.getClass().getDeclaredMethod("cancel");
                cancel.setAccessible(true);
                cancel.invoke(ping);
                ping.interrupt();
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "Could not stop the SDK ping monitor", e);
        }
        return socket;
    }

    static String describeConnectError(Context context, PrinterSettings settings,
            IOException error) {
        if (error instanceof UnknownHostException) {
            return context.getString(R.string.printer_unknown_host, settings.host);
        }
        return context.getString(R.string.printer_unreachable, settings.host, settings.port);
    }

    int attempts() {
        return attempts;
    }

    /**
     * Yazıcının basmaya hazır olup olmadığını SDK'nın durum sorgusuyla (DLE EOT 2) öğrenir.
     *
     * @return sorunu açıklayan metin kaynağı; hazırsa 0
     */
    int findProblem() throws IOException {
        int status = port.getPrinterStatus(Command.ESC);
        // Yanıt ana iş parçacığı üzerinden bize de gelir; onay sayımına karışmasın.
        replies.clear();
        switch (status) {
            case 0:
                return 0;
            case STATUS_NO_REPLY:
                return R.string.printer_no_reply;
            case STATUS_NO_PAPER:
                return R.string.printer_no_paper;
            case STATUS_COVER_OPEN:
                return R.string.printer_cover_open;
            case STATUS_ERROR:
                return R.string.printer_error;
            default:
                // Hata biti taşımayan farklı bir durum baytı (ör. besleme tuşu basılı).
                Log.i(TAG, "Printer status 0x" + Integer.toHexString(status) + ", treated as ready");
                return 0;
        }
    }

    /**
     * {@code rows} satırlık çıktının basılması için beklenecek süre. Yazıcı GS r 1'i ancak
     * önündeki her şeyi bastıktan sonra yanıtlar; 300 DPI'da 600 mm'lik bir fatura ~7000 satırdır
     * ve sabit bir süre uzun işlerde, yazıcı sorunsuz basarken "onaylamadı" uyarısına yol açar.
     */
    static int doneTimeoutMs(long rows) {
        long lengthMm = rows * 254 / (PrinterConfig.DPI * 10L);
        long timeout = DONE_TIMEOUT_MS + lengthMm * 1000 / MIN_PRINT_SPEED_MM_PER_S;
        return (int) Math.min(timeout, MAX_DONE_TIMEOUT_MS);
    }

    /** Kısa çıktılar (test sayfası) için varsayılan süreyle bekler. */
    boolean awaitProcessed() throws IOException {
        return awaitProcessed(DONE_TIMEOUT_MS);
    }

    /**
     * GS r 1 gönderip yanıtını bekler. Bu komut sırayla işlendiğinden yanıt,
     * önceki verinin yazıcı tarafından işlendiğini gösterir.
     */
    boolean awaitProcessed(int timeoutMs) throws IOException {
        long start = SystemClock.elapsedRealtime();
        write(SYNC);
        // Önce writePaced'den kalan yanıtlar gelir; sonuncusu bu komutunkidir.
        int reply = -1;
        for (int i = pendingSyncs; i >= 0; i--) {
            int remaining = (int) (start + timeoutMs - SystemClock.elapsedRealtime());
            reply = remaining > 0 ? readSyncReply(remaining) : -1;
            if (reply == -1) {
                break;
            }
            pendingSyncs = Math.max(0, pendingSyncs - 1);
        }
        long elapsed = SystemClock.elapsedRealtime() - start;
        if (reply == -1) {
            Log.w(TAG, "No completion reply after " + elapsed + " ms (limit " + timeoutMs + ")");
            return false;
        }
        Log.i(TAG, "Completion reply 0x" + Integer.toHexString(reply) + " after " + elapsed
                + " ms (limit " + timeoutMs + ")");
        return true;
    }

    /**
     * Bir parçayı yazıcının işleme hızına göre gönderir. Her parçanın ardından GS r 1 gider ve
     * yazıcıda en fazla {@link #MAX_PENDING_SYNCS} onaylanmamış parça bekler. Tamamını tek
     * seferde göndermek (SDK'nın writePDFToEsc'i böyle yapar), yazıcının ağ modülünün tamponunu
     * taşırıp bayt kaybettirebilir; tek bir kayıp bayt resmin geri kalanını anlamsız metin olarak
     * bastırır.
     *
     * @param chunk komut sınırında biten veri; GS r 1 bir resmin ortasına düşmemelidir
     */
    void writePaced(byte[] chunk) throws IOException {
        while (pendingSyncs >= MAX_PENDING_SYNCS) {
            if (readSyncReply(SYNC_TIMEOUT_MS) == -1) {
                throw new IOException("Printer stopped acknowledging data");
            }
            pendingSyncs--;
        }
        write(chunk);
        write(SYNC);
        pendingSyncs++;
    }

    void write(byte[] data) throws IOException {
        if (!port.writeDataImmediately(data)) {
            throw new IOException("Printer connection is closed");
        }
    }

    /**
     * GS r 1 yanıtını bekler. Resim verisi içinde rastlantısal bir DLE EOT dizisi fazladan
     * yanıt doğurabileceğinden, kalıba uymayan baytlar (ör. 0x12 gibi DLE EOT yanıtları) atlanır.
     */
    private int readSyncReply(int timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        long remaining;
        while ((remaining = deadline - SystemClock.elapsedRealtime()) > 0) {
            int value = replies.take(remaining);
            if (value == Replies.CLOSED) {
                Log.w(TAG, "Printer closed the connection while waiting for a reply");
                return -1;
            }
            if (value == -1) {
                return -1;
            }
            if ((value & 0x90) == 0) {
                return value;
            }
            Log.d(TAG, "Skipped reply byte 0x" + Integer.toHexString(value));
        }
        return -1;
    }

    /** Birden çok kez ve herhangi bir iş parçacığından çağrılabilir. */
    @Override
    public void close() {
        port.closePort();
        // closePort akışları kapatırken hata alırsa soketi kapatmadan döner.
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException e) {
                Log.w(TAG, "Could not close socket", e);
            }
        }
    }

    /**
     * SDK'nın okuma iş parçacığı yazıcıdan gelen baytları ana iş parçacığında bu dinleyiciye
     * verir; baskı iş parçacığı onları buradan bekler. Dinleyici her zaman verilmelidir: SDK
     * gelen veriyi dinleyicinin varlığına bakmadan iletir.
     */
    private static final class Replies implements CallbackListener {

        static final int CLOSED = -2;

        private final ArrayDeque<Integer> bytes = new ArrayDeque<>();
        private boolean disconnected;
        volatile PrinterConnection owner;

        synchronized void clear() {
            bytes.clear();
        }

        /** @return sonraki bayt; süre dolarsa -1, bağlantı koptuysa {@link #CLOSED} */
        synchronized int take(long timeoutMs) {
            long deadline = SystemClock.elapsedRealtime() + timeoutMs;
            long remaining;
            while (bytes.isEmpty() && !disconnected
                    && (remaining = deadline - SystemClock.elapsedRealtime()) > 0) {
                try {
                    wait(remaining);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return -1;
                }
            }
            if (!bytes.isEmpty()) {
                return bytes.poll();
            }
            return disconnected ? CLOSED : -1;
        }

        @Override
        public synchronized void onReceive(byte[] data) {
            for (byte b : data) {
                bytes.add(b & 0xFF);
            }
            notifyAll();
        }

        @Override
        public void onDisconnect() {
            boolean first;
            synchronized (this) {
                first = !disconnected;
                disconnected = true;
                notifyAll();
            }
            // Yazıcı bağlantıyı kapatınca SDK'nın okuma iş parçacığı port kapanana kadar boşa
            // döner ve bu bildirimi tekrar tekrar gönderir; portu hemen kapatırız.
            PrinterConnection connection = owner;
            if (first && connection != null) {
                new Thread(connection::close).start();
            }
        }

        @Override
        public void onConnecting() {
        }

        @Override
        public void onCheckCommand() {
        }

        @Override
        public void onSuccess(PrinterDevices printerDevices) {
        }

        @Override
        public void onFailure() {
        }
    }
}
