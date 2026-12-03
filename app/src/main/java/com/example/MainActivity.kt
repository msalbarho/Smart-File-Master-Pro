package com.example

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.ui.FileManagerApp
import com.example.util.AppLanguage

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.localizedContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FileManagerApp(onLanguageChange = { language ->
                if (language != AppLanguage.current(this)) {
                    AppLanguage.select(this, language)
                    com.example.media.AudioPlaybackController.getInstance(this).refreshLocalization()
                    recreate()
                }
            })
        }
    }
}
