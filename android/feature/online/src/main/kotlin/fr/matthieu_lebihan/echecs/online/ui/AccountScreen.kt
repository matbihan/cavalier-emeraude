package fr.matthieu_lebihan.echecs.online.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.online.GoogleSignInError
import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.describe
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import fr.matthieu_lebihan.echecs.common.R as CommonR

private enum class AccountMode { signIn, signUp }

/** Ouvre une adresse dans un onglet personnalisé du navigateur. */
private fun openCustomTab(context: Context, hasActivity: Boolean, address: String) {
    val tab = CustomTabsIntent.Builder().build()
    if (!hasActivity) tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    tab.launchUrl(context, Uri.parse(address))
}

/** Connexion ou création d'un compte en ligne. L'écran se referme dès que la session est ouverte. */
@Composable
internal fun AccountScreen() {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    val context = LocalContext.current
    val activity = LocalActivity.current
    val settings = remember { CommonServices.get(context).settings }
    val defaultName = stringResource(CommonR.string.default_player_name)

    var mode by rememberSaveable { mutableStateOf(AccountMode.signIn) }
    var email by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable {
        val name = settings.playerName.trim()
        mutableStateOf(if (name != defaultName && ' ' !in name) name else "")
    }
    var password by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    var showReset by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { account.refreshCapabilities() }
    LaunchedEffect(account.isSignedIn) { if (account.isSignedIn) navigator.back() }

    // Android ne signale pas la fermeture de l'onglet de Google : de retour ici sans réponse, la connexion est abandonnée.
    LifecycleResumeEffect(Unit) {
        var job: Job? = null
        if (account.isWaitingForGoogle) {
            job = services.scope.launch {
                delay(1000)
                account.cancelGoogleSignIn()
            }
        }
        onPauseOrDispose { job?.cancel() }
    }

    if (showReset) {
        BackHandler { showReset = false }
        PasswordResetScreen(initialEmail = email.trim(), onBack = { showReset = false })
        return
    }

    val canSubmit = '@' in email && password.length >= 8 && (mode == AccountMode.signIn || username.trim().length >= 3)

    // Les appels vivent dans la portée des services : la fermeture de l'écran à l'ouverture de la session ne les interrompt pas.
    fun submit() {
        isWorking = true
        errorMessage = null
        services.scope.launch {
            try {
                val address = email.trim()
                if (mode == AccountMode.signIn) {
                    account.signIn(address, password)
                } else {
                    account.signUp(address, username.trim(), password, settings.avatarSymbol)
                }
            } catch (e: Exception) {
                errorMessage = services.texts.describe(e)
            } finally {
                isWorking = false
            }
        }
    }

    fun continueWithGoogle() {
        isWorking = true
        errorMessage = null
        val failure = context.getString(R.string.online_google_failed)
        services.scope.launch {
            try {
                account.signInWithGoogle(settings.avatarSymbol) { address ->
                    openCustomTab(activity ?: context, activity != null, address)
                }
            } catch (e: GoogleSignInError) {
                // Page fermée par la personne : pas d'erreur à afficher.
                if (!e.cancelled) errorMessage = failure
            } catch (e: Exception) {
                errorMessage = services.texts.describe(e)
            } finally {
                isWorking = false
            }
        }
    }

    ArenaScrollScreen(title = stringResource(R.string.online_account_title), onBack = navigator::back) {
        if (!account.isConfigured) {
            Footnote(stringResource(R.string.online_not_configured), style = Theme.subheadline)
            return@ArenaScrollScreen
        }
        SegmentedChoice(
            options = listOf(
                AccountMode.signIn to stringResource(R.string.online_account_mode_sign_in),
                AccountMode.signUp to stringResource(R.string.online_account_mode_sign_up),
            ),
            selected = mode,
            onSelect = {
                mode = it
                errorMessage = null
            },
            // Le segment non sélectionné porte le repère : le toucher bascule entre connexion et inscription.
            tagFor = { if (it != mode) "online_switch_mode" else null },
        )
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OnlineField(
                    email, { email = it }, stringResource(R.string.online_field_email),
                    Modifier.testTag("online_email"),
                    KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Email),
                )
                if (mode == AccountMode.signUp) {
                    OnlineField(
                        username, { username = it.take(20) }, stringResource(R.string.online_field_username),
                        Modifier.testTag("online_username"),
                        KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                    )
                }
                OnlineField(
                    password, { password = it },
                    stringResource(if (mode == AccountMode.signIn) R.string.online_field_password else R.string.online_field_new_account_password),
                    Modifier.testTag("online_password"),
                    KeyboardOptions(keyboardType = KeyboardType.Password),
                    isPassword = true,
                )
            }
        }
        errorMessage?.let { ErrorLabel(it) }
        PrimaryButton(
            stringResource(if (mode == AccountMode.signIn) R.string.online_action_sign_in else R.string.online_action_create_account),
            onClick = ::submit,
            modifier = Modifier.testTag("online_submit"),
            enabled = canSubmit,
            busy = isWorking,
        )
        if (account.googleAvailable) {
            SecondaryButton(
                stringResource(R.string.online_action_google), ::continueWithGoogle,
                Modifier.testTag("online_google"), enabled = !isWorking,
            )
        }
        when {
            mode == AccountMode.signUp -> Footnote(stringResource(R.string.online_account_sign_up_note))
            account.emailAvailable -> TextButton(onClick = { showReset = true }, modifier = Modifier.testTag("online_forgot_password")) {
                Text(stringResource(R.string.online_action_forgot_password), style = Theme.subheadline, color = Theme.colors.emerald)
            }
            else -> Footnote(stringResource(R.string.online_account_reset_unavailable))
        }
    }
}

