package uk.org.openseizuredetector.aw;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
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
 * SshConfigActivity - Wear OS Optimized.
 */
public class SshConfigActivity extends AppCompatActivity {
    private static final String TAG = "SshConfig";
    private static final String KEY_FILENAME = "id_rsa_osd";
    private static final String KEY_PLACEHOLDER = "********";
    private static final String SERVICE_TYPE = "_adb-tls-connect._tcp.";

    private EditText mEditHost, mEditPort, mEditUser, mEditTunnels, mEditWebhook, mEditKeyContent, mEditLogPath, mEditAdbPort;
    private TextView mStatusText;
    private EncryptedSettingsManager mSettingsManager;

    private NsdManager mNsdManager;
    private NsdManager.DiscoveryListener mDiscoveryListener;
    private boolean mIsDiscovering = false;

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
        mNsdManager = (NsdManager) getSystemService(Context.NSD_SERVICE);

        mEditHost = findViewById(R.id.edit_host);
        mEditPort = findViewById(R.id.edit_port);
        mEditUser = findViewById(R.id.edit_user);
        mEditTunnels = findViewById(R.id.edit_tunnels);
        mEditAdbPort = findViewById(R.id.edit_adb_port);
        mEditLogPath = findViewById(R.id.edit_log_path);
        mEditWebhook = findViewById(R.id.edit_webhook);
        mEditKeyContent = findViewById(R.id.edit_key_content);
        mStatusText = findViewById(R.id.status_text);

        loadExistingConfig();

        Button btnGh = findViewById(R.id.btn_github_auth);
        if (btnGh != null) {
            btnGh.setText("GitHub Remote Setup");
            btnGh.setOnClickListener(v -> startActivity(new Intent(this, AuthActivity.class)));
        }
        
        findViewById(R.id.btn_import_key).setOnClickListener(v -> openFilePicker());
        findViewById(R.id.btn_save_config).setOnClickListener(v -> saveAllAndExit());
        findViewById(R.id.btn_delete_source_key).setOnClickListener(v -> deleteKey());
        findViewById(R.id.btn_wireless_debug).setOnClickListener(v -> openWirelessDebugSettings());
        
