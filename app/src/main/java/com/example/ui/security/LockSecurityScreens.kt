package com.example.ui.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.security.BiometricAuthHelper
import com.example.security.BiometricAvailability
import com.example.security.LockSecurityState
import com.example.security.NoteLockRepository
import com.example.ui.LockDialogFlow

private tailrec fun Context?.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

/**
 * Applies FLAG_SECURE while viewing a locked note or entering a PIN so screenshots and
 * recent-apps thumbnails never expose sensitive note content or credentials.
 */
@Composable
fun SecureWindowEffect(enabled: Boolean) {
    val context = LocalContext.current
    DisposableEffect(context, enabled) {
        val window = context.findHostActivity()?.window
        if (enabled) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (enabled) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
}

@Composable
fun LockFlowOverlay(
    flow: LockDialogFlow,
    securityState: LockSecurityState,
    onDismiss: () -> Unit,
    onSubmitNewPin: (pin: String, enableBiometric: Boolean) -> Unit,
    onSubmitPinAuth: (pin: String) -> Unit,
    onBiometricSuccess: () -> Unit,
    onBiometricError: (String) -> Unit,
    onSubmitChangePin: (currentPin: String, newPin: String) -> Unit,
) {
    SecureWindowEffect(enabled = true)
    BackHandler(enabled = true) {
        onDismiss()
    }

    when (flow) {
        is LockDialogFlow.SetupPin -> PinSetupScreen(
            flow = flow,
            biometricAvailable = securityState.biometricAvailability == BiometricAvailability.AVAILABLE,
            onDismiss = onDismiss,
            onComplete = onSubmitNewPin,
        )

        is LockDialogFlow.Authenticate -> LockAuthenticationScreen(
            flow = flow,
            canUseBiometric = securityState.canUseBiometricUnlock && !flow.requirePinOnly,
            onDismiss = onDismiss,
            onSubmitPin = onSubmitPinAuth,
            onBiometricSuccess = onBiometricSuccess,
            onBiometricError = onBiometricError,
        )

        is LockDialogFlow.ChangePin -> ChangePinScreen(
            flow = flow,
            onDismiss = onDismiss,
            onComplete = onSubmitChangePin,
        )
    }
}

@Composable
private fun LockAuthenticationScreen(
    flow: LockDialogFlow.Authenticate,
    canUseBiometric: Boolean,
    onDismiss: () -> Unit,
    onSubmitPin: (String) -> Unit,
    onBiometricSuccess: () -> Unit,
    onBiometricError: (String) -> Unit,
) {
    val context = LocalContext.current
    var pinInput by remember(flow.action) { mutableStateOf("") }
    var triggeredInitialBiometric by remember(flow.action) { mutableStateOf(false) }

    val resolvedTitle = flow.title.asComposableString()
    val resolvedSubtitle = flow.subtitle.asComposableString()
    val resolvedError = flow.errorMessage?.asComposableString()

    val biometricTitle = stringResource(R.string.lock_biometric_prompt_title)
    val biometricSubtitle = resolvedSubtitle.ifBlank { stringResource(R.string.lock_biometric_prompt_subtitle) }
    val negativeText = stringResource(R.string.lock_use_pin)

    fun launchBiometric() {
        BiometricAuthHelper.authenticate(
            context = context,
            title = biometricTitle,
            subtitle = biometricSubtitle,
            negativeButtonText = negativeText,
            onSuccess = onBiometricSuccess,
            onUsePin = { /* Stay on PIN pad */ },
            onError = onBiometricError,
        )
    }

    LaunchedEffect(canUseBiometric, flow.action) {
        if (canUseBiometric && !triggeredInitialBiometric) {
            triggeredInitialBiometric = true
            launchBiometric()
        }
    }

    // Clear input when an error is returned so user can re-enter cleanly
    LaunchedEffect(flow.errorMessage) {
        if (flow.errorMessage != null) {
            pinInput = ""
        }
    }

    PinPadScaffold(
        title = resolvedTitle,
        subtitle = resolvedSubtitle,
        pinLength = pinInput.length,
        isBusy = flow.isBusy,
        errorMessage = resolvedError,
        primaryActionLabel = stringResource(R.string.lock_unlock_action),
        primaryActionEnabled = pinInput.length >= NoteLockRepository.MIN_PIN_LENGTH && !flow.isBusy,
        showBiometricButton = canUseBiometric,
        onBiometricClick = { launchBiometric() },
        onDigitClick = { digit ->
            if (!flow.isBusy && pinInput.length < NoteLockRepository.MAX_PIN_LENGTH) {
                pinInput += digit
            }
        },
        onBackspace = {
            if (!flow.isBusy && pinInput.isNotEmpty()) {
                pinInput = pinInput.dropLast(1)
            }
        },
        onPrimaryAction = {
            if (pinInput.length >= NoteLockRepository.MIN_PIN_LENGTH) {
                onSubmitPin(pinInput)
            }
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun PinSetupScreen(
    flow: LockDialogFlow.SetupPin,
    biometricAvailable: Boolean,
    onDismiss: () -> Unit,
    onComplete: (pin: String, enableBiometric: Boolean) -> Unit,
) {
    var step by remember { mutableIntStateOf(0) } // 0 = create, 1 = confirm
    var firstPin by remember { mutableStateOf("") }
    var currentInput by remember { mutableStateOf("") }
    var enableBiometric by remember { mutableStateOf(biometricAvailable) }
    var localError by remember { mutableStateOf<String?>(null) }

    val mismatchError = stringResource(R.string.lock_pin_mismatch)
    val effectiveError = localError ?: flow.errorMessage?.asComposableString()

    PinPadScaffold(
        title = stringResource(
            if (step == 0) R.string.lock_pin_create_title else R.string.lock_pin_confirm_title
        ),
        subtitle = stringResource(
            if (step == 0) R.string.lock_pin_create_subtitle else R.string.lock_pin_confirm_subtitle
        ),
        pinLength = currentInput.length,
        isBusy = flow.isBusy,
        errorMessage = effectiveError,
        primaryActionLabel = stringResource(
            if (step == 0) R.string.lock_continue else R.string.lock_confirm
        ),
        primaryActionEnabled = currentInput.length >= NoteLockRepository.MIN_PIN_LENGTH && !flow.isBusy,
        showBiometricButton = false,
        onBiometricClick = {},
        extraContent = {
            if (step == 1 && biometricAvailable) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { enableBiometric = !enableBiometric }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fingerprint,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.lock_enable_biometric_setup),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = enableBiometric,
                            onCheckedChange = { enableBiometric = it },
                            modifier = Modifier.testTag("setup_biometric_switch"),
                        )
                    }
                }
            }
        },
        onDigitClick = { digit ->
            if (!flow.isBusy && currentInput.length < NoteLockRepository.MAX_PIN_LENGTH) {
                localError = null
                currentInput += digit
            }
        },
        onBackspace = {
            if (!flow.isBusy && currentInput.isNotEmpty()) {
                currentInput = currentInput.dropLast(1)
            }
        },
        onPrimaryAction = {
            if (step == 0) {
                firstPin = currentInput
                currentInput = ""
                localError = null
                step = 1
            } else {
                if (currentInput != firstPin) {
                    localError = mismatchError
                    currentInput = ""
                    step = 0
                    firstPin = ""
                } else {
                    onComplete(currentInput, enableBiometric)
                }
            }
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun ChangePinScreen(
    flow: LockDialogFlow.ChangePin,
    onDismiss: () -> Unit,
    onComplete: (currentPin: String, newPin: String) -> Unit,
) {
    var step by remember { mutableIntStateOf(0) } // 0 = old pin, 1 = new pin, 2 = confirm new
    var oldPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var currentInput by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    val mismatchError = stringResource(R.string.lock_pin_mismatch)
    val effectiveError = localError ?: flow.errorMessage?.asComposableString()

    // Reset back to step 0 if server/verifier rejects current PIN
    LaunchedEffect(flow.errorMessage) {
        if (flow.errorMessage != null) {
            step = 0
            oldPin = ""
            newPin = ""
            currentInput = ""
        }
    }

    val (titleRes, subtitleRes) = when (step) {
        0 -> R.string.lock_pin_change_current_title to R.string.lock_pin_change_current_subtitle
        1 -> R.string.lock_pin_change_new_title to R.string.lock_pin_change_new_subtitle
        else -> R.string.lock_pin_confirm_title to R.string.lock_pin_confirm_subtitle
    }

    PinPadScaffold(
        title = stringResource(titleRes),
        subtitle = stringResource(subtitleRes),
        pinLength = currentInput.length,
        isBusy = flow.isBusy,
        errorMessage = effectiveError,
        primaryActionLabel = stringResource(
            if (step < 2) R.string.lock_continue else R.string.lock_confirm
        ),
        primaryActionEnabled = currentInput.length >= NoteLockRepository.MIN_PIN_LENGTH && !flow.isBusy,
        showBiometricButton = false,
        onBiometricClick = {},
        onDigitClick = { digit ->
            if (!flow.isBusy && currentInput.length < NoteLockRepository.MAX_PIN_LENGTH) {
                localError = null
                currentInput += digit
            }
        },
        onBackspace = {
            if (!flow.isBusy && currentInput.isNotEmpty()) {
                currentInput = currentInput.dropLast(1)
            }
        },
        onPrimaryAction = {
            when (step) {
                0 -> {
                    oldPin = currentInput
                    currentInput = ""
                    localError = null
                    step = 1
                }
                1 -> {
                    newPin = currentInput
                    currentInput = ""
                    localError = null
                    step = 2
                }
                else -> {
                    if (currentInput != newPin) {
                        localError = mismatchError
                        currentInput = ""
                        newPin = ""
                        step = 1
                    } else {
                        onComplete(oldPin, newPin)
                    }
                }
            }
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun PinPadScaffold(
    title: String,
    subtitle: String,
    pinLength: Int,
    isBusy: Boolean,
    errorMessage: String?,
    primaryActionLabel: String,
    primaryActionEnabled: Boolean,
    showBiometricButton: Boolean,
    onBiometricClick: () -> Unit,
    onDigitClick: (String) -> Unit,
    onBackspace: () -> Unit,
    onPrimaryAction: () -> Unit,
    onDismiss: () -> Unit,
    extraContent: @Composable () -> Unit = {},
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .testTag("lock_auth_overlay"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .testTag("lock_overlay_close_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.lock_close_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 380.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(22.dp))

                // 6-slot PIN indicator (accepts 4 to 6 digits)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.testTag("pin_dots_row"),
                ) {
                    repeat(NoteLockRepository.MAX_PIN_LENGTH) { index ->
                        val filled = index < pinLength
                        val isOptionalSlot = index >= NoteLockRepository.MIN_PIN_LENGTH
                        val dotColor = when {
                            filled -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.surface
                        }
                        val borderColor = when {
                            filled -> MaterialTheme.colorScheme.primary
                            isOptionalSlot -> MaterialTheme.colorScheme.outlineVariant
                            else -> MaterialTheme.colorScheme.outline
                        }
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                                .border(1.5.dp, borderColor, CircleShape),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(R.string.lock_pin_enter_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                AnimatedVisibility(visible = errorMessage != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                extraContent()

                Spacer(modifier = Modifier.height(22.dp))

                // Minimalist numeric keypad
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    rows.forEach { row ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            row.forEach { digit ->
                                KeypadDigitButton(
                                    digit = digit,
                                    enabled = !isBusy,
                                    onClick = { onDigitClick(digit) },
                                )
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showBiometricButton) {
                            Surface(
                                onClick = onBiometricClick,
                                enabled = !isBusy,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier
                                    .size(64.dp)
                                    .testTag("lock_biometric_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Fingerprint,
                                        contentDescription = stringResource(R.string.lock_use_biometric),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(28.dp),
                                    )
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.size(64.dp))
                        }

                        KeypadDigitButton(
                            digit = "0",
                            enabled = !isBusy,
                            onClick = { onDigitClick("0") },
                        )

                        Surface(
                            onClick = onBackspace,
                            enabled = !isBusy && pinLength > 0,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .size(64.dp)
                                .testTag("lock_backspace_button"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.Backspace,
                                    contentDescription = stringResource(R.string.lock_keypad_backspace_cd),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                Button(
                    onClick = onPrimaryAction,
                    enabled = primaryActionEnabled,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("lock_submit_pin_button"),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(
                            text = primaryActionLabel,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                if (showBiometricButton) {
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(
                        onClick = onBiometricClick,
                        enabled = !isBusy,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fingerprint,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.lock_use_biometric))
                    }
                }
            }
        }
    }
}

@Composable
private fun KeypadDigitButton(
    digit: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .size(64.dp)
            .testTag("pin_key_$digit"),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = digit,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
