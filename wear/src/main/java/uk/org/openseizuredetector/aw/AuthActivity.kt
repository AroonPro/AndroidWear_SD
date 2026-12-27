package uk.org.openseizuredetector.aw

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import uk.org.openseizuredetector.openseizuredetector.EncryptedSettingsManager
import uk.org.openseizuredetector.openseizuredetector.SshCluster
import uk.org.openseizuredetector.openseizuredetector.data.Profile
import uk.org.openseizuredetector.openseizuredetector.utils.SettingsUtil
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * AuthActivity - Universal Headless GitHub Handshake for Wear OS.
 * Optimized for GitHub CLI Client ID with JSON body handshake.
 */
class AuthActivity : ComponentActivity() {

    private lateinit var codeDisplay: TextView
    private lateinit var urlDisplay: TextView
    private val client = OkHttpClient()
    private lateinit var mSettingsManager: EncryptedSettingsManager
    private val executor = Executors.newSingleThreadScheduledExecutor()

    companion object {
        private const val TAG = "AuthActivity"
        private const val KEY_FILENAME = "id_rsa_osd"
        // Bram: Official GitHub CLI Client ID (Verified working with curl)
        private const val GITHUB_CLIENT_ID = "178c6fc778ccc68e1d6a" 
        private const val GITHUB_SCOPE = "repo gist read:public_key"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_auth)
        mSettingsManager = EncryptedSettingsManager(this)
        codeDisplay = findViewById(R.id.tv_auth_code)
        urlDisplay = findViewById(R.id.tv_url)
        
