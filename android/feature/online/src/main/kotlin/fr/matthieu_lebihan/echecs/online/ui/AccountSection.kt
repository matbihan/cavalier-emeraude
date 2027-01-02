package fr.matthieu_lebihan.echecs.online.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.data.CommonServices
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.LabeledRow
import fr.matthieu_lebihan.echecs.common.design.PrimaryButton
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.SectionTitle
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.symbolIcon
import fr.matthieu_lebihan.echecs.common.model.nameRes
import fr.matthieu_lebihan.echecs.common.model.symbol
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.network.RemoteUser
import fr.matthieu_lebihan.echecs.online.ProgressSync
import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.attempt
import fr.matthieu_lebihan.echecs.online.describe
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import fr.matthieu_lebihan.echecs.common.R as CommonR

/** Section « Compte » de l'onglet Profil : connexion, vérification d'e-mail, classements, déconnexion, suppression du compte. */
@Composable
fun AccountSection() {
    val navigator = LocalAppNavigator.current
    val services = rememberOnlineServices()
    val account = services.account
    val context = LocalContext.current
    val settings = remember { CommonServices.get(context).settings }
    val scope = rememberCoroutineScope()

    var showDelete by remember { mutableStateOf(false) }
    var showVerify by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { account.refreshCapabilities() }
    // L'avatar choisi dans le profil est aussi celui que voient les adversaires.
    LaunchedEffect(Unit) {
        snapshotFlow { settings.avatarSymbol }.drop(1).collect { symbol ->
            if (account.user != null) attempt { account.updateProfile(avatar = symbol) }
        }
    }

    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(stringResource(R.string.online_account_title))
            val user = account.user
            when {
                !account.isConfigured -> Footnote(stringResource(R.string.online_not_configured), style = Theme.subheadline)
                user != null -> SignedIn(
                    user = user,
                    emailAvailable = account.emailAvailable,
                    sync = services.progress?.takeIf { it.isAvailable },
                    onRename = { showRename = true },
                    onVerify = { showVerify = true },
                    sessionsAvailable = account.sessionsAvailable,
                    onSignOut = { services.scope.launch { account.signOut() } },
                    onDelete = { showDelete = true },
                )
                account.isSignedIn -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Footnote(stringResource(R.string.online_profile_offline), Modifier.weight(1f), style = Theme.subheadline)
                        TextButton(onClick = { scope.launch { account.refresh() } }) {
                            Text(stringResource(CommonR.string.action_retry), color = Theme.colors.emerald)
                        }
                    }
                    SecondaryButton(
                        stringResource(R.string.online_action_sign_out), { services.scope.launch { account.signOut() } },
                        Modifier.testTag("online_logout"),
                    )
                }
                else -> PrimaryButton(
                    stringResource(R.string.online_action_sign_in_or_create), navigator::openAccount,
                    Modifier.testTag("online_open_account"), icon = Icons.Filled.PersonAdd,
                )
            }
        }
    }

    // Notifications distantes : rien n'est affiché sans compte ouvert, serveur capable et services Google Play.
    PushSettingsSection()

    account.user?.let { user ->
        if (showVerify) user.email?.let { VerifyEmailSheet(it) { showVerify = false } }
        if (showDelete) DeleteAccountSheet { showDelete = false }
        if (showRename) RenameDialog(user.username) { showRename = false }
    }
}

