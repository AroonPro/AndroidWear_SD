package uk.org.openseizuredetector.aw;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewStub;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import uk.org.openseizuredetector.openseizuredetector.OsdUtil;

/**
 * AWSdMainActivity - Unit Regtien Optimized.
 * Forensic UI management with lazy-loading via ViewStub and zero-leak handler binding.
 */
public class AWSdMainActivity extends Activity {
    private static final String TAG = "AWSdMainActivity";
    private static final String PREF_SELECTED_PROFILE = "selected_profile";

    private Spinner mProfileSpinner;
    private OsdUtil mUtil;
    private long lastPress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wear_app_main);
        
        mUtil = new OsdUtil(getApplicationContext(), new Handler(Looper.getMainLooper()));
        
        // Architecture Rule: Lazy inflation to keep memory footprint low
        final ViewStub stub = findViewById(R.id.watch_view_stub);
        if (stub != null) {
            View inflated = stub.inflate();
            mProfileSpinner = inflated.findViewById(R.id.profileSpinner);
            if (mProfileSpinner != null) setupProfileSpinner();
        }
    }

    private void setupProfileSpinner() {
        final String[] profiles = {
                getString(R.string.profile_hyper),
                getString(R.string.profile_standard)
        };

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, profiles);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mProfileSpinner.setAdapter(adapter);

        final SharedPreferences prefs = mUtil.getPrefs();
        mProfileSpinner.setSelection(prefs.getInt(PREF_SELECTED_PROFILE, 0));

        mProfileSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                prefs.edit().putInt(PREF_SELECTED_PROFILE, position).apply();
                updateThresholds(position);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void updateThresholds(int position) {
        SharedPreferences.Editor editor = mUtil.getPrefs().edit();
        if (position == 0) {
            editor.putInt("alarm_threshold", 15); 
            editor.putInt("alarm_ratio_threshold", 4);
        } else {
            editor.putInt("alarm_threshold", 80);
            editor.putInt("alarm_ratio_threshold", 12);
        }
        editor.apply();
    }

    @Override
    public void onBackPressed() {
        long now = System.currentTimeMillis();
        if (now - lastPress > 2000) {
            Toast.makeText(this, "Druk nogmaals om af te sluiten", Toast.LENGTH_SHORT).show();
            lastPress = now;
        } else {
            finishAffinity();
        }
    }
}
