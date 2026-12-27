package uk.org.openseizuredetector.android_wear_sd;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.google.android.gms.tasks.OnFailureListener;
import com.google.android.gms.tasks.OnSuccessListener;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.OAuthCredential;
import com.google.firebase.auth.OAuthProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import uk.org.openseizuredetector.openseizuredetector.datasource.SdDataSourceAw;

/**
 * PhoneAppMainActivity - Implementing GitHub Auth (Method 2: Firebase Shield Route).
 * Gets token from Firebase, fetches osd_setup.json Gist, and pushes to Watch via Message API.
 */
public class PhoneAppMainActivity extends Activity {
    private static final String TAG = "PhoneAppMain";
    private TextView mTvStatus;
    private final OkHttpClient mHttpClient = new OkHttpClient();
    private SdDataSourceAw mWatchDataSource;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_phone_app_main);

        mTvStatus = findViewById(R.id.tv_phone_status);
        
        // Initialize the watch data source (for sending messages)
        mWatchDataSource = new SdDataSourceAw(this, mMainHandler, null);
        mWatchDataSource.start();

        findViewById(R.id.btn_github_connect).setOnClickListener(v -> startGitHubAuth());
    }

    private void startGitHubAuth() {
        mTvStatus.setText("Status: Connecting GitHub...");
        
        OAuthProvider.Builder provider = OAuthProvider.newBuilder("github.com");
        List<String> scopes = new ArrayList<>();
        scopes.add("gist");
        provider.setScopes(scopes);

        FirebaseAuth.getInstance()
                .startActivityForSignInWithProvider(this, provider.build())
                .addOnSuccessListener(authResult -> {
                    OAuthCredential credential = (OAuthCredential) authResult.getCredential();
                    if (credential != null) {
                        String token = credential.getAccessToken();
                        Log.i(TAG, "GitHub Auth Success. Token acquired.");
                        mTvStatus.setText("Status: Auth OK. Fetching Gist...");
                        fetchGistAndSync(token);
                    }
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "GitHub Auth Failed: " + e.getMessage());
                    mTvStatus.setText("Status: Auth Failed");
                    Toast.makeText(this, "GitHub Auth Failed", Toast.LENGTH_LONG).show();
                });
    }

    private void fetchGistAndSync(String token) {
        Request request = new Request.Builder()
                .url("https://api.github.com/gists")
                .addHeader("Authorization", "token " + token)
                .addHeader("User-Agent", "OpenSeizureDetector-Phone")
                .build();

        mHttpClient.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                updateStatus("Status: Network Error");
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                if (response.isSuccessful()) {
                    try {
                        String body = response.body().string();
                        JSONArray gists = new JSONArray(body);
                        String setupUrl = null;
                        for (int i = 0; i < gists.length(); i++) {
                            JSONObject gist = gists.getJSONObject(i);
                            JSONObject files = gist.getJSONObject("files");
                            if (files.has("osd_setup.json")) {
                                setupUrl = files.getJSONObject("osd_setup.json").getString("raw_url");
                                break;
                            }
                        }

                        if (setupUrl != null) {
                            downloadAndPushToWatch(setupUrl);
                        } else {
                            updateStatus("Status: No osd_setup.json found");
                        }
                    } catch (Exception e) {
                        updateStatus("Status: Parse Error");
                    }
                } else {
                    updateStatus("Status: GitHub API Error (" + response.code() + ")");
                }
            }
        });
    }

    private void downloadAndPushToWatch(String url) {
        Request request = new Request.Builder().url(url).build();
        mHttpClient.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                updateStatus("Status: Download Error");
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                if (response.isSuccessful()) {
                    try {
                        String configJsonStr = response.body().string();
                        JSONObject configJson = new JSONObject(configJsonStr);
                        
                        // Push to watch via SdDataSourceAw
                        mWatchDataSource.sendFullConfigToWatch(configJson);
                        
                        updateStatus("Status: SETUP SENT TO WATCH!");
                        mMainHandler.post(() -> Toast.makeText(PhoneAppMainActivity.this, "Setup Sent to Watch!", Toast.LENGTH_SHORT).show());
                    } catch (Exception e) {
                        updateStatus("Status: Config Error");
                    }
                }
            }
        });
    }

    private void updateStatus(String status) {
        mMainHandler.post(() -> mTvStatus.setText(status));
    }

    @Override
    protected void onDestroy() {
        if (mWatchDataSource != null) mWatchDataSource.stop();
        super.onDestroy();
    }
}
