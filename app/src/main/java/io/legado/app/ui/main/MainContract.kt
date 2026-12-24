package io.legado.app.ui.main

import androidx.compose.runtime.Stable
import io.legado.app.ui.main.my.PrefClickEvent
import kotlinx.collections.immutable.ImmutableList

@Stable
data class MainUiState(
    val destinations: ImmutableList<MainDestination> = MainDestination.mainDestinations,
    val defaultHomePage: String = "bookshelf",
    val showBottomView: Boolean = true,
    val usePagerTopBar: Boolean = false,
    val useFloatingBottomBar: Boolean = false,
    val useFloatingBottomBarLiquidGlass: Boolean = false,
    val labelVisibilityMode: String = "auto",
    val navExtended: Boolean = false,
    val navIconHome: String = "",
    val navIconBookshelf: String = "",
    val navIconExplore: String = "",
    val navIconRss: String = "",
    val navIconMy: String = "",
    val navIconHomeSelected: String = "",
    val navIconBookshelfSelected: String = "",
    val navIconExploreSelected: String = "",
    val navIconRssSelected: String = "",
    val navIconMySelected: String = "",
    val navIconHomeNight: String = "",
    val navIconBookshelfNight: String = "",
    val navIconExploreNight: String = "",
    val navIconRssNight: String = "",
    val navIconMyNight: String = "",
    val navIconHomeNightSelected: String = "",
    val navIconBookshelfNightSelected: String = "",
    val navIconExploreNightSelected: String = "",
    val navIconRssNightSelected: String = "",
    val navIconMyNightSelected: String = "",
    val deepPersonalizationActive: Boolean = false,
    val secondaryThemeColor: Int = 0,
    val secondaryThemeColorNight: Int = 0,
) {
    /** 夜间图标为空时回退到日间同一槽位，避免深色模式下图标变空白。 */
    fun customIconPath(destination: MainDestination, dark: Boolean = false): String {
        val dayPath = when (destination) {
            MainDestination.Home -> navIconHome
            MainDestination.Bookshelf -> navIconBookshelf
            MainDestination.Explore -> navIconExplore
            MainDestination.Rss -> navIconRss
            MainDestination.My -> navIconMy
        }
        if (!dark) return dayPath
        return when (destination) {
            MainDestination.Home -> navIconHomeNight
            MainDestination.Bookshelf -> navIconBookshelfNight
            MainDestination.Explore -> navIconExploreNight
            MainDestination.Rss -> navIconRssNight
            MainDestination.My -> navIconMyNight
        }.ifEmpty { dayPath }
    }

    fun selectedCustomIconPath(destination: MainDestination, dark: Boolean = false): String {
        val dayPath = when (destination) {
            MainDestination.Home -> navIconHomeSelected
            MainDestination.Bookshelf -> navIconBookshelfSelected
            MainDestination.Explore -> navIconExploreSelected
            MainDestination.Rss -> navIconRssSelected
            MainDestination.My -> navIconMySelected
        }
        if (!dark) return dayPath
        return when (destination) {
            MainDestination.Home -> navIconHomeNightSelected
            MainDestination.Bookshelf -> navIconBookshelfNightSelected
            MainDestination.Explore -> navIconExploreNightSelected
            MainDestination.Rss -> navIconRssNightSelected
            MainDestination.My -> navIconMyNightSelected
        }.ifEmpty { dayPath }
    }
}

sealed interface MainUiIntent {
    data class SetNavigationRailExpanded(val expanded: Boolean) : MainUiIntent
    data class HandlePreferenceClick(val event: PrefClickEvent) : MainUiIntent
}

sealed interface MainEffect {
    data class OpenUrl(val url: String) : MainEffect
    data class CopyUrl(val url: String) : MainEffect
    data class StartActivity(val destination: Class<*>, val configTag: String? = null) : MainEffect
    data object ExitApp : MainEffect
    data object NavigateToReadRecord : MainEffect
    data object NavigateToHighlightTagRule : MainEffect
    data object NavigateToAbout : MainEffect
}
