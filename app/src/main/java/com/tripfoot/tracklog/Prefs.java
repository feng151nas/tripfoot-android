package com.tripfoot.tracklog;

import android.content.Context;
import android.content.SharedPreferences;

/** 轻量配置：常驻地坐标 + 下次计划触发时间。 */
public class Prefs {

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("tripfoot", Context.MODE_PRIVATE);
    }

    public static void setNext(Context c, long t) {
        sp(c).edit().putLong("next_at", t).apply();
    }

    public static long next(Context c) {
        return sp(c).getLong("next_at", 0L);
    }

    public static boolean hasHome(Context c) {
        return sp(c).contains("home_lat");
    }

    public static double[] home(Context c) {
        return new double[]{
                Double.longBitsToDouble(sp(c).getLong("home_lat", 0L)),
                Double.longBitsToDouble(sp(c).getLong("home_lon", 0L))
        };
    }

    public static void setHome(Context c, double lat, double lon) {
        sp(c).edit()
                .putLong("home_lat", Double.doubleToLongBits(lat))
                .putLong("home_lon", Double.doubleToLongBits(lon))
                .apply();
    }

    public static void clearHome(Context c) {
        sp(c).edit().remove("home_lat").remove("home_lon").apply();
    }
}