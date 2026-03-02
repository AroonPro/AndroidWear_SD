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

public class AWSdMainActivity extends Activity {

    private final static String TAG = "AWSdMainActivity";

    private TextView mTextView;
    private Spinner mProfileSpinner;
    private OsdUtil mUtil;

    private long lastPress;
    private Toast backpressToast;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wear_app_main);
        
        mUtil = new OsdUtil(this, new Handler(Looper.getMainLooper()));
        
        final ViewStub stub = findViewById(R.id.watch_view_stub);
        View inflated = stub.inflate();

        mTextView = inflated.findViewById(R.id.text);
        mProfileSpinner = inflated.findViewById(R.id.profileSpinner);

        if (mProfileSpinner != null) {
            setupProfileSpinner();
        }
    }

    private void setupProfileSpinner() {
        String[] profiles = {
                getString(R.string.profile_hyper),
                getString(R.string.profile_standard)
        };

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, profiles);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mProfileSpinner.setAdapter(adapter);

        // Load saved selection, default to 0 (HyperArousal)
        SharedPreferences prefs = mUtil.getPrefs();
        int savedProfile = prefs.getInt("selected_profile", 0);
        mProfileSpinner.setSelection(savedProfile);

        mProfileSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                prefs.edit().putInt("selected_profile", position).apply();
                updateThresholdsForProfile(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void updateThresholdsForProfile(int position) {
        SharedPreferences.Editor editor = mUtil.getPrefs().edit();
        if (position == 0) { // Mijn Profiel (HyperArousal/HB)
            editor.putInt("alarm_threshold", 15); 
            editor.putInt("alarm_ratio_threshold", 4);
            Toast.makeText(this, "HyperArousal actief (15/4)", Toast.LENGTH_SHORT).show();
        } else { // Standaard (Graham-TC)
            editor.putInt("alarm_threshold", 80);
            editor.putInt("alarm_ratio_threshold", 12);
            Toast.makeText(this, "Standaard TC actief (80/12)", Toast.LENGTH_SHORT).show();
        }
        editor.apply();
    }

    @Override
    public void onBackPressed() {
        if (System.currentTimeMillis() - lastPress > 2000) {
            backpressToast = Toast.makeText(this, "Nogmaals drukken om af te sluiten", Toast.LENGTH_SHORT);
            backpressToast.show();
            lastPress = System.currentTimeMillis();
        } else {
            if (backpressToast != null) backpressToast.cancel();
            finishAffinity();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
    }

    @Override
    protected void onRestart() {
        super.onRestart();
    }

    @Override
    protected void onResume() {
        super.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }
}
