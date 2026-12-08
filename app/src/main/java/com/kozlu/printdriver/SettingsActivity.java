package com.kozlu.printdriver;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.preference.EditTextPreference;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.provider.Settings;
import android.widget.Toast;

import java.util.function.Predicate;

@SuppressWarnings("deprecation") // Ek kütüphane gerektirmeyen çerçeve tercihleri yeterli.
public class SettingsActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.settings);
        if (getActionBar() != null) {
            getActionBar().setDisplayHomeAsUpEnabled(true);
        }
        if (savedInstanceState == null) {
            getFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new SettingsFragment())
                    .commit();
        }
    }

    public static class SettingsFragment extends PreferenceFragment {

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            addPreferencesFromResource(R.xml.preferences);
            validate(PrinterSettings.KEY_HOST, PrinterSettings::isValidHost,
                    R.string.invalid_host);
            validate(PrinterSettings.KEY_PORT, PrinterSettings::isValidPort,
                    R.string.invalid_port);
            findPreference(PrinterSettings.KEY_RUN_IN_BACKGROUND)
                    .setOnPreferenceChangeListener((preference, newValue) -> {
                        // Yeni değer bu dinleyiciden sonra kaydedilir.
                        getView().post(() -> KeepAliveService.sync(
                                preference.getContext().getApplicationContext()));
                        return true;
                    });
        }

        @Override
        public void onResume() {
            super.onResume();
            Preference battery = findPreference("battery");
            boolean ignoring = getActivity().getSystemService(PowerManager.class)
                    .isIgnoringBatteryOptimizations(getActivity().getPackageName());
            battery.setEnabled(!ignoring);
            battery.setSummary(ignoring
                    ? R.string.settings_battery_off : R.string.settings_battery_on);
            battery.setOnPreferenceClickListener(preference -> {
                requestIgnoreBatteryOptimizations();
                return true;
            });
        }

        @SuppressLint("BatteryLife") // Kurum içi dağıtım; yazıcının her an hazır olması gerekir.
        private void requestIgnoreBatteryOptimizations() {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getActivity().getPackageName())));
        }

        private void validate(String key, Predicate<String> valid, int errorText) {
            EditTextPreference preference = (EditTextPreference) findPreference(key);
            preference.setSummary(preference.getText());
            preference.setOnPreferenceChangeListener((p, newValue) -> {
                String value = (String) newValue;
                if (!valid.test(value)) {
                    Toast.makeText(getActivity(), errorText, Toast.LENGTH_LONG).show();
                    return false;
                }
                p.setSummary(value);
                return true;
            });
        }
    }
}
