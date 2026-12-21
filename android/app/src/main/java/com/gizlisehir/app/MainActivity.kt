package com.gizlisehir.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.gizlisehir.app.ui.AppRoot
import com.gizlisehir.app.ui.theme.GizliSehirTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as GizliSehirApp).container
        setContent {
            GizliSehirTheme {
                AppRoot(container)
            }
        }
    }
}
