package com.example.i18n

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.example.settings.AppLanguage
import java.util.Locale

/**
 * Wraps the host Activity Context while delegating Resources/Assets to a locale-specific
 * configuration context. Because baseContext remains the Activity, FragmentActivity lookups
 * (BiometricPrompt, CredentialManager, FLAG_SECURE) continue to work seamlessly while
 * stringResource() updates immediately without restarting the app.
 */
class LocalizedActivityContextWrapper(
    base: Context,
    private val localizedContext: Context,
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedContext.resources
    override fun getAssets(): AssetManager = localizedContext.assets
}

fun AppLanguage.toLocale(): Locale = when (this) {
    AppLanguage.INDONESIAN -> Locale("id", "ID")
    AppLanguage.ENGLISH -> Locale.ENGLISH
}

@Composable
fun ProvideAppLocale(
    language: AppLanguage,
    content: @Composable () -> Unit,
) {
    val baseContext = LocalContext.current
    val baseConfig = LocalConfiguration.current

    val (localizedConfig, localizedWrapper) = remember(baseContext, baseConfig, language) {
        val locale = language.toLocale()
        Locale.setDefault(locale)
        val newConfig = Configuration(baseConfig).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        val configContext = baseContext.createConfigurationContext(newConfig)
        newConfig to LocalizedActivityContextWrapper(baseContext, configContext)
    }

    CompositionLocalProvider(
        LocalConfiguration provides localizedConfig,
        LocalContext provides localizedWrapper,
        content = content,
    )
}

sealed interface UiText {
    data class Resource(
        @StringRes val resId: Int,
        val args: List<Any> = emptyList(),
    ) : UiText

    data class Dynamic(val value: String) : UiText

    fun asString(context: Context): String = when (this) {
        is Resource -> {
            if (args.isEmpty()) {
                context.getString(resId)
            } else {
                context.getString(resId, *args.toTypedArray())
            }
        }
        is Dynamic -> value
    }

    @Composable
    fun asComposableString(): String = asString(LocalContext.current)
}
