package blue.deniz.vantage.app.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import blue.deniz.vantage.app.AppState
import blue.deniz.vantage.app.BuildInfo
import blue.deniz.vantage.app.Route
import blue.deniz.vantage.app.collectAcrossSession
import blue.deniz.vantage.app.rememberSignInPageOpener
import blue.deniz.vantage.core.SmallsyncException
import blue.deniz.vantage.core.SmallsyncWithoutSignInException
import blue.deniz.vantage.storage.StoreSync
import blue.deniz.vantage.storage.SyncStatus
import blue.deniz.vantage.storage.signInProblemOf
import blue.deniz.vantage.storage.syncProblemOf
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.ui.Button
import blue.deniz.vantage.ui.Icon
import blue.deniz.vantage.ui.IconSize
import blue.deniz.vantage.ui.ListRow
import blue.deniz.vantage.ui.ListSection
import blue.deniz.vantage.ui.MenuItem
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.ui.Spinner
import blue.deniz.vantage.ui.TextInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class SyncStatusReading(val status: SyncStatus?)

fun StoreSync.observeStatusReadings(): Flow<SyncStatusReading> = observeStatus().map(::SyncStatusReading)

fun storeLabel(storeUrl: String) = storeUrl.substringAfter("://").trimEnd('/')

fun SyncStatus.summary(): String =
    if (problem != null) {
        listOfNotNull(problem, waitingChangesLabel(waitingChanges)).joinToString(" · ")
    } else {
        listOf(if (lastSyncedAt == null) "Not Synced Yet" else "Up to Date", eventCountLabel(syncedEvents), tagCountLabel(syncedTags)).joinToString(" · ")
    }

private fun waitingChangesLabel(count: Int) = when (count) {
    0 -> null
    1 -> "1 Change Waiting"
    else -> "$count Changes Waiting"
}

@Composable
fun SyncSettingsScreen(state: AppState) {
    val sync = state.storeSync ?: return
    val reading = collectAcrossSession("store sync status", sync) { sync.observeStatusReadings() }
    val signIn = rememberSignInAction(state, sync)
    SettingsPage("Sync", onBack = { state.navigator.goBack() }) {
        when (val status = reading?.status) {
            null -> if (reading != null) ProviderList(state, signIn)
            else -> ConnectedRows(sync, status, signIn)
        }
    }
}

@Composable
fun CustomSyncStoreScreen(state: AppState) {
    val sync = state.storeSync ?: return
    SettingsPage("Custom", onBack = { state.navigator.goBack() }) {
        ConnectForm(state, sync, onConnected = { state.navigator.goBack() })
    }
}

private class SignInAction(val isBusy: Boolean, val problem: String?, val start: (storeUrl: String) -> Unit)

@Composable
private fun rememberSignInAction(state: AppState, sync: StoreSync, onNoSignIn: (() -> Unit)? = null): SignInAction {
    val scope = rememberCoroutineScope()
    val openPage = rememberSignInPageOpener()
    val progress by sync.signInProgress.collectAsState()
    var starting by remember { mutableStateOf(false) }
    var startProblem by remember { mutableStateOf<String?>(null) }
    val isBusy = starting || progress.isFinishing
    return SignInAction(isBusy, startProblem ?: progress.problem) { storeUrl ->
        val redirectUri = state.signInRedirectUri
        if (isBusy || redirectUri == null) return@SignInAction
        starting = true
        startProblem = null
        scope.launch {
            try {
                if (!openPage(sync.startSignIn(storeUrl, redirectUri))) startProblem = "No browser"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                if (failed is SmallsyncWithoutSignInException && onNoSignIn != null) onNoSignIn() else startProblem = signInProblemOf(failed)
            } finally {
                starting = false
            }
        }
    }
}

