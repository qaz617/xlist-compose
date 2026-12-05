package io.xlist

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import io.xlist.player.PlaybackSession
import io.xlist.ui.XlistApp
import io.xlist.ui.theme.XlistTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var playbackSession: PlaybackSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            XlistTheme {
                XlistApp(session = playbackSession)
            }
        }
    }
}
