package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DirectionsSubway
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.LocalTaxi
import androidx.compose.material.icons.rounded.LunchDining
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Redeem
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.DRINKS_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.EDUCATION_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.GIFTS_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.HEALTH_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.HOUSING_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.INTERNET_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.LONG_DISTANCE_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.MEALS_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.OTHER_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.RENT_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.SNACKS_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.TAXI_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.TRANSIT_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.UTILITIES_EXPENSE_CATEGORY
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
  HOUSING_EXPENSE_CATEGORY -> ColorTokens.Indigo
  HEALTH_EXPENSE_CATEGORY -> ColorTokens.Red
  EDUCATION_EXPENSE_CATEGORY -> ColorTokens.Green
  GIFTS_EXPENSE_CATEGORY -> ColorTokens.Amber
  else -> null
}

@Composable
internal fun ExpenseCategoryIcon(
  categoryId: String,
  label: String,
  parentId: String? = null,
  circular: Boolean = false,
) {
  val name = label.trim()
  val shape = if (circular) CircleShape else MaterialTheme.shapes.small
  val icon = when (categoryId) {
    "Food" -> Icons.Rounded.Restaurant
    "Transport" -> Icons.Rounded.DirectionsSubway
    "Shopping" -> Icons.Rounded.ShoppingBag
    "Daily" -> Icons.Rounded.Inventory2
    "Entertainment" -> Icons.Rounded.SportsEsports
    HOUSING_EXPENSE_CATEGORY -> Icons.Rounded.Home
    HEALTH_EXPENSE_CATEGORY -> Icons.Rounded.MedicalServices
    EDUCATION_EXPENSE_CATEGORY -> Icons.Rounded.School
    GIFTS_EXPENSE_CATEGORY -> Icons.Rounded.Redeem
    MEALS_EXPENSE_CATEGORY -> Icons.Rounded.LunchDining
    DRINKS_EXPENSE_CATEGORY -> Icons.Rounded.Coffee
    SNACKS_EXPENSE_CATEGORY -> Icons.Rounded.Cookie
    TRANSIT_EXPENSE_CATEGORY -> Icons.Rounded.Train
    TAXI_EXPENSE_CATEGORY -> Icons.Rounded.LocalTaxi
    LONG_DISTANCE_EXPENSE_CATEGORY -> Icons.Rounded.FlightTakeoff
    RENT_EXPENSE_CATEGORY -> Icons.Rounded.Apartment
    UTILITIES_EXPENSE_CATEGORY -> Icons.Rounded.Bolt
    INTERNET_EXPENSE_CATEGORY -> Icons.Rounded.Router
    OTHER_EXPENSE_CATEGORY -> Icons.Rounded.Category
    else -> {
      if (parentId == null && name.firstOrNull()?.isLetterOrDigit() == true) {
        AppAvatar(name, modifier = Modifier.clearAndSetSemantics {}, shape = shape)
        return
      }
      Icons.Rounded.LocalOffer
    }
  }
  val accent = expenseCategoryAccent(parentId ?: categoryId)
  val colors = MaterialTheme.colorScheme
  AppIconTile(
    icon = icon,
    tint = accent?.foreground ?: colors.onSurfaceVariant,
    background = accent?.container ?: colors.surfaceContainerHigh,
    modifier = if (circular) Modifier.size(44.dp) else Modifier,
    shape = shape,
  )
}
