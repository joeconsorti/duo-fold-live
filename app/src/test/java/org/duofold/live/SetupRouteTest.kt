package org.duofold.live

import org.junit.Assert.assertEquals
import org.junit.Test

class SetupRouteTest {
    @Test fun eachStepRequiresItsOwnGrantAndRechecksEarlierOnes() {
        val ready = SetupAccess(true, true, true, true, true)
        assertEquals(SetupRoute.Connect, SetupAccess().route)
        assertEquals(SetupRoute.Connect, ready.copy(authorized = false).route)
        assertEquals(SetupRoute.Wallpaper, ready.copy(wallpaperVerified = false).route)
        assertEquals(SetupRoute.Consent, ready.copy(consent = false).route)
        assertEquals(SetupRoute.Overlay, ready.copy(overlay = false).route)
        assertEquals(SetupRoute.Accessibility, ready.copy(accessibility = false).route)
        assertEquals(SetupRoute.Ready, ready.route)
    }
}
