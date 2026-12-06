package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.rounded.BakeryDining
import androidx.compose.material.icons.rounded.Bathtub
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CarRepair
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Chair
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.CrueltyFree
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.DinnerDining
import androidx.compose.material.icons.rounded.DirectionsSubway
import androidx.compose.material.icons.rounded.DirectionsTransit
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.Garage
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.HomeWork
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.LocalTaxi
import androidx.compose.material.icons.rounded.LunchDining
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.OutdoorGrill
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Redeem
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.RiceBowl
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SetMeal
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCartCheckout
import androidx.compose.material.icons.rounded.Soap
import androidx.compose.material.icons.rounded.SoupKitchen
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.TableRestaurant
import androidx.compose.material.icons.rounded.Toll
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.material.icons.rounded.VideogameAsset
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.DefaultExpenseSubcategory
import cn.pxyb.mycontrol.data.EDUCATION_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.GIFTS_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.HEALTH_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.HOUSING_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.LONG_DISTANCE_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.MEALS_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.OTHER_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.PETS_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.RENT_EXPENSE_CATEGORY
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
  PETS_EXPENSE_CATEGORY -> ColorTokens.Cyan
  else -> null
}

private fun defaultSubcategoryIcon(category: DefaultExpenseSubcategory) = when (category) {
  DefaultExpenseSubcategory.Breakfast -> Icons.Rounded.BakeryDining
  DefaultExpenseSubcategory.Lunch -> Icons.Rounded.LunchDining
  DefaultExpenseSubcategory.Dinner -> Icons.Rounded.DinnerDining
  DefaultExpenseSubcategory.LateNightMeal -> Icons.Rounded.OutdoorGrill
  DefaultExpenseSubcategory.Snacks -> Icons.Rounded.Cookie
  DefaultExpenseSubcategory.Drinks -> Icons.Rounded.LocalDrink
  DefaultExpenseSubcategory.Staples -> Icons.Rounded.RiceBowl

  DefaultExpenseSubcategory.OnlineShopping -> Icons.Rounded.ShoppingCartCheckout
  DefaultExpenseSubcategory.Supermarket -> Icons.Rounded.Storefront
  DefaultExpenseSubcategory.Produce -> Icons.Rounded.Eco
  DefaultExpenseSubcategory.Clothing -> Icons.Rounded.Checkroom
  DefaultExpenseSubcategory.DailyGoods -> Icons.Rounded.Soap
  DefaultExpenseSubcategory.Beauty -> Icons.Rounded.FaceRetouchingNatural
  DefaultExpenseSubcategory.Electronics -> Icons.Rounded.Devices
  DefaultExpenseSubcategory.Accessories -> Icons.Rounded.Watch

  DefaultExpenseSubcategory.MoviesAndShows -> Icons.Rounded.Movie
  DefaultExpenseSubcategory.Games -> Icons.Rounded.VideogameAsset
  DefaultExpenseSubcategory.Karaoke -> Icons.Rounded.Mic
  DefaultExpenseSubcategory.Gatherings -> Icons.Rounded.Celebration
  DefaultExpenseSubcategory.BoardGames -> Icons.Rounded.Casino
  DefaultExpenseSubcategory.Vacations -> Icons.Rounded.BeachAccess
  DefaultExpenseSubcategory.Subscriptions -> Icons.Rounded.BookmarkAdd

  DefaultExpenseSubcategory.RentAndMortgage -> Icons.Rounded.HomeWork
  DefaultExpenseSubcategory.Furniture -> Icons.Rounded.Chair
  DefaultExpenseSubcategory.KitchenSupplies -> Icons.Rounded.SoupKitchen
  DefaultExpenseSubcategory.Utilities -> Icons.Rounded.Bolt
  DefaultExpenseSubcategory.InternetAndPhone -> Icons.Rounded.Router
  DefaultExpenseSubcategory.ParkingSpace -> Icons.Rounded.Garage
  DefaultExpenseSubcategory.PropertyRepairs -> Icons.Rounded.Handyman
  DefaultExpenseSubcategory.Cleaning -> Icons.Rounded.CleaningServices
  DefaultExpenseSubcategory.ParcelDelivery -> Icons.Rounded.LocalShipping

  DefaultExpenseSubcategory.PublicTransit -> Icons.Rounded.DirectionsTransit
  DefaultExpenseSubcategory.Taxi -> Icons.Rounded.LocalTaxi
  DefaultExpenseSubcategory.HighSpeedRail -> Icons.Rounded.Train
  DefaultExpenseSubcategory.Flights -> Icons.Rounded.Flight
  DefaultExpenseSubcategory.Fuel -> Icons.Rounded.LocalGasStation
  DefaultExpenseSubcategory.Charging -> Icons.Rounded.EvStation
  DefaultExpenseSubcategory.Parking -> Icons.Rounded.LocalParking
  DefaultExpenseSubcategory.HighwayTolls -> Icons.Rounded.Toll
  DefaultExpenseSubcategory.CarMaintenance -> Icons.Rounded.CarRepair

  DefaultExpenseSubcategory.PetFood -> Icons.Rounded.SetMeal
  DefaultExpenseSubcategory.PetSupplies -> Icons.Rounded.CrueltyFree
  DefaultExpenseSubcategory.PetHealthcare -> Icons.Rounded.Vaccines
  DefaultExpenseSubcategory.PetGrooming -> Icons.Rounded.Bathtub

  DefaultExpenseSubcategory.Courses -> Icons.AutoMirrored.Rounded.EventNote
  DefaultExpenseSubcategory.Training -> Icons.AutoMirrored.Rounded.MenuBook
  DefaultExpenseSubcategory.Fitness -> Icons.Rounded.FitnessCenter

  DefaultExpenseSubcategory.CashGifts -> Icons.Rounded.Payments
  DefaultExpenseSubcategory.Gifts -> Icons.Rounded.CardGiftcard
  DefaultExpenseSubcategory.TreatingGuests -> Icons.Rounded.TableRestaurant

  DefaultExpenseSubcategory.Hospital -> Icons.Rounded.LocalHospital
  DefaultExpenseSubcategory.Medicine -> Icons.Rounded.Medication
  DefaultExpenseSubcategory.Supplements -> Icons.Rounded.HealthAndSafety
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
  val icon = DefaultExpenseSubcategory.fromId(categoryId)?.let(::defaultSubcategoryIcon) ?: when (categoryId) {
    "Food" -> Icons.Rounded.Restaurant
    "Transport" -> Icons.Rounded.DirectionsSubway
    "Shopping" -> Icons.Rounded.ShoppingBag
    "Daily" -> Icons.Rounded.Inventory2
    "Entertainment" -> Icons.Rounded.SportsEsports
    HOUSING_EXPENSE_CATEGORY -> Icons.Rounded.Home
    HEALTH_EXPENSE_CATEGORY -> Icons.Rounded.MedicalServices
    EDUCATION_EXPENSE_CATEGORY -> Icons.Rounded.School
    GIFTS_EXPENSE_CATEGORY -> Icons.Rounded.Redeem
    PETS_EXPENSE_CATEGORY -> Icons.Rounded.Pets
    MEALS_EXPENSE_CATEGORY -> Icons.Rounded.LunchDining
    LONG_DISTANCE_EXPENSE_CATEGORY -> Icons.Rounded.FlightTakeoff
    RENT_EXPENSE_CATEGORY -> Icons.Rounded.Apartment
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
