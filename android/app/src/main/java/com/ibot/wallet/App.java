package com.ibot.wallet;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.ibot.wallet.data.ApiClient;
import com.ibot.wallet.data.LocalDb;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class App extends Application {
    public static final String PREFS = "ibot_prefs";
    public static final String KEY_SERVER_URL = "server_url";
    public static final String KEY_AUTO_LOCK = "auto_lock";
    public static final String KEY_LAST_BALANCE_UNITS = "last_balance_units";
    public static final String KEY_LAST_BALANCE_AT = "last_balance_at";
    public static final String KEY_REG_PENDING = "registration_pending";
    public static final String KEY_REG_ERROR = "registration_error";
    public static final String KEY_NOTIF_ENABLED = "notifications_enabled";
    public static final String KEY_NOTIF_LAST_SEQ = "notif_last_seq";
    public static final String KEY_NOTIF_BASELINED = "notif_baselined";
    public static final String KEY_PROFILE_DRAFT = "profile_draft_enc";
    public static final String KEY_LOGIN_ID = "login_id";
    public static final String DEFAULT_SERVER = "http://127.0.0.1:8787";
    public static final String CHANNEL_PAYMENTS = "payments";

    public SharedPreferences prefs;
    public ApiClient api;
    public LocalDb db;
    public ExecutorService io;
    public Handler main;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        api = new ApiClient(() -> prefs.getString(KEY_SERVER_URL, DEFAULT_SERVER));
        db = new LocalDb(this);
        io = Executors.newFixedThreadPool(3);
        main = new Handler(Looper.getMainLooper());
        createChannel();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_PAYMENTS, "Payments", NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("Incoming IBOT transactions noticed while the wallet syncs");
                nm.createNotificationChannel(ch);
            }
        }
    }

    public String serverUrl() {
        return prefs.getString(KEY_SERVER_URL, DEFAULT_SERVER);
    }

    public boolean autoLock() {
        return prefs.getBoolean(KEY_AUTO_LOCK, true);
    }

    public boolean notificationsEnabled() {
        return prefs.getBoolean(KEY_NOTIF_ENABLED, true);
    }
}
