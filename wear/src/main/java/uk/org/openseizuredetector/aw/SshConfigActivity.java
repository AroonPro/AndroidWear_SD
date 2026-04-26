package uk.org.openseizuredetector.aw;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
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
 * Managed SSH configuration with masked key display and secured storage.
 */
public class SshConfigActivity extends AppCompatActivity {
    private static final String TAG = "SshConfig";
    private static final String KEY_FILENAME = "id_rsa_osd";
    private static final String KEY_PLACEHOLDER = "********";
    private static final String EXTRA_SSH_KEY = "ssh_key";

    private EditText mEditHost, mEditPort, mEditUser, mEditTunnels, mEditWebhook, mEditKeyContent, mEditLogPath;
    private TextView mStatusText;
    private EncryptedSettingsManager mSettingsManager;
    private WindowManager mWindowManager;
    private View mOverlayView;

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
        mWindowManager = (WindowManager) getSystemService(WINDOW_SERVICE);

        mEditHost = findViewById(R.id.edit_host);
        mEditPort = findViewById(R.id.edit_port);
        mEditUser = findViewById(R.id.edit_user);
        mEditTunnels = findViewById(R.id.edit_tunnels);
        mEditLogPath = findViewById(R.id.edit_log_path);
        mEditWebhook = findViewById(R.id.edit_webhook);
        mEditKeyContent = findViewById(R.id.edit_key_content);
        mStatusText = findViewById(R.id.status_text);

        loadExistingConfig();

        if (getIntent().hasExtra(EXTRA_SSH_KEY)) {
            String key = getIntent().getStringExtra(EXTRA_SSH_KEY);
            if (mEditKeyContent != null) {
                mEditKeyContent.setText(key);
                saveKeyContent(key);
            }
        }

        findViewById(R.id.btn_import_key).setOnClickListener(v -> openFilePicker());
        findViewById(R.id.btn_save_config).setOnClickListener(v -> saveAllAndExit());
        findViewById(R.id.btn_delete_source_key).setOnClickListener(v -> deleteKey());
        findViewById(R.id.btn_wireless_debug).setOnClickListener(v -> checkOverlayPermissionAndOpenDebug());
        
        refreshKeyStatus();
    }

    private void checkOverlayPermissionAndOpenDebug() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!Settings.canDrawOverlays(this)) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                Toast.makeText(this, "Please enable Overlay permission then try again", Toast.LENGTH_LONG).show();
            } else {
                openWirelessDebugWithOverlay();
            }
        } else {
            openWirelessDebugWithOverlay();
        }
    }

    private void openWirelessDebugWithOverlay() {
        try {
            // 1. Open Wireless Debugging Settings
            Intent intent = new Intent(Settings.ACTION_WIFI_IP_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            
            // 2. Create Floating Overlay for Port Input
            showFloatingPortInput();
        } catch (Exception e) {
            Toast.makeText(this, "Could not open settings", Toast.LENGTH_SHORT).show();
        }
    }

    private void showFloatingPortInput() {
        if (mOverlayView != null) return;

        int layoutType;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            layoutType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        } else {
            layoutType = WindowManager.LayoutParams.TYPE_PHONE;
        }

        final WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutType,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);

        params.gravity = Gravity.TOP;
        params.y = 100;

        LayoutInflater inflater = (LayoutInflater) getSystemService(LAYOUT_INFLATER_SERVICE);
        mOverlayView = inflater.inflate(android.R.layout.simple_list_item_1, null); // Dummy base
        
        // Customizing the overlay view for port input
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("OSD: Set ADB Port");
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint("Current: " + mSettingsManager.getAdbPort());
        builder.setView(input);

        builder.setPositiveButton("Set", (dialog, which) -> {
            String portStr = input.getText().toString().trim();
            if (!portStr.isEmpty()) {
                mSettingsManager.setAdbPort(Integer.parseInt(portStr));
                Toast.makeText(this, "Port Saved: " + portStr, Toast.LENGTH_SHORT).show();
            }
        });
        builder.setNegativeButton("Close", (dialog, which) -> dialog.dismiss());
        
        AlertDialog dialog = builder.create();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        } else {
            dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_SYSTEM_ALERT);
        }
        dialog.show();
    }

    private final android.os.Handler mHandler = new android.os.Handler(android.os.Looper.getMainLooper());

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
            mEditKeyContent.setText(KEY_PLACEHOLDER);
            refreshKeyStatus();
        } catch (Exception e) { Log.e(TAG, "Import fail: " + e.getMessage()); }
    }

    private void saveAllAndExit() {
        SshCluster cluster = new SshCluster();
        cluster.host = mEditHost.getText().toString().trim();
        try { cluster.port = Integer.parseInt(mEditPort.getText().toString().trim()); } catch (Exception e) { cluster.port = 22; }
        cluster.user = mEditUser.getText().toString().trim();
        
        String tunnelsRaw = mEditTunnels.getText().toString().trim();
        cluster.tunnels = new ArrayList<>();
        if (!tunnelsRaw.isEmpty()) {
            String[] parts = tunnelsRaw.split("[;\\s]+");
            for (String p : parts) if (!p.isEmpty()) cluster.tunnels.add(p);
        }

        // Key Persistence: Only save if NOT the placeholder
        String key = mEditKeyContent.getText().toString().trim();
        if (!key.isEmpty() && !key.equals(KEY_PLACEHOLDER)) {
            saveKeyContent(key);
        }

        mSettingsManager.saveSshConfig(cluster);
        mSettingsManager.saveLifecycleWebhookUrl(mEditWebhook.getText().toString().trim());
        mSettingsManager.saveMidnightLogPath(mEditLogPath.getText().toString().trim());

        Toast.makeText(this, "Secured Config Saved", Toast.LENGTH_SHORT).show();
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
        mEditKeyContent.setText("");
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
        mEditLogPath.setText(mSettingsManager.getMidnightLogPath());
        
        // Show placeholder if key exists in secured storage
        if (new File(getFilesDir(), KEY_FILENAME).exists()) {
            mEditKeyContent.setText(KEY_PLACEHOLDER);
        }
    }
}
