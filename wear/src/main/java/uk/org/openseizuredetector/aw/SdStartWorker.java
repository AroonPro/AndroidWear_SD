package uk.org.openseizuredetector.aw;

import android.content.Context;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import uk.org.openseizuredetector.openseizuredetector.utils.OsdUtil;

/**
 * SdStartWorker - Helper worker to start the OSD service from background (e.g. boot).
 * WorkManager is granted more leeway for starting foreground services on Android 14.
 */
public class SdStartWorker extends Worker {
    private static final String TAG = "OSD_StartWorker";

    public SdStartWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Log.i(TAG, "doWork(): Attempting to start OSD service via WorkManager.");
        try {
            OsdUtil util = new OsdUtil(getApplicationContext(), null);
            util.startServer();
            return Result.success();
        } catch (Exception e) {
            Log.e(TAG, "doWork(): Error starting service: " + e.getMessage());
            return Result.retry();
        }
    }
}
