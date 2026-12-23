package com.tripfoot.tracklog;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/** 导出：明细 CSV / 月度汇总 CSV / GPX 轨迹，统一落到「下载/行程足迹」。 */
public class Exporter {

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String[] WD = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
    private static final long AWAY_METERS = 50000L;   // 距常驻地 50km 以上算“离开常驻地（出差）”

    private static String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmm", Locale.CHINA).format(new Date());
    }

    private static String esc(String s) {
        if (s == null) return "";
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private static String f6(double v) {
        return String.format(Locale.US, "%.6f", v);
    }

    private static String f1(double v) {
        return String.format(Locale.US, "%.1f", v);
    }

    private static String weekday(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        return WD[c.get(Calendar.DAY_OF_WEEK) - 1];
    }

    private static String hm(long ts) {
        return new SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(new Date(ts));
    }

    // ---------------------------------------------------------------- 明细 CSV

    public static String exportDetail(Context ctx) throws IOException {
        List<Db.Rec> list = Db.get(ctx).all();
        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("序号,日期,时间,星期,纬度,经度,定位精度_米,海拔_米,速度_米每秒,城市,地址,来源,电量_百分比\n");
        int i = 1;
        for (Db.Rec r : list) {
            Date d = new Date(r.ts);
            sb.append(i++).append(',')
                    .append(df.format(d)).append(',')
                    .append(hm(r.ts)).append(',')
                    .append(weekday(r.ts)).append(',');
            if (r.lat != null) {
                sb.append(f6(r.lat)).append(',').append(f6(r.lon)).append(',')
                        .append(r.acc >= 0 ? f1(r.acc) : "").append(',')
                        .append(r.alt != -1 ? f1(r.alt) : "").append(',')
                        .append(r.spd >= 0 ? f1(r.spd) : "").append(',');
            } else {
                sb.append(",,,,,");    // 纬度 经度 精度 海拔 速度 城市 6 个空列
            }
            sb.append(esc(r.city)).append(',')
                    .append(esc(r.addr)).append(',')
                    .append(esc(r.src)).append(',')
                    .append(r.bat >= 0 ? String.valueOf(r.bat) : "").append('\n');
        }
        String name = "行程明细_" + stamp() + ".csv";
        return save(ctx, name, "text/csv", sb.toString());
    }

    // ---------------------------------------------------------------- 月度汇总 CSV

    public static String exportMonthly(Context ctx) throws IOException {
        List<Db.Rec> all = Db.get(ctx).all();
        boolean hasHome = Prefs.hasHome(ctx);
        double hLat = 0, hLon = 0;
        if (hasHome) {
            double[] h = Prefs.home(ctx);
            hLat = h[0];
            hLon = h[1];
        }

        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
        Map<String, List<Db.Rec>> byDay = new LinkedHashMap<>();
        for (Db.Rec r : all) {
            String k = df.format(new Date(r.ts));
            List<Db.Rec> l = byDay.get(k);
            if (l == null) {
                l = new ArrayList<>();
                byDay.put(k, l);
            }
            l.add(r);
        }

        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("【每日】月份,日期,星期,记录数,首次时间,末次时间,最远距离_公里,是否离开常驻地,城市,代表坐标\n");

        // 每月汇总容器
        Map<String, int[]> mCnt = new LinkedHashMap<>();        // [记录天数, 离开常驻地天数, 记录条数]
        Map<String, Double> mMax = new LinkedHashMap<>();
        Map<String, Set<String>> mCity = new LinkedHashMap<>();

        for (Map.Entry<String, List<Db.Rec>> e : byDay.entrySet()) {
            String day = e.getKey();
            String month = day.substring(0, 7);
            List<Db.Rec> l = e.getValue();

            long first = Long.MAX_VALUE, last = Long.MIN_VALUE;
            double maxDist = -1;
            List<String> cities = new ArrayList<>();
            String repLat = "", repLon = "";
            int ok = 0;
            for (Db.Rec r : l) {
                if (r.ts < first) first = r.ts;
                if (r.ts > last) last = r.ts;
                if (r.lat == null) continue;
                ok++;
                if (repLat.isEmpty()) {
                    repLat = f6(r.lat);
                    repLon = f6(r.lon);
                }
                if (hasHome) {
                    double d = dist(hLat, hLon, r.lat, r.lon);
                    if (d > maxDist) maxDist = d;
                }
                if (!r.city.isEmpty() && !cities.contains(r.city)) cities.add(r.city);
            }

            String away = "";
            if (ok == 0) away = "定位失败";
            else if (hasHome) away = maxDist > AWAY_METERS ? "是" : "否";

            sb.append(esc(month)).append(',')
                    .append(day).append(',')
                    .append(weekday(first)).append(',')
                    .append(l.size()).append(',')
                    .append(ok > 0 ? hm(first) : "").append(',')
                    .append(ok > 0 ? hm(last) : "").append(',')
                    .append(maxDist >= 0 ? f1(maxDist / 1000.0) : "").append(',')
                    .append(away).append(',')
                    .append(esc(joinCities(cities, 3))).append(',')
                    .append(repLat.isEmpty() ? "" : repLat + " " + repLon).append('\n');

            // 归集月度
            int[] c = mCnt.get(month);
            if (c == null) {
                c = new int[]{0, 0, 0};
                mCnt.put(month, c);
                mMax.put(month, -1.0);
                mCity.put(month, new LinkedHashSet<String>());
            }
            c[0]++;
            c[1] += "是".equals(away) ? 1 : 0;
            c[2] += l.size();
            if (maxDist > mMax.get(month)) mMax.put(month, maxDist);
            mCity.get(month).addAll(cities);
        }

        sb.append('\n');
        sb.append("【每月】月份,记录天数,离开常驻地天数,最远距离_公里,涉及城市,记录条数\n");
        for (Map.Entry<String, int[]> e : mCnt.entrySet()) {
            String m = e.getKey();
            int[] c = e.getValue();
            double max = mMax.get(m);
            sb.append(m).append(',')
                    .append(c[0]).append(',')
                    .append(hasHome ? String.valueOf(c[1]) : "").append(',')
                    .append(max >= 0 ? f1(max / 1000.0) : "").append(',')
                    .append(esc(joinCities(new ArrayList<>(mCity.get(m)), 10))).append(',')
                    .append(c[2]).append('\n');
        }
        if (!hasHome) {
            sb.append("\n注：未设置常驻地，无法判定“是否离开常驻地”。\n");
        }
        String name = "行程月度汇总_" + stamp() + ".csv";
        return save(ctx, name, "text/csv", sb.toString());
    }

    private static String joinCities(List<String> cities, int max) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cities.size() && i < max; i++) {
            if (i > 0) sb.append('、');
            sb.append(cities.get(i));
        }
        if (cities.size() > max) sb.append("等");
        return sb.toString();
    }

    // ---------------------------------------------------------------- GPX

    public static String exportGpx(Context ctx) throws IOException {
        List<Db.Rec> all = Db.get(ctx).all();
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<gpx version=\"1.1\" creator=\"TripFoot\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n");
        sb.append("  <trk><name>行程足迹</name><trkseg>\n");
        for (Db.Rec r : all) {
            if (r.lat == null) continue;
            sb.append("    <trkpt lat=\"").append(f6(r.lat)).append("\" lon=\"").append(f6(r.lon)).append("\">");
            sb.append("<time>").append(iso.format(new Date(r.ts))).append("</time>");
            if (r.alt != -1) sb.append("<ele>").append(f1(r.alt)).append("</ele>");
            sb.append("</trkpt>\n");
        }
        sb.append("  </trkseg></trk>\n");
        sb.append("</gpx>\n");
        String name = "行程轨迹_" + stamp() + ".gpx";
        return save(ctx, name, "application/gpx+xml", sb.toString());
    }

    // ---------------------------------------------------------------- 保存

    private static String save(Context ctx, String name, String mime, String content) throws IOException {
        byte[] data = content.getBytes(UTF8);
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/行程足迹");
            Uri uri = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new IOException("无法在“下载”中创建文件");
            OutputStream os = ctx.getContentResolver().openOutputStream(uri);
            if (os == null) throw new IOException("无法写入文件");
            try {
                os.write(data);
                os.flush();
            } finally {
                try {
                    os.close();
                } catch (Throwable ignore) {
                }
            }
            return "手机存储/Download/行程足迹/" + name;
        } else {
            File base = ctx.getExternalFilesDir(null);
            if (base == null) base = ctx.getFilesDir();
            File dir = new File(base, "行程足迹");
            if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法创建目录");
            File f = new File(dir, name);
            FileOutputStream fo = new FileOutputStream(f);
            try {
                fo.write(data);
                fo.flush();
            } finally {
                try {
                    fo.close();
                } catch (Throwable ignore) {
                }
            }
            return f.getAbsolutePath();
        }
    }

    // ---------------------------------------------------------------- 工具

    /** 球面距离（米） */
    public static double dist(double lat1, double lon1, double lat2, double lon2) {
        double R = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * R * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }
}
