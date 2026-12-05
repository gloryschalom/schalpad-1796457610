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

public class MainActivity extends Activity {
    // Composite HID: report 1 = keyboard (6-key rollover), report 2 = mouse.
    private static final int[] HID_DESC = {
        0x05,0x01,0x09,0x06,0xA1,0x01,
        0x85,0x01,0x05,0x07,0x19,0xE0,0x29,0xE7,0x15,0x00,0x25,0x01,0x75,0x01,0x95,0x08,0x81,0x02,
        0x95,0x01,0x75,0x08,0x81,0x01,0x95,0x06,0x75,0x08,0x15,0x00,0x25,0x65,0x05,0x07,0x19,0x00,0x29,0x65,0x81,0x00,
        0xC0,
        0x05,0x01,0x09,0x02,0xA1,0x01,0x85,0x02,0x09,0x01,0xA1,0x00,
        0x05,0x09,0x19,0x01,0x29,0x03,0x15,0x00,0x25,0x01,0x95,0x03,0x75,0x01,0x81,0x02,
        0x95,0x01,0x75,0x05,0x81,0x01,0x05,0x01,0x09,0x30,0x09,0x31,0x09,0x38,0x15,0x81,0x25,0x7F,0x75,0x08,0x95,0x03,0x81,0x06,
        0xC0,0xC0
    };

    private WebView web;
    private BluetoothHidDevice hid;
    private BluetoothDevice host;
    private boolean registered;

