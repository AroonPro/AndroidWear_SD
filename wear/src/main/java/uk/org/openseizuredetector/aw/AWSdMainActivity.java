package uk.org.openseizuredetector.aw;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.ViewStub;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.Toast;

import uk.org.openseizuredetector.openseizuredetector.EncryptedSettingsManager;
import uk.org.openseizuredetector.openseizuredetector.OsdUtil;

/**
 * AWSdMainActivity - en_GB
 * Forensic UI management with lazy-loading via ViewStub and zero-leak handler binding.
 */
public class AWSdMainActivity extends Activity {
    private static final String TAG = "AWSdMainActivity";
    private static final String PREF_SELECTED_PROFILE = "selected_profile";

    private Spinner mProfileSpinner;
    private Switch mAutoStartSwitch;
    private OsdUtil mUtil;
    private EncryptedSettingsManager mSettingsManager;
    private long lastPress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wear_app_main);
        
        mUtil = new OsdUtil(getApplicationContext(), new Handler(Looper.getMainLooper()));
        mSettingsManager = new EncryptedSettingsManager(this);
        
        final ViewStub stub = findViewById(R.id.watch_view_stub);
        if (stub != null) {
            if (getResources().getConfiguration().isScreenRound()) {
                stub.setLayoutResource(R.layout.round_activity_wear_app_main);
            } else {
                stub.setLayoutResource(R.layout.rect_activity_wear_app_main);
            }
            
            try {
                View inflated = stub.inflate();
                bindViews(inflated);
            } catch (Exception e) {
                bindViews(findViewById(android.R.id.content));
            }
        }
    }

    private void bindViews(View root) {
        mProfileSpinner = root.findViewById(R.id.profileSpinner);
        if (mProfileSpinner != null) setupProfileSpinner();

        mAutoStartSwitch = root.findViewById(R.id.switch_autostart);
        if (mAutoStartSwitch != null) {
            mAutoStartSwitch.setChecked(mSettingsManager.isAutoStartEnabled());
            mAutoStartSwitch.setOnCheckedChangeListener((v, checked) -> mSettingsManager.setAutoStart(checked));
        }

        View btnBattery = root.findViewById(R.id.btn_request_battery);
        if (btnBattery != null) {
            btnBattery.setOnClickListener(v -> requestIgnoreBatteryOptimizations());
        }
    }

    private void requestIgnoreBatteryOptimizations() {
        Intent intent = new Intent();
        String packageName = getPackageName();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "Battery optimization already disabled", Toast.LENGTH_SHORT).show();
        } else {
            intent.setAction(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + packageName));
            startActivity(intent);
        }
    }

    private void setupProfileSpinner() {
        final String[] profiles = { "Hyper", "Standard" };
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, profiles);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mProfileSpinner.setAdapter(adapter);

        final SharedPreferences prefs = mUtil.getPrefs();
        mProfileSpinner.setSelection(prefs.getInt(PREF_SELECTED_PROFILE, 0));

        mProfileSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                prefs.edit().putInt(PREF_SELECTED_PROFILE, position).apply();
                updateThresholds(position);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void updateThresholds(int position) {
        SharedPreferences.Editor editor = mUtil.getPrefs().edit();
        if (position == 0) {
            editor.putInt("alarm_threshold", 15).putInt("alarm_ratio_threshold", 4);
        } else {
            editor.putInt("alarm_threshold", 80).putInt("alarm_ratio_threshold", 12);
        }
        editor.apply();
    }

    @Override
    public void onBackPressed() {
        long now = System.currentTimeMillis();
        if (now - lastPress > 2000) {
            Toast.makeText(this, "Press back again to exit", Toast.LENGTH_SHORT).show();
            lastPress = now;
        } else {
            finish();
        }
    }
}
