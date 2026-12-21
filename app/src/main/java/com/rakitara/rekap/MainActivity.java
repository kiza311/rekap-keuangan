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
import android.util.Base64;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import org.json.JSONObject;

/** Membungkus assets/index.html. Data disimpan di localStorage milik aplikasi. */
public class MainActivity extends Activity {
    private WebView web;
    private String insetJs = "";
    private boolean tepiKeTepi = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        setContentView(web);
        aturTepiKeTepi();
        web.loadUrl("file:///android_asset/index.html");
        Pengingat.jadwalkan(this);
    }

    /**
     * Android 11+: isi layar penuh, bilah sistem transparan. Ukuran bilah dikirim ke halaman
     * sebagai --i-top dan --i-bottom supaya menu bawah menempel ke dasar layar dan pas dengan HP.
     */
    @SuppressWarnings("deprecation")
    private void aturTepiKeTepi() {
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                if (!insetJs.isEmpty()) v.evaluateJavascript(insetJs, null);
            }
        });
        if (Build.VERSION.SDK_INT < 30) return;
        tepiKeTepi = true;
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarContrastEnforced(false);
        web.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets bar = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            android.graphics.Insets ime = ins.getInsets(WindowInsets.Type.ime());
            float d = getResources().getDisplayMetrics().density;
            boolean papan = ime.bottom > 0;
            v.setPadding(0, 0, 0, papan ? ime.bottom : 0);
            insetJs = "var s=document.documentElement.style;"
                + "s.setProperty('--i-top','" + (bar.top / d) + "px');"
                + "s.setProperty('--i-left','" + (bar.left / d) + "px');"
                + "s.setProperty('--i-right','" + (bar.right / d) + "px');"
                + "s.setProperty('--i-bottom','" + (papan ? 0 : bar.bottom / d) + "px');";
            web.evaluateJavascript(insetJs, null);
            return WindowInsets.CONSUMED;
        });
    }

    /** Segarkan status izin setelah pengguna kembali dari dialog atau pengaturan. */
    @Override
    protected void onResume() {
        super.onResume();
        web.evaluateJavascript("window.depan && window.depan()", null);
        web.evaluateJavascript("window.segarkan && window.segarkan()", null);
    }

    private static final int PILIH_BERKAS = 7;

    @Override
    protected void onActivityResult(int req, int hasil, Intent data) {
        super.onActivityResult(req, hasil, data);
        if (req != PILIH_BERKAS || hasil != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        try (InputStream in = getContentResolver().openInputStream(data.getData())) {
            if (in == null) {
                return;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 8_000_000) {
                    return;
                }
            }
            String isi = new String(out.toByteArray(), StandardCharsets.UTF_8);
            web.evaluateJavascript("window.berkasDipilih && window.berkasDipilih(" + JSONObject.quote(isi) + ")", null);
        } catch (IOException e) {
            android.util.Log.w("Berkas", "Gagal membaca berkas cadangan", e);
        }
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
        /** Simpan gambar atau PDF laporan ke folder Download (Android 10 ke atas). */
        @JavascriptInterface
        public boolean simpanBiner(String nama, String mime, String b64) {
            if (Build.VERSION.SDK_INT < 29 || !nama.matches("[A-Za-z0-9._-]{1,60}")
                    || !(mime.equals("image/png") || mime.equals("application/pdf"))) {
                return false;
            }
            try {
                byte[] data = Base64.decode(b64, Base64.DEFAULT);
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
                    out.write(data);
                }
                return true;
            } catch (IOException | RuntimeException e) {
                return false;
            }
        }

        /** Getaran halus saat transaksi tersimpan, mengikuti pengaturan getar HP. */
        @JavascriptInterface
        public void getar() {
            runOnUiThread(() -> web.performHapticFeedback(Build.VERSION.SDK_INT >= 30
                    ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.CONTEXT_CLICK));
        }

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
        public void pilihBerkas() {
            runOnUiThread(() -> startActivityForResult(
                    new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),
                    PILIH_BERKAS));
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
                if (!tepiKeTepi) {
                    try {
                        getWindow().setStatusBarColor(Color.parseColor(atas));
                        getWindow().setNavigationBarColor(Color.parseColor(bawah));
                    } catch (IllegalArgumentException e) {
                        return;
                    }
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
