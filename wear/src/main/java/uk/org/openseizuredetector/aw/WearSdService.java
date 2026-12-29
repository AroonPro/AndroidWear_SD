package uk.org.openseizuredetector.aw;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import androidx.annotation.Nullable;
import androidx.lifecycle.MutableLiveData;

import uk.org.openseizuredetector.openseizuredetector.SdServer;
import uk.org.openseizuredetector.openseizuredetector.data.SdData;
import uk.org.openseizuredetector.openseizuredetector.data.Profile;
import uk.org.openseizuredetector.openseizuredetector.datasource.SdDataSource;
import uk.org.openseizuredetector.openseizuredetector.datasource.SdDataSourcePhone;
import uk.org.openseizuredetector.openseizuredetector.datasource.SdDataSourceAw;
import uk.org.openseizuredetector.openseizuredetector.SshClient;
import uk.org.openseizuredetector.openseizuredetector.SshCluster;
import uk.org.openseizuredetector.openseizuredetector.EncryptedSettingsManager;
import uk.org.openseizuredetector.openseizuredetector.webserver.SdWebServer;
import uk.org.openseizuredetector.openseizuredetector.alg.SeizureDetector;
import uk.org.openseizuredetector.openseizuredetector.utils.SettingsUtil;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import com.google.android.gms.tasks.Tasks;
import com.google.android.gms.wearable.MessageClient;
import com.google.android.gms.wearable.Node;
import com.google.android.gms.wearable.Wearable;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * WearSdService - Master Service for Wear OS.
 * Handles sensor data collection, local seizure detection, and external Gist synchronization.
 */
public class WearSdService extends SdServer implements SensorEventListener {
    private static final String TAG = "WearSdService";
    
    private static final String GIST_API_URL = "https://api.github.com/gists/";
    private static final String GIST_USER_AGENT = "OpenSeizureDetector-Wear";
    private static final String GIST_FILENAME_IP = "current_ip.txt";
    private static final String GIST_FILENAME_CONFIG = "osdconfig.txt";
    private static final String GIST_FILENAME_RSA = "id_rsa.txt";
    private static final String GIST_FILENAME_ACK = "ack.txt";
    private static final String GIST_KEY_FILES = "files";
    private static final String GIST_KEY_CONTENT = "content";
    
    private static final String STATUS_UPDATING = "UPDATING...";
    private static final String STATUS_NO_AUTH = "NO AUTH";
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_UPDATE_FAIL = "UPDATE FAIL";
    private static final String STATUS_ERROR = "ERROR";
    private static final String STATUS_ACK_TIMEOUT = "ACK TIMEOUT";
    private static final String STATUS_ACK_RECEIVED = "ACK RECEIVED";
    private static final String VAL_ACTIVE = "active";

    private static final String ATTR_TAG = "osd_sensors";
    private static final String MANUF_SAMSUNG = "samsung";
    
    private static final MediaType JSON_MEDIA_TYPE = MediaType.parse("application/json");
    
    public static final MutableLiveData<SdData> dataLiveData = new MutableLiveData<>();
    final WearSdData mWearSdData = new WearSdData();
    private Intent mTargetActivityIntent;
    
    private SeizureDetector mLocalSeizureDetector;
    private HealthConnectManager mHealthConnectManager;
    private SamsungHealthManager mSamsungHealthManager;
    private WearOffBodyManager mOffBodyManager;
    private SdDataSourcePhone mInternalAccelSource; 
    private EncryptedSettingsManager mSettingsManager;
    private SshClient mSshClient;
    private SensorManager mSensorManager;
    private Context mAttributedContext;
    private final OkHttpClient mHttpClient = new OkHttpClient();
    private final ScheduledExecutorService mGistExecutor = Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService mAlgExecutor = Executors.newSingleThreadExecutor();
    