@Composable
private fun SignedIn(
    user: RemoteUser,
    emailAvailable: Boolean,
    sync: ProgressSync?,
    onRename: () -> Unit,
    onVerify: () -> Unit,
    sessionsAvailable: Boolean,
    onSignOut: () -> Unit,
    onDelete: () -> Unit,
) {
    LabeledRow(stringResource(R.string.online_account_username)) {
        Text(user.username, style = Theme.subheadline, color = Theme.colors.textSecondary)
        IconButton(onClick = onRename, modifier = Modifier.testTag("online_edit_username")) {
            Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.online_rename_title), tint = Theme.colors.emerald)
        }
    }
    user.email?.let { email ->
        LabeledRow(stringResource(R.string.online_field_email)) {
            Text(
                email, style = Theme.subheadline, color = Theme.colors.textSecondary, textAlign = TextAlign.End,
                maxLines = 1, modifier = Modifier.widthIn(max = 220.dp),
            )
        }
        if (user.emailVerified == true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Verified, contentDescription = null, tint = Theme.colors.emerald, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.online_email_verified), style = Theme.subheadline, color = Theme.colors.emerald)
            }
        } else if (user.emailVerified == false && emailAvailable) {
            SecondaryButton(
                stringResource(R.string.online_action_verify_email), onVerify,
                Modifier.testTag("online_verify_email"), icon = Icons.Filled.MarkEmailUnread,
            )
        }
    }
    for (category in TimeControl.Category.entries) {
        val rating = user.ratings[category.rawValue] ?: continue
        Row(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = 40.dp).semantics(mergeDescendants = true) { },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(symbolIcon(category.symbol), contentDescription = null, tint = Theme.colors.textSecondary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(category.nameRes), style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
            Text(
                if (rating.games == 0) {
                    stringResource(R.string.online_rating_no_game)
                } else {
                    stringResource(R.string.online_rating_record, rating.wins, rating.draws, rating.losses)
                },
                style = Theme.caption, color = Theme.colors.textSecondary,
            )
            Text(
                rating.label, style = Theme.number, color = Theme.colors.textPrimary, textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 72.dp),
            )
        }
    }
    sync?.let { SyncStatusRow(it) }
    if (sessionsAvailable) OtherDevicesButton()
    SecondaryButton(stringResource(R.string.online_action_sign_out), onSignOut, Modifier.testTag("online_logout"))
    SecondaryButton(
        stringResource(R.string.online_action_delete_account), onDelete,
        Modifier.testTag("online_delete_account"), contentColor = Theme.colors.danger,
    )
    Footnote(stringResource(R.string.online_account_footer))
    if (sync != null && sync.status != ProgressSync.Status.otherAccount) Footnote(stringResource(R.string.online_sync_footer))
}

/** Vérification de l'adresse du compte par un code reçu par e-mail. */
@Composable
private fun VerifyEmailSheet(email: String, onDismiss: () -> Unit) {
    val services = rememberOnlineServices()
    val account = services.account
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    val sentNotice = stringResource(R.string.online_verify_resent)

    OnlineSheet(stringResource(R.string.online_verify_title), onDismiss) {
        Text(stringResource(R.string.online_verify_intro, email), style = Theme.subheadline, color = Theme.colors.textPrimary)
        OnlineField(
            code, { code = it.take(12) }, stringResource(R.string.online_field_code),
            Modifier.testTag("online_verify_code"),
            KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            textStyle = Theme.number,
        )
        errorMessage?.let { ErrorLabel(it) } ?: notice?.let { Footnote(it) }
        PrimaryButton(
            stringResource(R.string.online_action_verify),
            onClick = {
                isWorking = true
                errorMessage = null
                scope.launch {
                    try {
                        account.verifyEmail(code)
                        onDismiss()
                    } catch (e: Exception) {
                        errorMessage = services.texts.describe(e)
                    } finally {
                        isWorking = false
                    }
                }
            },
            modifier = Modifier.testTag("online_verify_submit"),
            enabled = code.count { it.isDigit() } == 6,
            busy = isWorking,
        )
        TextButton(
            onClick = {
                isWorking = true
                errorMessage = null
                notice = null
                scope.launch {
                    try {
                        account.sendVerificationCode()
                        notice = sentNotice
                    } catch (e: Exception) {
                        errorMessage = services.texts.describe(e)
                    } finally {
                        isWorking = false
                    }
                }
            },
            enabled = !isWorking,
            modifier = Modifier.testTag("online_verify_resend"),
        ) {
            Text(stringResource(R.string.online_action_resend_code), style = Theme.subheadline, color = Theme.colors.emerald)
        }
    }
}

