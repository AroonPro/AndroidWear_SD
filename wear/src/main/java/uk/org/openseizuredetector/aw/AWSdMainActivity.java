package uk.org.openseizuredetector.aw;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewStub;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.lifecycle.Observer;

import java.util.ArrayList;
import java.util.List;

import uk.org.openseizuredetector.openseizuredetector.EncryptedSettingsManager;
import uk.org.openseizuredetector.openseizuredetector.data.SdData;
import uk.org.openseizuredetector.openseizuredetector.data.Profile;
import uk.org.openseizuredetector.openseizuredetector.utils.OsdUtil;

/**
 * AWSdMainActivity - Dynamic Profiles and Tunnel Monitoring.
 */
public class AWSdMainActivity extends Activity {
    private Spinner mProfileSpinner;
    private Switch mAutoStartSwitch;
    private TextView mTvStatus, mTvHr, mTvSpO2, mTvBattWatch, mTvBattPhone, mTvSshStatus;
    private Button mBtnSshRelink;
    
    private OsdUtil mUtil;
    private EncryptedSettingsManager mSettingsManager;
    private List<Profile> mProfiles;

    // Constants for colors
    private static final int COLOR_WHITE = 0xFFFFFFFF;
    private static final int COLOR_AMBER = 0xFFFFC107;
    private static final int COLOR_RED = 0xFFFF5252;
    private static final int COLOR_GREEN = 0xFF00FF00;

    private static final String ACTION_RESTART_SSH = "RESTART_SSH";

    private final Observer<SdData> mDataObserver = sdData -> { if (sdData != null) updateUi(sdData); };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wear_app_main);
        
        mUtil = new OsdUtil(getApplicationContext(), new Handler(Looper.getMainLooper()));
        mSettingsManager = new EncryptedSettingsManager(this);
        
        final ViewStub stub = findViewById(R.id.watch_view_stub);
        if (stub != null) {
            stub.setLayoutResource(getResources().getConfiguration().isScreenRound() ? R.layout.round_activity_wear_app_main : R.layout.rect_activity_wear_app_main);
            try { bindViews(stub.inflate()); } catch (Exception e) { bindViews(findViewById(android.R.id.content)); }
        }
    }

    @Override protected void onResume() { super.onResume(); WearSdService.dataLiveData.observeForever(mDataObserver); }
    @Override protected void onPause() { super.onPause(); WearSdService.dataLiveData.removeObserver(mDataObserver); }

    private void bindViews(View root) {
        mTvStatus = root.findViewById(R.id.tv_status);
        mTvHr = root.findViewById(R.id.tv_hr);
        mTvSpO2 = root.findViewById(R.id.tv_spo2);
        mTvBattWatch = root.findViewById(R.id.tv_batt_watch);
        mTvBattPhone = root.findViewById(R.id.tv_batt_phone);
        mTvSshStatus = root.findViewById(R.id.tv_ssh_status);
        mBtnSshRelink = root.findViewById(R.id.btn_ssh_relink);
        mProfileSpinner = root.findViewById(R.id.profileSpinner);
        mAutoStartSwitch = root.findViewById(R.id.switch_autostart);

        if (mProfileSpinner != null) setupProfileSpinner();
        if (mAutoStartSwitch != null) {
            mAutoStartSwitch.setChecked(mSettingsManager.isAutoStartEnabled());
            mAutoStartSwitch.setOnCheckedChangeListener((v, checked) -> mSettingsManager.setAutoStart(checked));
        }
        if (mBtnSshRelink != null) {
            mBtnSshRelink.setOnClickListener(v -> {
                startService(new Intent(this, WearSdService.class).setAction(ACTION_RESTART_SSH));
                Toast.makeText(this, getString(R.string.restarting_ssh), Toast.LENGTH_SHORT).show();
            });
        }
    }

    private void setupProfileSpinner() {
        mProfiles = mSettingsManager.getProfiles();
        List<String> names = new ArrayList<>();
        for (Profile p : mProfiles) names.add(p.name);

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mProfileSpinner.setAdapter(adapter);
        mProfileSpinner.setSelection(mSettingsManager.getSelectedProfileIndex());

        mProfileSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position != mSettingsManager.getSelectedProfileIndex()) {
                    mSettingsManager.setSelectedProfileIndex(position);
                    Profile p = mProfiles.get(position);
                    StringBuilder info = new StringBuilder(getString(R.string.profile_prefix)).append(p.name);
                    if (!p.osdAlarmActive) info.append(getString(R.string.osd_off));
                    if (p.cnnAlarmActive) info.append(getString(R.string.ml_on));
                    Toast.makeText(AWSdMainActivity.this, info.toString(), Toast.LENGTH_SHORT).show();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void updateUi(SdData data) {
        runOnUiThread(() -> {
            if (mTvStatus != null) {
                String statusStr = getString(R.string.status_prefix);
                int color = COLOR_WHITE;
                if (data.alarmState == 0) statusStr += getString(R.string.status_ok);
                else if (data.alarmState == 1) { statusStr += getString(R.string.status_warn); color = COLOR_AMBER; }
                else { statusStr += getString(R.string.status_alarm); color = COLOR_RED; }
                mTvStatus.setText(statusStr);
                mTvStatus.setTextColor(color);
            }
            if (mTvHr != null) {
                mTvHr.setText(getString(R.string.hr_prefix) + (int)data.mHR);
                int hrColor = COLOR_WHITE;
                if (data.alarmState == 1) hrColor = COLOR_AMBER;
                if (data.alarmState >= 2) hrColor = COLOR_RED;
                mTvHr.setTextColor(hrColor);
            }
            if (mTvSpO2 != null) {
                if (data.mO2Sat > 0) {
                    mTvSpO2.setVisibility(View.VISIBLE);
                    mTvSpO2.setText(getString(R.string.spo2_label) + (int)data.mO2Sat + getString(R.string.status_pct));
                } else {
                    mTvSpO2.setVisibility(View.GONE);
                }
            }
            if (mTvBattWatch != null) mTvBattWatch.setText(getString(R.string.batt_watch_label) + data.batteryPc + getString(R.string.status_pct));
            if (mTvBattPhone != null) mTvBattPhone.setText(getString(R.string.batt_phone_label) + data.phoneBatteryPc + getString(R.string.status_pct));
            if (mTvSshStatus != null) {
                mTvSshStatus.setText(getString(R.string.ssh_prefix) + (((data instanceof WearSdData) && ((WearSdData)data).sshActive) ? getString(R.string.ssh_on) : getString(R.string.ssh_off)));
                mTvSshStatus.setTextColor(((data instanceof WearSdData) && ((WearSdData)data).sshActive) ? COLOR_GREEN : COLOR_AMBER);
            }
        });
    }
}
