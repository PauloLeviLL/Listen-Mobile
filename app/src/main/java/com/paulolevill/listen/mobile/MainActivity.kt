
package com.paulolevill.listen.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.lifecycleScope
import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.SecureTokenStore
import com.paulolevill.listen.mobile.data.playlist.PlaylistMigrationComposition
import com.paulolevill.listen.mobile.data.settings.SettingsRepository
import com.paulolevill.listen.mobile.playback.YouTubePlaybackBridge
import com.paulolevill.listen.mobile.ui.components.AmbientBackground
import com.paulolevill.listen.mobile.ui.player.PlayerScreen
import com.paulolevill.listen.mobile.ui.theme.ListenTheme
import kotlinx.coroutines.launch

private val StatusBarBackground = Color(0xFF141416)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Sessão de autenticação: inicialização única por criação de
        // activity, antes da composição — nunca durante recomposições.
        // initialize() não faz I/O; a restauração local é serializada no
        // executor dedicado fora da main thread.
        AuthSession.initialize(SecureTokenStore.create(applicationContext))
        YouTubePlaybackBridge.initialize(applicationContext)
        // Mantém uma única composição de migração por processo. A construção
        // apenas conecta dependências; não inicia nem agenda uma migração.
        PlaylistMigrationComposition.get(applicationContext)
        lifecycleScope.launch {
            AuthSession.restoreAwaiting()
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.dark(
                android.graphics.Color.TRANSPARENT
            )
        )

        if (android.os.Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
        }

        setContent {
            val settingsRepository = remember {
                SettingsRepository(applicationContext)
            }
            var userSettings by remember {
                mutableStateOf(settingsRepository.getSettings())
            }

            ListenTheme {
                Box(
                    modifier = Modifier.fillMaxSize()
                ) {
                    AmbientBackground(
                        modifier = Modifier.fillMaxSize(),
                        reduceMotion = userSettings.reduceMotion
                    )

                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = Color.Transparent,
                        contentWindowInsets = WindowInsets(0, 0, 0, 0)
                    ) { innerPadding ->
                        PlayerScreen(
                            lifecycleOwner = this@MainActivity,
                            defaultVolume = userSettings.defaultVolume,
                            reduceMotion = userSettings.reduceMotion,
                            onDefaultVolumeChange = { volume ->
                                userSettings = settingsRepository.setDefaultVolume(volume)
                            },
                            onReduceMotionChange = { enabled ->
                                userSettings = settingsRepository.setReduceMotion(enabled)
                            },
                            modifier = Modifier
                                .padding(innerPadding)
                                .windowInsetsPadding(
                                    WindowInsets.statusBars
                                )
                        )
                    }

                    // Preenche somente a região da barra de status.
                    // Não altera a medição nem a posição do conteúdo.
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .windowInsetsTopHeight(
                                WindowInsets.statusBars
                            )
                            .background(StatusBarBackground)
                    )
                }
            }
        }
    }
}
