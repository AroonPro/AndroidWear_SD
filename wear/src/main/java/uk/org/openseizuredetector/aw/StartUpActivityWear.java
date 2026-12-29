package uk.org.openseizuredetector.aw;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.IBinder;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Observer;
import androidx.wear.widget.drawer.WearableActionDrawerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import uk.org.openseizuredetector.openseizuredetector.utils.OsdUtil;
import uk.org.openseizuredetector.openseizuredetector.data.SdData;
import uk.org.openseizuredetector.openseizuredetector.SdServer;
import uk.org.openseizuredetector.openseizuredetector.EncryptedSettingsManager;

public class StartUpActivityWear extends AppCompatActivity implements View.OnClickListener {

    private static final String TAG = "StartUpActivityWear";
    private android.widget.TextView mTextView, mAlarmText, mTimeTv, mVersionTv;
    private View mStatusDot, mVersionHeader, mControls;
    private OsdUtil mUtil;
    private EncryptedSettingsManager mSettingsManager;
    private WearSdService aWSdService;
    private boolean isBound = false;
    private long mLastBackPressTime = 0;
    private Intent mServiceIntent;
    private ActivityResultLauncher<String[]> mForegroundPermissionLauncher;
    private ActivityResultLauncher<String[]> mBackgroundPermissionLauncher;

    private final SimpleDateFormat mTimeFormat = new SimpleDateFormat("HH:mm", Locale.US);
    private final Observer<SdData> mDataObserver = data -> { if (data != null) updateUiStatus(data); };

    private final OnBackPressedCallback mBackCallback = new OnBackPressedCallback(true) {
        @Override public void handleOnBackPressed() {
            if (System.currentTimeMillis() - mLastBackPressTime < 2000) finishAffinity();
            else {
                mLastBackPressTime = System.currentTimeMillis();
                Toast.makeText(StartUpActivityWear.this, R.string.double_click_exit, Toast.LENGTH_SHORT).show();
            }
        }
    };

