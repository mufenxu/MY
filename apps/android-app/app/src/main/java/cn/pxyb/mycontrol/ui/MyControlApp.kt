package cn.pxyb.mycontrol.ui

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cn.pxyb.mycontrol.BuildConfig
import cn.pxyb.mycontrol.data.AppThemePreference
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackHost
import cn.pxyb.mycontrol.ui.components.feedback.LocalAppFeedback
import cn.pxyb.mycontrol.ui.components.layout.LocalAppNavigationHandlesBack
import cn.pxyb.mycontrol.ui.components.layout.ProvideAdaptiveWindowContext
import cn.pxyb.mycontrol.ui.feature.auth.LockScreen
import cn.pxyb.mycontrol.ui.feature.auth.LoginScreen
import cn.pxyb.mycontrol.ui.feature.updates.shouldShowStartupUpdatePrompt
import cn.pxyb.mycontrol.ui.navigation.AuthenticatedShell
import cn.pxyb.mycontrol.ui.startup.FullScreenLoading
import cn.pxyb.mycontrol.ui.startup.ModernAnimatedSplashScreen
import cn.pxyb.mycontrol.ui.startup.StartupAppUpdateDialog
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import cn.pxyb.mycontrol.update.AppUpdatePhase

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MyControlApp(
    viewModel: AppViewModel,
    onBiometricUnlock: () -> Unit,
    onPasskeyRequest: suspend (String) -> String,
    onPasskeyRegistrationRequest: suspend (String) -> String,
    onBiometricConfirmation: suspend () -> Boolean,
    onSessionProtection: suspend () -> Boolean,
    onSensitiveActionConfirmation: suspend () -> Boolean,
    notificationsEnabled: Boolean,
    onRequestNotifications: () -> Unit,
    onWriteNfcScene: (String, String) -> Unit,
    themePreference: AppThemePreference,
    onThemePreferenceChange: (AppThemePreference) -> Unit,
    showInitialSetup: Boolean,
    onInitialSetupComplete: () -> Unit,
) {
    var splashVisible by rememberSaveable { mutableStateOf(true) }
    var splashExiting by remember { mutableStateOf(false) }
    var prewarmContent by remember { mutableStateOf(false) }
    var startupUpdateDialogVisible by rememberSaveable { mutableStateOf(false) }
    val state by viewModel.entryState.collectAsStateWithLifecycle()
    val appUpdate by viewModel.appUpdateState.collectAsStateWithLifecycle()
    // 首帧后挂载主内容，让数据加载与开屏入场重叠。
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        prewarmContent = true
    }
    ReportDrawnWhen { !state.booting && !splashVisible }

    // 主内容在开屏退场时的沉浸式景深聚焦渐入 (0.95f -> 1.0f, 0.75f -> 1.0f)
    val mainContentAlpha by animateFloatAsState(
        targetValue = if (splashExiting || !splashVisible) 1f else 0.75f,
        animationSpec = tween(durationMillis = MotionTokens.DurationShort, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
        label = "mainContentAlpha",
    )

    val mainContentScale by animateFloatAsState(
        targetValue = if (splashExiting || !splashVisible) 1f else 0.95f,
        animationSpec = tween(durationMillis = MotionTokens.DurationShort, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
        label = "mainContentScale",
    )

    val destination = when {
        state.booting -> "loading"
        state.locked -> "locked"
        state.user == null -> "login"
        else -> "app"
    }

    LaunchedEffect(destination, splashVisible) {
        if ((destination == "app" || destination == "login") && !splashVisible) {
            viewModel.checkAppUpdatesIfDue()
        }
    }

    LaunchedEffect(
        destination,
        appUpdate.phase,
        appUpdate.info?.versionCode,
        appUpdate.promptedVersionCode,
        appUpdate.aboutDialogVisible,
        splashVisible,
    ) {
        val info = appUpdate.info
        // 「关于 MY Control」弹窗（手动检查）可见时由它单独呈现结果，根级启动提示必须让位。
        if (!splashVisible && !appUpdate.aboutDialogVisible && shouldShowStartupUpdatePrompt(
                phase = appUpdate.phase,
                destination = destination,
                info = info,
                installedVersionCode = BuildConfig.VERSION_CODE,
                hasPromptedInSession = info != null && appUpdate.promptedVersionCode == info.versionCode,
                dismissedPrompt = viewModel.dismissedAppUpdatePrompt(),
                nowMs = System.currentTimeMillis(),
            )
        ) {
            viewModel.markAppUpdatePromptShown(info!!.versionCode)
            startupUpdateDialogVisible = true
        }
    }

    ProvideAdaptiveWindowContext {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics { testTagsAsResourceId = true }
                .background(MaterialTheme.colorScheme.background)
        ) {
        // 主内容在开屏期间挂载，退场时恢复正常比例与透明度。
        if (prewarmContent || !splashVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = mainContentAlpha
                        scaleX = mainContentScale
                        scaleY = mainContentScale
                    }
            ) {
                when (destination) {
                    "loading" -> FullScreenLoading()
                    "locked" -> LockScreen(onBiometricUnlock, viewModel::discardLockedSession, state.error)
                    "login" -> LoginScreen(
                        state = state,
                        onThemePreferenceChange = onThemePreferenceChange,
                        onLogin = { username, password, factor, recovery ->
                            viewModel.login(username, password, factor, recovery, onSessionProtection)
                        },
                        onPasskeyLogin = { username ->
                            viewModel.loginWithPasskey(username, onPasskeyRequest, onSessionProtection)
                        },
                        onStartDeviceLogin = {
                            viewModel.startDeviceQrLogin(onSessionProtection)
                        },
                        onCancelDeviceLogin = viewModel::cancelDeviceQrLogin,
                        onRetryLoginCapabilities = viewModel::refreshLoginCapabilities,
                        onBackFromSecondFactor = viewModel::resetSecondFactor,
                        onBotChallengeComplete = viewModel::completeBotChallenge,
                        onRecoverAccount = viewModel::recoverAccount,
                        onRecoveryCodesSaved = viewModel::acknowledgeLoginRecoveryCodes,
                    )
                    else -> CompositionLocalProvider(
                        LocalAppNavigationHandlesBack provides true,
                        LocalAppFeedback provides remember(viewModel) { AppFeedbackHost(viewModel::showFeedback) },
                    ) {
                        AuthenticatedShell(
                        state,
                        viewModel,
                        onPasskeyRequest,
                        onPasskeyRegistrationRequest,
                        onBiometricConfirmation,
                        onSessionProtection,
                        onSensitiveActionConfirmation,
                        notificationsEnabled,
                        onRequestNotifications,
                        onWriteNfcScene,
                        themePreference,
                        onThemePreferenceChange,
                        showInitialSetup,
                        onInitialSetupComplete,
                        )
                    }
                }
            }
        }

        // 数据就绪后移除开屏层。
        if (splashVisible) {
            ModernAnimatedSplashScreen(
                modifier = Modifier.testTag("startup-splash"),
                isDataReady = !state.booting,
                isExiting = splashExiting,
                onSplashFinished = { splashExiting = true },
                onSplashExitFinished = { splashVisible = false },
            )
        }

        val requiredUpdate = appUpdate.info?.isRequiredFor(BuildConfig.VERSION_CODE) == true
        val canShowUpdateDialog = (destination == "app" || destination == "login") && !splashVisible
        // 强制更新由根级弹窗唯一接管：若「关于」弹窗还开着，先收掉，避免两层弹窗叠加。
        LaunchedEffect(requiredUpdate, appUpdate.aboutDialogVisible) {
            if (requiredUpdate && appUpdate.aboutDialogVisible) viewModel.closeAppUpdateAboutDialog()
        }
        if ((startupUpdateDialogVisible || requiredUpdate) && canShowUpdateDialog && appUpdate.info != null &&
            (requiredUpdate || !appUpdate.aboutDialogVisible)
        ) {
            StartupAppUpdateDialog(
                state = appUpdate,
                onDownloadAndInstall = viewModel::downloadAndInstallAppUpdate,
                onInstallDownloaded = viewModel::installDownloadedAppUpdate,
                onRetry = viewModel::checkAppUpdatesSilently,
                onDismiss = {
                    if (!requiredUpdate) {
                        if (appUpdate.phase !in setOf(AppUpdatePhase.Downloading, AppUpdatePhase.Installing)) {
                            appUpdate.info?.versionCode?.let(viewModel::dismissStartupUpdatePrompt)
                        }
                        startupUpdateDialogVisible = false
                    }
                },
                required = requiredUpdate,
            )
        }
    }
}
}
