package com.quiniloto.oraculo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import com.quiniloto.oraculo.ui.QuiniLotoViewModel
import com.quiniloto.oraculo.ui.screens.QuiniLotoRootScreen

class MainActivity : ComponentActivity() {
    private lateinit var vm: QuiniLotoViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#0B080D"))
        )
        vm = ViewModelProvider(this)[QuiniLotoViewModel::class.java]
        setContent {
            QuiniLotoRootScreen(vm)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::vm.isInitialized) {
            vm.refreshIfStale()
        }
    }
}
