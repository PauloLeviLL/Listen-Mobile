
package com.paulolevill.listen.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.paulolevill.listen.mobile.ui.components.AmbientBackground
import com.paulolevill.listen.mobile.ui.player.PlayerScreen
import com.paulolevill.listen.mobile.ui.theme.ListenTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            ListenTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    AmbientBackground(
                        modifier = Modifier.fillMaxSize()
                    )

                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = Color.Transparent
                    ) { innerPadding ->
                        PlayerScreen(
                            lifecycleOwner = this@MainActivity,
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
            }
        }
    }
}
