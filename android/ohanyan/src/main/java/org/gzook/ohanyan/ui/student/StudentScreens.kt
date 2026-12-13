package org.gzook.ohanyan.ui.student

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.gzook.ohanyan.R
import org.gzook.ohanyan.SchoolApp
import org.gzook.ohanyan.ui.AppError
import org.gzook.ohanyan.ui.Str
import org.gzook.ohanyan.ui.UiState
import org.gzook.ohanyan.ui.child.ChildTabs
import org.gzook.ohanyan.ui.child.ChildViewModel
import org.gzook.ohanyan.ui.notifications.NotificationsViewModel
import org.gzook.ohanyan.ui.toAppError

data class SignInState(
    val userName: String = "",
    val password: String = "",
    val loading: Boolean = false,
    val error: AppError? = null,
)

/** Signs the student in: their account is kept as the app's one child, under no name. */
class SignInViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as SchoolApp).repository

    private val _state = MutableStateFlow(SignInState())
    val state = _state.asStateFlow()

    fun onUserName(value: String) = _state.update { it.copy(userName = value, error = null) }
    fun onPassword(value: String) = _state.update { it.copy(password = value, error = null) }

    fun submit() {
        val s = _state.value
        if (s.loading) return
        if (s.userName.isBlank() || s.password.isBlank()) {
            _state.update { it.copy(error = AppError.FillAll) }
            return
        }
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            runCatching { repo.addChild("", s.userName, s.password) }
                .onSuccess { _state.update { it.copy(loading = false) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.toAppError()) } }
        }
    }
}

/** The student app's first screen: the student's portal username and password, checked by signing in. */
@Composable
fun SignInScreen(vm: SignInViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var showPassword by rememberSaveable { mutableStateOf(false) }

    Scaffold { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 32.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SchoolTitle()
            Text(
                Str.signInHint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            Field(
                value = state.userName,
                onValueChange = vm::onUserName,
                label = Str.userName,
                enabled = !state.loading,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
            )
            Field(
                value = state.password,
                onValueChange = vm::onPassword,
                label = Str.password,
                enabled = !state.loading,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { vm.submit() }),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            painterResource(if (showPassword) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                            contentDescription = if (showPassword) Str.hidePassword else Str.showPassword,
                        )
                    }
                },
            )
            state.error?.let {
                Text(Str.message(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = vm::submit,
                enabled = !state.loading,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (state.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(Str.signIn)
                }
            }
        }
    }
}

/** The school's name, scaled to fill the row on one line. */
@Composable
private fun SchoolTitle(modifier: Modifier = Modifier) {
    BasicText(
        Str.school,
        style = MaterialTheme.typography.headlineMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 40.sp),
        modifier = modifier,
    )
}

/**
 * The signed-in student's tabs under the school's name, with a bell that counts
 * the unread notifications and a menu of Settings, About and Sign out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudentHomeScreen(
    notifications: NotificationsViewModel,
    onNotifications: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit,
    vm: ChildViewModel = viewModel(),
) {
    val app = LocalContext.current.applicationContext as SchoolApp
    val scope = rememberCoroutineScope()
    val list by notifications.notifications.collectAsStateWithLifecycle()
    val read by notifications.read.collectAsStateWithLifecycle()
    val unread = (list as? UiState.Success)?.data.orEmpty().count { it.key !in read && it.contentKey !in read }
    val bellLabel = if (unread > 0) Str.unreadNotifications(unread) else Str.notifications
    var menuOpen by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { SchoolTitle(Modifier.padding(end = 8.dp)) },
                actions = {
                    IconButton(onClick = onNotifications, modifier = Modifier.semantics { contentDescription = bellLabel }) {
                        BadgedBox(badge = { if (unread > 0) Badge { Text(if (unread > 99) "99+" else "$unread") } }) {
                            Icon(Icons.Outlined.Notifications, contentDescription = null)
                        }
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = Str.more)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(Str.settings) },
                                leadingIcon = { Icon(Icons.Outlined.Settings, null) },
                                onClick = {
                                    menuOpen = false
                                    onSettings()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(Str.about) },
                                leadingIcon = { Icon(Icons.Outlined.Info, null) },
                                onClick = {
                                    menuOpen = false
                                    onAbout()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(Str.signOut) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.ExitToApp, null) },
                                onClick = {
                                    menuOpen = false
                                    confirmSignOut = true
                                },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        ChildTabs(vm, Modifier.padding(padding))
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text(Str.signOutTitle) },
            text = { Text(Str.signOutBody) },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    // Removing the account takes the app back to the sign-in screen.
                    scope.launch {
                        app.notificationReads.clear()
                        app.repository.children.value.forEach { app.repository.removeChild(it.id) }
                    }
                }) {
                    Text(Str.signOut, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmSignOut = false }) { Text(Str.cancel) }
            },
        )
    }
}

/** A one-line text field in the app's form style. */
@Composable
private fun Field(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        trailingIcon = trailingIcon,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainerLow,
            unfocusedContainerColor = colors.surfaceContainerLow,
            disabledContainerColor = colors.surfaceContainerLow,
            unfocusedBorderColor = colors.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
