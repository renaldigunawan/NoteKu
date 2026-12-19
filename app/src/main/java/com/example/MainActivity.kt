package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.auth.authStateFlow
import com.example.i18n.ProvideAppLocale
import com.example.settings.AppSettings
import com.example.settings.AppSettingsRepository
import com.example.settings.AppThemeMode
import com.example.ui.auth.AuthScreen
import com.example.ui.notes.NotesWorkspaceScreen
import com.example.ui.theme.KertasTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settingsRepository = AppSettingsRepository(applicationContext)
        setContent {
            val appSettings by settingsRepository.settingsFlow.collectAsStateWithLifecycle(
                initialValue = AppSettings()
            )
            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (appSettings.themeMode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> systemDark
            }

            SideEffect {
                val barStyle = if (useDarkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
            }

            ProvideAppLocale(language = appSettings.language) {
                KertasTheme(darkTheme = useDarkTheme) {
                    KertasApp(
                        appSettings = appSettings,
                        settingsRepository = settingsRepository,
                    )
                }
            }
        }
    }
}

@Composable
private fun KertasApp(
    appSettings: AppSettings,
    settingsRepository: AppSettingsRepository,
    auth: FirebaseAuth = Firebase.auth,
) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser
    val stableRepo = remember(settingsRepository) { settingsRepository }
    if (user == null) {
        AuthScreen(
            onAuthSuccess = {
                // AuthStateListener updates currentUser reactively
            },
        )
    } else {
        key(user.uid) {
            NotesWorkspaceScreen(
                user = user,
                appSettings = appSettings,
                settingsRepository = stableRepo,
            )
        }
    }
}
