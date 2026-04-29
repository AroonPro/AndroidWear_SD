package uk.org.openseizuredetector.aw;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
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
 * Uses mDNS to auto-detect Wireless Debugging port without overlays.
 */
public class SshConfigActivity extends AppCompatActivity {
    private static final String TAG = "SshConfig";
    private static final String KEY_FILENAME = "id_rsa_osd";
    private static final String KEY_PLACEHOLDER = "********";
    private static final String EXTRA_SSH_KEY = "ssh_key";
    private static final String SERVICE_TYPE = "_adb-tls-connect._tcp.";

    private EditText mEditHost, mEditPort, mEditUser, mEditTunnels, mEditWebhook, mEditKeyContent, mEditLogPath;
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
        mEditLogPath = findViewById(R.id.edit_log_path);
        mEditWebhook = findViewById(R.id.edit_webhook);
        mEditKeyContent = findViewById(R.id.edit_key_content);
        mStatusText = findViewById(R.id.status_text);

        loadExistingConfig();

        findViewById(R.id.btn_import_key).setOnClickListener(v -> openFilePicker());
        findViewById(R.id.btn_save_config).setOnClickListener(v -> saveAllAndExit());
        findViewById(R.id.btn_delete_source_key).setOnClickListener(v -> deleteKey());
        findViewById(R.id.btn_wireless_debug).setOnClickListener(v -> openWirelessDebugSettings());
        
        refreshKeyStatus();
        initializeDiscoveryListener();
    }

    private void initializeDiscoveryListener() {
        mDiscoveryListener = new NsdManager.DiscoveryListener() {
            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) { stopDiscovery(); }
            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) { stopDiscovery(); }
            @Override
            public void onDiscoveryStarted(String serviceType) { mIsDiscovering = true; }
            @Override
            public void onDiscoveryStopped(String serviceType) { mIsDiscovering = false; }

            @Override
            public void onServiceFound(NsdServiceInfo serviceInfo) {
                if (serviceInfo.getServiceType().contains("adb-tls-connect")) {
                    mNsdManager.resolveService(serviceInfo, new NsdManager.ResolveListener() {
                        @Override
                        public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {}
                        @Override
                        public void onServiceResolved(NsdServiceInfo resolvedServiceInfo) {
                            final int port = resolvedServiceInfo.getPort();
                            runOnUiThread(() -> {
                                mSettingsManager.setAdbPort(port);
                                if (mEditPort != null) mEditPort.setText(String.valueOf(port));
                                Toast.makeText(SshConfigActivity.this, "ADB Port Gevonden: " + port, Toast.LENGTH_LONG).show();
                                stopDiscovery();
                            });
                        }
                    });
                }
            }
            @Override
            public void onServiceLost(NsdServiceInfo serviceInfo) {}
        };
    }

    private void startDiscovery() {
        if (mIsDiscovering) return;
        try {
            mNsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, mDiscoveryListener);
        } catch (Exception e) { Log.e(TAG, "mDNS error: " + e.getMessage()); }
    }

    private void stopDiscovery() {
        if (mIsDiscovering && mDiscoveryListener != null) {
            try {
                mNsdManager.stopServiceDiscovery(mDiscoveryListener);
            } catch (Exception e) { }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Altijd even kort scannen bij terugkomst uit instellingen
        startDiscovery();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // We stoppen niet direct in onPause als we net de instellingen hebben geopend, 
        // maar voor de zekerheid laten we hem even lopen of we stoppen hem hier als je echt weggaat.
        stopDiscovery();
    }

    private void openWirelessDebugSettings() {
        startDiscovery(); // Start met zoeken voordat we de app verlaten
        try {
            // Direct naar Ontwikkelaarsopties of Wifi instellingen
            Intent intent = new Intent(Settings.ACTION_WIFI_IP_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            Toast.makeText(this, "Zet 'Wireless Debugging' AAN in de instellingen", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception e2) {
                Toast.makeText(this, "Kan instellingen niet openen", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void openFilePicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            mFilePickerLauncher.launch(intent);
        } catch (Exception e) { Toast.makeText(this, "Geen file picker", Toast.LENGTH_SHORT).show(); }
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

        String key = mEditKeyContent.getText().toString().trim();
        if (!key.isEmpty() && !key.equals(KEY_PLACEHOLDER)) {
            try (FileOutputStream fos = new FileOutputStream(new File(getFilesDir(), KEY_FILENAME))) {
                fos.write(key.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) { }
        }

        mSettingsManager.saveSshConfig(cluster);
        mSettingsManager.saveLifecycleWebhookUrl(mEditWebhook.getText().toString().trim());
        mSettingsManager.saveMidnightLogPath(mEditLogPath.getText().toString().trim());

        Toast.makeText(this, "Configuratie opgeslagen", Toast.LENGTH_SHORT).show();
        finish();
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
        if (new File(getFilesDir(), KEY_FILENAME).exists()) {
            mEditKeyContent.setText(KEY_PLACEHOLDER);
        }
    }
}
