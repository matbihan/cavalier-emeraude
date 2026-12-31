package fr.matthieu_lebihan.echecs.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow as Overflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import fr.matthieu_lebihan.echecs.common.AppBanner
import fr.matthieu_lebihan.echecs.common.BannerCenter
import fr.matthieu_lebihan.echecs.common.design.FittedText
import fr.matthieu_lebihan.echecs.common.design.Theme
import fr.matthieu_lebihan.echecs.common.design.symbolIcon
import fr.matthieu_lebihan.echecs.learn.AnalysisSection
import fr.matthieu_lebihan.echecs.learn.LearnScreen
import fr.matthieu_lebihan.echecs.learn.learnDestinations
import fr.matthieu_lebihan.echecs.online.ui.LeaderboardScreen
import fr.matthieu_lebihan.echecs.online.ui.OnlineHost
import fr.matthieu_lebihan.echecs.online.ui.OnlinePlaySection
import fr.matthieu_lebihan.echecs.online.OnlineServices
import fr.matthieu_lebihan.echecs.online.ui.onlineDestinations
import fr.matthieu_lebihan.echecs.play.PlayScreen
import fr.matthieu_lebihan.echecs.play.playDestinations
import kotlinx.coroutines.delay

/** Demandes venues d'un lien entrant, lues par l'écran principal. */
object PendingLinks {
    /** Un lien d'invitation vient d'arriver : afficher l'onglet Jouer. */
    val openPlayTab = mutableStateOf(false)
}

enum class AppTab(val label: Int, val icon: ImageVector) {
    home(R.string.app_tab_home, Icons.Filled.Home),
    play(R.string.app_tab_play, Icons.Filled.SportsEsports),
    learn(R.string.app_tab_learn, Icons.AutoMirrored.Filled.MenuBook),
    leaderboard(R.string.app_tab_leaderboard, Icons.Filled.EmojiEvents),
    profile(R.string.app_tab_profile, Icons.Filled.AccountCircle),
}

/** Racine de l'interface : graphe de navigation, bannières et services en ligne de premier plan. */
@Composable
fun AppRoot(nav: NavHostController, navigator: NavigatorImpl) {
    // Les testTags deviennent des identifiants visibles des outils de test d'interface (UI Automator).
    Box(Modifier.fillMaxSize().background(Theme.colors.background).semantics { testTagsAsResourceId = true }) {
        NavHost(nav, startDestination = AppRoutes.main, modifier = Modifier.fillMaxSize()) {
            composable(AppRoutes.main) { MainTabs() }
            composable(AppRoutes.licenses) { LicensesScreen() }
            playDestinations(analysisSection = { record, game, ply, onSelectPly -> AnalysisSection(record, game, ply, onSelectPly) })
            onlineDestinations()
            learnDestinations()
        }
        OnlineHost()
        BannerOverlay(onOpen = { banner ->
            val route = banner.route
            if (route != null && !navigator.isInGame) navigator.navigate(route)
        })
    }
}

@Composable
private fun MainTabs() {
    var tab by rememberSaveable { mutableStateOf(AppTab.home) }
    val context = LocalContext.current
    val social = OnlineServices.get(context).social

    val openPlay by PendingLinks.openPlayTab
    LaunchedEffect(openPlay) {
        if (openPlay) {
            tab = AppTab.play
            PendingLinks.openPlayTab.value = false
        }
    }

    Scaffold(
        containerColor = Theme.colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar(containerColor = Theme.colors.surface) {
                for (item in AppTab.entries) {
                    val label = stringResource(item.label)
                    val badge = if (item == AppTab.play) social.badgeCount + social.correspondenceBadge else 0
                    val badgeLabel = stringResource(R.string.app_tab_play_badge, badge)
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = {
                            if (badge > 0) {
                                BadgedBox(badge = { Badge(Modifier.semantics { contentDescription = badgeLabel }) { Text("$badge") } }) {
                                    Icon(item.icon, contentDescription = null)
                                }
                            } else {
                                Icon(item.icon, contentDescription = null)
                            }
                        },
                        label = { TabLabel(label) },
                        modifier = Modifier.testTag("tab_${item.name}"),
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Theme.colors.emerald,
                            selectedTextColor = Theme.colors.emerald,
                            indicatorColor = Theme.colors.surfaceRaised,
                            unselectedIconColor = Theme.colors.textSecondary,
                            unselectedTextColor = Theme.colors.textSecondary,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                AppTab.home -> HomeScreen()
                AppTab.play -> PlayScreen(onlineSection = { OnlinePlaySection() })
                AppTab.learn -> LearnScreen()
                AppTab.leaderboard -> LeaderboardScreen()
                AppTab.profile -> ProfileScreen()
            }
        }
    }
}

/** Bannière brève en haut de l'écran ; un appui ouvre l'écran concerné. */
/**
 * Libellé d'onglet sur une ligne : s'il déborde de son onglet (écran étroit, texte agrandi),
 * il rétrécit jusqu'à tenir, au lieu de recouvrir le libellé voisin.
 */
@Composable
private fun TabLabel(text: String) {
    // Plancher : jamais sous 80 % de la taille prévue sans agrandissement du texte.
    FittedText(text, style = Theme.caption2, minScale = 0.8f / LocalDensity.current.fontScale.coerceAtLeast(1f))
}

@Composable
private fun BannerOverlay(onOpen: (AppBanner) -> Unit) {
    val banner = BannerCenter.banners.firstOrNull()
    LaunchedEffect(banner?.id) {
        if (banner != null) {
            delay(4_000)
            BannerCenter.dismiss(banner)
        }
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
        AnimatedContent(
            targetState = banner,
            transitionSpec = {
                (slideInVertically { -it } + fadeIn()) togetherWith (slideOutVertically { -it } + fadeOut())
            },
            contentKey = { it?.id },
            label = "bannière",
        ) { current ->
            if (current != null) {
                val shape = RoundedCornerShape(Theme.radius)
                Row(
                    Modifier
                        .padding(horizontal = Theme.spacing, vertical = 6.dp)
                        .fillMaxWidth()
                        .shadow(12.dp, shape)
                        .clip(shape)
                        .background(Theme.colors.surfaceRaised)
                        .border(1.dp, Theme.colors.gold.copy(alpha = 0.5f), shape)
                        .clickable {
                            BannerCenter.dismiss(current)
                            onOpen(current)
                        }
                        .testTag("banner")
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(bannerIcon(current.symbol), contentDescription = null, tint = Theme.colors.gold, modifier = Modifier.size(28.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(current.title, style = Theme.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textPrimary)
                        Text(current.text, style = Theme.footnote, color = Theme.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else {
                Box(Modifier.fillMaxWidth())
            }
        }
    }
}

private fun bannerIcon(symbol: String): ImageVector = when (symbol) {
    "rosette" -> Icons.Filled.MilitaryTech
    "exclamationmark.triangle.fill" -> Icons.Filled.Warning
    else -> symbolIcon(symbol)
}
