package uk.org.openseizuredetector.aw;

import android.content.Context;
import android.util.Log;

import androidx.health.connect.client.HealthConnectClient;
import androidx.health.connect.client.request.ReadRecordsRequest;
import androidx.health.connect.client.response.ReadRecordsResponse;
import androidx.health.connect.client.records.HeartRateRecord;
import androidx.health.connect.client.records.OxygenSaturationRecord;
import androidx.health.connect.client.time.TimeRangeFilter;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.jvm.JvmClassMappingKt;
import kotlinx.coroutines.BuildersKt;

/**
 * HealthConnectManager - Synchronous wrapper for Health Connect Coroutines.
 */
public class HealthConnectManager {
    private static final String TAG = "HealthConnectMgr";
    private final Context mContext;
    private final WearSdService mService;
    private HealthConnectClient mHealthConnectClient;
    private ScheduledExecutorService mExecutor;
    private boolean mIsEnabled = false;

    private final boolean mEnableHr;
    private final boolean mEnableO2;

    public HealthConnectManager(Context context, WearSdService service) {
        this(context, service, true, true);
    }

    public HealthConnectManager(Context context, WearSdService service, boolean enableHr, boolean enableO2) {
        mContext = context;
        mService = service;
        mEnableHr = enableHr;
        mEnableO2 = enableO2;
        try {
            if (HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE) {
                mHealthConnectClient = HealthConnectClient.getOrCreate(context);
            }
        } catch (Exception e) { Log.e(TAG, "Init error: " + e.getMessage()); }
    }

    public void start() {
        if (mHealthConnectClient == null) return;
        mIsEnabled = true;
        mExecutor = Executors.newSingleThreadScheduledExecutor();
        mExecutor.scheduleWithFixedDelay(this::pollData, 0, 30, TimeUnit.SECONDS);
    }

    public void stop() {
        mIsEnabled = false;
        if (mExecutor != null) { mExecutor.shutdown(); mExecutor = null; }
    }

    private void pollData() {
        if (mHealthConnectClient == null || !mIsEnabled) return;

        try {
            BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE, (scope, continuation) -> {
                try {
                    Instant now = Instant.now();
                    Instant start = now.minus(Duration.ofMinutes(5));

                    // 1. Poll SpO2 (non-proprietary fallback)
                    if (mEnableO2) {
                        Object o2Result = mHealthConnectClient.readRecords(new ReadRecordsRequest<>(
                            JvmClassMappingKt.getKotlinClass(OxygenSaturationRecord.class),
                            TimeRangeFilter.between(start, now), Collections.emptySet(), false, 1, null
                        ), continuation);

                        if (o2Result instanceof ReadRecordsResponse) {
                            var records = ((ReadRecordsResponse<OxygenSaturationRecord>) o2Result).getRecords();
                            if (!records.isEmpty()) {
                                mService.mSdData.mO2Sat = records.get(0).getPercentage().getValue();
                            }
                        }
                    }

                    // 2. Poll Heart Rate
                    if (mEnableHr) {
                        Object hrResult = mHealthConnectClient.readRecords(new ReadRecordsRequest<>(
                            JvmClassMappingKt.getKotlinClass(HeartRateRecord.class),
                            TimeRangeFilter.between(start, now), Collections.emptySet(), false, 1, null
                        ), continuation);

                        if (hrResult instanceof ReadRecordsResponse) {
                            var records = ((ReadRecordsResponse<HeartRateRecord>) hrResult).getRecords();
                            if (!records.isEmpty()) {
                                var samples = records.get(0).getSamples();
                                if (!samples.isEmpty()) {
                                    mService.mSdData.mHR = samples.get(samples.size() - 1).getBeatsPerMinute();
                                }
                            }
                        }
                    }
                    
                    // Trigger analysis on the service
                    mService.onSdDataReceived(mService.mSdData);

                } catch (Exception e) {
                    Log.e(TAG, "Poll Error: " + e.getMessage());
                }
                return null;
            });
        } catch (InterruptedException e) {
            Log.e(TAG, "Poll Interrupted: " + e.getMessage());
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            Log.e(TAG, "Poll Error: " + e.getMessage());
        }
    }
}
