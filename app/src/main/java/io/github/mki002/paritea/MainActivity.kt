package io.github.mki002.paritea

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import io.github.mki002.paritea.ui.AppUi

class MainActivity : ComponentActivity() {
    private val model: MainModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = when (model.state.theme) { "black" -> true; "white" -> false; else -> isSystemInDarkTheme() }
            val plain = model.state.adding || model.state.signingIn || model.state.sheet != null
            LaunchedEffect(dark, plain) {
                val clear = android.graphics.Color.TRANSPARENT
                val top = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                // The bottom bar is red, so the system buttons on it are white.
                enableEdgeToEdge(top, if (plain) top else SystemBarStyle.dark(clear))
            }
            AppUi(model.state)
        }
    }

    override fun onStart() { super.onStart(); model.state.show(true) }
    override fun onStop() { model.state.show(false); super.onStop() }
}
