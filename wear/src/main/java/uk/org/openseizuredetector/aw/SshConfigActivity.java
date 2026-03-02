package uk.org.openseizuredetector.aw;

import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.util.ArrayList;

import uk.org.openseizuredetector.openseizuredetector.EncryptedSettingsManager;
import uk.org.openseizuredetector.openseizuredetector.SshCluster;
import uk.org.openseizuredetector.openseizuredetector.SshKeyConfig;

public class SshConfigActivity extends AppCompatActivity {
    private static final String TAG = "SshConfigActivity";

    private EditText mEditHost, mEditPort, mEditUser, mEditTunnels, mEditWebhook;
    private Button mBtnImport, mBtnDelete;
    private TextView mStatusText;
    private EncryptedSettingsManager mSettingsManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ssh_config);

        mSettingsManager = new EncryptedSettingsManager(this);

        mEditHost = findViewById(R.id.edit_host);
        mEditPort = findViewById(R.id.edit_port);
        mEditUser = findViewById(R.id.edit_user);
        mEditTunnels = findViewById(R.id.edit_tunnels);
        mEditWebhook = findViewById(R.id.edit_webhook);
        mBtnImport = findViewById(R.id.btn_import_key);
        mBtnDelete = findViewById(R.id.btn_delete_source_key);
        mStatusText = findViewById(R.id.status_text);

        loadExistingConfig();

        mBtnImport.setOnClickListener(v -> saveAndImport());
        mBtnDelete.setOnClickListener(v -> deleteSourceKey());
    }

    private void loadExistingConfig() {
        try {
            SshCluster cluster = mSettingsManager.getSshConfig();
            if (cluster != null) {
                mEditHost.setText(cluster.host);
                mEditPort.setText(String.valueOf(cluster.port > 0 ? cluster.port : 22));
                mEditUser.setText(cluster.user);
                
                if (cluster.tunnels != null && !cluster.tunnels.isEmpty()) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < cluster.tunnels.size(); i++) {
                        sb.append(cluster.tunnels.get(i));
                        if (i < cluster.tunnels.size() - 1) sb.append("; ");
                    }
                    mEditTunnels.setText(sb.toString());
                }
            }
            mEditWebhook.setText(mSettingsManager.getLifecycleWebhookUrl());
        } catch (Exception e) {
            Log.e(TAG, "Error loading config: " + e.getMessage());
        }
    }

    private void saveAndImport() {
        String host = mEditHost.getText().toString().trim();
        String portStr = mEditPort.getText().toString().trim();
        String user = mEditUser.getText().toString().trim();
        String tunnelsStr = mEditTunnels.getText().toString().trim();
        String webhookUrl = mEditWebhook.getText().toString().trim();

        if (host.isEmpty()) {
            Toast.makeText(this, "Host is required", Toast.LENGTH_SHORT).show();
            return;
        }

        SshCluster cluster = new SshCluster();
        cluster.host = host;
        try {
            cluster.port = Integer.parseInt(portStr);
        } catch (NumberFormatException e) {
            cluster.port = 22;
        }
        cluster.user = user;
        cluster.tunnels = new ArrayList<>();
        if (!tunnelsStr.isEmpty()) {
            String[] parts = tunnelsStr.split("[,;\\s]+");
            for (String p : parts) {
                if (!p.trim().isEmpty()) cluster.tunnels.add(p.trim());
            }
        }

        mSettingsManager.saveSshConfig(cluster);
        mSettingsManager.saveLifecycleWebhookUrl(webhookUrl);
        
        Toast.makeText(this, "Configuration Saved", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void deleteSourceKey() {
        File keyFile = new File(SshKeyConfig.KEY_PATH);
        if (keyFile.exists() && keyFile.delete()) {
            Toast.makeText(this, "Key Deleted", Toast.LENGTH_SHORT).show();
        }
    }
}
