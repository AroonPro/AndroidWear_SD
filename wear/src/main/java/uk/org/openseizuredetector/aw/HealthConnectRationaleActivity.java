package uk.org.openseizuredetector.aw;

import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;

/**
 * Activity to explain why the app needs Health Connect permissions.
 * Required by Health Connect.
 */
public class HealthConnectRationaleActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedBundle) {
        super.onCreate(savedBundle);
        // On Wear OS, usually just a simple text explanation or redirecting back.
        // For now, we'll just finish it since permissions are handled via the system UI.
        finish();
    }
}
