package com.tuner.hybrid

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    private val detector = PitchDetector()
    private var granted by mutableStateOf(false)

    private val request =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            granted = ok
            if (ok) detector.start()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val pitch by detector.pitch.collectAsState()
            MaterialTheme(colorScheme = darkColorScheme()) { TunerScreen(pitch, granted, ::askForMic) }
        }
        if (savedInstanceState == null && !hasMic()) request.launch(Manifest.permission.RECORD_AUDIO)
    }

    override fun onResume() {
        super.onResume()
        granted = hasMic()
        if (granted) detector.start()
    }

    override fun onPause() {
        detector.stop()
        super.onPause()
    }

    override fun onDestroy() {
        detector.release()
        super.onDestroy()
    }

    private fun hasMic() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun askForMic() {
        // After a permanent "deny", only the system settings page can grant it
        if (shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            request.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null)
                )
            )
        }
    }
}
