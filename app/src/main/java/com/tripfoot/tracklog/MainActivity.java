package com.tripfoot.tracklog;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int REQ_FG = 1;
    private static final int REQ_BG = 2;

    private TextView status;
    private TextView logText;
    private final SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA);
    private final SimpleDateFormat shortFmt = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        status = (TextView) findViewById(R.id.status);
        logText = (TextView) findViewById(R.id.logText);

        findViewById(R.id.btnNow).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (!granted(Manifest.permission.ACCESS_FINE_LOCATION) && !granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
                    toast("先授予定位权限");
                    requestFg();
                    return;
                }
                toast("正在定位，最长 40 秒…");
                new Thread(new Runnable() {
                    public void run() {
                        final boolean ok = Tracker.runOnce(MainActivity.this, "manual", true);
                        runOnUiThread(new Runnable() {
                            public void run() {
                                toast(ok ? "记录成功" : "定位失败，已记一条失败记录");
                                refresh();
                            }
                        });
                    }
                }).start();
            }
        });

        findViewById(R.id.btnCsv).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                doExport(0);
            }
        });
        findViewById(R.id.btnMonth).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                doExport(1);
            }
        });
        findViewById(R.id.btnGpx).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                doExport(2);
            }
        });
        findViewById(R.id.btnPermFg).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                requestFg();
            }
        });
        findViewById(R.id.btnPermBg).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                requestBg();
            }
        });
        findViewById(R.id.btnBattery).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openBatterySetting();
            }
        });
        findViewById(R.id.btnExact).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openExactAlarmSetting();
            }
        });
        findViewById(R.id.btnHome).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Db.Rec r = Db.get(MainActivity.this).lastOk();
                if (r == null) {
                    toast("还没有成功记录，无法设置常驻地");
                    return;
                }
                Prefs.setHome(MainActivity.this, r.lat, r.lon);
                toast("常驻地已设为最近一次成功记录的位置");
                refresh();
            }
        });
        findViewById(R.id.btnClearHome).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Prefs.clearHome(MainActivity.this);
                toast("常驻地已清除");
                refresh();
            }
        });
        findViewById(R.id.btnClear).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("清空全部记录？")
                        .setMessage("清空后不可恢复，建议先导出 CSV。")
                        .setPositiveButton("清空", new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d, int w) {
                                Db.get(MainActivity.this).clear();
                                refresh();
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        try {
            Scheduler.ensureAll(this);
        } catch (Throwable ignore) {
        }
        refresh();
    }

    // ------------------------------------------------------------ 权限

    private boolean granted(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean bgGranted() {
        return Build.VERSION.SDK_INT < 29 || granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
    }

    private void requestFg() {
        requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        }, REQ_FG);
    }

    private void requestBg() {
        if (Build.VERSION.SDK_INT < 29) {
            toast("Android 9 及以下不需要单独开后台定位");
            return;
        }
        requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, REQ_BG);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_FG) {
            boolean fg = granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION);
            if (fg && !bgGranted()) requestBg();   // 前台授权后再单独申请“始终允许”
        }
        try {
            Scheduler.ensureAll(this);
        } catch (Throwable ignore) {
        }
        refresh();
    }

    // ------------------------------------------------------------ 系统设置跳转

    private void openBatterySetting() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
                toast("已经在电池优化白名单里了");
                return;
            }
        } catch (Throwable ignore) {
        }
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable ignore) {
                toast("请到系统设置 → 电池 → 电池优化 中把本应用设为“不限制”");
            }
        }
    }

    private void openExactAlarmSetting() {
        if (Build.VERSION.SDK_INT < 31) {
            toast("Android 12 以下无需设置精确闹钟");
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable ignore) {
            toast("请到系统设置 → 应用 → 特殊权限 → 闹钟和提醒 中允许本应用");
        }
    }

    // ------------------------------------------------------------ 导出

    private void doExport(final int which) {
        try {
            String where;
            if (which == 0) where = Exporter.exportDetail(this);
            else if (which == 1) where = Exporter.exportMonthly(this);
            else where = Exporter.exportGpx(this);
            new AlertDialog.Builder(this)
                    .setTitle("导出成功")
                    .setMessage(where)
                    .setPositiveButton("知道了", null)
                    .show();
        } catch (Throwable t) {
            toast("导出失败：" + t.getMessage());
        }
    }

    // ------------------------------------------------------------ 界面刷新

    private void refresh() {
        StringBuilder sb = new StringBuilder();

        sb.append("【授权状态】\n");
        sb.append("前台定位：").append(granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION) ? "已授权" : "未授权").append('\n');
        sb.append("后台定位：").append(bgGranted() ? "已授权（始终允许）" : "未授权，必须开“始终允许”").append('\n');
        boolean exact = Build.VERSION.SDK_INT < 31 || amCanExact();
        sb.append("精确闹钟：").append(exact ? "允许" : "不允许（仍会记录，触发时间会漂移几十分钟）").append('\n');
        sb.append("电池优化：").append(ignoreBattery() ? "已加入白名单" : "未加入（建议关闭优化）").append('\n');
        sb.append("周期：每 3 小时记录 1 次；失败 15 分钟后重试，最多重试 3 次\n");

        Db db = Db.get(this);
        int total = db.count();
        int ok = db.countOk();
        int since7 = db.countSince(System.currentTimeMillis() - 7L * 24 * 3600 * 1000);
        sb.append("\n【记录概况】\n");
        sb.append("累计 ").append(total).append(" 条（成功 ").append(ok).append("，失败 ").append(total - ok).append("）\n");
        sb.append("近 7 天 ").append(since7).append(" 条（理论 56 条）\n");

        Db.Rec last = db.last();
        if (last != null) {
            sb.append("上次记录：").append(fmt.format(new Date(last.ts))).append(' ');
            if (last.lat != null) {
                sb.append(String.format(Locale.US, "%.5f, %.5f", last.lat, last.lon));
                if (last.acc >= 0) sb.append(" ±").append((int) last.acc).append("m");
                if (!last.city.isEmpty()) sb.append(' ').append(last.city);
            } else {
                sb.append("定位失败");
            }
            sb.append(" [").append(last.src).append("]\n");
        } else {
            sb.append("上次记录：暂无（请点“立即记录一次”测一次）\n");
        }
        long next = Prefs.next(this);
        if (next > 0) {
            sb.append("下次计划：").append(next <= System.currentTimeMillis() ? "即将执行" : fmt.format(new Date(next))).append('\n');
        }

        if (Prefs.hasHome(this)) {
            double[] h = Prefs.home(this);
            sb.append(String.format(Locale.US, "常驻地：%.5f, %.5f\n", h[0], h[1]));
        } else {
            sb.append("常驻地：未设置（用一次成功记录可设，月度汇总才能判断“离开常驻地”）\n");
        }
        status.setText(sb.toString());

        List<Db.Rec> list = db.recent(20);
        StringBuilder ls = new StringBuilder();
        if (list.isEmpty()) {
            ls.append("（暂无记录）");
        } else {
            for (Db.Rec r : list) {
                ls.append(shortFmt.format(new Date(r.ts))).append("  ");
                if (r.lat != null) {
                    ls.append(String.format(Locale.US, "%.5f, %.5f", r.lat, r.lon));
                    if (r.acc >= 0) ls.append(" ±").append((int) r.acc).append("m");
                    if (!r.city.isEmpty()) ls.append(" ").append(r.city);
                    else if (!r.addr.isEmpty()) ls.append(" ").append(r.addr);
                } else {
                    ls.append("——定位失败——");
                }
                ls.append(" [").append(r.src).append("]\n");
            }
        }
        logText.setText(ls.toString());
    }

    private boolean amCanExact() {
        try {
            android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(Context.ALARM_SERVICE);
            return am != null && am.canScheduleExactAlarms();
        } catch (Throwable t) {
            return true;
        }
    }

    private boolean ignoreBattery() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
