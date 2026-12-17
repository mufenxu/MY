package cn.pxyb.mycontrol.ui.navigation

import androidx.compose.ui.unit.Dp
import cn.pxyb.mycontrol.ui.components.layout.AppFormContentMaxWidth
import cn.pxyb.mycontrol.ui.components.layout.AppReadingContentMaxWidth
import cn.pxyb.mycontrol.ui.components.layout.AppTabletContentMaxWidth
import cn.pxyb.mycontrol.ui.components.layout.AppWorkspaceContentMaxWidth
import cn.pxyb.mycontrol.ui.feature.auth.AppEntryUiState

internal object AppRoute {
    const val Overview = "overview"
    const val Tools = "tools"
    const val HeatPump = "heat-pump"
    const val HeatPumpSettings = "heat-pump-settings"
    const val Authenticator = "authenticator"
    const val Profile = "profile"
    const val Operations = "operations"
    const val Account = "account"
    const val GoogleAccounts = "google-accounts"
    const val Unicom = "unicom"
    const val GitHubProjects = "github-projects"
    const val AndroidReleases = "android-releases"
    const val RegistryImages = "registry-images"
    const val EnvReference = "env-reference"
    const val Projects = "projects"
    const val NotificationSettings = "notification-settings"
    const val LoginSessions = "login-sessions"
    const val Search = "search"
    const val Assistant = "assistant"
    const val Agenda = "agenda"
    const val Study = "study"
    const val Energy = "energy-insights"
    const val Grades = "grade-records"
    const val Screenshot = "screenshot-todo"
    const val Today = "today"
    const val Timetable = "timetable"
    const val Campus = "campus"
    const val Todos = "todos"
    const val FreeClassrooms = "free-classrooms"
    const val Reservation = "reservation"
    const val LibrarySeatReservation = "library-seat-reservation"
    const val CampusWaterValve = "campus-water-valve"
    const val Chaoxing = "chaoxing"
    const val Notifications = "notifications"
    const val DailyNews = "daily-news"
    const val Scenes = "scenes"
    const val MediaDownload = "media-download"
    const val PickupIdentity = "pickup-identity"
    const val ExpenseLedger = "expense-ledger"
    const val ExpenseCalendar = "expense-calendar"
    const val ExpenseMonthDetails = "expense-month-details"
    const val ExpenseTools = "expense-tools"
    const val ExpenseAccounts = "expense-accounts"
    const val ExpenseAccountDetails = "expense-account-details"
    const val ExpenseReview = "expense-review"
}

internal fun contentMaxWidthForRoute(route: String): Dp = when (route) {
    AppRoute.HeatPump -> AppWorkspaceContentMaxWidth
    AppRoute.HeatPumpSettings -> AppFormContentMaxWidth
    AppRoute.DailyNews, AppRoute.EnvReference, AppRoute.PickupIdentity, AppRoute.ExpenseLedger,
    AppRoute.ExpenseCalendar, AppRoute.ExpenseMonthDetails, AppRoute.ExpenseTools,
    AppRoute.ExpenseAccounts, AppRoute.ExpenseAccountDetails, AppRoute.ExpenseReview -> AppReadingContentMaxWidth
    AppRoute.NotificationSettings, AppRoute.LoginSessions, AppRoute.CampusWaterValve, AppRoute.Unicom -> AppFormContentMaxWidth
    AppRoute.Agenda, AppRoute.Study, AppRoute.Energy, AppRoute.Grades, AppRoute.Screenshot -> AppWorkspaceContentMaxWidth
    AppRoute.Overview, AppRoute.Operations, AppRoute.Tools, AppRoute.Today,
    AppRoute.Timetable, AppRoute.Campus, AppRoute.Todos, AppRoute.FreeClassrooms,
    AppRoute.Reservation, AppRoute.LibrarySeatReservation, AppRoute.Notifications, AppRoute.Chaoxing,
    AppRoute.GoogleAccounts, AppRoute.GitHubProjects, AppRoute.Projects,
    AppRoute.RegistryImages, AppRoute.AndroidReleases, AppRoute.Search, AppRoute.Scenes -> AppWorkspaceContentMaxWidth
    AppRoute.MediaDownload -> AppWorkspaceContentMaxWidth
    else -> AppTabletContentMaxWidth
}

internal fun MainTab.route(): String = when (this) {
    MainTab.Overview -> AppRoute.Overview
    MainTab.Notifications -> AppRoute.Notifications
    MainTab.Operations -> AppRoute.Operations
    MainTab.Tools -> AppRoute.Tools
    MainTab.Profile -> AppRoute.Profile
}

internal fun WorkspaceDestination.route(): String = when (this) {
    WorkspaceDestination.Today -> AppRoute.Today
    WorkspaceDestination.Timetable -> AppRoute.Timetable
    WorkspaceDestination.Campus -> AppRoute.Campus
    WorkspaceDestination.Todos -> AppRoute.Todos
    WorkspaceDestination.Notifications -> AppRoute.Notifications
    WorkspaceDestination.Scenes -> AppRoute.Scenes
    WorkspaceDestination.Projects -> AppRoute.Projects
}

internal fun AppEntryUiState.requestedRoute(): String = when {
    pendingLibrarySeatMyReservations -> AppRoute.LibrarySeatReservation
    pendingChaoxingOpen -> AppRoute.Chaoxing
    workspaceDestination != null -> workspaceDestination.route()
    globalSearchOpen -> AppRoute.Search
    googleAccountDeskOpen -> AppRoute.GoogleAccounts
    githubProjectsOpen -> AppRoute.GitHubProjects
    accountManagementOpen -> AppRoute.Account
    assistantOpen -> AppRoute.Assistant
    else -> selectedTab.route()
}

