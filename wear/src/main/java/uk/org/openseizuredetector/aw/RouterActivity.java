package uk.org.openseizuredetector.aw;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;

public class RouterActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 1. Get the preference (from your standard SharedPreferences file)
        SharedPreferences prefs = getSharedPreferences("OpenSeizureDetector", MODE_PRIVATE);
        boolean useNewUi = prefs.getBoolean("mUseNewUi", false);

        // 2. Decide which UI to launch
        // Note: These classes are in the same project, so they are "visible" here
        Class<?> targetClass = StartUpActivityWear.class;

        Intent intent = new Intent(this, targetClass);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);

        startActivity(intent);

        // 3. Close the router immediately so it's invisible to the user
        finish();
    }
}