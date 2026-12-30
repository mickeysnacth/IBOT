package com.ibot.wallet.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Local cache + device-only data. Never stores keys or PINs. */
public final class LocalDb extends SQLiteOpenHelper {
    private static final String NAME = "ibot_local.db";
    private static final int VERSION = 1;

    public static final class TxRow {
        public String txId;
        public long seq;
        public String type;
        public String direction; // "in" or "out"
        public String counterparty;
        public long amountUnits;
        public long feeUnits;
        public Long nonce;
        public String issuanceId;
        public String status;
        public String clientCreatedAt;
        public String committedAt;
        public String hash;
        public String prevHash;
        public String raw;
    }

    public static final class NotificationRow {
        public long id;
        public String dedupeKey;
        public String title;
        public String body;
        public long createdAt;
        public boolean read;
    }

    public static final class DraftRow {
        public long id;
        public String subject;
        public String message;
        public long createdAt;
    }

    public LocalDb(Context context) {
        super(context, NAME, null, VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE txs ("
                + "tx_id TEXT PRIMARY KEY,"
                + "seq INTEGER NOT NULL,"
                + "type TEXT NOT NULL,"
                + "direction TEXT NOT NULL,"
                + "counterparty TEXT NOT NULL,"
                + "amount_units INTEGER NOT NULL,"
                + "fee_units INTEGER NOT NULL,"
                + "nonce INTEGER,"
                + "issuance_id TEXT,"
                + "status TEXT NOT NULL,"
                + "client_created_at TEXT,"
                + "committed_at TEXT,"
                + "hash TEXT,"
                + "prev_hash TEXT,"
                + "raw TEXT NOT NULL)");
        db.execSQL("CREATE INDEX idx_txs_seq ON txs(seq DESC)");
        db.execSQL("CREATE TABLE notifications ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "dedupe_key TEXT UNIQUE,"
                + "title TEXT NOT NULL,"
                + "body TEXT NOT NULL,"
                + "created_at INTEGER NOT NULL,"
                + "read INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE support_drafts ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "subject TEXT NOT NULL,"
                + "message TEXT NOT NULL,"
                + "created_at INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Phase 2 schema v1; future migrations must be explicit.
    }

    // --- transactions -------------------------------------------------------

    public static String directionFor(JSONObject rec, String myWalletId) {
        String from = rec.optString("from", "");
        String to = rec.optString("to", "");
        if ("issue".equals(rec.optString("type"))) {
            return to.equals(myWalletId) ? "in" : "out";
        }
        return from.equals(myWalletId) ? "out" : "in";
    }

    /** Inserts if new; returns true only when this tx was not cached before. */
    public boolean upsertTransaction(JSONObject rec, String myWalletId) {
        String txId = rec.optString("id", "");
        if (txId.isEmpty()) {
            return false;
        }
        ContentValues cv = new ContentValues();
        cv.put("tx_id", txId);
        cv.put("seq", rec.optLong("seq", 0));
        cv.put("type", rec.optString("type", "transfer"));
        cv.put("direction", directionFor(rec, myWalletId));
        cv.put("counterparty", "out".equals(directionFor(rec, myWalletId))
                ? rec.optString("to", "") : rec.optString("from", ""));
        cv.put("amount_units", rec.optLong("amount_units", 0));
        cv.put("fee_units", rec.optLong("fee_units", 0));
        if (rec.isNull("nonce")) {
            cv.putNull("nonce");
        } else {
            cv.put("nonce", rec.optLong("nonce"));
        }
        if (rec.isNull("issuance_id")) {
            cv.putNull("issuance_id");
        } else {
            cv.put("issuance_id", rec.optString("issuance_id"));
        }
        cv.put("status", rec.optString("status", "settled"));
        cv.put("client_created_at", rec.optString("client_created_at", ""));
        cv.put("committed_at", rec.optString("committed_at", ""));
        cv.put("hash", rec.optString("hash", ""));
        cv.put("prev_hash", rec.optString("prev_hash", ""));
        cv.put("raw", rec.toString());
        long row = getWritableDatabase().insertWithOnConflict(
                "txs", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
        return row != -1;
    }

    public TxRow getTransaction(String txId) {
        try (Cursor c = getReadableDatabase().query("txs", null, "tx_id = ?",
                new String[]{txId}, null, null, null, "1")) {
            return c.moveToFirst() ? readTx(c) : null;
        }
    }

    public List<TxRow> listTransactions(String direction, int limit) {
        List<TxRow> out = new ArrayList<>();
        String where = direction == null ? null : "direction = ?";
        String[] args = direction == null ? null : new String[]{direction};
        try (Cursor c = getReadableDatabase().query("txs", null, where, args,
                null, null, "seq DESC", String.valueOf(limit))) {
            while (c.moveToNext()) {
                out.add(readTx(c));
            }
        }
        return out;
    }

    public long lowestSeq() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT MIN(seq) FROM txs", null)) {
            if (c.moveToFirst() && !c.isNull(0)) {
                return c.getLong(0);
            }
        }
        return 0L;
    }

    public long maxSeq() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT MAX(seq) FROM txs", null)) {
            if (c.moveToFirst() && !c.isNull(0)) {
                return c.getLong(0);
            }
        }
        return 0L;
    }

    public long[] totals() {
        long received = 0;
        long sent = 0;
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT direction, type, SUM(amount_units) FROM txs GROUP BY direction, type", null)) {
            while (c.moveToNext()) {
                String dir = c.getString(0);
                String type = c.getString(1);
                long sum = c.getLong(2);
                if ("in".equals(dir) && "transfer".equals(type)) {
                    received += sum;
                } else if ("out".equals(dir)) {
                    sent += sum;
                }
            }
        }
        return new long[]{received, sent};
    }

    private static TxRow readTx(Cursor c) {
        TxRow t = new TxRow();
        t.txId = c.getString(c.getColumnIndexOrThrow("tx_id"));
        t.seq = c.getLong(c.getColumnIndexOrThrow("seq"));
        t.type = c.getString(c.getColumnIndexOrThrow("type"));
        t.direction = c.getString(c.getColumnIndexOrThrow("direction"));
        t.counterparty = c.getString(c.getColumnIndexOrThrow("counterparty"));
        t.amountUnits = c.getLong(c.getColumnIndexOrThrow("amount_units"));
        t.feeUnits = c.getLong(c.getColumnIndexOrThrow("fee_units"));
        int nonceIdx = c.getColumnIndexOrThrow("nonce");
        t.nonce = c.isNull(nonceIdx) ? null : c.getLong(nonceIdx);
        int issIdx = c.getColumnIndexOrThrow("issuance_id");
        t.issuanceId = c.isNull(issIdx) ? null : c.getString(issIdx);
        t.status = c.getString(c.getColumnIndexOrThrow("status"));
        t.clientCreatedAt = c.getString(c.getColumnIndexOrThrow("client_created_at"));
        t.committedAt = c.getString(c.getColumnIndexOrThrow("committed_at"));
        t.hash = c.getString(c.getColumnIndexOrThrow("hash"));
        t.prevHash = c.getString(c.getColumnIndexOrThrow("prev_hash"));
        t.raw = c.getString(c.getColumnIndexOrThrow("raw"));
        return t;
    }

    // --- notifications ------------------------------------------------------

    public boolean addNotification(String dedupeKey, String title, String body, long createdAt) {
        ContentValues cv = new ContentValues();
        cv.put("dedupe_key", dedupeKey);
        cv.put("title", title);
        cv.put("body", body);
        cv.put("created_at", createdAt);
        cv.put("read", 0);
        long row = getWritableDatabase().insertWithOnConflict(
                "notifications", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
        return row != -1;
    }

    public List<NotificationRow> listNotifications(int limit) {
        List<NotificationRow> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("notifications", null, null, null,
                null, null, "created_at DESC", String.valueOf(limit))) {
            while (c.moveToNext()) {
                NotificationRow n = new NotificationRow();
                n.id = c.getLong(c.getColumnIndexOrThrow("id"));
                n.dedupeKey = c.getString(c.getColumnIndexOrThrow("dedupe_key"));
                n.title = c.getString(c.getColumnIndexOrThrow("title"));
                n.body = c.getString(c.getColumnIndexOrThrow("body"));
                n.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
                n.read = c.getInt(c.getColumnIndexOrThrow("read")) != 0;
                out.add(n);
            }
        }
        return out;
    }

    public int unreadCount() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM notifications WHERE read = 0", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public void markAllNotificationsRead() {
        getWritableDatabase().execSQL("UPDATE notifications SET read = 1 WHERE read = 0");
    }

    // --- support drafts -----------------------------------------------------

    public long saveSupportDraft(String subject, String message) {
        ContentValues cv = new ContentValues();
        cv.put("subject", subject);
        cv.put("message", message);
        cv.put("created_at", System.currentTimeMillis());
        return getWritableDatabase().insert("support_drafts", null, cv);
    }

    public List<DraftRow> listSupportDrafts() {
        List<DraftRow> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("support_drafts", null, null, null,
                null, null, "created_at DESC", "20")) {
            while (c.moveToNext()) {
                DraftRow d = new DraftRow();
                d.id = c.getLong(c.getColumnIndexOrThrow("id"));
                d.subject = c.getString(c.getColumnIndexOrThrow("subject"));
                d.message = c.getString(c.getColumnIndexOrThrow("message"));
                d.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
                out.add(d);
            }
        }
        return out;
    }

    public void deleteSupportDraft(long id) {
        getWritableDatabase().delete("support_drafts", "id = ?", new String[]{String.valueOf(id)});
    }

    public void wipeAll() {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("txs", null, null);
        db.delete("notifications", null, null);
        db.delete("support_drafts", null, null);
    }
}
