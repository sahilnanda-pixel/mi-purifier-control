package com.sahil.mipurifier

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.sahil.mipurifier.ui.MainViewModel
import com.sahil.mipurifier.ui.theme.MiPurifierTheme

class MainActivity : ComponentActivity() {
  private val viewModelFactory by lazy {
    MainViewModel.Factory(
      repository = PurifierAppGraph.repository(applicationContext),
      cloudSessionManager = PurifierAppGraph.cloudSessionManager(applicationContext),
    )
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    enableEdgeToEdge()
    setContent {
      MiPurifierTheme {
        Surface(
          modifier = Modifier.fillMaxSize(),
          color = MaterialTheme.colorScheme.background,
        ) {
          MainNavigation(viewModelFactory = viewModelFactory)
        }
      }
    }
  }
}