        refreshKeyStatus();
        initializeDiscoveryListener();
    }

    private void initializeDiscoveryListener() {
        mDiscoveryListener = new NsdManager.DiscoveryListener() {
            @Override public void onStartDiscoveryFailed(String serviceType, int errorCode) { stopDiscovery(); }
            @Override public void onStopDiscoveryFailed(String serviceType, int errorCode) { stopDiscovery(); }
            @Override public void onDiscoveryStarted(String serviceType) { mIsDiscovering = true; }
            @Override public void onDiscoveryStopped(String serviceType) { mIsDiscovering = false; }

            @Override
            public void onServiceFound(NsdServiceInfo serviceInfo) {
                if (serviceInfo.getServiceType().contains("adb-tls-connect")) {
                    mNsdManager.resolveService(serviceInfo, new NsdManager.ResolveListener() {
                        @Override public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {}
                        @Override
                        public void onServiceResolved(NsdServiceInfo resolvedServiceInfo) {
                            final int adbPort = resolvedServiceInfo.getPort();
                            runOnUiThread(() -> {
                                mSettingsManager.setAdbPort(adbPort);
                                if (mEditAdbPort != null) mEditAdbPort.setText(String.valueOf(adbPort));
                                updateTunnelsWithAdb(adbPort);
                                Toast.makeText(SshConfigActivity.this, "ADB Port: " + adbPort, Toast.LENGTH_LONG).show();
                                stopDiscovery();
                            });
                        }
                    });
                }
            }
            @Override public void onServiceLost(NsdServiceInfo serviceInfo) {}
        };
    }

    private void updateTunnelsWithAdb(int adbPort) {
        String currentTunnels = mEditTunnels.getText().toString().trim();
        String adbTunnel = "R25555:127.0.0.1:" + adbPort;
        if (currentTunnels.isEmpty()) { mEditTunnels.setText(adbTunnel); }
        else {
            String[] parts = currentTunnels.split("[;\\s]+");
            StringBuilder sb = new StringBuilder();
            boolean found = false;
            for (String p : parts) {
                if (p.startsWith("R25555:")) { sb.append(adbTunnel).append("; "); found = true; }
                else if (!p.isEmpty()) { sb.append(p).append("; "); }
            }
            if (!found) sb.append(adbTunnel);
            mEditTunnels.setText(sb.toString().trim());
        }
    }

    private void startDiscovery() {
        if (mIsDiscovering) return;
        try { mNsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, mDiscoveryListener); }
        catch (Exception e) { Log.e(TAG, "mDNS error"); }
    }

    private void stopDiscovery() {
        if (mIsDiscovering && mDiscoveryListener != null) {
            try { mNsdManager.stopServiceDiscovery(mDiscoveryListener); } catch (Exception e) { }
        }
    }

    @Override protected void onResume() { super.onResume(); startDiscovery(); }
    @Override protected void onPause() { super.onPause(); stopDiscovery(); }

    private void openWirelessDebugSettings() {
        startDiscovery();
        try { startActivity(new Intent(Settings.ACTION_WIFI_IP_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception e2) { } }
    }

    private void openFilePicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            mFilePickerLauncher.launch(intent);
        } catch (Exception e) { }
    }

    private void handlePickedKey(Uri uri) {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            File file = new File(getFilesDir(), KEY_FILENAME);
            try (FileOutputStream fos = new FileOutputStream(file) ) {
                byte[] buffer = new byte[1024];
                int read;
                while ((read = is.read(buffer)) != -1) fos.write(buffer, 0, read);
            }
            mEditKeyContent.setText(KEY_PLACEHOLDER);
            refreshKeyStatus();
        } catch (Exception e) { }
    }

    private void saveAllAndExit() {
        SshCluster cluster = new SshCluster();
        cluster.host = mEditHost.getText().toString().trim();
        try { cluster.port = Integer.parseInt(mEditPort.getText().toString().trim()); } catch (Exception e) { cluster.port = 22; }
        cluster.user = mEditUser.getText().toString().trim();
        try { cluster.adbPort = Integer.parseInt(mEditAdbPort.getText().toString().trim()); } catch (Exception e) { cluster.adbPort = 5555; }
        String tunnelsRaw = mEditTunnels.getText().toString().trim();
        cluster.tunnels = new ArrayList<>();
        if (!tunnelsRaw.isEmpty()) {
            for (String p : tunnelsRaw.split("[;\\s]+")) if (!p.isEmpty()) cluster.tunnels.add(p);
        }
        String key = mEditKeyContent.getText().toString().trim();
        if (!key.isEmpty() && !key.equals(KEY_PLACEHOLDER)) {
            try (FileOutputStream fos = new FileOutputStream(new File(getFilesDir(), KEY_FILENAME))) {
                fos.write(key.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) { }
        }
        mSettingsManager.saveSshConfig(cluster);
        mSettingsManager.saveLifecycleWebhookUrl(mEditWebhook.getText().toString().trim());
        mSettingsManager.saveMidnightLogPath(mEditLogPath.getText().toString().trim());
        Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void refreshKeyStatus() {
        boolean exists = new File(getFilesDir(), KEY_FILENAME).exists();
        mStatusText.setText(exists ? "KEY LOADED" : "NO KEY");
        mStatusText.setTextColor(exists ? 0xFF00FF00 : 0xFFFF5252);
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
            if (mEditAdbPort != null) mEditAdbPort.setText(String.valueOf(cluster.adbPort));
            if (cluster.tunnels != null) {
                StringBuilder sb = new StringBuilder();
                for (String t : cluster.tunnels) sb.append(t).append("; ");
                mEditTunnels.setText(sb.toString());
            }
        }
        mEditWebhook.setText(mSettingsManager.getLifecycleWebhookUrl());
        mEditLogPath.setText(mSettingsManager.getMidnightLogPath());
        if (new File(getFilesDir(), KEY_FILENAME).exists()) mEditKeyContent.setText(KEY_PLACEHOLDER);
    }
}
