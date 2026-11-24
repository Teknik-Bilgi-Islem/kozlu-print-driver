package com.kozlu.printdriver;

import android.app.Activity;
import android.os.Bundle;
import android.preference.EditTextPreference;
import android.preference.PreferenceFragment;
import android.widget.Toast;

import java.util.function.Predicate;

@SuppressWarnings("deprecation") // Ek kütüphane gerektirmeyen çerçeve tercihleri yeterli.
public class SettingsActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.settings);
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