    private byte[] descriptor() {
        byte[] out = new byte[HID_DESC.length];
        for (int i = 0; i < out.length; i++) out[i] = (byte) HID_DESC[i];
        return out;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        setContentView(web);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new PadBridge(), "SchalPad");
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    private void status(boolean ok, String message) {
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript("window.schStatus && window.schStatus(" + ok + "," +
                org.json.JSONObject.quote(message) + ")", null);
        });
    }

    private void startKeepAlive() {
        try {
            Intent service = new Intent(this, PadKeepAliveService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
            else startService(service);
        } catch (Exception e) {
            status(false, "Service arrière-plan : " + e.getMessage());
        }
    }

    private void connectHid() {
        if (Build.VERSION.SDK_INT < 28) { status(false, "Bluetooth HID exige Android 9 ou plus."); return; }
        if (Build.VERSION.SDK_INT >= 31 &&
            (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED ||
             checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED)) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE}, 41);
            return;
        }
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) { status(false, "Bluetooth non disponible sur ce téléphone."); return; }
        if (!adapter.isEnabled()) { status(false, "Active le Bluetooth puis touche CONNECTER."); return; }
        if (hid != null && registered) { makeDiscoverable(); return; }\n        startKeepAlive();
        status(false, "Préparation du clavier et de la souris Bluetooth…");
        try {
            adapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                    try {
                        hid = (BluetoothHidDevice) proxy;
                        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                            "SCHAL PAD", "Clavier et souris de jeu", "SCHALOM KINNINNON", (byte) 0x00, descriptor());
                        hid.registerApp(sdp, null, null, getMainExecutor(), callback);
                    } catch (Exception e) { status(false, "Erreur HID : " + e.getMessage()); }
                }
                @Override public void onServiceDisconnected(int profile) {
                    hid = null; host = null; registered = false; status(false, "Service Bluetooth interrompu.");
                }
            }, BluetoothProfile.HID_DEVICE);
        } catch (Exception e) { status(false, "Erreur Bluetooth : " + e.getMessage()); }
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean isRegistered) {
            registered = isRegistered;
            if (isRegistered) {
                status(false, "SCHAL PAD visible : associe-le au Lenovo dans les paramètres Bluetooth.");
                makeDiscoverable();
            } else status(false, "Service HID arrêté. Touche CONNECTER pour recommencer.");
        }
        @Override public void onConnectionStateChanged(BluetoothDevice device, int state) {
            if (state == BluetoothProfile.STATE_CONNECTED) {
                host = device;
                status(true, "Connecté au Lenovo — prêt pour GTA IV.");
                sendKeyboard("0000000000000000");
                sendMouse("00000000");
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (device != null && device.equals(host)) host = null;
                status(false, "Déconnecté. Reconnecte SCHAL PAD depuis le Lenovo.");
            }
        }
    };

    private void makeDiscoverable() {
        try {
            Intent intent = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
            intent.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
            startActivity(intent);
        } catch (Exception e) { status(false, "Visibilité Bluetooth impossible : " + e.getMessage()); }
    }

    private byte[] parseHex(String value, int size) {
        if (value == null || value.length() != size * 2) return null;
        byte[] out = new byte[size];
        for (int i = 0; i < size; i++) out[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    private void sendKeyboard(String value) {
        if (hid == null || host == null || !registered) return;
        try { byte[] report = parseHex(value, 8); if (report != null) hid.sendReport(host, 1, report); }
        catch (Exception ignored) { }
    }

    private void sendMouse(String value) {
        if (hid == null || host == null || !registered) return;
        try { byte[] report = parseHex(value, 4); if (report != null) hid.sendReport(host, 2, report); }
        catch (Exception ignored) { }
    }

    private final class PadBridge {
        @JavascriptInterface public void connect() { runOnUiThread(() -> connectHid()); }
        @JavascriptInterface public void keyboard(String report) { sendKeyboard(report); }
        @JavascriptInterface public void mouse(String report) { sendMouse(report); }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == 41) {
            boolean granted = results.length > 0;
            for (int result : results) if (result != PackageManager.PERMISSION_GRANTED) granted = false;
            if (granted) connectHid(); else status(false, "Autorise les permissions Bluetooth.");
        }
    }

    @Override protected void onDestroy() {
        // Ne pas arrêter le périphérique HID quand l'écran de la manette se ferme.
        super.onDestroy();
    }ge com.schaltech.schalpad;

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

public class MainActivity extends Activity {
    // Composite HID: report 1 = keyboard (6-key rollover), report 2 = mouse.
    private static final int[] HID_DESC = {
        0x05,0x01,0x09,0x06,0xA1,0x01,
        0x85,0x01,0x05,0x07,0x19,0xE0,0x29,0xE7,0x15,0x00,0x25,0x01,0x75,0x01,0x95,0x08,0x81,0x02,
        0x95,0x01,0x75,0x08,0x81,0x01,0x95,0x06,0x75,0x08,0x15,0x00,0x25,0x65,0x05,0x07,0x19,0x00,0x29,0x65,0x81,0x00,
        0xC0,
        0x05,0x01,0x09,0x02,0xA1,0x01,0x85,0x02,0x09,0x01,0xA1,0x00,
        0x05,0x09,0x19,0x01,0x29,0x03,0x15,0x00,0x25,0x01,0x95,0x03,0x75,0x01,0x81,0x02,
        0x95,0x01,0x75,0x05,0x81,0x01,0x05,0x01,0x09,0x30,0x09,0x31,0x09,0x38,0x15,0x81,0x25,0x7F,0x75,0x08,0x95,0x03,0x81,0x06,
        0xC0,0xC0
    };

    private WebView web;
    private BluetoothHidDevice hid;
    private BluetoothDevice host;
    private boolean registered;

    private byte[] descriptor() {
        byte[] out = new byte[HID_DESC.length];
        for (int i = 0; i < out.length; i++) out[i] = (byte) HID_DESC[i];
        return out;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        setContentView(web);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new PadBridge(), "SchalPad");
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    private void status(boolean ok, String message) {
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript("window.schStatus && window.schStatus(" + ok + "," +
                org.json.JSONObject.quote(message) + ")", null);
        });
    }

    private void startKeepAlive() {
        try {
            Intent service = new Intent(this, PadKeepAliveService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
            else startService(service);
        } catch (Exception e) {
            status(false, "Service arrière-plan : " + e.getMessage());
        }
    }

    private void connectHid() {
        if (Build.VERSION.SDK_INT < 28) { status(false, "Bluetooth HID exige Android 9 ou plus."); return; }
        if (Build.VERSION.SDK_INT >= 31 &&
            (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED ||
             checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED)) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE}, 41);
            return;
        }
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) { status(false, "Bluetooth non disponible sur ce téléphone."); return; }
        if (!adapter.isEnabled()) { status(false, "Active le Bluetooth puis touche CONNECTER."); return; }
        if (hid != null && registered) { makeDiscoverable(); return; }\n        startKeepAlive();
        status(false, "Préparation du clavier et de la souris Bluetooth…");
        try {
            adapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                    try {
                        hid = (BluetoothHidDevice) proxy;
                        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                            "SCHAL PAD", "Clavier et souris de jeu", "SCHALOM KINNINNON", (byte) 0x00, descriptor());
                        hid.registerApp(sdp, null, null, getMainExecutor(), callback);
                    } catch (Exception e) { status(false, "Erreur HID : " + e.getMessage()); }
                }
                @Override public void onServiceDisconnected(int profile) {
                    hid = null; host = null; registered = false; status(false, "Service Bluetooth interrompu.");
                }
            }, BluetoothProfile.HID_DEVICE);
        } catch (Exception e) { status(false, "Erreur Bluetooth : " + e.getMessage()); }
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean isRegistered) {
            registered = isRegistered;
            if (isRegistered) {
                status(false, "SCHAL PAD visible : associe-le au Lenovo dans les paramètres Bluetooth.");
                makeDiscoverable();
            } else status(false, "Service HID arrêté. Touche CONNECTER pour recommencer.");
        }
        @Override public void onConnectionStateChanged(BluetoothDevice device, int state) {
            if (state == BluetoothProfile.STATE_CONNECTED) {
                host = device;
                status(true, "Connecté au Lenovo — prêt pour GTA IV.");
                sendKeyboard("0000000000000000");
                sendMouse("00000000");
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (device != null && device.equals(host)) host = null;
                status(false, "Déconnecté. Reconnecte SCHAL PAD depuis le Lenovo.");
            }
        }
    };

    private void makeDiscoverable() {
        try {
            Intent intent = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
            intent.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
            startActivity(intent);
        } catch (Exception e) { status(false, "Visibilité Bluetooth impossible : " + e.getMessage()); }
    }

    private byte[] parseHex(String value, int size) {
        if (value == null || value.length() != size * 2) return null;
        byte[] out = new byte[size];
        for (int i = 0; i < size; i++) out[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    private void sendKeyboard(String value) {
        if (hid == null || host == null || !registered) return;
        try { byte[] report = parseHex(value, 8); if (report != null) hid.sendReport(host, 1, report); }
        catch (Exception ignored) { }
    }

    private void sendMouse(String value) {
        if (hid == null || host == null || !registered) return;
        try { byte[] report = parseHex(value, 4); if (report != null) hid.sendReport(host, 2, report); }
        catch (Exception ignored) { }
    }

    private final class PadBridge {
        @JavascriptInterface public void connect() { runOnUiThread(() -> connectHid()); }
        @JavascriptInterface public void keyboard(String report) { sendKeyboard(report); }
        @JavascriptInterface public void mouse(String report) { sendMouse(report); }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == 41) {
            boolean granted = results.length > 0;
            for (int result : results) if (result != PackageManager.PERMISSION_GRANTED) granted = false;
            if (granted) connectHid(); else status(false, "Autorise les permissions Bluetooth.");
        }
    }

    @Override protected void onDestroy() {
        try {
            if (hid != null) {
                hid.unregisterApp();
                BluetoothAdapter.getDefaultAdapter().closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
            }
        } catch (Exception ignored) { }
        hid = null; host = null;
        super.onDestroy();
    }
}
