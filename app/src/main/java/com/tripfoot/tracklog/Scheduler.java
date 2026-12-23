package com.tripfoot.tracklog;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * 双通道调度：
 *  1) AlarmManager 单次精确闹钟（主通道，Doze 下也能准点唤醒，进程用完即死，不常驻内存）
 *  2) JobScheduler 3 小时周期任务（备通道，重启后仍有效，兜底补漏）
 * 两条通道共用 MIN_GAP 去重，不会重复记录。
 */
public class Scheduler {

    public static final String ACTION_ALARM = "com.tripfoot.tracklog.ALARM";
    public static final int REQ_ALARM = 1001;
    public static final int JOB_ID = 2001;

    /** 下一次记录：上一条记录时间 + 3 小时；已过期则 10 秒后补记。已有更早的计划则不覆盖。 */
    public static void scheduleNext(Context c) {
        long now = System.currentTimeMillis();
        long last = Db.get(c).lastTs();
        // 还没有任何记录时，给 5 分钟去授权；有一条记录之后按“上一条 + 3 小时”滚动
        long cand = last <= 0 ? now + 5 * 60_000L : last + Tracker.INTERVAL;
        if (last > 0 && cand < now + 10_000L) cand = now + 10_000L;
        long cur = Prefs.next(c);
        if (cur > now && cur <= cand) return;   // 已有更早的计划（如失败重试），保留它
        setAlarm(c, cand);
    }

    public static void setAlarm(Context c, long triggerAt) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(
                c, REQ_ALARM,
                new Intent(c, AlarmRecv.class).setAction(ACTION_ALARM),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        try {
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            }
            Prefs.setNext(c, triggerAt);
        } catch (SecurityException e) {
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
                Prefs.setNext(c, triggerAt);
            } catch (Throwable ignore) {
            }
        } catch (Throwable ignore) {
        }
    }

    public static void scheduleJob(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            if (js.getPendingJob(JOB_ID) != null) return;
            JobInfo ji = new JobInfo.Builder(JOB_ID, new ComponentName(c, LogJobService.class))
                    .setPeriodic(Tracker.INTERVAL, 30L * 60 * 1000)
                    .setPersisted(true)
                    .build();
            js.schedule(ji);
        } catch (Throwable ignore) {
        }
    }

    public static void ensureAll(Context c) {
        scheduleJob(c);
        scheduleNext(c);
    }
}