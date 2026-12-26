package com.azim.fast.dl.t1n.shadow;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import com.azim.fast.dl.w5q.core.CorePreferences;

public final class ShadowGatekeeper {

    public static final int NET_ALLOWED = 0;
    public static final int NET_NO_CONNECTION = 1;
    public static final int NET_WIFI_REQUIRED = 2;
    public static final int NET_CELLULAR_REQUIRED = 3;

    private ShadowGatekeeper() {}

    public static int checkNetworkPolicy(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return NET_NO_CONNECTION;
        Network active = cm.getActiveNetwork();
        if (active == null) return NET_NO_CONNECTION;
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return NET_NO_CONNECTION;
        }

        boolean hasWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        boolean hasCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);

        int mode = CorePreferences.getNetworkMode(context);
        if (mode == CorePreferences.NETWORK_WIFI_ONLY) {
            return hasWifi ? NET_ALLOWED : NET_WIFI_REQUIRED;
        } else if (mode == CorePreferences.NETWORK_MOBILE_ONLY) {
            return hasCellular ? NET_ALLOWED : NET_CELLULAR_REQUIRED;
        }
        return (hasWifi || hasCellular || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                ? NET_ALLOWED : NET_NO_CONNECTION;
    }

    public static boolean isUpdateLocked(Context context) {
        return CorePreferences.isMandatoryUpdateLocked(context);
    }
}
