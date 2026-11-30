package com.netmth.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

public class MainActivity extends Activity {

    private WebView web;
    private boolean asked = false;
    private ValueCallback<Uri[]> fileCb;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                if (url.startsWith("intent:")) {
                    try {
                        Intent i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                        startActivity(i);
                    } catch (Exception e) {
                        // sin accion
                    }
                    return true;
                }
                return false;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) {
                    fileCb.onReceiveValue(null);
                }
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("image/*");
                try {
                    startActivityForResult(Intent.createChooser(i, "Foto"), 7);
                } catch (Exception e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });

        web.addJavascriptInterface(new Bridge(), "NetMTH");
        web.loadUrl("file:///android_asset/index.html");

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!OverlayService.canDraw(this) && !asked) {
            asked = true;
            askOverlay();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == 7 && fileCb != null) {
            Uri[] r = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                r = new Uri[]{data.getData()};
            }
            fileCb.onReceiveValue(r);
            fileCb = null;
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    private void askOverlay() {
        if (OverlayService.canDraw(this)) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Permiso necesario")
                .setMessage("Para que la bolita flote sobre otras apps, activa \"Mostrar sobre otras apps\" para NET MTH.")
                .setPositiveButton("Activar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        openOverlaySettings();
                    }
                })
                .setNegativeButton("Ahora no", null)
                .show();
    }

    private void openOverlaySettings() {
        if (Build.VERSION.SDK_INT >= 23) {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        }
    }

    public class Bridge {

        @JavascriptInterface
        public boolean showBubble() {
            if (!OverlayService.canDraw(MainActivity.this)) {
                return false;
            }
            Intent i = new Intent(MainActivity.this, OverlayService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
            return true;
        }

        @JavascriptInterface
        public void hideBubble() {
            stopService(new Intent(MainActivity.this, OverlayService.class));
        }

        @JavascriptInterface
        public boolean isBubble() {
            return OverlayService.running;
        }

        @JavascriptInterface
        public void openOverlay() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    askOverlay();
                }
            });
        }

        @JavascriptInterface
        public void openGame(String p) {
            try {
                Intent i = getPackageManager().getLaunchIntentForPackage(p);
                if (i != null) {
                    startActivity(i);
                }
            } catch (Exception e) {
                // sin accion
            }
        }

        @JavascriptInterface
        public String perms() {
            return "[" + OverlayService.canDraw(MainActivity.this) + "]";
        }
    }
}
