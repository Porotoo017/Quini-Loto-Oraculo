package com.quiniloto.oraculo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quiniloto.oraculo.ui.QuiniLotoViewModel
import com.quiniloto.oraculo.ui.screens.QuiniLotoRootScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#071014"))
        )
        setContent {
            val vm: QuiniLotoViewModel = viewModel()
            QuiniLotoRootScreen(vm)
        }
    }
}
