package fr.matthieu_lebihan.echecs.learn

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import fr.matthieu_lebihan.echecs.common.LocalAppNavigator
import fr.matthieu_lebihan.echecs.common.design.ArenaCard
import fr.matthieu_lebihan.echecs.common.design.ArenaScrollScreen
import fr.matthieu_lebihan.echecs.common.design.SecondaryButton
import fr.matthieu_lebihan.echecs.common.design.SectionTitle
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.core.Achievement

/** Carte « Missions du jour » de l'accueil. */
@Composable
fun MissionsCard() {
    val context = LocalContext.current
    val state = rememberLearnServices().engagement.state
    ArenaCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(stringResource(R.string.learn_missions_title), Modifier.weight(1f))
                val streak = state.perfectStreak
                if (streak > 0) {
                    val label = pluralStringResource(R.plurals.learn_missions_streak_description, streak, streak)
                    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = label }, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.EventAvailable, contentDescription = null, tint = Theme.colors.gold, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.learn_missions_streak, streak),
                            style = Theme.caption.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.gold,
                        )
                    }
                }
            }
            for (mission in state.missions) {
                val done = state.isDone(mission)
                val progress = state.progress(mission)
                Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (done) Icons.Filled.CheckCircle else mission.icon,
                        contentDescription = if (done) stringResource(R.string.learn_mission_done) else null,
                        tint = if (done) Theme.colors.emerald else Theme.colors.gold, modifier = Modifier.size(26.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            mission.title(context),
                            style = Theme.subheadline.copy(textDecoration = if (done) TextDecoration.LineThrough else null),
                            color = if (done) Theme.colors.textSecondary else Theme.colors.textPrimary,
                        )
                        ProgressBar(progress, mission.target)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        stringResource(R.string.learn_count_of, progress, mission.target),
                        style = Theme.caption.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                        color = Theme.colors.textSecondary,
                    )
                }
            }
            Text(
                stringResource(if (state.allDone) R.string.learn_missions_all_done else R.string.learn_missions_help),
                style = Theme.caption, color = Theme.colors.textSecondary,
            )
        }
    }
}

/** Succès : obtenus et à obtenir, avec leur avancement réel. */
@Composable
internal fun AchievementsScreen() {
    val engagement = rememberLearnServices().engagement
    val navigator = LocalAppNavigator.current
    LaunchedEffect(Unit) { engagement.refresh() }

    ArenaScrollScreen(title = stringResource(R.string.learn_achievements_title), onBack = { navigator.back() }) {
        ArenaCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.MilitaryTech, contentDescription = null, tint = Theme.colors.gold, modifier = Modifier.size(40.dp))
                Spacer(Modifier.width(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.learn_achievements_count, engagement.unlockedCount, Achievement.all.size),
                        style = Theme.title, color = Theme.colors.textPrimary,
                    )
                    Text(stringResource(R.string.learn_achievements_help), style = Theme.footnote, color = Theme.colors.textSecondary)
                }
            }
        }
        for (category in Achievement.Category.entries) {
            ArenaCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionTitle(stringResource(category.titleRes))
                    for (achievement in Achievement.all.filter { it.category == category }) {
                        AchievementRow(achievement, engagement)
                    }
                }
            }
        }
    }
}

@Composable
private fun AchievementRow(achievement: Achievement, engagement: EngagementStore) {
    val unlocked = engagement.state.unlocked.containsKey(achievement.id)
    val progress = achievement.progress(engagement.record)
    Row(
        Modifier.fillMaxWidth().testTag("achievement_${achievement.id}").semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(if (unlocked) Theme.colors.gold else Theme.colors.surfaceRaised),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                achievement.icon, contentDescription = null, modifier = Modifier.size(22.dp),
                tint = if (unlocked) Theme.colors.onAccent else Theme.colors.textSecondary,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(achievement.titleRes), style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textPrimary)
            Text(stringResource(achievement.detailRes), style = Theme.caption, color = Theme.colors.textSecondary)
            if (!unlocked && achievement.target > 1) ProgressBar(progress, achievement.target, color = Theme.colors.gold)
        }
        Spacer(Modifier.width(8.dp))
        when {
            unlocked -> Icon(Icons.Filled.Verified, contentDescription = stringResource(R.string.learn_achievement_unlocked), tint = Theme.colors.emerald)
            achievement.target > 1 -> Text(
                stringResource(R.string.learn_count_of, minOf(progress, achievement.target), achievement.target),
                style = Theme.caption.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), color = Theme.colors.textSecondary,
            )
            else -> Icon(
                Icons.Filled.Lock, contentDescription = stringResource(R.string.learn_achievement_locked),
                tint = Theme.colors.textSecondary, modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** Réglage du rappel quotidien des missions (section de l'écran Profil). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSettingsSection() {
    val context = LocalContext.current
    val services = rememberLearnServices()
    val reminders = services.reminders
    var pickingTime by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Accordée ou non, `changeEnabled` relit l'état réel et signale un refus.
        reminders.changeEnabled(true)
    }

    // Au retour des réglages du système, l'autorisation a pu changer.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) reminders.reschedule(services.engagement.state.allDone)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(Theme.spacingSmall)) {
        SectionTitle(stringResource(R.string.learn_reminder_section))
        ArenaCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .toggleable(reminders.isEnabled, role = Role.Switch) { enabled ->
                            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                reminders.changeEnabled(enabled)
                            }
                        }
                        .testTag("reminder_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.learn_reminder_toggle), style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
                    Switch(
                        checked = reminders.isEnabled, onCheckedChange = null,
                        colors = SwitchDefaults.colors(checkedTrackColor = Theme.colors.emerald, checkedThumbColor = Theme.colors.onAccent),
                    )
                }
                if (reminders.isEnabled) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable(role = Role.Button) { pickingTime = true }
                            .testTag("reminder_time"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.learn_reminder_time), style = Theme.subheadline, color = Theme.colors.textPrimary, modifier = Modifier.weight(1f))
                        Text(
                            stringResource(R.string.learn_reminder_time_value, reminders.minutes / 60, reminders.minutes % 60),
                            style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), color = Theme.colors.emerald,
                        )
                    }
                    Text(
                        if (reminders.pendingCount > 0) {
                            pluralStringResource(R.plurals.learn_reminder_pending, reminders.pendingCount, reminders.pendingCount)
                        } else {
                            stringResource(R.string.learn_reminder_none_pending)
                        },
                        style = Theme.footnote, color = Theme.colors.textSecondary,
                    )
                }
                if (reminders.isDenied) {
                    SecondaryButton(
                        stringResource(R.string.learn_reminder_open_settings),
                        onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        },
                        modifier = Modifier.testTag("reminder_open_settings"),
                    )
                }
            }
        }
        Text(stringResource(R.string.learn_reminder_footer), style = Theme.caption, color = Theme.colors.textSecondary)
    }

    if (pickingTime) {
        val pickerState = rememberTimePickerState(initialHour = reminders.minutes / 60, initialMinute = reminders.minutes % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            title = { Text(stringResource(R.string.learn_reminder_time)) },
            text = { TimePicker(pickerState) },
            confirmButton = {
                TextButton(onClick = {
                    reminders.changeTime(pickerState.hour, pickerState.minute)
                    pickingTime = false
                }) { Text(stringResource(fr.matthieu_lebihan.echecs.common.R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickingTime = false }) { Text(stringResource(fr.matthieu_lebihan.echecs.common.R.string.action_cancel)) }
            },
        )
    }
}
