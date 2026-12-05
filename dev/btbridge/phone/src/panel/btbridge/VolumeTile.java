package panel.btbridge;

import android.app.Activity;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * A "Volume" quick tile for MIUI's Control center, which has a brightness slider but no volume slider (MIUI 12.0).
 * A tap closes the Control center and opens MIUI's own volume slider for media (the one the volume keys show), so the
 * look stays MIUI's. Add it with the Control center's Edit button.
 */
public class VolumeTile extends TileService {
    @Override public void onStartListening() {
        Tile t = getQsTile();
        if (t == null) return;
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        t.setState(Tile.STATE_ACTIVE);
        t.setLabel("Volume");
        t.setSubtitle(am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max + "%");
        t.updateTile();
    }

    @Override public void onClick() {
        startActivityAndCollapse(new Intent(this, Show.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** An invisible screen that only asks for MIUI's volume slider, then goes. */
    public static class Show extends Activity {
        @Override protected void onCreate(Bundle state) {
            super.onCreate(state);
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI);
            finish();
        }
    }
}
