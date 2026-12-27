package uk.org.openseizuredetector.aw;

import android.app.Activity;
import android.content.Context;
import android.database.Cursor;
import android.util.Log;

import com.samsung.android.sdk.healthdata.HealthConnectionErrorResult;
import com.samsung.android.sdk.healthdata.HealthDataStore;
import com.samsung.android.sdk.healthdata.HealthDataResolver;
import com.samsung.android.sdk.healthdata.HealthDataResolver.ReadRequest;
import com.samsung.android.sdk.healthdata.HealthConstants;
import com.samsung.android.sdk.healthdata.HealthPermissionManager;
import com.samsung.android.sdk.healthdata.HealthPermissionManager.PermissionKey;
import com.samsung.android.sdk.healthdata.HealthPermissionManager.PermissionType;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class SamsungHealthManager {
    private static final String TAG = "SamsungHealthMgr";
    private final HealthDataStore mStore;
    private final WearSdService mService;
    private final HealthPermissionManager mPermissionManager;
    private final Set<PermissionKey> mPermissionKeySet;
    private final HealthDataResolver mResolver;
    
    private final ReadRequest mSpO2ReadRequest;
    private final ReadRequest mHrReadRequest;
    private boolean mIsEnabled = false;
    private ScheduledExecutorService mExecutor;

    public SamsungHealthManager(Context context, WearSdService service) {
        mService = service;
        mStore = new HealthDataStore(context, mConnectionListener);
        mPermissionManager = new HealthPermissionManager(mStore);
        mResolver = new HealthDataResolver(mStore, null);
        
        mPermissionKeySet = new HashSet<>();
        mPermissionKeySet.add(new PermissionKey(HealthConstants.OxygenSaturation.HEALTH_DATA_TYPE, PermissionType.READ));
        mPermissionKeySet.add(new PermissionKey(HealthConstants.HeartRate.HEALTH_DATA_TYPE, PermissionType.READ));
        
        mSpO2ReadRequest = new ReadRequest.Builder()
                .setDataType(HealthConstants.OxygenSaturation.HEALTH_DATA_TYPE)
                .setSort(HealthConstants.OxygenSaturation.START_TIME, HealthDataResolver.SortOrder.DESC)
                .build();

        mHrReadRequest = new ReadRequest.Builder()
                .setDataType(HealthConstants.HeartRate.HEALTH_DATA_TYPE)
                .setSort(HealthConstants.HeartRate.START_TIME, HealthDataResolver.SortOrder.DESC)
                .build();
    }

    public void connect() {
        try { mStore.connectService(); } catch (Exception e) { Log.e(TAG, "Connect fail: " + e.getMessage()); }
    }

    public void disconnect() {
        stopPolling();
        if (mStore != null) mStore.disconnectService();
    }

    public void requestPermissions(Activity activity) {
        try {
            mPermissionManager.requestPermissions(mPermissionKeySet, activity)
                .setResultListener(result -> {
                    Map<PermissionKey, Boolean> resultMap = result.getResultMap();
                    if (!resultMap.containsValue(Boolean.FALSE)) {
                        startDataPolling();
                    }
                });
        } catch (Exception e) { Log.e(TAG, "Request fail: " + e.getMessage()); }
    }

    private final HealthDataStore.ConnectionListener mConnectionListener = new HealthDataStore.ConnectionListener() {
        @Override public void onConnected() { checkPermissions(); }
        @Override public void onConnectionFailed(HealthConnectionErrorResult error) { Log.e(TAG, "Error: " + error.getErrorCode()); }
        @Override public void onDisconnected() { stopPolling(); }
    };

    private void checkPermissions() {
        try {
            Map<PermissionKey, Boolean> resultMap = mPermissionManager.isPermissionAcquired(mPermissionKeySet);
            if (!resultMap.containsValue(Boolean.FALSE)) {
                startDataPolling();
            } else {
                Log.w(TAG, "Samsung Health permissions missing.");
            }
        } catch (Exception e) { Log.e(TAG, "Check fail: " + e.getMessage()); }
    }

    private void startDataPolling() {
        if (mIsEnabled) return;
        mIsEnabled = true;
        mExecutor = Executors.newSingleThreadScheduledExecutor();
        mExecutor.scheduleWithFixedDelay(this::pollAllData, 0, 5, TimeUnit.SECONDS);
    }

    private void stopPolling() {
        mIsEnabled = false;
        if (mExecutor != null) { mExecutor.shutdown(); mExecutor = null; }
    }

    private void pollAllData() { readSpO2(); readHeartRate(); }

    private void readSpO2() {
        mResolver.read(mSpO2ReadRequest).setResultListener(result -> {
            try (Cursor cursor = result.getResultCursor()) {
                if (cursor != null && cursor.moveToFirst()) {
                    int colIndex = cursor.getColumnIndex(HealthConstants.OxygenSaturation.SPO2);
                    if (colIndex >= 0) {
                        float spo2 = cursor.getFloat(colIndex);
                        if (spo2 > 0) {
                            mService.mSdData.mO2Sat = spo2;
                            mService.onSdDataReceived(mService.mSdData);
                        }
                    }
                }
            } catch (Exception e) { } finally { result.close(); }
        });
    }

    private void readHeartRate() {
        mResolver.read(mHrReadRequest).setResultListener(result -> {
            try (Cursor cursor = result.getResultCursor()) {
                if (cursor != null && cursor.moveToFirst()) {
                    int colIndex = cursor.getColumnIndex(HealthConstants.HeartRate.HEART_RATE);
                    if (colIndex >= 0) {
                        float hr = cursor.getFloat(colIndex);
                        if (hr > 0) {
                            mService.mSdData.updateHR(hr);
                            mService.onSdDataReceived(mService.mSdData);
                        }
                    }
                }
            } catch (Exception e) { } finally { result.close(); }
        });
    }
}
