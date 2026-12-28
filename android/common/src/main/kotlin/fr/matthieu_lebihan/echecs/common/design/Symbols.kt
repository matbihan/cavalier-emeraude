package fr.matthieu_lebihan.echecs.common.design

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Nightlight
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Sailing
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Icône Material (Apache 2.0) correspondant à un nom de symbole stocké dans les données :
 * avatars des adversaires virtuels et avatar choisi par le joueur (les mêmes noms que côté iOS et serveur).
 */
fun symbolIcon(name: String): ImageVector = when (name) {
    "person.fill" -> Icons.Filled.Person
    "crown.fill" -> Icons.Filled.WorkspacePremium
    "star.fill" -> Icons.Filled.Star
    "bolt.fill" -> Icons.Filled.Bolt
    "leaf.fill" -> Icons.Filled.Spa
    "flame.fill" -> Icons.Filled.LocalFireDepartment
    "moon.fill" -> Icons.Filled.Nightlight
    "pawprint.fill" -> Icons.Filled.Pets
    "heart.fill" -> Icons.Filled.Favorite
    "eyeglasses" -> Icons.Filled.Visibility
    "paperplane.fill" -> Icons.Filled.Send
    "sailboat.fill" -> Icons.Filled.Sailing
    "shield.lefthalf.filled" -> Icons.Filled.Shield
    "sparkles" -> Icons.Filled.AutoAwesome
    "mountain.2.fill" -> Icons.Filled.Landscape
    "graduationcap.fill" -> Icons.Filled.School
    "moon.stars.fill" -> Icons.Filled.DarkMode
    "hare.fill" -> Icons.Filled.Speed
    "hourglass" -> Icons.Filled.HourglassEmpty
    else -> Icons.Filled.Person
}