/** Suppression définitive du compte, confirmée par le mot de passe (sauf compte ouvert avec Google, qui n'en a pas). */
@Composable
private fun DeleteAccountSheet(onDismiss: () -> Unit) {
    val services = rememberOnlineServices()
    val account = services.account
    var password by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    val needsPassword = account.user?.hasPassword != false

    OnlineSheet(stringResource(R.string.online_delete_title), onDismiss, closeLabel = stringResource(CommonR.string.action_cancel)) {
        Text(stringResource(R.string.online_delete_warning), style = Theme.subheadline, color = Theme.colors.textPrimary)
        if (needsPassword) {
            OnlineField(
                password, { password = it }, stringResource(R.string.online_field_password),
                Modifier.testTag("online_delete_password"),
                KeyboardOptions(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Password),
                isPassword = true,
            )
        }
        errorMessage?.let { ErrorLabel(it) }
        PrimaryButton(
            stringResource(R.string.online_action_delete_forever),
            onClick = {
                isWorking = true
                errorMessage = null
                // La feuille disparaît avec le compte : l'appel vit dans la portée des services.
                services.scope.launch {
                    try {
                        account.deleteAccount(password)
                    } catch (e: Exception) {
                        errorMessage = services.texts.describe(e)
                    } finally {
                        isWorking = false
                    }
                }
            },
            modifier = Modifier.testTag("online_delete_confirm"),
            enabled = !needsPassword || password.isNotEmpty(),
            tint = Theme.colors.danger,
            busy = isWorking,
        )
    }
}

/** Changement du pseudo en ligne (3 à 20 caractères, validé par le serveur). */
@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit) {
    val services = rememberOnlineServices()
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf(current) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    val trimmed = username.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Theme.colors.surface,
        title = { Text(stringResource(R.string.online_rename_title), style = Theme.headline, color = Theme.colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OnlineField(
                    username, { username = it.take(20) }, stringResource(R.string.online_field_username),
                    Modifier.testTag("online_rename_field"),
                    KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                )
                errorMessage?.let { ErrorLabel(it) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    isWorking = true
                    errorMessage = null
                    scope.launch {
                        try {
                            services.account.updateProfile(username = trimmed)
                            onDismiss()
                        } catch (e: Exception) {
                            errorMessage = services.texts.describe(e)
                        } finally {
                            isWorking = false
                        }
                    }
                },
                enabled = !isWorking && trimmed.length >= 3 && trimmed != current,
                modifier = Modifier.testTag("online_rename_submit"),
            ) { Text(stringResource(R.string.online_action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(CommonR.string.action_cancel)) } },
    )
}

/** Ferme les sessions des autres appareils du compte (téléphone perdu, vendu ou prêté), après confirmation. */
@Composable
private fun OtherDevicesButton() {
    val services = rememberOnlineServices()
    val done = stringResource(R.string.online_other_devices_done)
    var isConfirming by remember { mutableStateOf(false) }
    var isWorking by remember { mutableStateOf(false) }
    var resultMessage by remember { mutableStateOf<String?>(null) }

    SecondaryButton(
        stringResource(R.string.online_action_other_devices), { isConfirming = true },
        Modifier.testTag("online_logout_others"), enabled = !isWorking,
    )
    resultMessage?.let { Footnote(it) }
    if (!isConfirming) return
    AlertDialog(
        onDismissRequest = { isConfirming = false },
        title = { Text(stringResource(R.string.online_other_devices_title), style = Theme.headline, color = Theme.colors.textPrimary) },
        text = { Text(stringResource(R.string.online_other_devices_message), style = Theme.subheadline, color = Theme.colors.textSecondary) },
        confirmButton = {
            TextButton(
                onClick = {
                    isConfirming = false
                    isWorking = true
                    services.scope.launch {
                        resultMessage = try {
                            services.account.signOutOtherDevices()
                            done
                        } catch (e: Exception) {
                            services.texts.describe(e)
                        } finally {
                            isWorking = false
                        }
                    }
                },
                modifier = Modifier.testTag("online_logout_others_confirm"),
            ) { Text(stringResource(R.string.online_other_devices_confirm), color = Theme.colors.danger) }
        },
        dismissButton = {
            TextButton(onClick = { isConfirming = false }) { Text(stringResource(CommonR.string.action_cancel), color = Theme.colors.emerald) }
        },
        containerColor = Theme.colors.surface,
    )
}