        updateUI("INIT HANDSHAKE...")
        startUniversalHandshake()
    }

    /**
     * Initiates the Device Authorization Grant flow using a JSON POST request.
     * Matches the successful 'curl' parameters provided by the user.
     */
    private fun startUniversalHandshake() {
        lifecycleScope.launch(Dispatchers.IO) {
            val url = "https://github.com/login/device/code"
            val jsonRequest = JSONObject().apply {
                put("client_id", GITHUB_CLIENT_ID)
                put("scope", GITHUB_SCOPE)
            }

            val body = jsonRequest.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url(url)
                .post(body)
                .addHeader("Accept", "application/json")
                .addHeader("User-Agent", "OpenSeizureDetector-Wear")
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    val bodyString = response.body?.string() ?: ""
                    Log.d(TAG, "Handshake Response (${response.code}): $bodyString")
                    
                    if (response.isSuccessful) {
                        val json = JSONObject(bodyString)
                        val deviceCode = json.getString("device_code")
                        val userCode = json.getString("user_code")
                        val interval = json.optLong("interval", 5)

                        withContext(Dispatchers.Main) {
                            urlDisplay.text = "github.com/login/device"
                            codeDisplay.text = userCode
                        }

                        startPolling(deviceCode, interval)
                    } else {
                        val err = try { JSONObject(bodyString).optString("error", "FAIL") } catch(e:Exception) { response.code.toString() }
                        updateUIError("HS FAIL: $err")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Handshake Error: ${e.message}")
                updateUIError("NET ERROR")
            }
        }
    }

    /**
     * Polls the GitHub token endpoint until authorization is complete.
     */
    private fun startPolling(deviceCode: String, initialInterval: Long) {
        val pollTask = object : Runnable {
            override fun run() {
                val url = "https://github.com/login/oauth/access_token"
                val jsonRequest = JSONObject().apply {
                    put("client_id", GITHUB_CLIENT_ID)
                    put("device_code", deviceCode)
                    put("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                }

                val body = jsonRequest.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val request = Request.Builder()
                    .url(url)
                    .post(body)
                    .addHeader("Accept", "application/json")
                    .addHeader("User-Agent", "OpenSeizureDetector-Wear")
                    .build()

                try {
                    client.newCall(request).execute().use { response ->
                        val responseData = response.body?.string() ?: ""
                        val json = JSONObject(responseData)

                        if (json.has("access_token")) {
                            val accessToken = json.getString("access_token")
                            mSettingsManager.saveGitHubToken(accessToken)
                            updateUI("VERIFIED!")
                            executor.shutdown()
                            fetchOsdSetup(accessToken)
                        } else if (json.has("error")) {
                            val error = json.getString("error")
                            Log.d(TAG, "Polling status: $error")
                            
                            if (error == "authorization_pending") {
                                // Wait and continue via scheduleWithFixedDelay
                            } else if (error == "slow_down") {
                                executor.schedule(this, initialInterval + 5, TimeUnit.SECONDS)
                            } else {
                                updateUIError("ERR: $error")
                                executor.shutdown()
                            }
                        }
                    }
                } catch (e: Exception) { }
            }
        }
        executor.scheduleWithFixedDelay(pollTask, initialInterval, initialInterval, TimeUnit.SECONDS)
    }

    private fun fetchOsdSetup(token: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            val request = Request.Builder()
                .url("https://api.github.com/gists")
                .addHeader("Authorization", "token $token")
                .addHeader("User-Agent", "OpenSeizureDetector-Wear")
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val gists = JSONArray(response.body?.string() ?: "[]")
                        var setupUrl: String? = null
                        for (i in 0 until gists.length()) {
                            val gist = gists.getJSONObject(i)
                            val files = gist.getJSONObject("files")
                            if (files.has("osd_setup.json")) {
                                setupUrl = files.getJSONObject("osd_setup.json").getString("raw_url")
                                mSettingsManager.saveIpGistId(gist.getString("id"))
                                break
                            }
                        }
                        if (setupUrl != null) downloadAndApplySetup(setupUrl, token)
                        else updateUIError("NO OSD GIST")
                    } else updateUIError("GIST FAIL")
                }
            } catch (e: Exception) { updateUIError("GIST ERROR") }
        }
    }

    private fun downloadAndApplySetup(url: String, token: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .addHeader("Authorization", "token $token")
                    .addHeader("User-Agent", "OpenSeizureDetector-Wear")
                    .build()
                
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val json = JSONObject(response.body?.string() ?: "")
                        
                        if (json.has("ssh")) {
                            val sshJson = json.getJSONObject("ssh")
                            mSettingsManager.saveSshConfig(SshCluster.fromJson(sshJson))
                            if (sshJson.has("ppk")) {
                                FileOutputStream(File(filesDir, KEY_FILENAME)).use { it.write(sshJson.getString("ppk").toByteArray(StandardCharsets.UTF_8)) }
                            }
                        }

                        if (json.has("profiles")) {
                            val profilesArr = json.getJSONArray("profiles")
                            val profileList = mutableListOf<Profile>()
                            for (i in 0 until profilesArr.length()) profileList.add(Profile.fromJson(profilesArr.getJSONObject(i)))
                            mSettingsManager.saveProfiles(profileList)
                            
                            val activeProfile = json.optString("activeProfile", "")
                            if (activeProfile.isNotEmpty()) {
                                for (i in profileList.indices) {
                                    if (profileList[i].name == activeProfile) {
                                        mSettingsManager.setSelectedProfileIndex(i)
                                        break
                                    }
                                }
                            }
                        }

                        if (json.has("webhookUrl")) mSettingsManager.saveLifecycleWebhookUrl(json.getString("webhookUrl"))
                        if (json.has("preferences")) SettingsUtil.applyPreferencesFromJson(applicationContext, json.getJSONObject("preferences").toString())

                        withContext(Dispatchers.Main) {
                            urlDisplay.text = ""
                            codeDisplay.text = "OK!"
                            Toast.makeText(this@AuthActivity, "Setup Complete!", Toast.LENGTH_LONG).show()
                            delay(2000)
                            startForegroundService(Intent(this@AuthActivity, WearSdService::class.java))
                            startActivity(Intent(this@AuthActivity, StartUpActivityWear::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                            finish()
                        }
                    }
                }
            } catch (e: Exception) { updateUIError("APPLY ERR") }
        }
    }

    private fun updateUI(msg: String) {
        runOnUiThread { 
            urlDisplay.text = ""
            codeDisplay.text = msg 
        }
    }

    private fun updateUIError(msg: String) {
        runOnUiThread { 
            urlDisplay.text = ""
            codeDisplay.text = msg 
            Toast.makeText(this@AuthActivity, msg, Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }
}