/** Mot de passe oublié : demande d'un code par e-mail, puis choix d'un nouveau mot de passe. */
@Composable
private fun PasswordResetScreen(initialEmail: String, onBack: () -> Unit) {
    val services = rememberOnlineServices()
    val account = services.account
    var email by rememberSaveable { mutableStateOf(initialEmail) }
    var codeRequested by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isWorking by remember { mutableStateOf(false) }

    val canRequest = '@' in email
    val canReset = code.count { it.isDigit() } == 6 && password.length >= 8

    fun run(action: suspend () -> Unit) {
        isWorking = true
        errorMessage = null
        services.scope.launch {
            try {
                action()
            } catch (e: Exception) {
                errorMessage = services.texts.describe(e)
            } finally {
                isWorking = false
            }
        }
    }

    ArenaScrollScreen(title = stringResource(R.string.online_reset_title), onBack = onBack) {
        ArenaCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OnlineField(
                    email, { email = it }, stringResource(R.string.online_field_email),
                    Modifier.testTag("online_reset_email"),
                    KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Email),
                    enabled = !codeRequested,
                )
                if (codeRequested) {
                    OnlineField(
                        code, { code = it.take(12) }, stringResource(R.string.online_field_code),
                        Modifier.testTag("online_reset_code"),
                        KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        textStyle = Theme.number,
                    )
                    OnlineField(
                        password, { password = it }, stringResource(R.string.online_field_new_password),
                        Modifier.testTag("online_reset_password"),
                        KeyboardOptions(keyboardType = KeyboardType.Password),
                        isPassword = true,
                    )
                }
            }
        }
        Footnote(stringResource(if (codeRequested) R.string.online_reset_code_sent else R.string.online_reset_intro))
        errorMessage?.let { ErrorLabel(it) }
        PrimaryButton(
            stringResource(if (codeRequested) R.string.online_action_change_password else R.string.online_action_receive_code),
            onClick = {
                if (codeRequested) {
                    run { account.resetPassword(email.trim(), code, password) }
                } else {
                    run {
                        account.requestPasswordReset(email.trim())
                        codeRequested = true
                    }
                }
            },
            modifier = Modifier.testTag("online_reset_submit"),
            enabled = if (codeRequested) canReset else canRequest,
            busy = isWorking,
        )
        if (codeRequested) {
            TextButton(
                onClick = {
                    codeRequested = false
                    code = ""
                    errorMessage = null
                },
                enabled = !isWorking,
            ) {
                Text(stringResource(R.string.online_action_other_address), style = Theme.subheadline, color = Theme.colors.emerald)
            }
        }
    }
}
