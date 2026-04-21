package uk.org.openseizuredetector.aw;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import uk.org.openseizuredetector.openseizuredetector.EncryptedSettingsManager;
import uk.org.openseizuredetector.openseizuredetector.SshCluster;

/**
 * SshConfigActivity - Unit Regtien Optimized.
 * Forensic configuration management ensuring all network parameters and keys are persistent.
 */
public class SshConfigActivity extends AppCompatActivity {
    private static final String TAG = "SshConfig";
    private static final String KEY_FILENAME = "id_rsa_osd";
    private static final String EXTRA_SSH_KEY = "ssh_key";

    private EditText mEditHost, mEditPort, mEditUser, mEditTunnels, mEditWebhook, mEditKeyContent;
    private TextView mStatusText;
    private EncryptedSettingsManager mSettingsManager;

    private final ActivityResultLauncher<Intent> mFilePickerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    handlePickedKey(result.getData().getData());
                }
            }
    );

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
        mEditKeyContent = findViewById(R.id.edit_key_content);
        mStatusText = findViewById(R.id.status_text);

        loadExistingConfig();

        // ADB Intent Injection for Emulator automation
        if (getIntent().hasExtra(EXTRA_SSH_KEY)) {
            String key = getIntent().getStringExtra(EXTRA_SSH_KEY);
            if (mEditKeyContent != null) {
                mEditKeyContent.setText(key);
                saveKeyContent(key); // Immediate persistence
            }
        }

        findViewById(R.id.btn_import_key).setOnClickListener(v -> openFilePicker());
        findViewById(R.id.btn_save_config).setOnClickListener(v -> saveAllAndExit());
        findViewById(R.id.btn_delete_source_key).setOnClickListener(v -> deleteKey());
        
        refreshKeyStatus();
    }

    private void openFilePicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            mFilePickerLauncher.launch(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No file picker available.", Toast.LENGTH_LONG).show();
        }
    }

    private void handlePickedKey(Uri uri) {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            File file = new File(getFilesDir(), KEY_FILENAME);
            try (FileOutputStream fos = new FileOutputStream(file)) {
                byte[] buffer = new byte[1024];
                int read;
                while ((read = is.read(buffer)) != -1) fos.write(buffer, 0, read);
            }
            refreshKeyStatus();
        } catch (Exception e) { Log.e(TAG, "Import fail: " + e.getMessage()); }
    }

    private void saveAllAndExit() {
        SshCluster cluster = new SshCluster();
        cluster.host = mEditHost.getText().toString().trim();
        try { cluster.port = Integer.parseInt(mEditPort.getText().toString().trim()); } catch (Exception e) { cluster.port = 22; }
        cluster.user = mEditUser.getText().toString().trim();
        
        // Forensische Tunnel Parsing
        String tunnelsRaw = mEditTunnels.getText().toString().trim();
        cluster.tunnels = new ArrayList<>();
        if (!tunnelsRaw.isEmpty()) {
            String[] parts = tunnelsRaw.split("[;\\s]+");
            for (String p : parts) if (!p.isEmpty()) cluster.tunnels.add(p);
        }

        mSettingsManager.saveSshConfig(cluster);
        mSettingsManager.saveLifecycleWebhookUrl(mEditWebhook.getText().toString().trim());

        String key = mEditKeyContent.getText().toString().trim();
        if (!key.isEmpty()) saveKeyContent(key);

        Toast.makeText(this, "Configuration Saved", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void saveKeyContent(String content) {
        try (FileOutputStream fos = new FileOutputStream(new File(getFilesDir(), KEY_FILENAME))) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) { Log.e(TAG, "Key save fail: " + e.getMessage()); }
    }

    private void refreshKeyStatus() {
        boolean exists = new File(getFilesDir(), KEY_FILENAME).exists();
        mStatusText.setText(exists ? "Status: KEY LOADED" : "Status: NO KEY");
        mStatusText.setTextColor(exists ? 0xFF00FF00 : 0xFFFF0000);
    }

    private void deleteKey() {
        new File(getFilesDir(), KEY_FILENAME).delete();
        refreshKeyStatus();
    }

    private void loadExistingConfig() {
        SshCluster cluster = mSettingsManager.getSshConfig();
        if (cluster != null) {
            mEditHost.setText(cluster.host);
            mEditPort.setText(String.valueOf(cluster.port));
            mEditUser.setText(cluster.user);
            if (cluster.tunnels != null) {
                StringBuilder sb = new StringBuilder();
                for (String t : cluster.tunnels) sb.append(t).append("; ");
                mEditTunnels.setText(sb.toString());
            }
        }
        mEditWebhook.setText(mSettingsManager.getLifecycleWebhookUrl());
    }
}
