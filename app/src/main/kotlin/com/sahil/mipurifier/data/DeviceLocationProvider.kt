package com.sahil.mipurifier.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class ResolvedCoordinates(
  val latitude: Double,
  val longitude: Double,
  val label: String,
)

/**
 * Resolves approximate device coordinates for the purifier's home location and checks Wi-Fi state.
 */
object DeviceLocationProvider {

  fun hasCoarseLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
      PackageManager.PERMISSION_GRANTED

  fun isWifiConnected(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
  }

  fun currentNetworkHandle(context: Context): Long? {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
    return cm.activeNetwork?.networkHandle
  }

  @SuppressLint("MissingPermission")
  suspend fun getCurrentCoarseLocation(context: Context): Result<ResolvedCoordinates> {
    if (!hasCoarseLocationPermission(context)) {
      return Result.failure(IllegalStateException("Location permission is required to read your home coordinates."))
    }

    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
      ?: return Result.failure(IllegalStateException("Location service unavailable."))

    val location = withTimeoutOrNull(8_000L) {
      fetchBestLocation(context, lm)
    } ?: pickFreshestLastKnown(lm)

    if (location == null) {
      return Result.failure(
        IllegalStateException("Could not determine current location. Try enabling Location or searching your city.")
      )
    }

    val label = reverseGeocodeLabel(context, location.latitude, location.longitude)
    return Result.success(
      ResolvedCoordinates(
        latitude = location.latitude,
        longitude = location.longitude,
        label = label,
      )
    )
  }

  @SuppressLint("MissingPermission")
  private suspend fun fetchBestLocation(context: Context, lm: LocationManager): Location? {
    val cached = pickFreshestLastKnown(lm)
    if (cached != null && (System.currentTimeMillis() - cached.time) < 15 * 60_000L) {
      return cached
    }

    val provider = when {
      lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
      lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
      else -> return cached
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      return suspendCancellableCoroutine { cont ->
        lm.getCurrentLocation(
          provider,
          null,
          ContextCompat.getMainExecutor(context),
        ) { loc ->
          if (cont.isActive) cont.resume(loc ?: cached)
        }
      }
    }

    @Suppress("DEPRECATION")
    return suspendCancellableCoroutine { cont ->
      val listener = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
          lm.removeUpdates(this)
          if (cont.isActive) cont.resume(loc)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
      }
      lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
      cont.invokeOnCancellation { lm.removeUpdates(listener) }
    }
  }

  @SuppressLint("MissingPermission")
  private fun pickFreshestLastKnown(lm: LocationManager): Location? {
    val providers = listOf(
      LocationManager.NETWORK_PROVIDER,
      LocationManager.GPS_PROVIDER,
      LocationManager.PASSIVE_PROVIDER,
    )
    return providers
      .mapNotNull { provider -> runCatching { lm.getLastKnownLocation(provider) }.getOrNull() }
      .maxByOrNull { it.time }
  }

  private suspend fun reverseGeocodeLabel(
    context: Context,
    lat: Double,
    lon: Double,
  ): String = withContext(Dispatchers.IO) {
    val fallback = String.format(Locale.US, "%.3f, %.3f", lat, lon)
    if (!Geocoder.isPresent()) return@withContext fallback
    runCatching {
      val geocoder = Geocoder(context, Locale.getDefault())
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        suspendCancellableCoroutine { cont ->
          geocoder.getFromLocation(lat, lon, 1) { addresses ->
            val addr = addresses.firstOrNull()
            val label = listOfNotNull(addr?.subLocality, addr?.locality, addr?.adminArea)
              .distinct()
              .take(2)
              .joinToString(", ")
            if (cont.isActive) cont.resume(label.ifBlank { fallback })
          }
        }
      } else {
        @Suppress("DEPRECATION")
        val addr = geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()
        listOfNotNull(addr?.subLocality, addr?.locality, addr?.adminArea)
          .distinct()
          .take(2)
          .joinToString(", ")
          .ifBlank { fallback }
      }
    }.getOrDefault(fallback)
  }
}
