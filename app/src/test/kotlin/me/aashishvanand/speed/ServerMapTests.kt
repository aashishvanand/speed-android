package me.aashishvanand.speed

import com.google.android.gms.maps.model.LatLng
import me.aashishvanand.speed.ui.distanceKm
import me.aashishvanand.speed.ui.fittedCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ServerMapTests {
    private val sanJose = LatLng(37.3626, -121.9291)

    @Test fun distanceMatchesAKnownPair() {
        // San Jose to Sacramento is about 140 km as the crow flies.
        assertEquals(140.0, distanceKm(sanJose, LatLng(38.5816, -121.4944)), 10.0)
    }

    @Test fun nearbyPointsFrameBothBetweenThem() {
        val camera = fittedCamera(sanJose, LatLng(38.5816, -121.4944), widthDp = 360.0, heightDp = 202.0)
        assertTrue("zoom ${camera.zoom}", camera.zoom in 6f..9f)
        assertTrue(camera.target.latitude in 37.3..38.9)
    }

    @Test fun zoomIsAWholeLevelSoLiteModeCannotRoundItUp() {
        // A 571×321 dp tablet map fits San Jose–Sacramento at about 7.7.
        val camera = fittedCamera(sanJose, LatLng(38.5816, -121.4944), widthDp = 571.0, heightDp = 321.0)
        assertEquals(7f, camera.zoom, 0f)
    }

    @Test fun distantPointsZoomOut() {
        val camera = fittedCamera(LatLng(1.35, 103.99), LatLng(13.08, 80.27), widthDp = 360.0, heightDp = 202.0)
        assertTrue("zoom ${camera.zoom}", camera.zoom in 1f..4f)
    }

    @Test fun sameCityUsesAFixedCloseZoom() {
        assertEquals(9f, fittedCamera(sanJose, LatLng(37.34, -121.89), 360.0, 202.0).zoom, 0f)
    }

    @Test fun noEstimateCentresOnTheServer() {
        val camera = fittedCamera(sanJose, null, 360.0, 202.0)
        assertEquals(sanJose, camera.target)
        assertEquals(4f, camera.zoom, 0f)
    }

    @Test fun theAntimeridianIsCrossedTheShortWay() {
        // Auckland to a Fiji colo: the centre must sit in the Pacific, not over Africa.
        val camera = fittedCamera(LatLng(-36.85, 174.76), LatLng(-18.14, 178.44), 360.0, 202.0)
        assertTrue("lon ${camera.target.longitude}", camera.target.longitude > 170 || camera.target.longitude < -170)
    }
}
