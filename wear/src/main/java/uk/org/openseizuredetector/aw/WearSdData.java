package uk.org.openseizuredetector.aw;

import uk.org.openseizuredetector.openseizuredetector.data.SdData;

/**
 * Wear-specific UI/status fields, kept out of shared core SdData.
 */
public class WearSdData extends SdData {
    public boolean mIsCharging = false;
    public String externalIp = "";
    public String gistAck = "";
    public boolean sshActive = false;
    public String activeProfileName = "";
    public boolean mWatchOnBody = true;
}
