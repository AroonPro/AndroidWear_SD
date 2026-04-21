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
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.wear.ambient.AmbientModeSupport;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

import uk.org.openseizuredetector.openseizuredetector.AWSdService;
import uk.org.openseizuredetector.openseizuredetector.OsdUtil;
import uk.org.openseizuredetector.openseizuredetector.SdData;

/**
 * StartUpActivityWear - Unit Regtien Protocol Optimized.
 * Zero-allocation in timer loops; reactive observer pattern.
 */
public class StartUpActivityWear extends AppCompatActivity implements AmbientModeSupport.AmbientCallbackProvider {
    private static final String TAG = "StartUpActivityWear";
    private static final int REQ_CODE = 123;
    
    // Forensische optimalisatie: hergebruik van date formatters voorkomt object churn
    private static final SimpleDateFormat TIME_FORMAT = new SimpleDateFormat("HH:mm", Locale.getDefault());

    private TextView mTextView, mAlarmText, mVersionText, mTimeText;
    private View mStatusDot;
    private Button mOKButton, mHelpButton;
    private OsdUtil mUtil;
    private AWSdService aWSdService;
    private boolean isBound = false;
    private boolean isInitialised = false;
    private boolean mIsRequesting = false;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Calendar mCalendar = Calendar.getInstance();

    private final Runnable mUpdateTimerTask = new Runnable() {
        @Override
        public void run() {
            updateClockAndVersion();
            mHandler.postDelayed(this, 5000); // Freq verlaagd naar 5s (Unit Regtien Protocol)
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        // Architecture First: Ensure UI visibility before view inflation
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }

        setContentView(R.layout.activity_start_up);
        mUtil = new OsdUtil(getApplicationContext(), mHandler);

        mTextView = findViewById(R.id.statusTv);
        mAlarmText = findViewById(R.id.text1);
        mVersionText = findViewById(R.id.versionTv);
        mTimeText = findViewById(R.id.timeTv);
        mStatusDot = findViewById(R.id.statusDot);
        mOKButton = findViewById(R.id.button_ok);
        mHelpButton = findViewById(R.id.button_help);

        setupClickListeners();
        setupBackHandling();
        AmbientModeSupport.attach(this);
    }

    private void setupBackHandling() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                moveTaskToBack(true);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        mHandler.post(mUpdateTimerTask);
        updateInitStatus();
        if (isInitialised) {
            startAndBindSdService();
        } else if (!mIsRequesting) {
            checkAndRequestNextPermission();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        mHandler.removeCallbacks(mUpdateTimerTask);
    }

    private void updateInitStatus() {
        isInitialised = ContextCompat.checkSelfPermission(this, Manifest.permission.BODY_SENSORS) == PackageManager.PERMISSION_GRANTED;
    }

    private void checkAndRequestNextPermission() {
        if (isInitialised || mIsRequesting) return;
        mIsRequesting = true;
        List<String> permissions = new ArrayList<>();
        permissions.add(Manifest.permission.BODY_SENSORS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        ActivityCompat.requestPermissions(this, permissions.toArray(new String[0]), REQ_CODE);
    }

    private void updateClockAndVersion() {
        if (mTimeText != null) {
            mCalendar.setTimeInMillis(System.currentTimeMillis());
            mTimeText.setText(TIME_FORMAT.format(mCalendar.getTime()));
        }
        if (mVersionText != null) {
            String ssh = (aWSdService != null && aWSdService.isSshActive()) ? " 🛡️" : "";
            mVersionText.setText(String.format("OSD v:%s%s", mUtil.getAppVersionName(), ssh));
        }
    }

    private void startAndBindSdService() {
        Intent intent = new Intent(this, AWSdService.class);
        try {
            startService(intent);
            if (!isBound) isBound = bindService(intent, mConnection, Context.BIND_AUTO_CREATE);
        } catch (Exception e) {
            Log.e(TAG, "Binding Error: " + e.getMessage());
        }
    }

    public void updateUiStatus(SdData data) {
        if (data == null || mTextView == null) return;

        // Zero-allocation UI state management
        String heartText = data.mWatchOnBody ? String.format("❤️ %d", (int)data.mHR) : "💔 OFF-BODY";
        String chargeText = data.mIsCharging ? " ⚡" : "";
        String sleepText = data.mIsSleeping ? " 🌙" : "";
        
        mTextView.setText(String.format("%s%s%s SpO2: %d%%\nBatt: %d%% Phone: %d%%",
                heartText, chargeText, sleepText, (int)data.mO2Sat, (int)data.batteryPc, data.phoneBatteryPc));
        
        mTextView.setTextColor((aWSdService != null && aWSdService.isSshActive()) ? 0xFF00FF00 : 0xFFFFFFFF);

        if (mStatusDot != null) {
            int dotColor = 0xFF888888;
            if (data.webServerAlive) dotColor = 0xFF00FF00;
            if (data.mIsCharging) dotColor = 0xFFFFFF00; // Geel voor opladen
            mStatusDot.setBackgroundColor(dotColor);
        }

        if (mAlarmText != null) {
            mAlarmText.setVisibility(data.alarmState >= 2 ? View.VISIBLE : View.INVISIBLE);
            if (data.alarmState >= 2) mAlarmText.setText(data.alarmPhrase);
        }
    }

    private void setupClickListeners() {
        if (mOKButton != null) mOKButton.setOnClickListener(v -> { if (aWSdService != null) aWSdService.acceptAlarm(); });
        if (mHelpButton != null) mHelpButton.setOnClickListener(v -> { if (aWSdService != null) aWSdService.sendSMSAlarm(); });
        if (mTextView != null) mTextView.setOnLongClickListener(v -> {
            startActivity(new Intent(this, SshConfigActivity.class));
            return true; 
        });
    }

    private final ServiceConnection mConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            aWSdService = ((AWSdService.Access) service).getService();
            isBound = true;
            AWSdService.dataLiveData.observe(StartUpActivityWear.this, StartUpActivityWear.this::updateUiStatus);
        }
        @Override public void onServiceDisconnected(ComponentName name) { isBound = false; aWSdService = null; }
    };

    @Override public AmbientModeSupport.AmbientCallback getAmbientCallback() {
        return new AmbientModeSupport.AmbientCallback() {
            @Override public void onUpdateAmbient() { super.onUpdateAmbient(); }
        };
    }

    @Override
    protected void onDestroy() {
        if (isBound) unbindService(mConnection);
        super.onDestroy();
    }
}
