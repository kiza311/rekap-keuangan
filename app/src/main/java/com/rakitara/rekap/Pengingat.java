package com.rakitara.rekap;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** Pengingat tagihan: satu alarm harian sekitar jam 9 pagi, tanpa internet. */
public class Pengingat extends BroadcastReceiver {
    private static final String KANAL = "tagihan";
    private static final String HARIAN = "com.rakitara.rekap.HARIAN";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("pengingat", Context.MODE_PRIVATE);
    }

    static void simpan(Context c, String json) {
        if (json.equals(prefs(c).getString("tagihan", ""))) {
            return;
        }
        prefs(c).edit().putString("tagihan", json).apply();
        jadwalkan(c);
    }

    /** Jam 9 berikutnya. Kalau hari ini sudah lewat dan belum terkirim, kirim sebentar lagi. */
    static void jadwalkan(Context c) {
        LocalDateTime sekarang = LocalDateTime.now();
        LocalDateTime kapan = LocalDate.now().atTime(LocalTime.of(9, 0));
        if (!sekarang.isBefore(kapan)) {
            boolean sudah = LocalDate.now().toString().equals(prefs(c).getString("terkirim", ""));
            kapan = sudah ? kapan.plusDays(1) : sekarang.plusMinutes(1);
        }
        long waktu = kapan.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        PendingIntent pi = PendingIntent.getBroadcast(c, 0,
                new Intent(c, Pengingat.class).setAction(HARIAN),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, waktu, pi);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        if (HARIAN.equals(intent.getAction())) {
            periksa(c);
        }
        jadwalkan(c);
    }

    private static void periksa(Context c) {
        if (!c.getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            return;
        }
        boolean terkirim = false;
        try {
            JSONArray daftar = new JSONArray(prefs(c).getString("tagihan", "[]"));
            for (int i = 0; i < daftar.length(); i++) {
                JSONObject t = daftar.getJSONObject(i);
                long sisa = ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(t.getString("d")));
                if (sisa > 0 && sisa != 1 && sisa != 3) {
                    continue;
                }
                String kapan = sisa < 0 ? "telat " + (-sisa) + " hari"
                        : sisa == 0 ? "jatuh tempo hari ini"
                        : sisa == 1 ? "jatuh tempo besok"
                        : "jatuh tempo " + sisa + " hari lagi";
                long kurang = t.getLong("k");
                String isi = rp(t.getLong("t")) + (kurang > 0 ? ", dana kurang " + rp(kurang) : ", dana sudah siap");
                tampilkan(c, i + 1, t.getString("n") + " " + kapan, isi);
                terkirim = true;
            }
        } catch (JSONException | java.time.format.DateTimeParseException e) {
            android.util.Log.w("Pengingat", "Daftar tagihan tidak terbaca", e);
        }
        if (terkirim) {
            prefs(c).edit().putString("terkirim", LocalDate.now().toString()).apply();
        }
    }

    private static String rp(long n) {
        return "Rp" + NumberFormat.getIntegerInstance(new Locale("id", "ID")).format(n);
    }

    static void tampilkan(Context c, int id, String judul, String isi) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(KANAL, "Pengingat tagihan",
                NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent buka = PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        nm.notify(id, new Notification.Builder(c, KANAL)
                .setSmallIcon(R.drawable.notif)
                .setContentTitle(judul)
                .setContentText(isi)
                .setContentIntent(buka)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .build());
    }
}
