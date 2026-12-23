package com.tripfoot.tracklog;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;

/** 闹钟到点 → 短暂持有 WakeLock → 取一次定位入库 → 排下一次 → 进程退出（不常驻）。 */
public class AlarmRecv extends BroadcastReceiver {

    @Override
    public void onReceive(final Context context, Intent intent) {
        final PendingResult pr = goAsync();
        final Context app = context.getApplicationContext();
        final PowerManager.WakeLock[] wl = new PowerManager.WakeLock[1];
        try {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wl[0] = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tripfoot:alarm");
                wl[0].setReferenceCounted(false);
                wl[0].acquire(120000L);
            }
        } catch (Throwable ignore) {
        }

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Tracker.runOnce(app, "alarm", false);
                } catch (Throwable ignore) {
                } finally {
                    try {
                        if (wl[0] != null && wl[0].isHeld()) wl[0].release();
                    } catch (Throwable ignore) {
                    }
                    try {
                        pr.finish();
                    } catch (Throwable ignore) {
                    }
                }
            }
        });
        t.start();
    }
}