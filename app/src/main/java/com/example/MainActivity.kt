package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.example.ui.AppNavigation
import com.example.ui.MainViewModel
import com.example.ui.ThemeColors

class MainActivity : ComponentActivity() {
  private val viewModel: MainViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val isDarkModeState by viewModel.isDarkMode.collectAsState()
      val themeColorIndex by viewModel.themeColorIndex.collectAsState()

      val isDark = isDarkModeState ?: isSystemInDarkTheme()
      val primaryColor = ThemeColors[themeColorIndex]

      val colorScheme = if (isDark) {
          darkColorScheme(primary = primaryColor)
      } else {
          lightColorScheme(primary = primaryColor)
      }

      MaterialTheme(
          colorScheme = colorScheme
      ) {
          Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
              AppNavigation(viewModel)
          }
      }
    }
  }
}
