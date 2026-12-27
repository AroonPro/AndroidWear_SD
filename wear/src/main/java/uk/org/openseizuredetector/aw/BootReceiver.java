package uk.org.openseizuredetector.aw;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import uk.org.openseizuredetector.openseizuredetector.EncryptedSettingsManager;

/**
 * BootReceiver - Starts the OSD service automatically after device boot.
 * Updated for Android 14: Uses WorkManager to start the service reliably from background.
 */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "OSD_BootReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        Log.i(TAG, "onReceive(): Action=" + action);

        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || 
            Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action) ||
            "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            
            EncryptedSettingsManager settings = new EncryptedSettingsManager(context);
            if (settings.isAutoStartEnabled()) {
                Log.i(TAG, "Boot detected and Auto-Start is enabled. Scheduling SdStartWorker...");
                
                // Use WorkManager to start the service. This is the recommended approach for Android 14+
                // as it avoids ForegroundServiceStartNotAllowedException in many cases.
                try {
                    OneTimeWorkRequest startRequest = new OneTimeWorkRequest.Builder(SdStartWorker.class).build();
                    WorkManager.getInstance(context.getApplicationContext()).enqueue(startRequest);
                } catch (Exception e) {
                    Log.e(TAG, "Failed to schedule service start: " + e.getMessage());
                }

                // Note: Direct Activity launch from background is blocked on Android 14.
                // We rely on the Service notification to allow the user to open the UI if needed.
            } else {
                Log.i(TAG, "Boot detected, but Auto-Start is disabled in settings.");
            }
        }
    }
}