    private final Handler mSshHandler = new Handler(Looper.getMainLooper());
    private int mSshRetryDelaySeconds = 10;
    private int mSensorUpdateCounter = 0;
    private MessageClient mMessageClient;
    private byte[] mAccelBytesA = new byte[0];
    private byte[] mAccelBytesB = new byte[0];
    private boolean mAccelBufToggle = false;
    private final byte[] mHrBytesA = new byte[4];
    private final byte[] mHrBytesB = new byte[4];
    private final ByteBuffer mHrBufferA = ByteBuffer.wrap(mHrBytesA).order(ByteOrder.LITTLE_ENDIAN);
    private final ByteBuffer mHrBufferB = ByteBuffer.wrap(mHrBytesB).order(ByteOrder.LITTLE_ENDIAN);
    private static final int SSH_CHECK_INTERVAL = 100;
    private static final String PATH_ACCEL_DATA_BIN = "/osd/accel_bin";
    private static final String PATH_HR_DATA = "/osd/hr_data";
    private boolean mHasHrSensor = false;
    private boolean mHasO2Sensor = false;

    private final BroadcastReceiver mBatteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            mSdData.batteryPc = (long) ((level / (float) scale) * 100);
            mWearSdData.mIsCharging = (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL);
            onSdDataReceived(mSdData);
        }
    };

    @Override
    public void onCreate() {
        mTargetActivityIntent = new Intent(this, StartUpActivityWear.class);
        mTargetActivityIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            mAttributedContext = createAttributionContext(ATTR_TAG);
        } else {
            mAttributedContext = this;
        }
        
        super.onCreate();
        
        mSettingsManager = new EncryptedSettingsManager(mAttributedContext);
        mLocalSeizureDetector = new SeizureDetector(mAttributedContext);
        mSensorManager = (SensorManager) mAttributedContext.getSystemService(Context.SENSOR_SERVICE);

        registerReceiver(mBatteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));

        mOffBodyManager = new WearOffBodyManager(mAttributedContext, this);
        mOffBodyManager.start();

        mInternalAccelSource = new SdDataSourcePhone(mAttributedContext, mHandler, this);
        mInternalAccelSource.mSdData = this.mSdData;
        mInternalAccelSource.start();

        startHrSensor();

        try {
            webServer = new SdWebServer(mAttributedContext, mSdData, this);
            webServer.start();
        } catch (Exception e) { Log.e(TAG, "WebServer fail: " + e.getMessage()); }
        
        mSshClient = new SshClient(mAttributedContext);
        initSsh();
    }

    private void startHrSensor() {
        if (MANUF_SAMSUNG.equalsIgnoreCase(Build.MANUFACTURER)) {
            mSamsungHealthManager = new SamsungHealthManager(mAttributedContext, this);
            mSamsungHealthManager.connect();
        }
        
        Sensor hr = mSensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE);
        mHasHrSensor = hr != null;
        if (hr != null) {
            mSensorManager.registerListener(this, hr, SensorManager.SENSOR_DELAY_NORMAL);
        }

        // Health Connect fallback for HR/SpO2 when direct sensors are missing or incomplete.
        // (Direct SpO2 sensor type varies by vendor; Health Connect is the non-proprietary path.)
        mHasO2Sensor = false;
        mHealthConnectManager = new HealthConnectManager(mAttributedContext, this, !mHasHrSensor, true);
        mHealthConnectManager.start();
    }

    public void requestSamsungPermissions(Activity activity) {
        if (mSamsungHealthManager != null) {
            mSamsungHealthManager.requestPermissions(activity);
        }
    }

    @Override
    public void updateExternalIp(String newIp) {
        if (newIp == null || newIp.equals(mWearSdData.externalIp)) return;
        mWearSdData.externalIp = newIp;
        mWearSdData.gistAck = STATUS_UPDATING;
        onSdDataReceived(mSdData);

        String token = mSettingsManager.getGitHubToken();
        String gistId = mSettingsManager.getIpGistId();

        if (token == null || gistId == null) {
            mWearSdData.gistAck = STATUS_NO_AUTH;
            onSdDataReceived(mSdData);
            return;
        }

        mGistExecutor.execute(() -> {
            try {
                JSONObject gistUpdate = new JSONObject();
                JSONObject files = new JSONObject();
                
                JSONObject ipJson = new JSONObject();
                ipJson.put("ip", newIp);
                ipJson.put("timestamp", new java.util.Date().toString());
                ipJson.put("status", "pending");
                ipJson.put("port", mSettingsManager.getAdbPort());
                ipJson.put("device", Build.MODEL);

                JSONObject ipFile = new JSONObject();
                ipFile.put(GIST_KEY_CONTENT, ipJson.toString(2));
                files.put(GIST_FILENAME_IP, ipFile);

                try {
                    JSONObject fullConfig = SettingsUtil.getPreferencesAsJson(mAttributedContext);
                    SshCluster sshConfig = mSettingsManager.getSshConfig();
                    if (sshConfig != null) {
                        fullConfig.put("ssh_cluster", sshConfig.toJson());
                    }
                    JSONObject configFile = new JSONObject();
                    configFile.put(GIST_KEY_CONTENT, fullConfig.toString(2));
                    files.put(GIST_FILENAME_CONFIG, configFile);
                } catch (Exception e) { Log.e(TAG, "Config export error: " + e.getMessage()); }

                File rsaFileLocal = new File(mAttributedContext.getFilesDir(), "id_rsa_osd");
                if (rsaFileLocal.exists()) {
                    try (FileInputStream fis = new FileInputStream(rsaFileLocal)) {
                        byte[] rsaBytes = new byte[(int) rsaFileLocal.length()];
                        int read = fis.read(rsaBytes);
                        if (read > 0) {
                            JSONObject rsaFileObj = new JSONObject();
                            rsaFileObj.put(GIST_KEY_CONTENT, new String(rsaBytes, 0, read, StandardCharsets.UTF_8));
                            files.put(GIST_FILENAME_RSA, rsaFileObj);
                        }
                    } catch (Exception e) { Log.e(TAG, "RSA read error: " + e.getMessage()); }
                }
                
                JSONObject ackFile = new JSONObject();
                ackFile.put(GIST_KEY_CONTENT, STATUS_PENDING);
                files.put(GIST_FILENAME_ACK, ackFile);
                
                gistUpdate.put(GIST_KEY_FILES, files);

                RequestBody body = RequestBody.create(gistUpdate.toString(), JSON_MEDIA_TYPE);
                Request request = new Request.Builder()
                        .url(GIST_API_URL + gistId)
                        .patch(body)
                        .addHeader("Authorization", "token " + token)
                        .addHeader("User-Agent", GIST_USER_AGENT)
                        .build() ;

                try (Response response = mHttpClient.newCall(request).execute()) {
                    if (response.isSuccessful()) {
                        Log.i(TAG, "Gist sync complete. Waiting for 'active' status...");
                        waitForGistAck(gistId, token);
                    } else {
                        mWearSdData.gistAck = STATUS_UPDATE_FAIL;
                        onSdDataReceived(mSdData);
                    }
                }
            } catch (Exception e) {
                mWearSdData.gistAck = STATUS_ERROR;
                onSdDataReceived(mSdData);
            }
        });
    }

    private void waitForGistAck(String gistId, String token) {
        mGistExecutor.schedule(new Runnable() {
            int attempts = 0;
            @Override
            public void run() {
                if (attempts++ > 60) {
                    mWearSdData.gistAck = STATUS_ACK_TIMEOUT;
                    onSdDataReceived(mSdData);
                    return;
                }

                Request request = new Request.Builder()
                        .url(GIST_API_URL + gistId)
                        .addHeader("Authorization", "token " + token)
                        .addHeader("User-Agent", GIST_USER_AGENT)
                        .build();

                try (Response response = mHttpClient.newCall(request).execute()) {
                    if (response.isSuccessful()) {
                        JSONObject json = new JSONObject(response.body().string());
                        JSONObject files = json.getJSONObject(GIST_KEY_FILES);
                        
                        if (files.has(GIST_FILENAME_IP)) {
                            String content = files.getJSONObject(GIST_FILENAME_IP).getString(GIST_KEY_CONTENT);
                            JSONObject ipJson = new JSONObject(content);
                            String status = ipJson.optString("status", "");
                            
                            if (VAL_ACTIVE.equalsIgnoreCase(status)) {
                                Log.i(TAG, "Gist status is 'active'. Restarting SSH tunnel.");
                                mWearSdData.gistAck = STATUS_ACK_RECEIVED;
                                onSdDataReceived(mSdData);
                                mHandler.post(() -> forceRestartSshTunnel());
                                return;
                            }
                        }
                    }
                } catch (Exception e) { Log.e(TAG, "Poll error: " + e.getMessage()); }
                mGistExecutor.schedule(this, 30, TimeUnit.SECONDS);
            }
        }, 10, TimeUnit.SECONDS);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_HEART_RATE) {
            float hr = event.values[0];
            if (hr > 0) {
                mSdData.mHR = hr;
                onSdDataReceived(mSdData);
            }
        }
        
        // Auto-repair SSH every SSH_CHECK_INTERVAL updates
        mSensorUpdateCounter++;
        if (mSensorUpdateCounter >= SSH_CHECK_INTERVAL) {
            mSensorUpdateCounter = 0;
            checkAndRepairSsh();
        }
    }
    
    private void checkAndRepairSsh() {
        if (mSshClient != null && !mSshClient.isConnected()) {
            Log.w(TAG, "SSH Tunnel detected as inactive. Auto-resetting...");
            forceRestartSshTunnel();
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override
    protected void onCreateInternal() {
        mMessageClient = Wearable.getMessageClient(getApplicationContext());
        mSdDataSource = createDataSource();
        if (mSdDataSource != null) {
            mSdDataSource.mSdData = this.mSdData;
            mSdDataSource.start();
        }
    }

    @Override
    protected SdDataSource createDataSource() {
        if (mIsWear) {
            return new SdDataSourceAw(mAttributedContext, mHandler, this);
        }
        return null; 
    }

    @Override
    public void onSdDataReceived(SdData sdData) {
        if (sdData != null && sdData != mSdData) {
            mSdData.copyFrom(sdData);
        }
        
        mWearSdData.sshActive = isSshActive();

        if (mSettingsManager != null) {
            List<Profile> profiles = mSettingsManager.getProfiles();
            int index = mSettingsManager.getSelectedProfileIndex();
            if (index >= 0 && index < profiles.size()) {
                mWearSdData.activeProfileName = profiles.get(index).name;
            }
        }

        mAlgExecutor.execute(() -> {
            if (mLocalSeizureDetector != null) {
                int newState = mLocalSeizureDetector.processData(mSdData);
                mHandler.post(() -> {
                    mSdData.alarmState = newState;
                    mWearSdData.copyFrom(mSdData);
                    mWearSdData.sshActive = isSshActive();
                    dataLiveData.postValue(mWearSdData);
                });
            } else {
                mWearSdData.copyFrom(mSdData);
                dataLiveData.postValue(mWearSdData);
            }
        });
        
        sendPhoneData(mSdData);
    }

    private void sendPhoneData(final SdData sdData) {
        if (mMessageClient == null || sdData == null) return;
        try {
            final int n = Math.max(0, Math.min(sdData.mNsamp, sdData.rawData3D.length / 3));
            final int needed = n * 3 * 2;
            final boolean useA = mAccelBufToggle;
            mAccelBufToggle = !mAccelBufToggle;
            byte[] accelBytes = useA ? mAccelBytesA : mAccelBytesB;
            if (accelBytes.length != needed) {
                accelBytes = new byte[needed];
                if (useA) mAccelBytesA = accelBytes; else mAccelBytesB = accelBytes;
            }
            ByteBuffer bb = ByteBuffer.wrap(accelBytes).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < n * 3; i++) {
                double v = sdData.rawData3D[i];
                if (v > Short.MAX_VALUE) v = Short.MAX_VALUE;
                if (v < Short.MIN_VALUE) v = Short.MIN_VALUE;
                bb.putShort((short) Math.round(v));
            }
            final byte[] hrBytes = useA ? mHrBytesA : mHrBytesB;
            final ByteBuffer hrBuf = useA ? mHrBufferA : mHrBufferB;
            hrBuf.clear();
            hrBuf.putInt((int) Math.round(sdData.mHR));
            final byte[] sendAccel = accelBytes;

            mAlgExecutor.execute(() -> {
                try {
                    List<Node> nodes = Tasks.await(Wearable.getNodeClient(getApplicationContext()).getConnectedNodes());
                    for (Node node : nodes) {
                        mMessageClient.sendMessage(node.getId(), PATH_ACCEL_DATA_BIN, sendAccel);
                        mMessageClient.sendMessage(node.getId(), PATH_HR_DATA, hrBytes);
                    }
                } catch (Exception e) {
                    Log.w(TAG, "sendPhoneData failed: " + e.getMessage());
                }
            });
        } catch (Exception e) {
            Log.w(TAG, "sendPhoneData prep failed: " + e.getMessage());
        }
    }

    @Override
    protected int getNotificationTitleResId() { return 0; }
    @Override
    protected int getNotificationChannelNameResId() { return 0; }
    @Override
    protected int getSmsAlertPrefixResId() { return 0; }
    @Override
    protected int getMidnightLogTagResId() { return 0; }
    @Override
    protected int getConnectedResId() { return 0; }
    @Override
    protected int getDisconnectedResId() { return 0; }
    @Override
    public void alarmBeep() { }
    @Override
    public void warningBeep() { }

    @Override
    protected void onForensicUpdate(SdData data) {
        // Wear UI/data flow is driven via dataLiveData in onSdDataReceived.
    }

    @Override
    public void raiseManualAlarm() {
        // Manual alarm trigger is not wired on this wear build yet.
    }

    @Override
    public void sendFalseAlarmSMS() {
        // SMS not supported on wear build.
    }

    @Override
    public void sendSMSAlarm() {
        // SMS not supported on wear build.
    }

    @Override
    public void onDestroy() {
        try { unregisterReceiver(mBatteryReceiver); } catch (Exception e) {}
        if (mSensorManager != null) mSensorManager.unregisterListener(this);
        if (mInternalAccelSource != null) mInternalAccelSource.stop();
        if (mOffBodyManager != null) mOffBodyManager.stop();
        if (mSamsungHealthManager != null) mSamsungHealthManager.disconnect();
        if (mHealthConnectManager != null) mHealthConnectManager.stop();
        if (webServer != null) webServer.stop();
        mGistExecutor.shutdownNow();
        mAlgExecutor.shutdownNow();
        if (mSshClient != null) mSshClient.disconnect();
        super.onDestroy();
    }

    private void initSsh() {
        SshCluster config = mSettingsManager.getSshConfig();
        if (config == null || config.host.isEmpty()) return;

        Log.i(TAG, "Initializing SSH: killing old tunnels, then reconnecting...");
        
        if (mSshClient != null) mSshClient.disconnect();
        
        mSshClient.connectAndUploadConfig(config, false, (success, message) -> {
            if (success) {
                Log.i(TAG, "SSH Connection established.");
                mWearSdData.sshActive = true;
                mSshRetryDelaySeconds = 10;
                onSdDataReceived(mSdData);
            } else {
                Log.e(TAG, "SSH Failed: " + message + ". Retrying in " + mSshRetryDelaySeconds + "s");
                mSshHandler.postDelayed(this::initSsh, mSshRetryDelaySeconds * 1000L);
                mSshRetryDelaySeconds = Math.min(mSshRetryDelaySeconds * 2, 300);
            }
        });
    }

    @Override public int getOsdForegroundServiceType() { 
        int type = 0;
        if (Build.VERSION.SDK_INT >= 29) {
            type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
            type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
        }
        if (Build.VERSION.SDK_INT >= 34) {
            type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH;
            type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING;
        }
        return type;
    }

    @Override public boolean isSshActive() { return mSshClient != null && mSshClient.isConnected(); }
    @Override public void forceRestartSshTunnel() { if (mSshClient != null) mSshClient.disconnect(); initSsh(); }
    @Nullable @Override public IBinder onBind(Intent intent) { return new SdBinder(); }
}
