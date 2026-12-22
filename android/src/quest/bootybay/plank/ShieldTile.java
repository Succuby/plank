package quest.bootybay.plank;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

// Quick Settings tile: shields up / down without opening the app.
public final class ShieldTile extends TileService {
    static void refresh(Context c) {
        try { TileService.requestListeningState(c, new ComponentName(c, ShieldTile.class)); } catch (Exception ignored) { }
    }

    @Override public void onStartListening() { update(); }

    private void update() {
        Tile t = getQsTile();
        if (t == null) return;
        Engine e = Engine.peek();
        boolean up = e != null && e.vpnUp;
        t.setState(up ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("Plank");
        if (Build.VERSION.SDK_INT >= 29) t.setSubtitle(up ? "Shields up" : "Shields down");
        t.updateTile();
    }

    @Override public void onClick() {
        Engine e = Engine.get(this);
        if (e.vpnUp) {
            try { startService(new Intent(this, PlankVpn.class).setAction(PlankVpn.STOP)); } catch (Exception ignored) { }
        } else {
            boolean started = false;
            if (VpnService.prepare(this) == null) {
                try { startForegroundService(new Intent(this, PlankVpn.class).setAction(PlankVpn.START)); started = true; } catch (Exception ignored) { }
            }
            if (!started) openApp();
        }
        new Handler(Looper.getMainLooper()).postDelayed(this::update, 900);
    }

    @SuppressWarnings("deprecation")
    private void openApp() {
        Intent i = new Intent(this, MainActivity.class).putExtra("turnOn", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 5, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        else startActivityAndCollapse(i);
    }
}
