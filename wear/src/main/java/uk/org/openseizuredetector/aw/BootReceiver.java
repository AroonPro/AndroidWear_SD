package uk.org.openseizuredetector.aw;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import uk.org.openseizuredetector.openseizuredetector.EncryptedSettingsManager;
import uk.org.openseizuredetector.openseizuredetector.OsdUtil;

public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "OSD_BootReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            EncryptedSettingsManager settings = new EncryptedSettingsManager(context);
            if (settings.isAutoStartEnabled()) {
                Log.i(TAG, "Boot detected, starting OSD Service as requested.");
                OsdUtil util = new OsdUtil(context.getApplicationContext(), null);
                util.startServer();
            }
        }
    }
}