@Composable
private fun ProviderList(state: AppState, signIn: SignInAction) {
    ListSection {
        ListRow(
            storeLabel(BuildInfo.smallsyncProvider),
            icon = AppIcons.Cloud,
            supporting = signIn.problem,
            color = if (signIn.problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            onClick = { signIn.start(BuildInfo.smallsyncProvider) },
            leading = if (signIn.isBusy) ({ Spinner(IconSize.md, MaterialTheme.colorScheme.onSurfaceVariant) }) else null,
            trailing = { Icon(AppIcons.ExternalLink) },
        )
        SubpageRow("Custom", AppIcons.Database) { state.navigator.open(Route.CustomSyncStore) }
    }
}

@Composable
private fun ConnectForm(state: AppState, sync: StoreSync, onConnected: () -> Unit) {
    val scope = rememberCoroutineScope()
    var address by rememberSaveable { mutableStateOf("") }
    val storeUrl = if ("://" in address) address else "https://$address"
    var token by remember { mutableStateOf("") }
    val tokenFocus = remember { FocusRequester() }
    var needsToken by rememberSaveable { mutableStateOf(false) }
    val signIn = rememberSignInAction(state, sync, onNoSignIn = { needsToken = true })
    var signInUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var connecting by remember { mutableStateOf(false) }
    var storeProblem by remember { mutableStateOf<String?>(null) }
    var tokenProblem by remember { mutableStateOf<String?>(null) }
    val isBusy = connecting || signIn.isBusy
    val canConnect = address.isNotEmpty() && storeUrl.startsWith("https://") && (!needsToken || token.isNotBlank()) && !isBusy
    val shownStoreProblem = storeProblem ?: signIn.problem.takeIf { storeUrl == signInUrl }

    fun connect() {
        if (!canConnect) return
        if (!needsToken) {
            signInUrl = storeUrl
            signIn.start(storeUrl)
            return
        }
        connecting = true
        storeProblem = null
        tokenProblem = null
        scope.launch {
            try {
                sync.connect(storeUrl, token)
                onConnected()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                if (failed is SmallsyncException && failed.isTokenRefused) tokenProblem = syncProblemOf(failed) else storeProblem = syncProblemOf(failed)
            } finally {
                connecting = false
            }
        }
    }

    Column(Modifier.padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        TextInput(
            value = address,
            onValueChange = {
                address = it.trim()
                storeProblem = null
                needsToken = false
                token = ""
            },
            modifier = Modifier.fillMaxWidth(),
            label = "Store",
            placeholder = "https://…",
            problem = shownStoreProblem,
            showsProblem = shownStoreProblem != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { connect() }),
        )
        AnimatedVisibility(needsToken) {
            TextInput(
                value = token,
                onValueChange = {
                    token = it
                    tokenProblem = null
                },
                modifier = Modifier.fillMaxWidth().focusRequester(tokenFocus),
                label = "Token",
                problem = tokenProblem,
                showsProblem = tokenProblem != null,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { connect() }),
            )
            LaunchedEffect(Unit) { tokenFocus.requestFocus() }
        }
        Button("Connect", onClick = ::connect, primary = true, enabled = canConnect, busy = isBusy, modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs))
    }
}

@Composable
private fun ConnectedRows(sync: StoreSync, status: SyncStatus, signIn: SignInAction) {
    val scope = rememberCoroutineScope()
    var changingToken by rememberSaveable { mutableStateOf(false) }
    var token by remember { mutableStateOf("") }
    var savingToken by remember { mutableStateOf(false) }
    var tokenProblem by remember { mutableStateOf<String?>(null) }

    fun saveToken() {
        if (token.isBlank() || savingToken) return
        savingToken = true
        tokenProblem = null
        scope.launch {
            try {
                sync.changeToken(token)
                changingToken = false
                token = ""
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                tokenProblem = syncProblemOf(failed)
            } finally {
                savingToken = false
            }
        }
    }

    ListSection {
        ListRow(
            storeLabel(status.storeUrl),
            icon = AppIcons.Cloud,
            supporting = status.summary(),
            color = if (status.problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        when {
            !status.isAccessRefused -> MenuItem("Sync Now", onClick = { scope.launch { sync.sync() } }, leadingIcon = AppIcons.Refresh, busy = status.isSyncing)
            status.usesSignIn -> MenuItem(
                "Sign In",
                onClick = { signIn.start(status.storeUrl) },
                leadingIcon = AppIcons.SignIn,
                trailingIcon = AppIcons.ExternalLink,
                supportingText = signIn.problem,
                busy = signIn.isBusy,
            )
            else -> MenuItem("Change Token", onClick = { changingToken = !changingToken }, leadingIcon = AppIcons.Key)
        }
    }
    if (changingToken && status.isAccessRefused && !status.usesSignIn) {
        Column(Modifier.padding(horizontal = Spacing.md).padding(top = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            TextInput(
                value = token,
                onValueChange = {
                    token = it
                    tokenProblem = null
                },
                modifier = Modifier.fillMaxWidth(),
                label = "Token",
                problem = tokenProblem,
                showsProblem = tokenProblem != null,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { saveToken() }),
            )
            Button("Save", onClick = ::saveToken, primary = true, enabled = token.isNotBlank(), busy = savingToken, modifier = Modifier.fillMaxWidth())
        }
    }
    ListSection(Modifier.padding(top = Spacing.md)) {
        MenuItem("Disconnect", onClick = { scope.launch { sync.disconnect() } }, leadingIcon = AppIcons.Disconnect, danger = true)
    }
}
