package com.maxobdpro.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.maxobdpro.app.ui.MaxOBDProApp
import com.maxobdpro.app.ui.MaxOBDProTheme
import com.maxobdpro.app.ui.ScannerViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: ScannerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("crash_log", Context.MODE_PRIVATE)
        val previousCrash = prefs.getString("last_crash", null)
        if (previousCrash != null) {
            prefs.edit().remove("last_crash").apply()
        }

        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val trace = throwable.stackTraceToString().take(1500)
            prefs.edit().putString("last_crash", "${throwable.javaClass.simpleName}: ${throwable.message}\n\n$trace").commit()
            defaultHandler?.uncaughtException(thread, throwable)
        }

        setContent {
            MaxOBDProTheme {
                var crashDialog by remember { mutableStateOf(previousCrash) }
                if (crashDialog != null) {
                    AlertDialog(
                        onDismissRequest = { crashDialog = null },
                        title = { Text("Detalle del último error") },
                        text = { Text(crashDialog ?: "") },
                        confirmButton = {
                            TextButton(onClick = { crashDialog = null }) {
                                Text("Cerrar")
                            }
                        }
                    )
                }
                MaxOBDProApp(viewModel = viewModel)
            }
        }
    }
}
