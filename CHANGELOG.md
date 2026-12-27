# Changelog - OpenSeizureDetector Wear OS & Phone Gateway

All notable changes to this project will be documented in this file.

## [1.1.0] - 2026-05-17
### Added
- **Universal GitHub Handshake**: Implemented headless OAuth 2.0 Device flow using the official GitHub Desktop Client ID.
- **Dynamic Detection Profiles**: Added support for multiple profiles (TC Standard, Hyperarousal, etc.) that can be defined in GitHub Gists and synced to the watch.
- **Forensic UI (Wear OS)**: 
    - Version text now turns **Green** when SSH Link and Tunnels are active.
    - Heart Rate (HR) display now features **forensic color-coding** (White/Yellow/Red) based on alarm status.
    - Added **Bold Numeric formatting** for all vitals and percentages to improve readability.
    - Implemented **SpO2 Intelligent Hiding**: Sensor line automatically disappears if no data is available (0 value).
- **Gist IP & ACK Tracker**: Automatic updating of external IP in a GitHub Gist with a polling loop to wait for server acknowledgment (`ack.txt`).
- **Dedicated Midnight Logs Directory**: Midnight logs now have their own directory (`logs/midnight/`) for better organization.
- **Bluetooth Config Injection**: Added `/osd/full_setup` endpoint for pushing complete configurations (SSH, Profiles, Prefs) from Phone to Watch via Wearable Message API.

### Fixed
- **Battery Sync Overrule**: Fixed issue where the watch would overwrite the phone's battery level locally; now separated into local and remote tracking.
- **Round Screen Support**: Resolved a `NullPointerException` on circular watches (Galaxy Watch 4) by ensuring all layouts are synchronized with the code.
- **Webserver Compatibility**: Restored `/data` and `/spectrum` legacy endpoints to fix spectrograms and live monitoring on the web interface.
- **Kotlin Integration**: Synchronized project to Kotlin 2.1.0 to resolve binary compatibility issues between modules.

### Security
- **Encrypted Settings Manager**: Extended to handle encrypted storage of GitHub tokens, Gist IDs, and passkeys.
- **Passkey Support**: Added `passkey` field to `SshCluster` for enhanced verification during remote setup.
