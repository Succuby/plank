package quest.bootybay.plank;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;

// Raises the shields again after a restart or an app update, if they were up before.
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent intent) {
        try {
            Settings s = Settings.load(c);
            if (!s.enabled || !s.boot) return;
            if (VpnService.prepare(c) != null) return;   // permission gone: wait for the user
            c.startForegroundService(new Intent(c, PlankVpn.class).setAction(PlankVpn.START));
        } catch (Exception ignored) { }
    }
}
