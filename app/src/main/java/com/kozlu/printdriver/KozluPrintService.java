package com.kozlu.printdriver;

import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.print.PrintAttributes;
import android.print.PrintJobId;
import android.print.PrinterCapabilitiesInfo;
import android.print.PrinterId;
import android.print.PrinterInfo;
import android.printservice.PrintJob;
import android.printservice.PrintService;
import android.printservice.PrinterDiscoverySession;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Kozlu Yazıcı'yı Android yazdırma menüsüne ekler ve gelen PDF'i yazıcıya basar. */
public class KozluPrintService extends PrintService {

    private static final String TAG = "KozluPrintService";
    private static final String PRINTER_LOCAL_ID = "ga-f3300";

    /** Son gönderim yarıda kaldıysa sonraki iş önce yazıcıyı toparlar. */
    private static volatile boolean lastSendIncomplete;

    // PrintJob yalnızca ana iş parçacığında kullanılabilir; dosya ve ağ işi arka planda yapılır.
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<PrintJobId, ActiveJob> activeJobs = new HashMap<>();
    private ExecutorService executor;

    @Override
    public void onCreate() {
        super.onCreate();
        executor = Executors.newSingleThreadExecutor();
        Log.i(TAG, "Service created");
    }

    @Override
    public void onDestroy() {
        Log.i(TAG, "Service destroyed");
        executor.shutdown();
        super.onDestroy();
    }

    @Override
    protected PrinterDiscoverySession onCreatePrinterDiscoverySession() {
        return new DiscoverySession();
    }

    @Override
    protected void onPrintJobQueued(PrintJob job) {
        Log.i(TAG, "Job queued");
        ParcelFileDescriptor data = job.getDocument().getData();
        if (data == null) {
            job.fail(getString(R.string.job_no_document));
            return;
        }
        if (!job.start()) {
            return;
        }
        PrintJobId id = job.getId();
        int copies = Math.max(1, job.getInfo().getCopies());
        PrinterSettings settings = PrinterSettings.load(this);
        ActiveJob active = new ActiveJob();
        activeJobs.put(id, active);
        executor.execute(() -> {
            String failure = print(data, copies, settings, active);
            mainHandler.post(() -> {
                activeJobs.remove(id);
                finish(job, failure);
            });
        });
    }

    @Override
    protected void onRequestCancelPrintJob(PrintJob job) {
        ActiveJob active = activeJobs.get(job.getId());
        if (active != null) {
            active.cancel();
        }
        job.cancel();
    }

    private void finish(PrintJob job, String failure) {
        if (job.isCancelled()) {
            return;
        }
        if (failure == null) {
            job.complete();
        } else {
            job.fail(failure);
        }
    }

    /** @return hata açıklaması; başarılıysa null */
    private String print(ParcelFileDescriptor data, int copies, PrinterSettings settings,
            ActiveJob active) {
        File pdf = null;
        try {
            pdf = File.createTempFile("job", ".pdf", getCacheDir());
            save(data, pdf);
            byte[] rows = PdfRasterizer.rasterize(pdf, settings.blackThreshold);
            if (rows.length == 0) {
                return getString(R.string.job_empty);
            }
            List<byte[]> document = EscPos.document(rows, PrinterConfig.ROW_BYTES, settings.cut);
            int rowCount = rows.length / PrinterConfig.ROW_BYTES;
            Log.i(TAG, "Rendered " + rowCount + " rows in " + document.size() + " chunks, copies="
                    + copies);
            return send(document, rowCount, copies, settings, active);
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Print job failed", e);
            return getString(R.string.job_bad_document);
        } finally {
            // Faturalar tablette birikmesin.
            if (pdf != null) {
                pdf.delete();
            }
        }
    }

