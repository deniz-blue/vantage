package blue.deniz.vantage.app

import blue.deniz.vantage.core.EventFeed
import blue.deniz.vantage.core.EventsLink
import directory.evnt.OpenEvnt
import io.ktor.http.Url
import io.ktor.http.encodeURLPathPart
import io.ktor.http.formUrlEncode
import kotlinx.datetime.LocalDate

const val SIGN_IN_REDIRECT_PATH = "/smallsync/signed-in"

private val SETTINGS_PAGES = mapOf(
    "appearance" to Route.AppearanceSettings,
    "language-and-region" to Route.LanguageAndRegionSettings,
    "notifications" to Route.NotificationSettings,
    "backup" to Route.BackupSettings,
    "uploads" to Route.Uploads,
    "sync" to Route.SyncSettings,
    "sync/custom" to Route.CustomSyncStore,
    "home" to Route.HomeSettings,
    "tags" to Route.TagSettings,
    "calendars" to Route.PhoneCalendarSettings,
    "following" to Route.FollowingSettings,
    "about" to Route.About,
    "developer-tools" to Route.DeveloperTools,
)

val Route.webAddress: String?
    get() = when (this) {
        Route.Home -> "/"
        Route.MyEvents -> "/events"
        Route.Settings -> "/settings"
        is Route.EventDetails -> "/event/${id.encodeURLPathPart()}"
        is Route.EditEvent -> "/event/${id.encodeURLPathPart()}/edit"
        is Route.EditFromLink -> with(request) {
            withQuery("/edit", "url" to event.url, "at" to event.at, "data" to event.data, "return" to returnUrl, "state" to state)
        }
        is Route.EventOccurrence, is Route.OtherEventsAtVenue -> null
        is Route.EventFromLink -> withQuery("/event", "url" to intent.url, "at" to intent.at, "data" to intent.data)
        is Route.FollowStore -> withQuery(EventsLink.FOLLOW_STORE_PATH, "url" to store.url)
        is Route.SharedListPage -> withQuery("/list", "name" to list.name, *list.events.map { "e" to EventsLink.shareLinkTo(it) }.toTypedArray())
        is Route.CreateEvent -> withQuery("/new", "text" to sharedText, "day" to day?.toString())
        Route.Setup -> "/setup"
        Route.AppearanceSettings, Route.LanguageAndRegionSettings, Route.NotificationSettings, Route.BackupSettings, Route.Uploads, Route.SyncSettings, Route.CustomSyncStore,
        Route.HomeSettings, Route.TagSettings, Route.PhoneCalendarSettings, Route.FollowingSettings, Route.About, Route.DeveloperTools -> "/settings/" + SETTINGS_PAGES.entries.first { it.value == this }.key
        is Route.Feed -> when (val feed = feed) {
            is EventFeed.OpenEvntIndex -> withQuery("/feed", "type" to "index", "url" to feed.url)
            is EventFeed.AtRepository -> withQuery("/feed", "type" to "at", "repo" to feed.repo, "collection" to feed.collection)
        }
    }

private fun withQuery(path: String, vararg parameters: Pair<String, String?>): String {
    val given = parameters.filter { it.second != null }
    return if (given.isEmpty()) path else path + "?" + given.formUrlEncode()
}

fun routeAtWebAddress(url: Url): Route? {
    EventsLink.parseEditRequest(url)?.let { return Route.EditFromLink(it) }
    EventsLink.parseIntent(url)?.let { return Route.EventFromLink(it) }
    EventsLink.parseIndexLink(url)?.let { return Route.Feed(it) }
    EventsLink.parseFollowLink(url)?.let { return Route.FollowStore(it) }
    EventsLink.parseListLink(url)?.let { return Route.SharedListPage(it) }
    val segments = url.segments
    return when (segments.size) {
        0 -> Route.Home
        1 -> when (segments[0]) {
            "events", "list", "calendar" -> Route.MyEvents
            "settings" -> Route.Settings
            "setup" -> Route.Setup
            "new" -> Route.CreateEvent(url.parameters["text"], url.parameters["day"]?.let(::localDateOrNull))
            "feed" -> feedAtWebAddress(url)?.let(Route::Feed)
            else -> null
        }
        2 -> when (segments[0]) {
            "event" -> Route.EventDetails(segments[1])
            "settings" -> SETTINGS_PAGES[segments[1]]
            else -> null
        }
        3 -> when (segments[0]) {
            "settings" -> SETTINGS_PAGES["${segments[1]}/${segments[2]}"]
            else -> Route.EditEvent(segments[1]).takeIf { segments[0] == "event" && segments[2] == "edit" }
        }
        else -> null
    }
}

private fun localDateOrNull(text: String) = try {
    LocalDate.parse(text)
} catch (_: IllegalArgumentException) {
    null
}

private fun feedAtWebAddress(url: Url): EventFeed? {
    val parameters = url.parameters
    return when (parameters["type"]) {
        "at" -> parameters["repo"]?.let { EventFeed.AtRepository(it, parameters["collection"] ?: OpenEvnt.AT_RECORD_TYPE) }
        else -> null
    }
}
