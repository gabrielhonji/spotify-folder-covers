package app.folderenhancer.android;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

final class CoverStore extends SQLiteOpenHelper {
    private static final String[] ENTRY_COLUMNS = {"folder_key", "name", "image", "matched"};
    private static CoverStore instance;

    static synchronized CoverStore get(Context context) {
        if (instance == null) instance = new CoverStore(context.getApplicationContext());
        return instance;
    }

    private CoverStore(Context context) {
        super(context, new File(context.getNoBackupFilesDir(), "folder-enhancer.db").getAbsolutePath(),
                null, 2);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE covers (folder_key TEXT PRIMARY KEY NOT NULL, "
                + "name TEXT NOT NULL, image BLOB NOT NULL, matched INTEGER NOT NULL)");
        createThemes(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int before, int after) {
        if (before == 1 && after == 2) createThemes(db);
        else throw new IllegalStateException("Unsupported cover database version");
    }

    private static void createThemes(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE folder_themes (folder_key TEXT PRIMARY KEY NOT NULL, theme TEXT NOT NULL)");
    }

    String theme(String key) {
        try (Cursor cursor = getReadableDatabase().query("folder_themes", new String[]{"theme"},
                "folder_key = ?", new String[]{key}, null, null, null)) {
            return cursor.moveToFirst() ? cursor.getString(0) : FolderTheme.AUTO;
        }
    }

    void saveCustomization(String key, CoverArchive.Entry image, String pendingKey,
            boolean restoreImage, String theme) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (restoreImage) restore(key);
            else if (image != null) save(image, pendingKey);
            if (theme != null) putTheme(db, key, theme);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static void putTheme(SQLiteDatabase db, String key, String theme) {
        if (!CoverKey.valid(key) || !CoverArchive.validBackground(theme)) {
            throw new IllegalArgumentException("Invalid folder background.");
        }
        ContentValues values = new ContentValues(2);
        values.put("folder_key", key);
        values.put("theme", theme);
        db.replaceOrThrow("folder_themes", null, values);
        try (Cursor result = db.rawQuery("SELECT COUNT(*) FROM folder_themes", null)) {
            if (!result.moveToFirst() || result.getInt(0) > CoverArchive.MAX_COVERS) {
                throw new IllegalStateException("The local background limit was reached.");
            }
        }
    }

    CoverArchive.Backup backup() {
        SQLiteDatabase db = getReadableDatabase();
        db.beginTransaction();
        try {
            Map<String, String> themes = new LinkedHashMap<>();
            try (Cursor cursor = db.query("folder_themes", new String[]{"folder_key", "theme"},
                    null, null, null, null, "folder_key")) {
                while (cursor.moveToNext()) themes.put(cursor.getString(0), cursor.getString(1));
            }
            CoverArchive.Backup result = new CoverArchive.Backup(all(), themes);
            db.setTransactionSuccessful();
            return result;
        } finally {
            db.endTransaction();
        }
    }

    void importBackup(CoverArchive.Backup backup, Set<String> known) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            merge(backup.covers, known);
            for (Map.Entry<String, String> theme : backup.backgrounds.entrySet()) {
                putTheme(db, theme.getKey(), theme.getValue());
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    CoverArchive.Entry find(String key) {
        try (Cursor cursor = byKey(getReadableDatabase(), key)) {
            return cursor.moveToFirst() ? read(cursor) : null;
        }
    }

    CoverArchive.Entry forFolder(String key) {
        SQLiteDatabase db = getReadableDatabase();
        CoverArchive.Entry entry;
        boolean pending;
        try (Cursor cursor = byKey(db, key)) {
            if (!cursor.moveToFirst()) return null;
            entry = read(cursor);
            pending = cursor.getInt(3) == 0;
        }
        if (pending) {
            getWritableDatabase().execSQL("UPDATE covers SET matched = 1 WHERE folder_key = ? AND matched = 0",
                    new Object[]{key});
        }
        return entry;
    }

    List<CoverArchive.Entry> all() {
        List<CoverArchive.Entry> entries = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().query("covers", ENTRY_COLUMNS,
                null, null, null, null, "folder_key")) {
            while (rows.moveToNext()) entries.add(read(rows));
        }
        return entries;
    }

    List<PendingCover> pending() {
        List<PendingCover> pending = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().query("covers", new String[]{"folder_key", "name"},
                "matched = 0", null, null, null, "name, folder_key")) {
            while (rows.moveToNext()) {
                pending.add(new PendingCover(rows.getString(0), rows.getString(1)));
            }
        }
        return pending;
    }

    void save(CoverArchive.Entry entry, String pendingKey) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (pendingKey != null && !pendingKey.equals(entry.key)) {
                try (Cursor source = byKey(db, pendingKey)) {
                    if (!source.moveToFirst() || source.getInt(3) != 0
                            || !Arrays.equals(entry.image, source.getBlob(2))) {
                        throw new IllegalStateException("The imported cover changed. Choose it again.");
                    }
                }
                db.delete("covers", "folder_key = ?", new String[]{pendingKey});
            }
            put(db, entry, true);
            checkLimit(db);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void restore(String key) {
        getWritableDatabase().delete("covers", "folder_key = ?", new String[]{key});
    }

    void merge(List<CoverArchive.Entry> entries, Set<String> known) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (CoverArchive.Entry entry : entries) {
                boolean matched = known.contains(entry.key);
                if (!matched) {
                    try (Cursor existing = db.query("covers", new String[]{"matched"},
                            "folder_key = ?", new String[]{entry.key}, null, null, null)) {
                        matched = existing.moveToFirst() && existing.getInt(0) == 1;
                    }
                }
                put(db, entry, matched);
            }
            checkLimit(db);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static void checkLimit(SQLiteDatabase db) {
        try (Cursor result = db.rawQuery("SELECT COUNT(*), COALESCE(SUM(LENGTH(image)), 0) FROM covers", null)) {
            if (!result.moveToFirst() || result.getInt(0) > CoverArchive.MAX_COVERS
                    || result.getLong(1) > CoverArchive.MAX_IMAGES) {
                throw new IllegalStateException("The local cover limit was reached.");
            }
        }
    }

    private static void put(SQLiteDatabase db, CoverArchive.Entry entry, boolean matched) {
        ContentValues values = new ContentValues(4);
        values.put("folder_key", entry.key);
        values.put("name", entry.name);
        values.put("image", entry.image);
        values.put("matched", matched ? 1 : 0);
        db.replaceOrThrow("covers", null, values);
    }

    private static CoverArchive.Entry read(Cursor row) {
        return new CoverArchive.Entry(row.getString(0), row.getString(1), row.getBlob(2));
    }

    private static Cursor byKey(SQLiteDatabase db, String key) {
        return db.query("covers", ENTRY_COLUMNS, "folder_key = ?", new String[]{key}, null, null, null);
    }

    static final class PendingCover {
        final String key;
        final String name;

        PendingCover(String key, String name) {
            this.key = key;
            this.name = name;
        }
    }
}
