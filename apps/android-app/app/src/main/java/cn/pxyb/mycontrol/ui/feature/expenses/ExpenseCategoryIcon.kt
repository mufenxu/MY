package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.BakeryDining
import androidx.compose.material.icons.outlined.Bathtub
import androidx.compose.material.icons.outlined.BeachAccess
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.CarRepair
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.Chair
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.CrueltyFree
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.DinnerDining
import androidx.compose.material.icons.outlined.DirectionsSubway
import androidx.compose.material.icons.outlined.DirectionsTransit
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.EvStation
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.FlightTakeoff
import androidx.compose.material.icons.outlined.Garage
import androidx.compose.material.icons.outlined.Handyman
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LocalDrink
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.LocalParking
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.LocalTaxi
import androidx.compose.material.icons.outlined.LunchDining
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.OutdoorGrill
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.Redeem
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.RiceBowl
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.SetMeal
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.ShoppingCartCheckout
import androidx.compose.material.icons.outlined.Soap
import androidx.compose.material.icons.outlined.SoupKitchen
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.TableRestaurant
import androidx.compose.material.icons.outlined.Toll
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material.icons.outlined.Vaccines
import androidx.compose.material.icons.outlined.VideogameAsset
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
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
import cn.pxyb.mycontrol.ui.theme.AccentColors
import cn.pxyb.mycontrol.ui.theme.ColorTokens

/** 月度分类环用不同的颜色区分各分类的支出占比。 */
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
  DefaultExpenseSubcategory.Breakfast -> Icons.Outlined.BakeryDining
  DefaultExpenseSubcategory.Lunch -> Icons.Outlined.LunchDining
  DefaultExpenseSubcategory.Dinner -> Icons.Outlined.DinnerDining
  DefaultExpenseSubcategory.LateNightMeal -> Icons.Outlined.OutdoorGrill
  DefaultExpenseSubcategory.Snacks -> Icons.Outlined.Cookie
  DefaultExpenseSubcategory.Drinks -> Icons.Outlined.LocalDrink
  DefaultExpenseSubcategory.Staples -> Icons.Outlined.RiceBowl

  DefaultExpenseSubcategory.OnlineShopping -> Icons.Outlined.ShoppingCartCheckout
  DefaultExpenseSubcategory.Supermarket -> Icons.Outlined.Storefront
  DefaultExpenseSubcategory.Produce -> Icons.Outlined.Eco
  DefaultExpenseSubcategory.Clothing -> Icons.Outlined.Checkroom
  DefaultExpenseSubcategory.DailyGoods -> Icons.Outlined.Soap
  DefaultExpenseSubcategory.Beauty -> Icons.Outlined.FaceRetouchingNatural
  DefaultExpenseSubcategory.Electronics -> Icons.Outlined.Devices
  DefaultExpenseSubcategory.Accessories -> Icons.Outlined.Watch

  DefaultExpenseSubcategory.MoviesAndShows -> Icons.Outlined.Movie
  DefaultExpenseSubcategory.Games -> Icons.Outlined.VideogameAsset
  DefaultExpenseSubcategory.Karaoke -> Icons.Outlined.Mic
  DefaultExpenseSubcategory.Gatherings -> Icons.Outlined.Celebration
  DefaultExpenseSubcategory.BoardGames -> Icons.Outlined.Casino
  DefaultExpenseSubcategory.Vacations -> Icons.Outlined.BeachAccess
  DefaultExpenseSubcategory.Subscriptions -> Icons.Outlined.BookmarkAdd

  DefaultExpenseSubcategory.RentAndMortgage -> Icons.Outlined.HomeWork
  DefaultExpenseSubcategory.Furniture -> Icons.Outlined.Chair
  DefaultExpenseSubcategory.KitchenSupplies -> Icons.Outlined.SoupKitchen
  DefaultExpenseSubcategory.Utilities -> Icons.Outlined.Bolt
  DefaultExpenseSubcategory.InternetAndPhone -> Icons.Outlined.Router
  DefaultExpenseSubcategory.ParkingSpace -> Icons.Outlined.Garage
  DefaultExpenseSubcategory.PropertyRepairs -> Icons.Outlined.Handyman
  DefaultExpenseSubcategory.Cleaning -> Icons.Outlined.CleaningServices
  DefaultExpenseSubcategory.ParcelDelivery -> Icons.Outlined.LocalShipping

  DefaultExpenseSubcategory.PublicTransit -> Icons.Outlined.DirectionsTransit
  DefaultExpenseSubcategory.Taxi -> Icons.Outlined.LocalTaxi
  DefaultExpenseSubcategory.HighSpeedRail -> Icons.Outlined.Train
  DefaultExpenseSubcategory.Flights -> Icons.Outlined.Flight
  DefaultExpenseSubcategory.Fuel -> Icons.Outlined.LocalGasStation
  DefaultExpenseSubcategory.Charging -> Icons.Outlined.EvStation
  DefaultExpenseSubcategory.Parking -> Icons.Outlined.LocalParking
  DefaultExpenseSubcategory.HighwayTolls -> Icons.Outlined.Toll
  DefaultExpenseSubcategory.CarMaintenance -> Icons.Outlined.CarRepair

  DefaultExpenseSubcategory.PetFood -> Icons.Outlined.SetMeal
  DefaultExpenseSubcategory.PetSupplies -> Icons.Outlined.CrueltyFree
  DefaultExpenseSubcategory.PetHealthcare -> Icons.Outlined.Vaccines
  DefaultExpenseSubcategory.PetGrooming -> Icons.Outlined.Bathtub

  DefaultExpenseSubcategory.Courses -> Icons.AutoMirrored.Outlined.EventNote
  DefaultExpenseSubcategory.Training -> Icons.AutoMirrored.Outlined.MenuBook
  DefaultExpenseSubcategory.Fitness -> Icons.Outlined.FitnessCenter

  DefaultExpenseSubcategory.CashGifts -> Icons.Outlined.Payments
  DefaultExpenseSubcategory.Gifts -> Icons.Outlined.CardGiftcard
  DefaultExpenseSubcategory.TreatingGuests -> Icons.Outlined.TableRestaurant

  DefaultExpenseSubcategory.Hospital -> Icons.Outlined.LocalHospital
  DefaultExpenseSubcategory.Medicine -> Icons.Outlined.Medication
  DefaultExpenseSubcategory.Supplements -> Icons.Outlined.HealthAndSafety
}

