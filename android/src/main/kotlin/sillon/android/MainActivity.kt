package sillon.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import sillon.PlaylistsSources
import sillon.ui.App
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val sources = PlaylistsSources(File(filesDir, "sources.tsv")).toutes()
        setContent { App(sources) }
    }
}
