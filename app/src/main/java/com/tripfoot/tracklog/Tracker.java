package com.tripfoot.tracklog;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.os.BatteryManager;

import java.util.List;
import java.util.Locale;

/** 一次记录的核心流程：去重 → 取定位 → 逆地理编码（尽力而为）→ 入库 → 排下一次。 */
public class Tracker {

    public static final long INTERVAL = 3L * 3600 * 1000;      // 3 小时
    public static final long MIN_GAP = 150L * 60 * 1000;        // 2.5 小时，双通道去重
    public static final long RETRY_DELAY = 15L * 60 * 1000;     // 失败后 15 分钟重试
    public static final int MAX_RETRY = 3;

    /**
     * @param src        触发来源：alarm / job / retry / manual
     * @param allowEarly true = 不理会最小间隔（手动记录、失败重试）
     * @return 本次是否成功拿到定位
     */
    public static synchronized boolean runOnce(Context ctx, String src, boolean allowEarly) {
        long now = System.currentTimeMillis();
        Db db = Db.get(ctx);
        Db.Rec last = db.last();
        if (!allowEarly && last != null && now - last.ts < MIN_GAP) {
            Scheduler.scheduleNext(ctx);
            return true;   // 视为“已有近期记录”，不算失败
        }

        Location loc = Loc.capture(ctx, 40000L);

        Db.Rec r = new Db.Rec();
        r.ts = now;
        r.src = src;
        r.bat = battery(ctx);
        if (loc != null) {
            r.lat = loc.getLatitude();
            r.lon = loc.getLongitude();
            r.acc = loc.hasAccuracy() ? loc.getAccuracy() : -1;
            r.alt = loc.hasAltitude() ? loc.getAltitude() : -1;
            r.spd = loc.hasSpeed() ? loc.getSpeed() : -1;
            if (now - loc.getTime() > 120_000L) r.src = src + "-cache";
            fillAddress(ctx, r);
        } else {
            r.src = src + "-fail";
        }
        db.insert(r);

        if (loc == null && !"manual".equals(src) && db.failsSinceLastOk() < MAX_RETRY) {
            Scheduler.setAlarm(ctx, now + RETRY_DELAY);        // 15 分钟后重试一次
        } else {
            Scheduler.scheduleNext(ctx);
        }
        return loc != null;
    }

    private static int battery(Context ctx) {
        try {
            Intent i = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i != null) {
                int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (level >= 0 && scale > 0) return level * 100 / scale;
            }
        } catch (Throwable ignore) {
        }
        return -1;
    }

    /** 逆地理编码，拿不到城市/地址就留空，不影响记录。 */
    private static void fillAddress(Context ctx, Db.Rec r) {
        try {
            if (!Geocoder.isPresent()) return;
            Geocoder g = new Geocoder(ctx, Locale.CHINA);
            List<Address> list = g.getFromLocation(r.lat, r.lon, 1);
            if (list == null || list.isEmpty()) return;
            Address a = list.get(0);
            String city = a.getLocality();
            if (empty(city)) city = a.getSubAdminArea();
            if (empty(city)) city = a.getAdminArea();
            String addr = a.getAddressLine(0);
            if (empty(addr)) {
                StringBuilder sb = new StringBuilder();
                append(sb, a.getAdminArea());
                append(sb, a.getLocality());
                append(sb, a.getSubLocality());
                append(sb, a.getThoroughfare());
                append(sb, a.getFeatureName());
                addr = sb.toString();
            }
            r.city = city == null ? "" : city;
            if (addr != null && addr.length() > 100) addr = addr.substring(0, 100);
            r.addr = addr == null ? "" : addr;
        } catch (Throwable ignore) {
        }
    }

    private static boolean empty(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static void append(StringBuilder sb, String s) {
        if (!empty(s)) sb.append(s);
    }
}