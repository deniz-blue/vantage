package blue.deniz.vantage.app.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import blue.deniz.vantage.app.AppState
import blue.deniz.vantage.app.Route
import blue.deniz.vantage.app.collectAcrossSession
import blue.deniz.vantage.core.SubscribedCalendar
import blue.deniz.vantage.ui.Button
import blue.deniz.vantage.ui.ContentMaxWidth
import blue.deniz.vantage.ui.ScreenHeader
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.ui.Text
import io.ktor.http.parseUrl

@Composable
fun FollowStoreScreen(state: AppState, store: SubscribedCalendar.Store) {
    val followed = collectAcrossSession("followed stores", state.store) { state.store.observeFollowedStores() }
    val isFollowed = followed?.contains(store) == true

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        ScreenHeader("Follow", onBack = { state.navigator.goBack() })
        Column(
            Modifier.weight(1f).widthIn(max = ContentMaxWidth).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.md, vertical = Spacing.sm),
        ) {
            Text(parseUrl(store.url)?.host ?: store.url, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            SelectionContainer {
                Text(store.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Button(
            if (isFollowed) "Following" else "Follow",
            onClick = {
                state.calendars.follow(store)
                state.navigator.replace(Route.FollowingSettings)
            },
            modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.sm).navigationBarsPadding(),
            primary = true,
            enabled = followed != null && !isFollowed,
        )
    }
}
