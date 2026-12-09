package org.duofold.live

internal enum class SetupRoute(val section: String) {
    Connect("Connection"), Wallpaper("Wallpaper"), Consent("Privacy"),
    Overlay("Overlay access"), Accessibility("Accessibility"), Ready("Finish")
}

internal data class SetupAccess(
    val authorized: Boolean = false,
    val wallpaperVerified: Boolean = false,
    val consent: Boolean = false,
    val overlay: Boolean = false,
    val accessibility: Boolean = false
) {
    val route: SetupRoute
        get() = when {
            !authorized -> SetupRoute.Connect
            !wallpaperVerified -> SetupRoute.Wallpaper
            !consent -> SetupRoute.Consent
            !overlay -> SetupRoute.Overlay
            !accessibility -> SetupRoute.Accessibility
            else -> SetupRoute.Ready
        }
}
