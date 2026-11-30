package com.tms.ahforever

import android.Manifest
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.tms.ahforever.app.AHForeverApp
import com.tms.ahforever.app.DebugFlags
import com.tms.ahforever.app.LocalAppModel
import com.tms.ahforever.app.LocalMembership
import com.tms.ahforever.app.LocalNavigator
import com.tms.ahforever.app.Navigator
import com.tms.ahforever.app.RootView
import com.tms.ahforever.design.Theme
import kotlinx.coroutines.CompletableDeferred

class MainActivity : ComponentActivity() {
    private var permissionAnswer: CompletableDeferred<Boolean>? = null
    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionAnswer?.complete(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the status and navigation bar icons are always light.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        val app = application as AHForeverApp
        val flags = debugFlags()
        val model = app.model(flags)
        val membership = app.membership(flags)
        app.notifier.askSystem = {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) true
            else CompletableDeferred<Boolean>().also {
                permissionAnswer = it
                askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }.await()
        }
        setContent {
            val navigator = remember { Navigator() }
            MaterialTheme(colorScheme = darkColorScheme(primary = Theme.gold, surface = Theme.ink, background = Theme.ink, onSurface = Theme.text)) {
                CompositionLocalProvider(LocalAppModel provides model, LocalMembership provides membership, LocalNavigator provides navigator) {
                    RootView()
                }
            }
        }
    }

    override fun onDestroy() {
        (application as AHForeverApp).notifier.askSystem = null
        super.onDestroy()
    }

    /**
     * Switches for checking the app, read from the launch command in debug builds only, e.g.
     * `adb shell am start -n com.tms.ahforever/.MainActivity --ez fakeAI true`.
     */
    private fun debugFlags(): DebugFlags {
        if (!BuildConfig.DEBUG) return DebugFlags()
        return DebugFlags(
            slowData = intent.getBooleanExtra("slowData", false),
            sampleDeals = intent.getBooleanExtra("sampleDeals", false),
            fakeAI = intent.getBooleanExtra("fakeAI", false),
            fakeStore = intent.getBooleanExtra("fakeStore", false),
            dataBaseURL = intent.getStringExtra("dataBaseURL"),
        )
    }
}
