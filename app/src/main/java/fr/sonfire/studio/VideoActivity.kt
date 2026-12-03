package fr.sonfire.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels

class VideoActivity: ComponentActivity() {
    private val model by viewModels<VideoModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {StudioTheme {VideoScreen(model) {model.flush {finish()}}}}
    }
}
