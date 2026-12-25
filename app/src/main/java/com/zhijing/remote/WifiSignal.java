package com.zhijing.remote;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

/**
 * 读取当前 WiFi 信号强度。
 * Android 10 起 WifiManager#getConnectionInfo 受定位权限限制（targetSdk 33+ 还会抛
 * SecurityException），因此优先走 ConnectivityManager + NetworkCapabilities，
 * 这条路径只需要 ACCESS_NETWORK_STATE，无需运行时权限。
 */
public final class WifiSignal {

    private WifiSignal() {
    }

    /** @return 信号强度 dBm，无法获取时返回 null */
    public static Integer readDbm(Context context) {
        try {
            ConnectivityManager cm =
                    (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return null;
            }
            Network network = cm.getActiveNetwork();
            if (network == null) {
                return null;
            }
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return null;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (!(caps.getTransportInfo() instanceof WifiInfo)) {
                    return null;
                }
                return sanitize(((WifiInfo) caps.getTransportInfo()).getRssi());
            }
            // Android 8/9：退回旧接口，失败时由外层 catch 兜底
            WifiManager wm = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                WifiInfo info = wm.getConnectionInfo();
                if (info != null) {
                    return sanitize(info.getRssi());
                }
            }
        } catch (Exception ignored) {
            // 权限/系统限制，按“无数据”处理
        }
        return null;
    }

    private static Integer sanitize(int rssi) {
        return (rssi == -127 || rssi == 0) ? null : rssi;
    }
}
