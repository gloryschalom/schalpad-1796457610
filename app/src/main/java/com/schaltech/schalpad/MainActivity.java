package com.schaltech.schalpad;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.OutputStream;

public class MainActivity extends Activity {

    // Descripteur HID : 16 boutons, croix (hat), stick X/Y -> rapport de 5 octets
    static final int[] DESC = {
        0x05,0x01, 0x09,0x05, 0xA1,0x01,
        0x05,0x09, 0x19,0x01, 0x29,0x10, 0x15,0x00, 0x25,0x01, 0x75,0x01, 0x95,0x10, 0x81,0x02,
        0x05,0x01, 0x09,0x39, 0x15,0x00, 0x25,0x07, 0x75,0x08, 0x95,0x01, 0x81,0x42,
        0x09,0x30, 0x09,0x31, 0x15,0x00, 0x26,0xFF,0x00, 0x75,0x08, 0x95,0x02, 0x81,0x02,
        0xC0
    };

    WebView web;
    BluetoothHidDevice hid;
    BluetoothDevice host;
    volatile String mode = "usb";
    volatile OutputStream usbOut;

    static byte[] desc() {
        byte[] b = new byte[DESC.length];
        for (int i = 0; i < b.length; i++) b[i] = (byte) DESC[i];
        return b;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        web.addJavascriptInterface(new Bridge(), "SchalPad");
        web.setWebViewClient(new WebViewClient());
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) {
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    // Envoie l'etat de la liaison a la page (point vert / texte)
    void status(final boolean ok, final String txt) {
        runOnUiThread(new Runnable() {
            public void run() {
                web.evaluateJavascript("window.onLink(" + ok + "," + org.json.JSONObject.quote(txt) + ")", null);
            }
        });
    }

    class Bridge {
        @JavascriptInterface
        public void setMode(String m) {
            mode = m;
            runOnUiThread(new Runnable() {
                public void run() { startMode(); }
            });
        }

        @JavascriptInterface
        public void send(String hex) {
            try {
                byte[] b = new byte[hex.length() / 2];
                for (int i = 0; i < b.length; i++) {
                    b[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
                }
                if ("bluetooth".equals(mode)) {
                    if (hid != null && host != null) hid.sendReport(host, 0, b);
                } else {
                    OutputStream o = usbOut;
                    if (o != null) { o.write(b); o.flush(); }
                }
            } catch (Exception e) { }
        }
    }

    void startMode() {
        if ("bluetooth".equals(mode)) startBt(); else startUsb();
    }

    // ---------- Bluetooth (sans root) ----------
    void startBt() {
        if (Build.VERSION.SDK_INT >= 31 &&
            (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
             || checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED)) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT,
                                            Manifest.permission.BLUETOOTH_ADVERTISE}, 7);
            return;
        }
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad == null) { status(false, "Pas de Bluetooth sur ce telephone"); return; }
        if (!ad.isEnabled()) { status(false, "Active le Bluetooth puis touche Bluetooth a nouveau"); return; }
        if (hid != null) { discoverable(); return; }
        try {
            ad.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
                public void onServiceConnected(int profile, BluetoothProfile proxy) {
                    try {
                        hid = (BluetoothHidDevice) proxy;
                        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                            "SchalPad", "Manette Schal Tech", "Schal Tech", (byte) 0x08, desc());
                        hid.registerApp(sdp, null, null, getMainExecutor(), cb);
                        discoverable();
                    } catch (Exception e) { status(false, "Erreur Bluetooth HID : " + e.getMessage()); }
                }
                public void onServiceDisconnected(int profile) { hid = null; host = null; }
            }, BluetoothProfile.HID_DEVICE);
        } catch (Exception e) { status(false, "Erreur Bluetooth : " + e.getMessage()); }
    }

    final BluetoothHidDevice.Callback cb = new BluetoothHidDevice.Callback() {
        @Override
        public void onConnectionStateChanged(BluetoothDevice d, int st) {
            if (st == BluetoothProfile.STATE_CONNECTED) {
                host = d;
                status(true, "Connecte au PC");
            } else if (st == BluetoothProfile.STATE_DISCONNECTED) {
                if (d != null && d.equals(host)) host = null;
                status(false, "Deconnecte - appaire SchalPad depuis le PC");
            }
        }
    };

    void discoverable() {
        try {
            Intent i = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
            i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
            startActivity(i);
            status(false, "Visible 5 min : appaire SchalPad depuis le PC");
        } catch (Exception e) { status(false, "Impossible de rendre visible : " + e.getMessage()); }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if ("bluetooth".equals(mode)) startBt();
    }

    // ---------- USB (root + noyau avec gadget HID) ----------
    void startUsb() {
        status(false, "USB : preparation (root requis)...");
        new Thread(new Runnable() {
            public void run() {
                try {
                    if (usbOut != null) { status(true, "USB pret"); return; }
                    StringBuilder esc = new StringBuilder();
                    for (int x : DESC) esc.append(String.format("\\x%02x", x));
                    String sh =
                        "if [ ! -e /dev/hidg0 ]; then "
                        + "G=$(ls -d /config/usb_gadget/*/ 2>/dev/null | head -1); "
                        + "[ -z \"$G\" ] && exit 2; "
                        + "F=${G}functions/hid.schalpad; mkdir -p $F || exit 3; "
                        + "echo 0 > $F/protocol; echo 0 > $F/subclass; echo 5 > $F/report_length; "
                        + "printf '" + esc + "' > $F/report_desc || exit 4; "
                        + "C=$(ls -d ${G}configs/*/ | head -1); ln -sf $F ${C}f_schalpad; "
                        + "U=$(cat ${G}UDC); echo '' > ${G}UDC; echo $U > ${G}UDC; sleep 1; "
                        + "fi; [ -e /dev/hidg0 ] || exit 5";
                    Process p = new ProcessBuilder("su", "-c", sh).redirectErrorStream(true).start();
                    int code = p.waitFor();
                    if (code == 2) { status(false, "USB : gadget introuvable (noyau non compatible)"); return; }
                    if (code != 0) { status(false, "USB : creation de la manette refusee (code " + code + ")"); return; }
                    Process w = new ProcessBuilder("su", "-c", "cat > /dev/hidg0").start();
                    usbOut = w.getOutputStream();
                    status(true, "USB pret : branche le cable au PC");
                } catch (Exception e) {
                    status(false, "USB : pas de root - utilise le mode Bluetooth");
                }
            }
        }).start();
    }

    @Override
    protected void onDestroy() {
        try { if (hid != null) hid.unregisterApp(); } catch (Exception e) { }
        super.onDestroy();
    }
}
