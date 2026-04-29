package uk.org.openseizuredetector.aw;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.lifecycle.Observer;
import androidx.wear.ambient.AmbientModeSupport;
import androidx.wear.widget.drawer.WearableActionDrawerView;

import java.util.Calendar;
import java.util.Locale;

import uk.org.openseizuredetector.openseizuredetector.AWSdService;
import uk.org.openseizuredetector.openseizuredetector.OsdUtil;
import uk.org.openseizuredetector.openseizuredetector.SdData;

/**
 * StartUpActivityWear - en_GB
 * Protocol #osd_260427: Hardened Zero-Allocation Architecture for Galaxy Watch.
 * Optimized: All object allocations (Intents, Callbacks, Strings) moved to initialization.
 */
public class StartUpActivityWear extends AppCompatActivity implements 
        AmbientModeSupport.AmbientCallbackProvider,
        MenuItem.OnMenuItemClickListener,
        View.OnClickListener,
        View.OnLongClickListener {
        
    private static final String TAG = "StartUpActivityWear";

    private TextView mTextView, mAlarmText, mVersionText, mTimeText;
    private View mStatusDot, mVersionHeader;
    private Button mOKButton, mHelpButton;
    private WearableActionDrawerView mBottomDrawer;
    
    private OsdUtil mUtil;
    private AWSdService aWSdService;
    private boolean isBound = false;
    private boolean isInitialised = false;
    private long mLastBackPressTime = 0;
    private String mCachedVersionName;

    // Pre-allocated Intents and Observers
    private Intent mServiceIntent;
    private Intent mMainIntent;
    private Intent mConfigIntent;

    private final Observer<SdData> mDataObserver = new Observer<SdData>() {
        @Override public void onChanged(SdData data) { updateUiStatus(data); }
    };

    private final OnBackPressedCallback mBackCallback = new OnBackPressedCallback(true) {
        @Override public void handleOnBackPressed() {
            long now = System.currentTimeMillis();
            if (now - mLastBackPressTime < 2000) finishAffinity();
            else { 
                mLastBackPressTime = now; 
                Toast.makeText(StartUpActivityWear.this, R.string.double_click_exit, Toast.LENGTH_SHORT).show(); 
            }
        }
    };

    private final AmbientModeSupport.AmbientCallback mAmbientCallback = new AmbientModeSupport.AmbientCallback() {
        @Override public void onUpdateAmbient() { super.onUpdateAmbient(); }
    };

    // Cached resource strings
    private String mHeartOk, mHeartOff, mCharge, mSpO2, mBatt, mPhone, mPct, mFit, mWalk, mVersionPrefix, mSshIcon, mWarning;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Calendar mCalendar = Calendar.getInstance();
    private final StringBuilder mStatusBuilder = new StringBuilder(128);

    private final Runnable mUpdateTimerTask = new Runnable() {
        @Override
        public void run() {
            updateClockAndVersion();
            mHandler.postDelayed(this, 5000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }

        setContentView(R.layout.activity_start_up);
        mUtil = new OsdUtil(getApplicationContext(), mHandler);
        mCachedVersionName = mUtil.getAppVersionName();
        
        cacheStrings();
        
        // Zero-allocation: Initialize all intents once
        mServiceIntent = new Intent(this, AWSdService.class);
        mMainIntent = new Intent(this, AWSdMainActivity.class);
        mConfigIntent = new Intent(this, SshConfigActivity.class);

        mTextView = findViewById(R.id.statusTv);
        mAlarmText = findViewById(R.id.text1);
        mVersionText = findViewById(R.id.versionTv);
        mTimeText = findViewById(R.id.timeTv);
        mStatusDot = findViewById(R.id.statusDot);
        mVersionHeader = findViewById(R.id.version_header);
        mOKButton = findViewById(R.id.button_ok);
        mHelpButton = findViewById(R.id.button_help);
        mBottomDrawer = findViewById(R.id.bottom_action_drawer);

        if (mBottomDrawer != null) mBottomDrawer.setOnMenuItemClickListener(this);
        
        setupClickListeners();
        getOnBackPressedDispatcher().addCallback(this, mBackCallback);
        AmbientModeSupport.attach(this);
    }

    private void cacheStrings() {
        mHeartOk = getString(R.string.status_heart_ok);
        mHeartOff = getString(R.string.status_heart_off);
        mCharge = getString(R.string.status_charge);
        mSpO2 = getString(R.string.status_spo2);
        mBatt = getString(R.string.status_batt_prefix);
        mPhone = getString(R.string.status_phone_prefix);
        mPct = getString(R.string.status_pct);
        mFit = getString(R.string.status_profile_fit);
        mWalk = getString(R.string.status_profile_walk);
        mVersionPrefix = getString(R.string.status_version_prefix);
        mSshIcon = getString(R.string.status_ssh_icon);
        mWarning = getString(R.string.status_warning);
    }

    private void setupClickListeners() {
        if (mOKButton != null) mOKButton.setOnClickListener(this);
        if (mHelpButton != null) mHelpButton.setOnClickListener(this);
        if (mTextView != null) {
            mTextView.setOnClickListener(this);
            mTextView.setOnLongClickListener(this);
        }
        if (mVersionHeader != null) {
            mVersionHeader.setOnClickListener(this);
            mVersionHeader.setOnLongClickListener(this);
        }
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.button_ok) {
            if (aWSdService != null) aWSdService.acceptAlarm();
        } else if (id == R.id.button_help) {
            if (aWSdService != null) aWSdService.sendSMSAlarm();
        } else if (id == R.id.statusTv) {
            startActivity(mMainIntent);
        } else if (id == R.id.version_header) {
            startActivity(mConfigIntent);
        }
    }

    @Override
    public boolean onLongClick(View v) {
        int id = v.getId();
        if (id == R.id.statusTv) {
            if (mBottomDrawer != null) mBottomDrawer.getController().openDrawer();
            return true;
        } else if (id == R.id.version_header) {
            if (aWSdService != null) {
                Toast.makeText(this, R.string.ssh_reset_msg, Toast.LENGTH_SHORT).show();
                aWSdService.forceRestartSshTunnel();
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean onMenuItemClick(MenuItem item) {
        int id = item.getItemId();
        android.content.SharedPreferences.Editor editor = mUtil.getPrefs().edit();
        
        if (id == R.id.action_standard) {
            editor.putInt("alarm_threshold", 80).putInt("alarm_ratio_threshold", 12).putBoolean("fitness_profile", false).putBoolean("walking_profile", false).apply();
            Toast.makeText(this, R.string.action_profile_standard, Toast.LENGTH_SHORT).show();
        } else if (id == R.id.action_hyper) {
            editor.putInt("alarm_threshold", 15).putInt("alarm_ratio_threshold", 4).putBoolean("fitness_profile", false).putBoolean("walking_profile", false).apply();
            Toast.makeText(this, R.string.action_profile_hyper, Toast.LENGTH_SHORT).show();
        } else if (id == R.id.action_fitness) {
            editor.putBoolean("fitness_profile", true).putBoolean("walking_profile", false).apply();
            Toast.makeText(this, R.string.action_profile_fitness, Toast.LENGTH_SHORT).show();
        } else if (id == R.id.action_walking) {
            editor.putBoolean("walking_profile", true).putBoolean("fitness_profile", false).apply();
            Toast.makeText(this, R.string.action_profile_walking, Toast.LENGTH_SHORT).show();
        } else if (id == R.id.action_mute) {
            if (aWSdService != null) aWSdService.acceptAlarm();
        }
        if (mBottomDrawer != null) mBottomDrawer.getController().closeDrawer();
        return true;
    }

    public void updateUiStatus(SdData data) {
        if (data == null || mTextView == null) return;

        if (mAlarmText != null) {
            mAlarmText.setVisibility(data.alarmState >= 1 ? View.VISIBLE : View.INVISIBLE);
            mAlarmText.setText(data.alarmPhrase != null && !data.alarmPhrase.isEmpty() ? data.alarmPhrase : mWarning);
            mAlarmText.setTextColor((data.alarmState >= 2) ? 0xFFFF0000 : 0xFFFFA500);
        }

        mStatusBuilder.setLength(0);
        
        // Prioriteit: Opladen, dan On-Body (HR/SpO2), dan Off-body
        if (data.mIsCharging) {
            mStatusBuilder.append(mCharge); // "CHG" of "Laden"
        } else if (data.mWatchOnBody) {
            mStatusBuilder.append(mHeartOk).append((int)data.mHR);
            if (data.mO2Sat > 0) {
                mStatusBuilder.append(mSpO2).append((int)data.mO2Sat).append(mPct);
            }
        } else {
            mStatusBuilder.append(mHeartOff); // "Off"
        }
        
        mStatusBuilder.append(mBatt).append((int)data.batteryPc).append(mPct)
                      .append(mPhone).append(data.phoneBatteryPc).append(mPct);
        
        if (mUtil.getPrefs().getBoolean("fitness_profile", false)) mStatusBuilder.append(mFit);
        else if (mUtil.getPrefs().getBoolean("walking_profile", false)) mStatusBuilder.append(mWalk);
        
        mTextView.setText(mStatusBuilder); 
        mTextView.setTextColor((aWSdService != null && aWSdService.isSshActive()) ? 0xFF00FF00 : 0xFFFFFFFF);
        if (mStatusDot != null) mStatusDot.setBackgroundColor(data.webServerAlive ? 0xFF00FF00 : 0xFF888888);
    }

    private void updateClockAndVersion() {
        if (mTimeText != null) {
            mCalendar.setTimeInMillis(System.currentTimeMillis());
            int hour = mCalendar.get(Calendar.HOUR_OF_DAY);
            int min = mCalendar.get(Calendar.MINUTE);
            mStatusBuilder.setLength(0);
            if (hour < 10) mStatusBuilder.append('0');
            mStatusBuilder.append(hour).append(':');
            if (min < 10) mStatusBuilder.append('0');
            mStatusBuilder.append(min);
            mTimeText.setText(mStatusBuilder);
        }
        if (mVersionText != null) {
            mStatusBuilder.setLength(0);
            mStatusBuilder.append(mVersionPrefix).append(mCachedVersionName);
            if (aWSdService != null && aWSdService.isSshActive()) mStatusBuilder.append(mSshIcon);
            mVersionText.setText(mStatusBuilder);
        }
    }

    private void startAndBindSdService() {
        startService(mServiceIntent);
        if (!isBound) isBound = bindService(mServiceIntent, mConnection, Context.BIND_AUTO_CREATE);
    }

    private final ServiceConnection mConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            aWSdService = ((AWSdService.Access) service).getService();
            isBound = true;
            AWSdService.dataLiveData.observe(StartUpActivityWear.this, mDataObserver);
            if (aWSdService.mSdData != null) updateUiStatus(aWSdService.mSdData);
        }
        @Override public void onServiceDisconnected(ComponentName name) { isBound = false; aWSdService = null; }
    };

    @Override protected void onResume() {
        super.onResume();
        mHandler.post(mUpdateTimerTask);
        isInitialised = ContextCompat.checkSelfPermission(this, Manifest.permission.BODY_SENSORS) == PackageManager.PERMISSION_GRANTED;
        if (isInitialised) startAndBindSdService();
    }

    @Override protected void onPause() { super.onPause(); mHandler.removeCallbacks(mUpdateTimerTask); }
    @Override public AmbientModeSupport.AmbientCallback getAmbientCallback() { return mAmbientCallback; }
    @Override protected void onDestroy() { if (isBound) unbindService(mConnection); super.onDestroy(); }
}