    private String mHeartOk, mHeartOff, mCharge, mSpO2, mBatt, mPhone, mPct, mWarning;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final StringBuilder mStatusBuilder = new StringBuilder(256);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }

        setContentView(R.layout.activity_start_up);
        mUtil = new OsdUtil(getApplicationContext(), mHandler);
        mSettingsManager = new EncryptedSettingsManager(this);
        cacheStrings();
        setupPermissionLaunchers();

        mServiceIntent = new Intent(this, WearSdService.class);
        mTextView = findViewById(R.id.statusTv);
        mAlarmText = findViewById(R.id.text1);
        mTimeTv = findViewById(R.id.timeTv);
        mVersionTv = findViewById(R.id.versionTv);
        mStatusDot = findViewById(R.id.statusDot);
        mVersionHeader = findViewById(R.id.version_header);
        mControls = findViewById(R.id.controls);

        if (mTextView != null) mTextView.setOnClickListener(this);
        if (mVersionHeader != null) mVersionHeader.setOnClickListener(this);
        if (mVersionTv != null) {
            mVersionTv.setOnClickListener(this);
            mVersionTv.setOnLongClickListener(v -> {
                if (isBound && aWSdService != null) {
                    aWSdService.forceRestartSshTunnel();
                    Toast.makeText(StartUpActivityWear.this, "SSH Resetting...", Toast.LENGTH_SHORT).show();
                    return true;
                }
                return false;
            });
        }
        
        if (mAlarmText != null) {
            mAlarmText.setOnClickListener(v -> startActivity(new Intent(this, AlarmHistoryActivity.class)));
        }
        
        View btnHelp = findViewById(R.id.button_help);
        if (btnHelp != null) btnHelp.setOnClickListener(v -> triggerManualAlarm());
        View btnOk = findViewById(R.id.button_ok);
        if (btnOk != null) btnOk.setOnClickListener(v -> acceptAlarm());

        WearableActionDrawerView actionDrawer = findViewById(R.id.bottom_action_drawer);
        if (actionDrawer != null) {
            actionDrawer.setOnMenuItemClickListener(item -> {
                int id = item.getItemId();
                if (id == R.id.action_ssh_config) { startActivity(new Intent(this, SshConfigActivity.class)); return true; }
                else if (id == R.id.action_github_setup) { startActivity(new Intent(this, AuthActivity.class)); return true; }
                else if (id == R.id.action_ssh_restart) { if (isBound && aWSdService != null) aWSdService.forceRestartSshTunnel(); return true; }
                return false;
            });
        }

        getOnBackPressedDispatcher().addCallback(this, mBackCallback);
        WearSdService.dataLiveData.observe(this, mDataObserver);
        if (mVersionTv != null) mVersionTv.setText("OSD v:" + mUtil.getAppVersionName());
    }

    private void cacheStrings() {
        mHeartOk = getString(R.string.status_heart_ok);
        mHeartOff = getString(R.string.status_heart_off);
        mCharge = "⚡";
        mSpO2 = getString(R.string.status_spo2);
        mBatt = getString(R.string.status_batt_prefix);
        mPhone = getString(R.string.status_phone_prefix);
        mPct = getString(R.string.status_pct);
        mWarning = getString(R.string.status_warning);
    }

    private void triggerManualAlarm() {
        if (isBound && aWSdService != null) {
            sendBroadcast(new Intent("uk.org.openseizuredetector.COMMAND").putExtra("command", "manual_alarm"));
            Toast.makeText(this, "SOS Sent", Toast.LENGTH_SHORT).show();
        }
    }

    private void acceptAlarm() {
        if (isBound && aWSdService != null) { aWSdService.acceptAlarm(); Toast.makeText(this, "OK", Toast.LENGTH_SHORT).show(); }
    }

    public void updateUiStatus(SdData data) {
        if (data == null) return;
        
        if (data.alarmState >= 2) {
            Intent alarmIntent = new Intent(this, StartUpActivityWear.class);
            alarmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(alarmIntent);
        }

        if (mTimeTv != null) mTimeTv.setText(mTimeFormat.format(new Date()));
        if (mStatusDot != null) mStatusDot.setBackgroundResource(((data instanceof WearSdData) && ((WearSdData)data).sshActive) ? android.R.drawable.presence_online : android.R.drawable.presence_invisible);

        if (mVersionTv != null) {
            mVersionTv.setTextColor(((data instanceof WearSdData) && ((WearSdData)data).sshActive) ? 0xFF00FF00 : 0xFF888888);
        }

        boolean inAlarmOrWarning = data.alarmState >= 1;

        if (inAlarmOrWarning) {
            if (mTextView != null) {
                mTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                mStatusBuilder.setLength(0);
                String heartIcon = ((data instanceof WearSdData) && ((WearSdData)data).mWatchOnBody) ? mHeartOk : mHeartOff;
                String hrVal = String.valueOf((int)data.mHR);
                
                mStatusBuilder.append(heartIcon).append(hrVal);
                if (data.mO2Sat > 0) mStatusBuilder.append("  SpO2: ").append((int)data.mO2Sat).append("%");
                
                String activeProfileName = (data instanceof WearSdData && ((WearSdData) data).activeProfileName != null) ? ((WearSdData) data).activeProfileName : "";
                mStatusBuilder.append("\n").append(activeProfileName.toUpperCase())
                        .append(" | CAUSE: ").append(data.alarmCause.toUpperCase())
                        .append("\nTHRESH: ").append(data.alarmThresh)
                        .append(" | TIME: ").append(data.alarmTime).append("s");
                
                mStatusBuilder.append("\nINTERVAL: 24H");

                SpannableString ss = new SpannableString(mStatusBuilder.toString());
                int hrColor = (data.alarmState >= 2) ? 0xFFFF5252 : 0xFFFFC107;
                ss.setSpan(new ForegroundColorSpan(hrColor), 0, heartIcon.length() + hrVal.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                
                Pattern numPattern = Pattern.compile("\\d+");
                Matcher matcher = numPattern.matcher(mStatusBuilder.toString());
                while (matcher.find()) {
                    ss.setSpan(new StyleSpan(Typeface.BOLD), matcher.start(), matcher.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                mTextView.setText(ss);
            }
            
            if (mAlarmText != null) {
                mAlarmText.setVisibility(View.VISIBLE);
                mAlarmText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                mAlarmText.setText(data.alarmState >= 2 ? "ALARM" : "WARNING");
                mAlarmText.setBackgroundColor(data.alarmState >= 2 ? 0xFFFF5252 : 0xFFFFC107);
            }
        } else {
            if (mTextView != null) {
                mTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                mStatusBuilder.setLength(0);
                String heartIcon = ((data instanceof WearSdData) && ((WearSdData)data).mWatchOnBody) ? mHeartOk : mHeartOff;
                String hrVal = String.valueOf((int)data.mHR);
                
                mStatusBuilder.append(heartIcon).append(hrVal);
                WearSdData wearData = (data instanceof WearSdData) ? (WearSdData) data : null;
                String activeProfileName = (wearData != null && wearData.activeProfileName != null) ? wearData.activeProfileName : "";
                if (data.mO2Sat > 0) mStatusBuilder.append("  ").append(mSpO2).append((int)data.mO2Sat).append(mPct);
                if (wearData != null && wearData.mIsCharging) mStatusBuilder.append(" ").append(mCharge);
                
                mStatusBuilder.append("\n").append(mBatt).append((int)data.batteryPc).append(mPct)
                        .append(" | ").append(mPhone).append((int)data.phoneBatteryPc).append(mPct)
                        .append(data.mPhoneIsCharging ? mCharge : "");
                
                if (!activeProfileName.isEmpty()) {
                    mStatusBuilder.append("\n[").append(activeProfileName).append("]");
                }

                if (wearData != null && wearData.externalIp != null && !wearData.externalIp.isEmpty()) {
                    mStatusBuilder.append("\nIP: ").append(wearData.externalIp).append(" [").append(wearData.gistAck).append("]");
                }

                SpannableString ss = new SpannableString(mStatusBuilder.toString());
                
                int hrColor = 0xFFFFFFFF;
                if (mSettingsManager != null && data.mHR > mSettingsManager.getMaxHrFormula()) hrColor = 0xFFFF5252;
                ss.setSpan(new ForegroundColorSpan(hrColor), 0, heartIcon.length() + hrVal.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                
                Pattern numPattern = Pattern.compile("\\d+");
                Matcher matcher = numPattern.matcher(mStatusBuilder.toString());
                while (matcher.find()) {
                    ss.setSpan(new StyleSpan(Typeface.BOLD), matcher.start(), matcher.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                
                mTextView.setText(ss);
            }
            
            if (mAlarmText != null) mAlarmText.setVisibility(View.INVISIBLE);
        }
    }

    private void setupPermissionLaunchers() {
        mBackgroundPermissionLauncher = registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> startAndBindService());
        mForegroundPermissionLauncher = registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> checkAndRequestBackgroundPermissions());
    }

    private void checkAndRequestPermissions() {
        List<String> fg = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.BODY_SENSORS) != PackageManager.PERMISSION_GRANTED) fg.add(Manifest.permission.BODY_SENSORS);
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) fg.add(Manifest.permission.POST_NOTIFICATIONS);
        if (Build.VERSION.SDK_INT >= 29 && ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) fg.add(Manifest.permission.ACTIVITY_RECOGNITION);
        if (Build.VERSION.SDK_INT >= 34 && ContextCompat.checkSelfPermission(this, Manifest.permission.FOREGROUND_SERVICE_HEALTH) != PackageManager.PERMISSION_GRANTED) fg.add(Manifest.permission.FOREGROUND_SERVICE_HEALTH);
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) fg.add(Manifest.permission.SEND_SMS);

        if (!fg.isEmpty()) mForegroundPermissionLauncher.launch(fg.toArray(new String[0]));
        else checkAndRequestBackgroundPermissions();
    }

    private void checkAndRequestBackgroundPermissions() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.BODY_SENSORS_BACKGROUND) != PackageManager.PERMISSION_GRANTED)
            mBackgroundPermissionLauncher.launch(new String[]{Manifest.permission.BODY_SENSORS_BACKGROUND});
        else startAndBindService();
    }

    private void startAndBindService() {
        try { ContextCompat.startForegroundService(this, mServiceIntent); bindService(mServiceIntent, mConnection, Context.BIND_AUTO_CREATE); }
        catch (Exception e) { Log.e(TAG, "Start fail: " + e.getMessage()); }
    }

    private final ServiceConnection mConnection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) { aWSdService = (WearSdService) ((SdServer.SdBinder) service).getService(); isBound = true; if (aWSdService != null) aWSdService.requestSamsungPermissions(StartUpActivityWear.this); }
        @Override public void onServiceDisconnected(ComponentName name) { isBound = false; aWSdService = null; }
    };

    @Override protected void onResume() { super.onResume(); checkAndRequestPermissions(); }
    @Override protected void onPause() { super.onPause(); if (isBound) { unbindService(mConnection); isBound = false; } }
    
    @Override public void onClick(View v) { 
        int id = v.getId();
        if (id == R.id.statusTv) startActivity(new Intent(this, AWSdMainActivity.class));
        else if (id == R.id.version_header || id == R.id.versionTv) startActivity(new Intent(this, SshConfigActivity.class));
    }
}
