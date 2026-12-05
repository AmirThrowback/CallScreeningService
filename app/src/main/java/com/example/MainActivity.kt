package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.ui.BusyShieldScreen
import com.example.ui.BusyShieldViewModel
import com.example.ui.theme.BusyShieldTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before rendering UI or creating ViewModels.
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            BusyShieldTheme {
                val viewModel: BusyShieldViewModel = viewModel()
                BusyShieldScreen(viewModel = viewModel)
            }
        }
    }
}
