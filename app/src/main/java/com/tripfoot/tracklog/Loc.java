package com.tripfoot.tracklog;

import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 直接用系统 LocationManager 取一次定位（不依赖 Google Play 服务，国产手机也能用）。
 * 流程：2 分钟内的缓存立刻用 → 否则同时向 gps / network / fused 请求单次定位 →
 * 拿到精度 ≤60m 的立即收工，否则最长等 timeoutMs → 再退回到 3 小时内的缓存。
 */
public class Loc {

    public static Location capture(Context ctx, long timeoutMs) {
        LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return null;

        List<String> provs = new ArrayList<>();
        try {
            for (String p : lm.getProviders(true)) {
                if (LocationManager.GPS_PROVIDER.equals(p)
                        || LocationManager.NETWORK_PROVIDER.equals(p)
                        || "fused".equals(p)) {
                    provs.add(p);
                }
            }
        } catch (Throwable ignore) {
        }

        // 1) 最近已知位置
        Location cached = null;
        for (String p : provs) {
            try {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (cached == null || l.getTime() > cached.getTime())) cached = l;
            } catch (Throwable ignore) {
            }
        }
        long now = System.currentTimeMillis();
        if (cached != null && now - cached.getTime() <= 2 * 60 * 1000L) return cached;
        if (provs.isEmpty()) return null;

        // 2) 单次实时定位
        final List<Location> got = Collections.synchronizedList(new ArrayList<Location>());
        final CountDownLatch latch = new CountDownLatch(1);
        final Map<String, LocationListener> reg = new HashMap<>();

        for (final String p : provs) {
            LocationListener l = new LocationListener() {
                @Override
                public void onLocationChanged(Location loc) {
                    if (loc == null) return;
                    got.add(loc);
                    if (loc.hasAccuracy() && loc.getAccuracy() <= 60f) latch.countDown();
                }
            };
            try {
                lm.requestLocationUpdates(p, 0L, 0f, l, Looper.getMainLooper());
                reg.put(p, l);
            } catch (Throwable ignore) {
                // 后台定位未授权 / 提供者被禁用时会走到这里
            }
        }
        if (reg.isEmpty()) return null;

        try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignore) {
        }
        for (Map.Entry<String, LocationListener> e : reg.entrySet()) {
            try {
                lm.removeUpdates(e.getValue());
            } catch (Throwable ignore) {
            }
        }

        Location best = null;
        synchronized (got) {
            for (Location l : got) {
                if (best == null || score(l) > score(best)) best = l;
            }
        }
        if (best != null) return best;

        // 3) 兜底：3 小时内的缓存（调用方会标记为 cache 来源）
        if (cached != null && now - cached.getTime() <= 3 * 3600 * 1000L) return cached;
        return null;
    }

    /** 越大越好：精度优先，其次时间新 */
    private static double score(Location l) {
        double acc = l.hasAccuracy() ? l.getAccuracy() : 500d;
        return -acc + (l.getTime() / 1000000.0);
    }
}