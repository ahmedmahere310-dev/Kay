package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.HomeScreen
import com.example.ui.TouchKeyViewModel
import com.example.ui.theme.TouchKeyTheme

class MainActivity : ComponentActivity() {

    private val viewModel: TouchKeyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TouchKeyTheme {
                HomeScreen(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshCapabilities()
        val srv = com.example.service.TouchKeyServerService.instance
        if (srv != null && srv.isServerRunning.value) {
            srv.inputDispatcher.pointerManager.showOverlay()
        }
    }
}