@Composable
internal fun ExpenseCategoryIcon(
  categoryId: String,
  label: String,
  parentId: String? = null,
  circular: Boolean = false,
  selected: Boolean = false,
) {
  val colors = MaterialTheme.colorScheme
  val shape = if (circular) CircleShape else MaterialTheme.shapes.small
  val tint = if (selected) colors.primary else colors.onSurfaceVariant
  val background = if (selected) colors.primaryContainer else colors.surfaceVariant
  val compact = circular && parentId != null
  val initial = label.trim().firstOrNull()?.takeIf { parentId == null && it.isLetterOrDigit() }
  val icon = DefaultExpenseSubcategory.fromId(categoryId)?.let(::defaultSubcategoryIcon) ?: when (categoryId) {
    "Food" -> Icons.Outlined.Restaurant
    "Transport" -> Icons.Outlined.DirectionsSubway
    "Shopping" -> Icons.Outlined.ShoppingBag
    "Daily" -> Icons.Outlined.Inventory2
    "Entertainment" -> Icons.Outlined.SportsEsports
    HOUSING_EXPENSE_CATEGORY -> Icons.Outlined.Home
    HEALTH_EXPENSE_CATEGORY -> Icons.Outlined.MedicalServices
    EDUCATION_EXPENSE_CATEGORY -> Icons.Outlined.School
    GIFTS_EXPENSE_CATEGORY -> Icons.Outlined.Redeem
    PETS_EXPENSE_CATEGORY -> Icons.Outlined.Pets
    MEALS_EXPENSE_CATEGORY -> Icons.Outlined.LunchDining
    LONG_DISTANCE_EXPENSE_CATEGORY -> Icons.Outlined.FlightTakeoff
    RENT_EXPENSE_CATEGORY -> Icons.Outlined.Apartment
    OTHER_EXPENSE_CATEGORY -> Icons.Outlined.Category
    else -> null
  }
  Box(
    modifier = Modifier
      .size(if (compact) 32.dp else 36.dp)
      .background(background, shape),
    contentAlignment = Alignment.Center,
  ) {
    if (icon == null && initial != null) {
      Text(
        text = initial.uppercase(),
        modifier = Modifier.clearAndSetSemantics {},
        color = tint,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
      )
    } else {
      Icon(
        imageVector = icon ?: Icons.Outlined.LocalOffer,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(if (compact) 18.dp else 20.dp),
      )
    }
  }
}
