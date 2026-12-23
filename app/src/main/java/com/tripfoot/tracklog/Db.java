package com.tripfoot.tracklog;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/** 本地 SQLite 存储，零第三方依赖。 */
public class Db extends SQLiteOpenHelper {

    private static final String NAME = "tripfoot.db";
    private static final int VER = 1;
    private static Db inst;

    public static synchronized Db get(Context c) {
        if (inst == null) inst = new Db(c.getApplicationContext());
        return inst;
    }

    private Db(Context c) {
        super(c, NAME, null, VER);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE logs(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "ts INTEGER NOT NULL," +
                "lat REAL, lon REAL, acc REAL, alt REAL, spd REAL," +
                "src TEXT, bat INTEGER, city TEXT, addr TEXT)");
        db.execSQL("CREATE INDEX idx_logs_ts ON logs(ts)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
    }

    public static class Rec {
        public long id, ts;
        public Double lat, lon;          // null 表示本次定位失败
        public double acc = -1, alt = -1, spd = -1;
        public String src = "", city = "", addr = "";
        public int bat = -1;
    }

    private static final String COLS = "id,ts,lat,lon,acc,alt,spd,src,bat,city,addr";

    private static Rec read(Cursor c) {
        Rec r = new Rec();
        r.id = c.getLong(0);
        r.ts = c.getLong(1);
        if (!c.isNull(2)) {
            r.lat = c.getDouble(2);
            r.lon = c.getDouble(3);
        }
        r.acc = c.getDouble(4);
        r.alt = c.getDouble(5);
        r.spd = c.getDouble(6);
        r.src = c.isNull(7) ? "" : c.getString(7);
        r.bat = c.getInt(8);
        r.city = c.isNull(9) ? "" : c.getString(9);
        r.addr = c.isNull(10) ? "" : c.getString(10);
        return r;
    }

    public long insert(Rec r) {
        ContentValues v = new ContentValues();
        v.put("ts", r.ts);
        if (r.lat != null) {
            v.put("lat", r.lat);
            v.put("lon", r.lon);
        } else {
            v.putNull("lat");
            v.putNull("lon");
        }
        v.put("acc", r.acc);
        v.put("alt", r.alt);
        v.put("spd", r.spd);
        v.put("src", r.src);
        v.put("bat", r.bat);
        v.put("city", r.city);
        v.put("addr", r.addr);
        return getWritableDatabase().insert("logs", null, v);
    }

    /** 最近一条（含失败记录） */
    public Rec last() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + COLS + " FROM logs ORDER BY ts DESC, id DESC LIMIT 1", null);
        try {
            return c.moveToFirst() ? read(c) : null;
        } finally {
            c.close();
        }
    }

    /** 最近一条成功记录 */
    public Rec lastOk() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + COLS + " FROM logs WHERE lat IS NOT NULL ORDER BY ts DESC, id DESC LIMIT 1", null);
        try {
            return c.moveToFirst() ? read(c) : null;
        } finally {
            c.close();
        }
    }

    public long lastTs() {
        Cursor c = getReadableDatabase().rawQuery("SELECT MAX(ts) FROM logs", null);
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    public List<Rec> recent(int n) {
        List<Rec> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + COLS + " FROM logs ORDER BY ts DESC, id DESC LIMIT " + n, null);
        try {
            while (c.moveToNext()) out.add(read(c));
        } finally {
            c.close();
        }
        return out;
    }

    public List<Rec> all() {
        List<Rec> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + COLS + " FROM logs ORDER BY ts ASC, id ASC", null);
        try {
            while (c.moveToNext()) out.add(read(c));
        } finally {
            c.close();
        }
        return out;
    }

    public int count() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM logs", null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public int countOk() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM logs WHERE lat IS NOT NULL", null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public int countSince(long ts) {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM logs WHERE ts >= " + ts, null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    /** 自上次成功记录以后连续失败的次数（用于限制重试次数，防止空转耗电） */
    public int failsSinceLastOk() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM logs WHERE lat IS NULL AND ts > " +
                        "(SELECT COALESCE(MAX(ts),0) FROM logs WHERE lat IS NOT NULL)", null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public void clear() {
        getWritableDatabase().delete("logs", null, null);
    }
}