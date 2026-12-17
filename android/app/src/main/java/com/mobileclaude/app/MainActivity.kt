package com.mobileclaude.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import com.mobileclaude.app.ui.ClaudeLinkApp
import com.mobileclaude.app.ui.LocalTranslation
import com.mobileclaude.app.ui.TranslationModel
import com.mobileclaude.app.ui.TranslationSheet
import com.mobileclaude.app.ui.ClaudeLinkTheme
import com.mobileclaude.app.voice.YanjiVoiceService

class MainActivity : ComponentActivity() {
    private val viewModel by viewModels<AppViewModel>()
    private val translation by viewModels<TranslationModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { YanjiVoiceService.disable(this) }
        enableEdgeToEdge()
        setContent {
            ClaudeLinkTheme {
                CompositionLocalProvider(LocalTranslation provides translation) {
                    ClaudeLinkApp(viewModel)
                    TranslationSheet(translation)
                }
            }
        }
    }
}
