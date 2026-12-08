package com.kozlu.printdriver;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import java.io.IOException;

public class MainActivity extends Activity {

    private static final String TAG = "KozluMain";

    private TextView connectionStatus;
    private View statusDot;
    private Button checkButton;
    private Button testPageButton;

    private interface PrinterTask {
        Result run(PrinterConnection connection) throws IOException;
    }

    private static final class Result {

        final boolean ok;
        final String message;

        Result(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        connectionStatus = findViewById(R.id.connection_status);
        statusDot = findViewById(R.id.status_dot);
        checkButton = findViewById(R.id.check_connection);
        testPageButton = findViewById(R.id.print_test_page);
        checkButton.setOnClickListener(v -> runOnPrinter(this::checkConnection));
        testPageButton.setOnClickListener(v -> runOnPrinter(this::printTestPage));
        findViewById(R.id.print_sample).setOnClickListener(v -> printSample());
        findViewById(R.id.settings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        PrinterSettings settings = PrinterSettings.load(this);
        TextView info = findViewById(R.id.printer_info);
        info.setText(getString(R.string.printer_info, PrinterConfig.NAME,
                settings.host, settings.port, PrinterConfig.DPI));
        KeepAliveService.sync(this);
    }

    private void runOnPrinter(PrinterTask task) {
        PrinterSettings settings = PrinterSettings.load(this);
        setButtonsEnabled(false);
        showStatus(getString(R.string.checking), R.color.status_busy);
        new Thread(() -> {
            Result result = runTask(settings, task);
            Log.i(TAG, result.message);
            runOnUiThread(() -> {
                showStatus(result.message,
                        result.ok ? R.color.status_ok : R.color.status_error);
                setButtonsEnabled(true);
            });
        }).start();
    }

    private Result runTask(PrinterSettings settings, PrinterTask task) {
        PrinterConnection opened;
        try {
            opened = PrinterConnection.open(settings, PrinterConnection.MAX_CONNECT_WAIT_MS);
        } catch (IOException e) {
            Log.w(TAG, "Could not connect", e);
            return new Result(false, PrinterConnection.describeConnectError(this, settings, e));
        }
        try (PrinterConnection connection = opened) {
            int problem = connection.findProblem();
            return problem == 0 ? task.run(connection) : new Result(false, getString(problem));
        } catch (IOException e) {
            Log.w(TAG, "Printer task failed", e);
            return new Result(false, getString(R.string.job_interrupted));
        }
    }

    /** Yalnızca durum sorar, kağıda bir şey basmaz. */
    private Result checkConnection(PrinterConnection connection) {
        return new Result(true, getString(R.string.connection_ok, connection.attempts()));
    }

    private Result printTestPage(PrinterConnection connection) throws IOException {
        connection.write(TestPage.build());
        return connection.awaitProcessed()
                ? new Result(true, getString(R.string.test_page_done))
                : new Result(false, getString(R.string.job_unconfirmed));
    }

    private void showStatus(String message, int color) {
        connectionStatus.setText(message);
        statusDot.setBackgroundTintList(ColorStateList.valueOf(getColor(color)));
    }

    private void setButtonsEnabled(boolean enabled) {
        checkButton.setEnabled(enabled);
        testPageButton.setEnabled(enabled);
        float alpha = enabled ? 1f : 0.5f;
        checkButton.setAlpha(alpha);
        testPageButton.setAlpha(alpha);
    }

    private void printSample() {
        PrintAttributes attributes = new PrintAttributes.Builder()
                .setMediaSize(PrinterConfig.mediaSize(this,
                        PrinterSettings.load(this).paperLengthMm))
                .setResolution(PrinterConfig.resolution())
                .setMinMargins(PrinterConfig.margins())
                .setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME)
                .build();
        getSystemService(PrintManager.class)
                .print("Örnek fatura", new SampleInvoiceAdapter(this), attributes);
    }
}