    private String send(List<byte[]> document, int rowCount, int copies, PrinterSettings settings,
            ActiveJob active) {
        PrinterConnection opened;
        try {
            opened = PrinterConnection.open(settings, PrinterConnection.MAX_CONNECT_WAIT_MS);
        } catch (IOException e) {
            Log.w(TAG, "Could not connect", e);
            return PrinterConnection.describeConnectError(this, settings, e);
        }
        boolean sending = false;
        try (PrinterConnection connection = opened) {
            active.attach(connection);
            int problem = connection.findProblem();
            if (problem != 0) {
                return getString(problem);
            }
            boolean recover = lastSendIncomplete;
            sending = true;
            lastSendIncomplete = true;
            if (recover) {
                connection.write(EscPos.recovery(PrinterConfig.ROW_BYTES, settings.cut));
            }
            for (int i = 0; i < copies; i++) {
                for (byte[] chunk : document) {
                    connection.writePaced(chunk);
                }
            }
            if (!connection.awaitProcessed(
                    PrinterConnection.doneTimeoutMs((long) rowCount * copies))) {
                return getString(R.string.job_unconfirmed);
            }
            lastSendIncomplete = false;
            Log.i(TAG, "Printed, connected on attempt " + connection.attempts());
            return null;
        } catch (IOException e) {
            Log.w(TAG, "Connection lost, sending=" + sending, e);
            return sending ? getString(R.string.job_interrupted)
                    : getString(R.string.printer_unreachable, settings.host, settings.port);
        }
    }

    private static void save(ParcelFileDescriptor data, File file) throws IOException {
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(data);
             OutputStream out = new FileOutputStream(file)) {
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        }
    }

    private PrinterInfo printerInfo() {
        PrinterId id = generatePrinterId(PRINTER_LOCAL_ID);
        PrinterSettings settings = PrinterSettings.load(this);
        PrinterCapabilitiesInfo.Builder capabilities = new PrinterCapabilitiesInfo.Builder(id)
                .addResolution(PrinterConfig.resolution(), true)
                .setColorModes(PrintAttributes.COLOR_MODE_MONOCHROME,
                        PrintAttributes.COLOR_MODE_MONOCHROME)
                .setMinMargins(PrinterConfig.margins());
        for (int lengthMm : PrinterConfig.PAPER_LENGTHS_MM) {
            capabilities.addMediaSize(PrinterConfig.mediaSize(this, lengthMm),
                    lengthMm == settings.paperLengthMm);
        }
        return new PrinterInfo.Builder(id, getString(R.string.app_name), PrinterInfo.STATUS_IDLE)
                .setDescription(PrinterConfig.NAME + " — " + settings.host)
                .setCapabilities(capabilities.build())
                .build();
    }

    /** İptal, ana iş parçacığından gelir; takılı kalan gönderimi soketi kapatarak keser. */
    private static final class ActiveJob {

        private boolean cancelled;
        private PrinterConnection connection;

        synchronized void attach(PrinterConnection opened) throws IOException {
            if (cancelled) {
                throw new IOException("cancelled");
            }
            connection = opened;
        }

        synchronized void cancel() {
            cancelled = true;
            PrinterConnection opened = connection;
            if (opened != null) {
                new Thread(() -> {
                    try {
                        opened.close();
                    } catch (IOException e) {
                        Log.w(TAG, "Could not close connection", e);
                    }
                }).start();
            }
        }
    }

    private class DiscoverySession extends PrinterDiscoverySession {

        @Override
        public void onStartPrinterDiscovery(List<PrinterId> priorityList) {
            Log.i(TAG, "Discovery started");
            addPrinters(Collections.singletonList(printerInfo()));
        }

        @Override
        public void onStopPrinterDiscovery() {
        }

        @Override
        public void onValidatePrinters(List<PrinterId> printerIds) {
            // Yanıtlanmazsa daha önce kullanılmış yazıcı listede kullanılamaz görünebilir.
            Log.i(TAG, "Validating printers");
            addPrinters(Collections.singletonList(printerInfo()));
        }

        @Override
        public void onStartPrinterStateTracking(PrinterId printerId) {
            Log.i(TAG, "Tracking printer");
            addPrinters(Collections.singletonList(printerInfo()));
        }

        @Override
        public void onStopPrinterStateTracking(PrinterId printerId) {
        }

        @Override
        public void onDestroy() {
        }
    }
}