internal fun primaryTabForRoute(route: String?): MainTab? = when (route) {
    AppRoute.Overview, AppRoute.Search, AppRoute.Assistant,
    AppRoute.Agenda, AppRoute.Study, AppRoute.Energy, AppRoute.Grades, AppRoute.Screenshot,
    AppRoute.Today, AppRoute.Timetable, AppRoute.Campus, AppRoute.Todos,
    AppRoute.FreeClassrooms, AppRoute.Reservation, AppRoute.LibrarySeatReservation,
    AppRoute.CampusWaterValve, AppRoute.DailyNews, AppRoute.Notifications, AppRoute.Chaoxing, AppRoute.PickupIdentity -> MainTab.Overview
    AppRoute.MediaDownload, AppRoute.ExpenseLedger, AppRoute.ExpenseCalendar, AppRoute.ExpenseMonthDetails, AppRoute.ExpenseTools,
    AppRoute.ExpenseAccounts, AppRoute.ExpenseAccountDetails, AppRoute.ExpenseReview -> MainTab.Overview
    AppRoute.Operations, AppRoute.Projects, AppRoute.GitHubProjects,
    AppRoute.AndroidReleases, AppRoute.RegistryImages, AppRoute.EnvReference -> MainTab.Operations
    AppRoute.Tools, AppRoute.Scenes, AppRoute.HeatPump, AppRoute.HeatPumpSettings -> MainTab.Tools
    AppRoute.Profile, AppRoute.Account, AppRoute.GoogleAccounts, AppRoute.Unicom,
    AppRoute.Authenticator, AppRoute.LoginSessions, AppRoute.NotificationSettings -> MainTab.Profile
    else -> null
}

internal fun parentTabForSubScreen(route: String?, previousRoute: String?): MainTab? = when (route) {
    AppRoute.GoogleAccounts -> primaryTabForRoute(previousRoute) ?: MainTab.Profile
    AppRoute.Account, AppRoute.Authenticator, AppRoute.LoginSessions,
    AppRoute.NotificationSettings, AppRoute.Unicom -> MainTab.Profile
    AppRoute.Projects, AppRoute.GitHubProjects, AppRoute.AndroidReleases,
    AppRoute.RegistryImages, AppRoute.EnvReference -> MainTab.Operations
    AppRoute.Scenes, AppRoute.HeatPump, AppRoute.HeatPumpSettings -> MainTab.Tools
    AppRoute.Assistant, AppRoute.Notifications, AppRoute.Search,
    AppRoute.Agenda, AppRoute.Study, AppRoute.Energy, AppRoute.Grades, AppRoute.Screenshot,
    AppRoute.Today, AppRoute.Timetable, AppRoute.Campus, AppRoute.Todos,
    AppRoute.FreeClassrooms, AppRoute.Reservation, AppRoute.LibrarySeatReservation,
    AppRoute.CampusWaterValve, AppRoute.DailyNews, AppRoute.Chaoxing, AppRoute.PickupIdentity -> MainTab.Overview
    AppRoute.MediaDownload, AppRoute.ExpenseLedger, AppRoute.ExpenseCalendar, AppRoute.ExpenseMonthDetails, AppRoute.ExpenseTools,
    AppRoute.ExpenseAccounts, AppRoute.ExpenseAccountDetails, AppRoute.ExpenseReview -> MainTab.Overview
    else -> null
}

internal fun parentRouteForSubScreen(route: String?, previousRoute: String?): String? = when (route) {
    AppRoute.HeatPumpSettings -> AppRoute.HeatPump
    AppRoute.ExpenseCalendar, AppRoute.ExpenseAccounts -> AppRoute.ExpenseLedger
    AppRoute.ExpenseMonthDetails -> if (previousRoute == AppRoute.ExpenseCalendar) AppRoute.ExpenseCalendar else AppRoute.ExpenseLedger
    AppRoute.ExpenseAccountDetails -> if (previousRoute == AppRoute.ExpenseReview) AppRoute.ExpenseReview else AppRoute.ExpenseAccounts
    AppRoute.ExpenseReview -> when (previousRoute) {
        AppRoute.ExpenseAccountDetails, AppRoute.ExpenseMonthDetails -> previousRoute
        else -> AppRoute.ExpenseLedger
    }
    AppRoute.ExpenseTools -> when (previousRoute) {
        AppRoute.ExpenseCalendar, AppRoute.ExpenseMonthDetails, AppRoute.ExpenseReview -> previousRoute
        else -> AppRoute.ExpenseLedger
    }
    AppRoute.Timetable -> when (previousRoute) {
        AppRoute.Today, AppRoute.Agenda -> previousRoute
        else -> AppRoute.Campus
    }
    AppRoute.Energy, AppRoute.Grades, AppRoute.Chaoxing -> AppRoute.Campus
    AppRoute.FreeClassrooms, AppRoute.Reservation, AppRoute.LibrarySeatReservation, AppRoute.CampusWaterValve ->
        if (previousRoute == AppRoute.Campus) AppRoute.Campus else AppRoute.Overview
    AppRoute.Study, AppRoute.Screenshot -> AppRoute.Today
    AppRoute.GitHubProjects, AppRoute.AndroidReleases, AppRoute.RegistryImages ->
        if (previousRoute == AppRoute.Projects) AppRoute.Projects else AppRoute.Operations
    AppRoute.LoginSessions -> AppRoute.Account
    AppRoute.NotificationSettings -> if (previousRoute == AppRoute.Notifications) AppRoute.Notifications else AppRoute.Profile
    else -> parentTabForSubScreen(route, previousRoute)?.route()
}
