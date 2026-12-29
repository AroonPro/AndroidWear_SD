package uk.org.openseizuredetector.aw;

import android.content.Context;
import android.util.Log;
import uk.org.openseizuredetector.openseizuredetector.sensors.OffBodyDetectSensor;

/**
 * WearOffBodyManager - Manages the physical Off-Body sensor on the watch.
 * Monitors whether the device is being worn and updates the service status.
 */
public class WearOffBodyManager implements OffBodyDetectSensor.OffBodyListener {
    private static final String TAG = "WearOffBodyMgr";
    
    // Log constants
    private static final String LOG_STARTING = "Starting Off-Body sensor listener...";
    private static final String LOG_NOT_AVAILABLE = "Off-body sensor not available on this device.";
    private static final String LOG_STOPPING = "Stopping Off-Body sensor listener.";
    private static final String LOG_STATE_CHANGE = "Wearable sensor reported state: onBody=";

    private final OffBodyDetectSensor mSensor;
    private final WearSdService mService;

    /**
     * Initializes the manager and sets up the hardware sensor.
     * @param context Application context.
     * @param service Reference to WearSdService for data updates.
     */
    public WearOffBodyManager(Context context, WearSdService service) {
        mService = service;
        // Request immediate reporting with 0 latency
        mSensor = new OffBodyDetectSensor(context, 0, 0);
        mSensor.setOffBodyListener(this);
    }

    /**
     * Starts the sensor listener if the hardware is available.
     */
    public void start() {
        if (mSensor.getDoesSensorExist()) {
            Log.i(TAG, LOG_STARTING);
            mSensor.startListening();
        } else {
            Log.w(TAG, LOG_NOT_AVAILABLE);
            // Fallback: Assume it is on body if detection is unsupported
            mService.mWearSdData.mWatchOnBody = true;
        }
    }

    /**
     * Stops the sensor listener to save power.
     */
    public void stop() {
        Log.i(TAG, LOG_STOPPING);
        mSensor.stopListening();
    }

    /**
     * Callback for sensor state changes.
     * @param onBody true if the watch is on the body.
     */
    @Override
    public void onOffBodyStateChanged(boolean onBody) {
        Log.i(TAG, LOG_STATE_CHANGE + onBody);
        mService.mWearSdData.mWatchOnBody = onBody;
        // Notify the service that data has changed
        mService.onSdDataReceived(mService.mSdData);
    }
}
