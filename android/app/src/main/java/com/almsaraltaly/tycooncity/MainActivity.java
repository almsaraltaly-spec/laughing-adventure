package com.almsaraltaly.tycooncity;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.media.AudioAttributes;
import android.util.Base64;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Tycoon City: a thin native shell around the game (WebView) with system TTS and in-app updates. */
public class MainActivity extends Activity {

    private static final String BASE =
            "https://raw.githubusercontent.com/almsaraltaly-spec/laughing-adventure/game-updates/releases/";

    private WebView web;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private final List<Object[]> ttsQueue = new ArrayList<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private long lastBack = 0;

    // update state
    private String updUrl = null;
    private long updSize = 0;
    private String updSha = "";

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        web = new WebView(this);
        web.setBackgroundColor(0xFF061F1D);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);

        web.addJavascriptInterface(new TtsBridge(), "AndroidTTS");
        web.addJavascriptInterface(new AppBridge(), "AndroidApp");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true; // the game never navigates away
            }
        });

        initTts();
        cleanOldUpdate();
        web.loadUrl("file:///android_asset/index.html");
    }

    // ---------------------------------------------------------------- helpers
    private void js(final String code) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (web != null) web.evaluateJavascript(code, null);
            }
        });
    }

    private void upd(JSONObject o) {
        js("window.__upd&&window.__upd(" + o.toString() + ")");
    }

    private void updState(String st) {
        try { upd(new JSONObject().put("s", st)); } catch (Exception ignored) { }
    }

    private File updFile() {
        File dir = new File(getExternalFilesDir(null), "updates");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, "update.apk");
    }

    private void cleanOldUpdate() {
        try {
            File f = updFile();
            if (f.exists()) f.delete();
            File p = new File(f.getParentFile(), "update.apk.part");
            if (p.exists()) p.delete();
        } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- system immersive mode
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override protected void onPause() { super.onPause(); if (web != null) web.onPause(); }
    @Override protected void onResume() { super.onResume(); if (web != null) web.onResume(); }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { if (tts != null) { tts.stop(); tts.shutdown(); } } catch (Exception ignored) { }
        io.shutdownNow();
        if (web != null) { web.removeAllViews(); web.destroy(); web = null; }
    }

    @Override
    public void onBackPressed() {
        if (web == null) { super.onBackPressed(); return; }
        web.evaluateJavascript("(function(){try{return window.__androidBack?window.__androidBack():false}catch(e){return false}})()",
                value -> {
                    if ("true".equals(value)) return;
                    long now = System.currentTimeMillis();
                    if (now - lastBack < 2000) {
                        finish();
                    } else {
                        lastBack = now;
                        Toast.makeText(this, R.string.press_again, Toast.LENGTH_SHORT).show();
                    }
                });
    }

    // ---------------------------------------------------------------- text to speech (system engine)
    private void initTts() {
        tts = new TextToSpeech(getApplicationContext(), status -> {
            if (status == TextToSpeech.SUCCESS) {
                try {
                    tts.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                } catch (Exception ignored) { }
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {
                        if (!id.startsWith("s")) js("window.__tts&&window.__tts(" + id + ",'start')");
                    }
                    @Override public void onDone(String id) {
                        if (id.startsWith("s")) synthDone(Integer.parseInt(id.substring(1)));
                        else js("window.__tts&&window.__tts(" + id + ",'end')");
                    }
                    @Override public void onError(String id) { ttsErr(id); }
                    @Override public void onError(String id, int code) { ttsErr(id); }
                });
                synchronized (ttsQueue) {
                    ttsReady = true;
                    for (Object[] q : ttsQueue) doSpeak((Integer) q[0], (String) q[1], (String) q[2], (Float) q[3], (String) q[4], (Boolean) q[5]);
                    ttsQueue.clear();
                }
                js("try{speechSynthesis.onvoiceschanged&&speechSynthesis.onvoiceschanged()}catch(e){}");
            } else {
                synchronized (ttsQueue) {
                    for (Object[] q : ttsQueue) failItem((Integer) q[0], (Boolean) q[5]);
                    ttsQueue.clear();
                }
            }
        });
    }

    private void failItem(int id, boolean synth) {
        if (synth) js("window.__ttsAudio&&window.__ttsAudio(" + id + ",'')");
        else js("window.__tts&&window.__tts(" + id + ",'error')");
    }

    private void ttsErr(String id) {
        if (id.startsWith("s")) {
            try {
                int n = Integer.parseInt(id.substring(1));
                new File(getCacheDir(), "tts_" + n + ".wav").delete();
                failItem(n, true);
            } catch (Exception ignored) { }
        } else {
            js("window.__tts&&window.__tts(" + id + ",'error')");
        }
    }

    /** Reads the synthesized WAV and hands it to the page (played through the game's own AudioContext). */
    private void synthDone(final int id) {
        io.execute(new Runnable() {
            @Override public void run() {
                File f = new File(getCacheDir(), "tts_" + id + ".wav");
                try {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    try (InputStream in = new java.io.FileInputStream(f)) {
                        byte[] buf = new byte[32768];
                        int n;
                        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    }
                    if (bo.size() < 100) { failItem(id, true); return; }
                    js("window.__ttsAudio&&window.__ttsAudio(" + id + ",\"" + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP) + "\")");
                } catch (Exception e) {
                    failItem(id, true);
                } finally {
                    try { f.delete(); } catch (Exception ignored) { }
                }
            }
        });
    }

    private void doSpeak(int id, String text, String lang, float rate, String voiceName, boolean synth) {
        try {
            Voice chosen = null;
            if (voiceName != null && !voiceName.isEmpty()) {
                Set<Voice> vs = tts.getVoices();
                if (vs != null) for (Voice v : vs) if (voiceName.equals(v.getName())) { chosen = v; break; }
            }
            if (chosen != null) {
                tts.setVoice(chosen);
            } else if (lang != null && !lang.isEmpty()) {
                Locale loc = Locale.forLanguageTag(lang);
                int r = tts.setLanguage(loc);
                if (r < TextToSpeech.LANG_AVAILABLE) tts.setLanguage(new Locale(loc.getLanguage()));
            }
            tts.setSpeechRate(Math.max(0.5f, Math.min(2.5f, rate)));
            int res;
            if (synth) {
                File out = new File(getCacheDir(), "tts_" + id + ".wav");
                res = tts.synthesizeToFile(text, new Bundle(), out, "s" + id);
            } else {
                res = tts.speak(text, TextToSpeech.QUEUE_ADD, null, String.valueOf(id));
            }
            if (res == TextToSpeech.ERROR) failItem(id, synth);
        } catch (Exception e) {
            failItem(id, synth);
        }
    }

    private class TtsBridge {
        @JavascriptInterface
        public void speak(int id, String text, String lang, float rate, String voice) {
            enqueue(id, text, lang, rate, voice, false);
        }

        @JavascriptInterface
        public void synth(int id, String text, String lang, float rate, String voice) {
            enqueue(id, text, lang, rate, voice, true);
        }

        private void enqueue(int id, String text, String lang, float rate, String voice, boolean synth) {
            synchronized (ttsQueue) {
                if (!ttsReady) { ttsQueue.add(new Object[]{id, text, lang, rate, voice, synth}); return; }
            }
            doSpeak(id, text, lang, rate, voice, synth);
        }

        @JavascriptInterface
        public void stop() {
            synchronized (ttsQueue) { ttsQueue.clear(); }
            try { if (tts != null) tts.stop(); } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public String voices() {
            JSONArray a = new JSONArray();
            try {
                if (ttsReady && tts != null) {
                    Set<Voice> vs = tts.getVoices();
                    if (vs != null) {
                        for (Voice v : vs) {
                            if (a.length() >= 120) break;
                            a.put(new JSONObject()
                                    .put("n", v.getName())
                                    .put("l", v.getLocale().toLanguageTag())
                                    .put("o", v.isNetworkConnectionRequired() ? 1 : 0));
                        }
                    }
                }
            } catch (Exception ignored) { }
            return a.toString();
        }
    }

    // ---------------------------------------------------------------- in-app updates (GitHub releases)
    private class AppBridge {
        @JavascriptInterface
        public String version() {
            return BuildConfig.VERSION_NAME + "|" + BuildConfig.VERSION_CODE;
        }

        @JavascriptInterface
        public void checkUpdate() {
            io.execute(MainActivity.this::doCheck);
        }

        @JavascriptInterface
        public void download() {
            io.execute(MainActivity.this::doDownload);
        }

        @JavascriptInterface
        public void install() {
            runOnUiThread(MainActivity.this::doInstall);
        }
    }

    private HttpURLConnection open(String u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "TycoonCity-Android");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        return c;
    }

    private void doCheck() {
        try {
            HttpURLConnection c = open(BASE + "version.json?t=" + System.currentTimeMillis());
            if (c.getResponseCode() != 200) { updState("err"); return; }
            StringBuilder sb = new StringBuilder();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n, "UTF-8"));
            }
            JSONObject v = new JSONObject(sb.toString());
            int code = v.getInt("versionCode");
            if (code > BuildConfig.VERSION_CODE) {
                updUrl = BASE + v.getString("apk") + "?t=" + System.currentTimeMillis();
                updSize = v.optLong("size");
                updSha = v.optString("sha256", "");
                upd(new JSONObject().put("s", "avail").put("name", v.optString("versionName", String.valueOf(code)))
                        .put("notes", v.optString("notes", "")).put("size", updSize).put("code", code));
            } else {
                updState("none");
            }
        } catch (Exception e) {
            updState("err");
        }
    }

    private void doDownload() {
        if (updUrl == null) { updState("fail"); return; }
        File part = new File(updFile().getParentFile(), "update.apk.part");
        try {
            HttpURLConnection c = open(updUrl);
            c.setRequestProperty("Accept", "application/octet-stream");
            if (c.getResponseCode() != 200) { updState("fail"); return; }
            long total = c.getContentLengthLong();
            if (total <= 0) total = updSize;
            long got = 0;
            int lastPct = -1;
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    got += n;
                    if (total > 0) {
                        int pct = (int) Math.min(99, got * 100 / total);
                        if (pct != lastPct) {
                            lastPct = pct;
                            upd(new JSONObject().put("s", "prog").put("p", pct));
                        }
                    }
                }
            }
            File dst = updFile();
            if (dst.exists()) dst.delete();
            if (got < 10000) { part.delete(); updState("fail"); return; }
            if (!updSha.isEmpty()) {
                java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
                try (InputStream fin = new java.io.FileInputStream(part)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = fin.read(buf)) > 0) md.update(buf, 0, n);
                }
                StringBuilder hx = new StringBuilder();
                for (byte x : md.digest()) hx.append(String.format("%02x", x));
                if (!hx.toString().equalsIgnoreCase(updSha)) { part.delete(); updState("fail"); return; }
            }
            if (!part.renameTo(dst)) { updState("fail"); return; }
            // sanity: must be this app and a newer version
            android.content.pm.PackageInfo pi = getPackageManager().getPackageArchiveInfo(dst.getAbsolutePath(), 0);
            if (pi == null || !getPackageName().equals(pi.packageName)) { dst.delete(); updState("fail"); return; }
            updState("ready");
        } catch (Exception e) {
            try { part.delete(); } catch (Exception ignored) { }
            updState("fail");
        }
    }

    private void doInstall() {
        try {
            File f = updFile();
            if (!f.exists()) { updState("fail"); return; }
            if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                Intent st = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()));
                startActivity(st);
                updState("perm");
                return;
            }
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            updState("fail");
        }
    }
}
