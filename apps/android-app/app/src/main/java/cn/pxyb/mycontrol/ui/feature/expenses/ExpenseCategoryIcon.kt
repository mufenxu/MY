package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DirectionsSubway
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import cn.pxyb.mycontrol.data.OTHER_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.ui.components.display.AppAvatar
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.theme.ColorTokens

@Composable
internal fun ExpenseCategoryIcon(categoryId: String, label: String) {
  val name = label.trim()
  val (icon, accent) = when (categoryId) {
    "Food" -> Icons.Rounded.Restaurant to ColorTokens.Orange
    "Transport" -> Icons.Rounded.DirectionsSubway to ColorTokens.Sky
    "Shopping" -> Icons.Rounded.ShoppingBag to ColorTokens.Pink
    "Daily" -> Icons.Rounded.Inventory2 to ColorTokens.Teal
    "Entertainment" -> Icons.Rounded.SportsEsports to ColorTokens.Purple
    OTHER_EXPENSE_CATEGORY -> Icons.Rounded.Category to null
    else -> {
      if (name.firstOrNull()?.isLetterOrDigit() == true) {
        AppAvatar(name, modifier = Modifier.clearAndSetSemantics {}, shape = MaterialTheme.shapes.small)
        return
      }
      Icons.Rounded.LocalOffer to null
    }
  }
  val colors = MaterialTheme.colorScheme
  AppIconTile(
    icon = icon,
    tint = accent?.foreground ?: colors.onSurfaceVariant,
    background = accent?.container ?: colors.surfaceContainerHigh,
  )
}
