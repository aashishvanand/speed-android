package me.aashishvanand.speed.ui

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.Dash
import com.google.android.gms.maps.model.Gap
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import me.aashishvanand.speed.BuildConfig
import me.aashishvanand.speed.R

/**
 * True when the Server Location card may use Google Maps: a key was built in,
 * Google Play services is present, and this isn't a TV. Defaults to false, so
 * previews and Robolectric tests draw the bundled dot map.
 */
val LocalGoogleMapsAvailable = staticCompositionLocalOf { false }

fun Context.googleMapsAvailable(isTv: Boolean): Boolean = BuildConfig.HAS_MAPS_KEY &&
    !isTv &&
    runCatching {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this) == ConnectionResult.SUCCESS
    }.getOrDefault(false)

/** Both ends closer than this share one zoomed-in view instead of a fit-to-bounds. */
private const val SAME_AREA_KM = 40.0

/**
 * A static Google map (lite mode: one bitmap, no gestures, no live tiles) with
 * the serving data center and, when Cloudflare could estimate it, the user's
 * approximate city. Only the map area is sent to Google; the app never reads
 * the device's location. Hidden from TalkBack: the rows below say the same.
 */
@Composable
fun ServerGoogleMap(server: LatLng, client: LatLng?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val style = remember(dark) { if (dark) MapStyleOptions.loadRawResourceStyle(context, R.raw.map_dark) else null }
    val serverMarker = remember(server) { MarkerState(position = server) }
    val clientMarker = remember(client) { client?.let { MarkerState(position = it) } }
    val lineColor = MaterialTheme.colorScheme.primary
    BoxWithConstraints(
        modifier
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(12.dp))
            .clearAndSetSemantics {}
    ) {
        val density = LocalDensity.current
        // Lite mode renders once from the starting camera and ignores later
        // bounds moves, so frame both points up front from the known size.
        val fitted = remember(server, client, maxWidth, maxHeight) {
            fittedCamera(server, client, maxWidth.value.toDouble(), maxHeight.value.toDouble())
        }
        val camera = rememberCameraPositionState { position = fitted }
        LaunchedEffect(fitted) { camera.position = fitted }
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            // A static lite-mode map is not a control: keep it out of focus
            // traversal so it can't take focus and scroll the result page on
            // launch (seen on Android 7).
            focusable = false,
            cameraPositionState = camera,
            googleMapOptionsFactory = { GoogleMapOptions().liteMode(true) },
            properties = MapProperties(mapStyleOptions = style),
            uiSettings = MapUiSettings(
                compassEnabled = false,
                mapToolbarEnabled = false,
                myLocationButtonEnabled = false,
                zoomControlsEnabled = false,
                scrollGesturesEnabled = false,
                zoomGesturesEnabled = false,
                tiltGesturesEnabled = false,
                rotationGesturesEnabled = false
            ),
            // A click listener stops lite mode opening the Google Maps app.
            onMapClick = {},
            onPOIClick = {}
        ) {
            if (client != null && clientMarker != null) {
                Polyline(
                    points = listOf(client, server),
                    color = lineColor,
                    width = with(density) { 3.dp.toPx() },
                    geodesic = true,
                    pattern = listOf(Dash(24f), Gap(16f))
                )
                Marker(state = clientMarker, icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE))
            }
            Marker(state = serverMarker, icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE))
        }
    }
}

/**
 * The camera that frames [server] and [client] in a map [widthDp] × [heightDp]
 * dp: Web Mercator maths, where the whole world is 256 dp wide at zoom 0.
 * Extra room at the top keeps the pins' heads inside the frame.
 */
internal fun fittedCamera(server: LatLng, client: LatLng?, widthDp: Double, heightDp: Double): CameraPosition {
    if (client == null) return CameraPosition.fromLatLngZoom(server, 4f)
    if (distanceKm(server, client) < SAME_AREA_KM) return CameraPosition.fromLatLngZoom(server, 9f)
    // Take the short way round across the antimeridian.
    var clientLon = client.longitude
    if (clientLon - server.longitude > 180) clientLon -= 360
    if (server.longitude - clientLon > 180) clientLon += 360
    val west = minOf(server.longitude, clientLon)
    val east = maxOf(server.longitude, clientLon)
    val north = mercatorY(maxOf(server.latitude, client.latitude))
    val south = mercatorY(minOf(server.latitude, client.latitude))
    val usableWidth = (widthDp - 2 * 32).coerceAtLeast(64.0)
    val usableHeight = (heightDp - PIN_ROOM_TOP_DP - PIN_ROOM_BOTTOM_DP).coerceAtLeast(64.0)
    val lonFraction = ((east - west) / 360).coerceAtLeast(1e-6)
    val latFraction = ((north - south) / (2 * PI)).coerceAtLeast(1e-6)
    // Lite mode draws whole zoom levels only and rounds to the nearest, so a fit
    // of 7.7 would render at 8 and push the pins off the edges: round down.
    val zoom = floor(minOf(log2(usableWidth / 256 / lonFraction), log2(usableHeight / 256 / latFraction))).coerceIn(1.0, 10.0)
    // Shift the centre down a little so the pins' heads (above their points) fit.
    val centerY = (north + south) / 2 + (PIN_ROOM_TOP_DP - PIN_ROOM_BOTTOM_DP) / 2.0 / (256 * 2.0.pow(zoom)) * 2 * PI
    var centerLon = (west + east) / 2
    if (centerLon < -180) centerLon += 360
    if (centerLon > 180) centerLon -= 360
    return CameraPosition.fromLatLngZoom(LatLng(inverseMercatorY(centerY), centerLon), zoom.toFloat())
}

/** Space for a pin's head above its point, and for the city label under it. */
private const val PIN_ROOM_TOP_DP = 60.0
private const val PIN_ROOM_BOTTOM_DP = 32.0

private fun mercatorY(latDeg: Double): Double {
    val lat = Math.toRadians(latDeg.coerceIn(-85.0, 85.0))
    return ln(tan(PI / 4 + lat / 2))
}

private fun inverseMercatorY(y: Double): Double = Math.toDegrees(2 * atan(exp(y)) - PI / 2)

/** Great-circle distance, in kilometres. */
internal fun distanceKm(a: LatLng, b: LatLng): Double {
    val lat1 = Math.toRadians(a.latitude)
    val lat2 = Math.toRadians(b.latitude)
    val dLat = lat2 - lat1
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
    return 2 * 6371.0 * asin(sqrt(h.coerceIn(0.0, 1.0)))
}
