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

import uk.org.openseizuredetector.openseizuredetector.EncryptedSettingsManager;
import uk.org.openseizuredetector.openseizuredetector.SshCluster;

public class SshConfigActivity extends AppCompatActivity {
    private static final String TAG = "SshConfigActivity";
    private static final String KEY_FILENAME = "id_rsa_osd";

    private EditText mEditHost, mEditPort, mEditUser, mEditTunnels, mEditWebhook, mEditKeyContent;
    private Button mBtnImport, mBtnSave, mBtnDelete;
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
        
        mBtnImport = findViewById(R.id.btn_import_key);
        mBtnSave = findViewById(R.id.btn_save_config);
        mBtnDelete = findViewById(R.id.btn_delete_source_key);
        mStatusText = findViewById(R.id.status_text);

        loadExistingConfig();

        // Check of de sleutel via ADB/Intent is meegestuurd (handig voor emulator)
        if (getIntent().hasExtra("ssh_key")) {
            String injectedKey = getIntent().getStringExtra("ssh_key");
            if (mEditKeyContent != null) mEditKeyContent.setText(injectedKey);
            Toast.makeText(this, "Key injected via Intent", Toast.LENGTH_SHORT).show();
        }

        mBtnImport.setOnClickListener(v -> openFilePicker());
        mBtnSave.setOnClickListener(v -> saveAllAndConnect());
        mBtnDelete.setOnClickListener(v -> deleteSourceKey());
        
        checkKeyStatus();
    }

    private void openFilePicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            mFilePickerLauncher.launch(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No file picker found. Use ADB or paste manually.", Toast.LENGTH_LONG).show();
        }
    }

    private void handlePickedKey(Uri uri) {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            saveKeyToFile(is);
            Toast.makeText(this, "Key Imported", Toast.LENGTH_SHORT).show();
            checkKeyStatus();
        } catch (Exception e) {
            Log.e(TAG, "Import fail: " + e.getMessage());
        }
    }

    private void saveAllAndConnect() {
        SshCluster cluster = new SshCluster();
        cluster.host = mEditHost.getText().toString().trim();
        try { cluster.port = Integer.parseInt(mEditPort.getText().toString().trim()); } catch (Exception e) { cluster.port = 22; }
        cluster.user = mEditUser.getText().toString().trim();
        mSettingsManager.saveSshConfig(cluster);
        mSettingsManager.saveLifecycleWebhookUrl(mEditWebhook.getText().toString().trim());

        String manualKey = mEditKeyContent.getText().toString().trim();
        if (!manualKey.isEmpty()) {
            try {
                File file = new File(getFilesDir(), KEY_FILENAME);
                try (FileOutputStream fos = new FileOutputStream(file)) {
                    fos.write(manualKey.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Exception e) { Log.e(TAG, "Manual save fail: " + e.getMessage()); }
        }

        Toast.makeText(this, "Settings Saved", Toast.LENGTH_SHORT).show();
        checkKeyStatus();
        finish();
    }

    private void saveKeyToFile(InputStream is) throws Exception {
        File file = new File(getFilesDir(), KEY_FILENAME);
        try (FileOutputStream fos = new FileOutputStream(file)) {
            byte[] buffer = new byte[1024];
            int read;
            while ((read = is.read(buffer)) != -1) {
                fos.write(buffer, 0, read);
            }
        }
    }

    private void checkKeyStatus() {
        File keyFile = new File(getFilesDir(), KEY_FILENAME);
        if (keyFile.exists()) {
            mStatusText.setText("Status: Key Loaded");
            mStatusText.setTextColor(0xFF00FF00);
        } else {
            mStatusText.setText("Status: No Key");
            mStatusText.setTextColor(0xFFFF0000);
        }
    }

    private void deleteSourceKey() {
        File keyFile = new File(getFilesDir(), KEY_FILENAME);
        if (keyFile.exists() && keyFile.delete()) {
            Toast.makeText(this, "Key Deleted", Toast.LENGTH_SHORT).show();
            checkKeyStatus();
        }
    }

    private void loadExistingConfig() {
        SshCluster cluster = mSettingsManager.getSshConfig();
        if (cluster != null) {
            mEditHost.setText(cluster.host);
            mEditPort.setText(String.valueOf(cluster.port));
            mEditUser.setText(cluster.user);
        }
        mEditWebhook.setText(mSettingsManager.getLifecycleWebhookUrl());
    }
}
