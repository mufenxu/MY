package cn.pxyb.mycontrol.ui.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.AppThemePreference
import cn.pxyb.mycontrol.ui.LoginBotChallengeDialog
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.input.verificationCodeDigits
import cn.pxyb.mycontrol.ui.components.layout.AppListDetailMinWidth
import cn.pxyb.mycontrol.ui.components.layout.LocalAdaptiveWindow
import cn.pxyb.mycontrol.ui.components.layout.WindowHeightSizeClass
import cn.pxyb.mycontrol.ui.components.layout.useTwoPaneLayout
import cn.pxyb.mycontrol.ui.feature.account.AccountRecoveryDialog
import cn.pxyb.mycontrol.ui.feature.account.LoginTotpEnrollment
import cn.pxyb.mycontrol.ui.feature.account.RecoveryCodesDialog
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme

internal enum class SecondFactorMode { Totp, RecoveryCode }

@Composable
internal fun LoginScreen(
    state: AppEntryUiState,
    onLogin: (String, String, String, Boolean) -> Unit,
    onPasskeyLogin: (String) -> Unit,
    onStartDeviceLogin: (String) -> Unit,
    onCancelDeviceLogin: () -> Unit,
    onRetryLoginCapabilities: () -> Unit,
    onBackFromSecondFactor: () -> Unit,
    onBotChallengeComplete: (String) -> Unit,
    onRecoverAccount: (String, String) -> Unit,
    onRecoveryCodesSaved: () -> Unit,
    onThemePreferenceChange: (AppThemePreference) -> Unit = {},
) {
    var username by remember(state.suggestedUsername) { mutableStateOf(state.suggestedUsername) }
    var password by remember { mutableStateOf("") }
    var factor by remember { mutableStateOf("") }
    var factorMode by remember { mutableStateOf(SecondFactorMode.Totp) }
    var showBotChallenge by remember { mutableStateOf(false) }
    var showRecovery by remember { mutableStateOf(false) }
    LaunchedEffect(state.secondFactorRequired) {
        if (state.secondFactorRequired) {
            password = ""
            factor = ""
            factorMode = SecondFactorMode.Totp
        }
    }
    val focusManager = LocalFocusManager.current
    val passwordFocusRequester = remember { FocusRequester() }
    val canSubmitCredentials = !state.loginBusy &&
        username.isNotBlank() &&
        password.isNotBlank() &&
        (!state.botChallengeRequired || state.botChallengeReady)
    val canSubmitSecondFactor = !state.loginBusy && (
        factorMode == SecondFactorMode.RecoveryCode && factor.isNotBlank() ||
            factorMode == SecondFactorMode.Totp && factor.length == 6
        )
    val submit = {
        val allowed = if (state.secondFactorRequired) canSubmitSecondFactor else canSubmitCredentials
        if (allowed) {
            focusManager.clearFocus()
            onLogin(username, password, factor, factorMode == SecondFactorMode.RecoveryCode)
        }
    }

    if (showBotChallenge) LoginBotChallengeDialog(
        onDismiss = { showBotChallenge = false },
        onVerified = { token -> showBotChallenge = false; onBotChallengeComplete(token) },
    )
    if (showRecovery) AccountRecoveryDialog(state, onDismiss = { showRecovery = false }, onRecover = onRecoverAccount)
    if (state.loginRecoveryCodes.isNotEmpty()) RecoveryCodesDialog(state.loginRecoveryCodes, onRecoveryCodesSaved, requireAcknowledgement = true)

    val dark = isAppInDarkTheme()
    LoginLayout(
        onToggleTheme = { onThemePreferenceChange(if (dark) AppThemePreference.Light else AppThemePreference.Dark) },
    ) {
        Text(
            text = if (state.secondFactorRequired) "两步验证" else "欢迎回来",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(20.dp))
        if (!state.message.isNullOrBlank()) {
            AppFeedbackBanner(state.message, type = AppFeedbackType.Info, modifier = Modifier.padding(bottom = 12.dp))
        }
        if (!state.error.isNullOrBlank()) {
            AppFeedbackBanner(state.error, error = true, modifier = Modifier.padding(bottom = 12.dp))
        }

        if (!state.secondFactorRequired) {
            AppTextField(
                value = username,
                onValueChange = { username = it },
                placeholder = "账号",
                leadingIcon = Icons.Outlined.Person,
                shape = MaterialTheme.shapes.medium,
                enabled = !state.loginBusy,
                inputModifier = Modifier.semantics {
                    contentType = ContentType.Username
                    contentDescription = "账号"
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { passwordFocusRequester.requestFocus() }),
                testTag = "login-username",
            )

            Spacer(Modifier.height(12.dp))

            AppTextField(
                value = password,
                onValueChange = { password = it },
                placeholder = "密码",
                leadingIcon = Icons.Outlined.Lock,
                shape = MaterialTheme.shapes.medium,
                isPassword = true,
                enabled = !state.loginBusy,
                inputModifier = Modifier.focusRequester(passwordFocusRequester).semantics {
                    contentType = ContentType.Password
                    contentDescription = "密码"
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                testTag = "login-password",
            )

            Spacer(Modifier.height(20.dp))

            PrimaryLoginButton(
                text = "登录",
                icon = null,
                onClick = submit,
                enabled = canSubmitCredentials,
                loading = state.loginBusy,
            )

            if (state.botChallengeRequired) {
                Spacer(Modifier.height(12.dp))
                AppSecondaryButton(
                    text = if (state.botChallengeReady) "人机验证已完成，可继续登录" else "完成人机验证",
                    onClick = { showBotChallenge = true },
                    enabled = !state.loginBusy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(24.dp))
            LoginAlternativeMethods(
                state = state,
                onPasskeyLogin = {
                    focusManager.clearFocus()
                    onPasskeyLogin(username)
                },
                onRecoverAccount = { showRecovery = true },
                onStartDeviceLogin = onStartDeviceLogin,
                onCancelDeviceLogin = onCancelDeviceLogin,
                onRetryLoginCapabilities = onRetryLoginCapabilities,
            )
        } else {
            state.loginEnrollment?.let { LoginTotpEnrollment(it) }
            if (state.recoveryCodeAllowed && state.loginEnrollment == null) {
                SecondFactorSelector(
                    selected = factorMode,
                    onSelect = {
                        factorMode = it
                        factor = ""
                    },
                )
                Spacer(Modifier.height(12.dp))
            }
            AppTextField(
                value = factor,
                onValueChange = {
                    factor = if (factorMode == SecondFactorMode.Totp) {
                        it.verificationCodeDigits()
                    } else {
                        it.take(64)
                    }
                },
                label = if (factorMode == SecondFactorMode.Totp) "动态验证码 (2FA)" else "恢复码",
                placeholder = if (factorMode == SecondFactorMode.Totp) "请输入6位动态验证码" else "请输入一组恢复码",
                leadingIcon = Icons.Outlined.Security,
                shape = MaterialTheme.shapes.medium,
                enabled = !state.loginBusy,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (factorMode == SecondFactorMode.Totp) KeyboardType.NumberPassword else KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                testTag = "login-factor",
            )

            Spacer(Modifier.height(20.dp))

            PrimaryLoginButton(
                text = "验证并登录",
                onClick = submit,
                enabled = canSubmitSecondFactor,
                loading = state.loginBusy,
            )

            Spacer(Modifier.height(12.dp))
            AppSecondaryButton(
                text = "返回账号登录",
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                onClick = {
                    focusManager.clearFocus()
                    factor = ""
                    factorMode = SecondFactorMode.Totp
                    onBackFromSecondFactor()
                },
                enabled = !state.loginBusy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun LoginLayout(onToggleTheme: () -> Unit, content: @Composable () -> Unit) {
    val window = LocalAdaptiveWindow.current
    // 以完整窗口判断分栏，输入法只压缩表单可用高度，避免竖屏弹键盘时切换布局。
    val minWidth = if (window.heightSizeClass == WindowHeightSizeClass.Compact) 600.dp else AppListDetailMinWidth
    val split = useTwoPaneLayout(minWidth) && window.windowWidth >= window.windowHeight
    val surface = MaterialTheme.colorScheme.surface
    BoxWithConstraints(
        Modifier.fillMaxSize().background(surface).then(if (split) Modifier else Modifier.imePadding()),
    ) {
        val short = maxHeight < 480.dp
        val top = when {
            split || short -> 0.dp
            window.isTabletOrExpanded -> minOf(maxHeight * 0.40f, maxWidth * 0.72f)
            else -> minOf(maxHeight * 0.31f, maxWidth * 0.74f)
        }
        if (split || !short) {
            LoginBackdrop(
                onToggleTheme = onToggleTheme,
                modifier = if (split) {
                    Modifier.fillMaxWidth(0.5f).fillMaxHeight()
                } else {
                    Modifier.fillMaxWidth().height(top + 32.dp)
                },
            )
        }
        val sheetShape = MaterialTheme.shapes.extraLarge.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp))
        val insets = if (top > 0.dp) {
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
        } else {
            WindowInsets.safeDrawing
        }
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(if (split) 0.5f else 1f)
                .fillMaxHeight()
                .padding(top = top)
                .then(if (top > 0.dp) Modifier.clip(sheetShape) else Modifier)
                .background(surface)
                .windowInsetsPadding(insets)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (short) 16.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (window.isTabletOrExpanded && !short) Spacer(Modifier.weight(1f))
            Column(Modifier.widthIn(max = 440.dp).fillMaxWidth()) { content() }
            Spacer(Modifier.height(16.dp))
            Spacer(Modifier.weight(1f))
            LoginFooter()
        }
    }
}
