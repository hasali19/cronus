package dev.hasali.cronus

import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.work.Constraints
import androidx.work.NetworkType

/** For work that wasn't started by the user. */
fun wifiConstraints(): Constraints {
    val request = NetworkRequest.Builder()
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .build()
    // The network type is only used before Android 9
    return Constraints.Builder().setRequiredNetworkRequest(request, NetworkType.UNMETERED).build()
}
