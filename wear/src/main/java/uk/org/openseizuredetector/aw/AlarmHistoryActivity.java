package uk.org.openseizuredetector.aw;

import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Arrays;
import java.util.Collection;
import java.util.Locale;
import java.util.Objects;

/**
 * AlarmHistoryActivity - Displays alarm statistics for the last 8 hours.
 */
public class AlarmHistoryActivity extends AppCompatActivity {

    TextView historyTv = null;
    Collection<File> files = null;
    String line;
    String summary;
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_alarm_history);

        historyTv = findViewById(R.id.historyTv);
        analyseLogs(historyTv);
    }

    private void analyseLogs(TextView tv) {
        File logDir = new File(getExternalFilesDir(null), "logs");
        if (!logDir.exists()) {
            tv.setText("No logs found.");
            return;
        }

        int alarmCount = 0;
        files = Arrays.asList(Objects.requireNonNull(logDir.listFiles()));

        for (File file : files) {
            try (BufferedReader br = new BufferedReader(new FileReader(file))) {

                while ((line = br.readLine()) != null) {
                    if (line.contains("ALARM") && line.contains("INFO")) {
                        alarmCount++;
                    }
                }
            } catch (Exception e) {
                Log.e("AlarmHistory", "Error reading log", e);
            }
        }

        summary = String.format(Locale.getDefault(), "Last 8 Hours:\nTotal Alarms: %d\nAverage Duration: N/A", alarmCount);
        tv.setText(summary);
    }
}
