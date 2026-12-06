package com.rakitara.rekap;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Membungkus assets/index.html. Data disimpan di localStorage milik aplikasi. */
public class MainActivity extends Activity {
    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Bridge(), "Android");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
        Pengingat.jadwalkan(this);
    }

    /** Segarkan status izin setelah pengguna kembali dari dialog atau pengaturan. */
    @Override
    protected void onResume() {
        super.onResume();
        web.evaluateJavascript("window.depan && window.depan()", null);
        web.evaluateJavascript("window.segarkan && window.segarkan()", null);
    }

    @Override
    protected void onStop() {
        super.onStop();
        web.evaluateJavascript("window.latar && window.latar()", null);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        web.evaluateJavascript("window.segarkan && window.segarkan()", null);
    }

    /** Android 13 ke atas: minta izin sekali. Kalau sudah pernah ditolak, buka pengaturan. */
    private void mintaIzin() {
        boolean pernah = getPreferences(MODE_PRIVATE).getBoolean("sudahMinta", false);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && (!pernah || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("sudahMinta", true).apply();
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        } else {
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
    }

    /** Tombol kembali: ke Beranda dulu, baru keluar. */
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        web.evaluateJavascript("window.goBack ? window.goBack() : false", handled -> {
            if (!"true".equals(handled)) {
                finish();
            }
        });
    }

    private class Bridge {
        /** Sembunyikan isi aplikasi dari daftar aplikasi terakhir dan tangkapan layar saat PIN aktif. */
        @JavascriptInterface
        public void aman(boolean aktif) {
            runOnUiThread(() -> {
                if (aktif) {
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                } else {
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
                }
            });
        }

        /** Android 10 ke atas: tulis ke folder Download tanpa izin tambahan. */
        @JavascriptInterface
        public boolean simpanFile(String nama, String mime, String isi) {
            if (Build.VERSION.SDK_INT < 29) {
                return false;
            }
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, nama);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) {
                    return false;
                }
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) {
                        return false;
                    }
                    out.write(isi.getBytes(StandardCharsets.UTF_8));
                }
                return true;
            } catch (IOException | RuntimeException e) {
                return false;
            }
        }

        @JavascriptInterface
        public void bagikan(String judul, String isi) {
            runOnUiThread(() -> startActivity(Intent.createChooser(
                    new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, isi), judul)));
        }

        @JavascriptInterface
        public String tempel() {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData d = cm.getPrimaryClip();
            return d != null && d.getItemCount() > 0 ? String.valueOf(d.getItemAt(0).coerceToText(MainActivity.this)) : "";
        }

        /** Samakan warna bilah sistem dengan tema aplikasi supaya menu bawah menyatu. */
        @JavascriptInterface
        @SuppressWarnings("deprecation")
        public void warna(String atas, String bawah, boolean terang) {
            runOnUiThread(() -> {
                try {
                    getWindow().setStatusBarColor(Color.parseColor(atas));
                    getWindow().setNavigationBarColor(Color.parseColor(bawah));
                } catch (IllegalArgumentException e) {
                    return;
                }
                View d = getWindow().getDecorView();
                int ikon = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                d.setSystemUiVisibility(terang ? d.getSystemUiVisibility() | ikon : d.getSystemUiVisibility() & ~ikon);
            });
        }

        @JavascriptInterface
        public void jadwal(String json) {
            Pengingat.simpan(MainActivity.this, json);
        }

        @JavascriptInterface
        public boolean notifAktif() {
            return getSystemService(NotificationManager.class).areNotificationsEnabled();
        }

        @JavascriptInterface
        public void izinNotif() {
            runOnUiThread(MainActivity.this::mintaIzin);
        }

        @JavascriptInterface
        public void tesNotif() {
            Pengingat.tampilkan(MainActivity.this, 0, "Pengingat aktif", "Notifikasi tagihan akan muncul seperti ini.");
        }

        @JavascriptInterface
        public void copy(String text) {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("Cadangan Rekap Keuangan", text));
        }
    }
}
