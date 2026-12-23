package com.tripfoot.tracklog;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 开机 / 应用更新 / 改时间或时区 → 恢复调度（手机重启后不会断档）。 */
public class BootRecv extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            Scheduler.ensureAll(context.getApplicationContext());
        } catch (Throwable ignore) {
        }
    }
}