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
import androidx.core.view.GravityCompat;
import androidx.wear.ambient.AmbientModeSupport;
import androidx.wear.widget.drawer.WearableActionDrawerView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

import uk.org.openseizuredetector.openseizuredetector.AWSdService;
import uk.org.openseizuredetector.openseizuredetector.OsdUtil;
import uk.org.openseizuredetector.openseizuredetector.SdData;

/**
 * StartUpActivityWear - en_GB
 * Forensic Alignment with Commit 2604211448.
 * Priority: Physiological safety and forced status visualization.
 */
public class StartUpActivityWear extends AppCompatActivity implements 
        AmbientModeSupport.AmbientCallbackProvider,
        MenuItem.OnMenuItemClickListener {
        
    private static final String TAG = "StartUpActivityWear";
    private static final SimpleDateFormat TIME_FORMAT = new SimpleDateFormat("HH:mm", Locale.getDefault());

    private TextView mTextView, mAlarmText, mVersionText, mTimeText;
    private View mStatusDot, mVersionHeader;
    private Button mOKButton, mHelpButton;
    private WearableActionDrawerView mBottomDrawer;
    private DrawerLayout mRootDrawer;
    
    private OsdUtil mUtil;
    private AWSdService aWSdService;
    private boolean isBound = false;
    private boolean isInitialised = false;
    private long mLastBackPressTime = 0;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Calendar mCalendar = Calendar.getInstance();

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

        mRootDrawer = findViewById(R.id.root_drawer_layout);
        mBottomDrawer = findViewById(R.id.bottom_action_drawer);
        mTextView = findViewById(R.id.statusTv);
        mAlarmText = findViewById(R.id.text1);
        mVersionText = findViewById(R.id.versionTv);
        mTimeText = findViewById(R.id.timeTv);
        mStatusDot = findViewById(R.id.statusDot);
        mVersionHeader = findViewById(R.id.version_header);
        mOKButton = findViewById(R.id.button_ok);
        mHelpButton = findViewById(R.id.button_help);

        if (mBottomDrawer != null) mBottomDrawer.setOnMenuItemClickListener(this);
        
        setupClickListeners();
        setupBackHandling();
        AmbientModeSupport.attach(this);
    }

    private void setupClickListeners() {
        if (mOKButton != null) mOKButton.setOnClickListener(v -> { if (aWSdService != null) aWSdService.acceptAlarm(); });
        if (mHelpButton != null) mHelpButton.setOnClickListener(v -> { if (aWSdService != null) aWSdService.sendSMSAlarm(); });
        
        if (mTextView != null) {
            mTextView.setOnClickListener(v -> startActivity(new Intent(this, AWSdMainActivity.class)));
            mTextView.setOnLongClickListener(v -> {
                if (mBottomDrawer != null) mBottomDrawer.getController().openDrawer();
                return true;
            });
        }

        if (mVersionHeader != null) {
            mVersionHeader.setOnClickListener(v -> startActivity(new Intent(this, SshConfigActivity.class)));
            mVersionHeader.setOnLongClickListener(v -> {
                if (aWSdService != null) {
                    Toast.makeText(this, "SSH: Resetting Link...", Toast.LENGTH_SHORT).show();
                    aWSdService.forceRestartSshTunnel();
                }
                return true;
            });
        }
    }

    @Override
    public boolean onMenuItemClick(MenuItem item) {
        int id = item.getItemId();
        android.content.SharedPreferences.Editor editor = mUtil.getPrefs().edit();
        
        if (id == R.id.action_standard) {
            editor.putInt("alarm_threshold", 80).putInt("alarm_ratio_threshold", 12).putBoolean("fitness_profile", false).apply();
            Toast.makeText(this, "Standard Profile Active", Toast.LENGTH_SHORT).show();
        } else if (id == R.id.action_hyper) {
            editor.putInt("alarm_threshold", 15).putInt("alarm_ratio_threshold", 4).putBoolean("fitness_profile", false).apply();
            Toast.makeText(this, "Hyper Profile Active", Toast.LENGTH_SHORT).show();
        } else if (id == R.id.action_fitness) {
            editor.putInt("alarm_threshold", 150).putInt("alarm_ratio_threshold", 20).putBoolean("fitness_profile", true).apply();
            Toast.makeText(this, "Fitness: Thresholds Raised (Safe)", Toast.LENGTH_SHORT).show();
        } else if (id == R.id.action_mute) {
            if (aWSdService != null) aWSdService.acceptAlarm();
            Toast.makeText(this, "Alarm Muted", Toast.LENGTH_SHORT).show();
        }
        if (mBottomDrawer != null) mBottomDrawer.getController().closeDrawer();
        return true;
    }

    public void updateUiStatus(SdData data) {
        if (data == null || mTextView == null) return;

        // Mandatoty Alarm Status Display (Regtien Protocol)
        if (mAlarmText != null) {
            mAlarmText.setVisibility(data.alarmState >= 1 ? View.VISIBLE : View.INVISIBLE);
            mAlarmText.setText(data.alarmPhrase != null && !data.alarmPhrase.isEmpty() ? data.alarmPhrase : "WARNING");
            int color = (data.alarmState >= 2) ? 0xFFFF0000 : 0xFFFFA500;
            mAlarmText.setTextColor(color);
        }

        String heartText = data.mWatchOnBody ? String.format("❤️ %d", (int)data.mHR) : "💔 OFF-BODY";
        String chargeText = data.mIsCharging ? " ⚡" : "";
        String fitness = mUtil.getPrefs().getBoolean("fitness_profile", false) ? " [FIT]" : "";
        
        mTextView.setText(String.format("%s%s SpO2: %d%%\nBatt: %d%% Phone: %d%%%s",
                heartText, chargeText, (int)data.mO2Sat, (int)data.batteryPc, data.phoneBatteryPc, fitness));
        
        mTextView.setTextColor((aWSdService != null && aWSdService.isSshActive()) ? 0xFF00FF00 : 0xFFFFFFFF);
        if (mStatusDot != null) mStatusDot.setBackgroundColor(data.webServerAlive ? 0xFF00FF00 : 0xFF888888);
    }

    private void setupBackHandling() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (System.currentTimeMillis() - mLastBackPressTime < 2000) finishAffinity();
                else { mLastBackPressTime = System.currentTimeMillis(); Toast.makeText(StartUpActivityWear.this, "Double click exit", Toast.LENGTH_SHORT).show(); }
            }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        mHandler.post(mUpdateTimerTask);
        isInitialised = ContextCompat.checkSelfPermission(this, Manifest.permission.BODY_SENSORS) == PackageManager.PERMISSION_GRANTED;
        if (isInitialised) startAndBindSdService();
    }

    @Override protected void onPause() { super.onPause(); mHandler.removeCallbacks(mUpdateTimerTask); }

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
        startService(intent);
        if (!isBound) isBound = bindService(intent, mConnection, Context.BIND_AUTO_CREATE);
    }

    private final ServiceConnection mConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            aWSdService = ((AWSdService.Access) service).getService();
            isBound = true;
            AWSdService.dataLiveData.observe(StartUpActivityWear.this, StartUpActivityWear.this::updateUiStatus);
            if (aWSdService.mSdData != null) updateUiStatus(aWSdService.mSdData);
        }
        @Override public void onServiceDisconnected(ComponentName name) { isBound = false; aWSdService = null; }
    };

    @Override public AmbientModeSupport.AmbientCallback getAmbientCallback() {
        return new AmbientModeSupport.AmbientCallback() {
            @Override public void onUpdateAmbient() { super.onUpdateAmbient(); }
        };
    }

    @Override protected void onDestroy() { if (isBound) unbindService(mConnection); super.onDestroy(); }
}
