package uk.org.openseizuredetector.aw;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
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

public class StartUpActivityWear extends AppCompatActivity implements AmbientModeSupport.AmbientCallbackProvider {
    private static final String TAG = "StartUpActivityWear";
    private static final int REQ_CODE = 123;

    private TextView mTextView, mAlarmText, mVersionText, mTimeText;
    private View mStatusDot;
    private Button mOKButton, mHelpButton;
    private OsdUtil mUtil;
    private AWSdService aWSdService;
    private boolean isBound = false;
    private boolean isInitialised = false;
    private boolean mIsRequesting = false;

    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private final Runnable mUpdateTimerTask = new Runnable() {
        @Override
        public void run() {
            updateClockAndVersion();
            mHandler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON |
                                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        setContentView(R.layout.activity_start_up);
        mUtil = new OsdUtil(this, mHandler);

        mTextView = findViewById(R.id.statusTv);
        mAlarmText = findViewById(R.id.text1);
        mVersionText = findViewById(R.id.versionTv);
        mTimeText = findViewById(R.id.timeTv);
        mStatusDot = findViewById(R.id.statusDot);
        mOKButton = findViewById(R.id.button_ok);
        mHelpButton = findViewById(R.id.button_help);

        if (mTextView != null) mTextView.setText("Connecting...");
        
        setupClickListeners();
        setupBackHandling();
        AmbientModeSupport.attach(this);
    }

    private void setupBackHandling() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                // In plaats van afsluiten verplaatsen we naar achtergrond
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

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        mIsRequesting = false;
        updateInitStatus();
        if (isInitialised) startAndBindSdService();
    }

    private void updateClockAndVersion() {
        if (mTimeText != null) {
            mTimeText.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(Calendar.getInstance().getTime()));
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
            Log.e(TAG, "Service error: " + e.getMessage());
        }
    }

    private void updateUiStatus(SdData data) {
        if (data == null) return;

        if (mTextView != null) {
            mTextView.setText(String.format("❤️ %d SpO2: %d%%\nBatt: %d%% Phone: %d%%",
                    (int)data.mHR, (int)data.mO2Sat, (int)data.batteryPc, data.phoneBatteryPc));
            mTextView.setTextColor(aWSdService != null && aWSdService.isSshActive() ? 0xFF00FF00 : 0xFFFFFFFF);
        }

        if (mStatusDot != null) {
            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.OVAL);
            shape.setColor(data.webServerAlive ? 0xFF00FF00 : 0xFF888888);
            mStatusDot.setBackground(shape);
        }

        if (mAlarmText != null) {
            mAlarmText.setVisibility(data.alarmState >= 2 ? View.VISIBLE : View.INVISIBLE);
            if (data.alarmPhrase != null) mAlarmText.setText(data.alarmPhrase);
        }
    }

    private void setupClickListeners() {
        if (mOKButton != null) {
            mOKButton.setOnClickListener(v -> {
                if (aWSdService != null) aWSdService.acceptAlarm();
            });
        }
        if (mHelpButton != null) {
            mHelpButton.setOnClickListener(v -> {
                if (aWSdService != null) aWSdService.sendSMSAlarm();
            });
        }
        if (mTextView != null) {
            mTextView.setOnLongClickListener(v -> {
                startActivity(new Intent(this, SshConfigActivity.class));
                return true; 
            });
        }
    }

    private final ServiceConnection mConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            aWSdService = ((AWSdService.Access) service).getService();
            isBound = true;
            Log.i(TAG, "Service Connected.");
            AWSdService.dataLiveData.observe(StartUpActivityWear.this, StartUpActivityWear.this::updateUiStatus);
            updateClockAndVersion();
        }
        @Override public void onServiceDisconnected(ComponentName name) { 
            isBound = false; 
            aWSdService = null;
        }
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
