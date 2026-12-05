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
import cn.pxyb.mycontrol.ui.theme.AccentColors
import cn.pxyb.mycontrol.ui.theme.ColorTokens

/** 内置分类的成组状态色；图标底衬与月度总览的分类环共用同一份映射，自定义分类返回 null。 */
@Composable
internal fun expenseCategoryAccent(categoryId: String): AccentColors? = when (categoryId) {
  "Food" -> ColorTokens.Orange
  "Transport" -> ColorTokens.Sky
  "Shopping" -> ColorTokens.Pink
  "Daily" -> ColorTokens.Teal
  "Entertainment" -> ColorTokens.Purple
  else -> null
}

@Composable
internal fun ExpenseCategoryIcon(categoryId: String, label: String) {
  val name = label.trim()
  val icon = when (categoryId) {
    "Food" -> Icons.Rounded.Restaurant
    "Transport" -> Icons.Rounded.DirectionsSubway
    "Shopping" -> Icons.Rounded.ShoppingBag
    "Daily" -> Icons.Rounded.Inventory2
    "Entertainment" -> Icons.Rounded.SportsEsports
    OTHER_EXPENSE_CATEGORY -> Icons.Rounded.Category
    else -> {
      if (name.firstOrNull()?.isLetterOrDigit() == true) {
        AppAvatar(name, modifier = Modifier.clearAndSetSemantics {}, shape = MaterialTheme.shapes.small)
        return
      }
      Icons.Rounded.LocalOffer
    }
  }
  val accent = expenseCategoryAccent(categoryId)
  val colors = MaterialTheme.colorScheme
  AppIconTile(
    icon = icon,
    tint = accent?.foreground ?: colors.onSurfaceVariant,
    background = accent?.container ?: colors.surfaceContainerHigh,
  )
}
