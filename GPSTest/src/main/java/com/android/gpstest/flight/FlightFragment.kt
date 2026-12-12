/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.gpstest.flight

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import com.android.gpstest.Application.Companion.app
import com.android.gpstest.Application.Companion.prefs
import com.android.gpstest.R
import com.android.gpstest.library.util.PreferenceUtil.runInBackground
import com.android.gpstest.ui.theme.AppTheme

/** The "Volo" page: flight readout, interference panel and CSV logging. */
class FlightFragment : Fragment() {

    private fun readKeepScreenOn(): Boolean =
        prefs.getBoolean(getString(R.string.pref_key_keep_screen_on), true)

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            // The value colours (green → red) must stay as drawn: no system "force dark" inversion
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) isForceDarkAllowed = false
            setContent {
                // FlightScreen uses a dedicated dark cockpit palette regardless of global GPSTest theme
                AppTheme(darkTheme = true) {
                    val state by FlightMonitor.state.collectAsState()
                    var screenOn by remember { mutableStateOf(readKeepScreenOn()) }
                    var bgEnabled by remember { mutableStateOf(runInBackground(app, prefs)) }
                    val ctx = requireContext()
                    val canShare = remember(state.logPath, state.logging, state.logRows > 0) {
                        FlightMonitor.latestLogFile(ctx) != null
                    }
                    FlightScreen(
                        state = state,
                        keepScreenOn = screenOn,
                        runInBackgroundEnabled = bgEnabled,
                        canShareCsv = canShare,
                        onToggleLogging = { FlightMonitor.setLogging(requireContext(), !state.logging) },
                        onResetReference = { FlightMonitor.resetReference() },
                        onToggleAutoLog = { FlightMonitor.setAutoLog(requireContext(), !state.autoLog) },
                        onToggleRunInBackground = {
                            val next = !bgEnabled
                            bgEnabled = next
                            prefs.edit().putBoolean(getString(R.string.pref_key_gnss_background), next).apply()
                        },
                        onToggleScreenOn = {
                            val next = !screenOn
                            screenOn = next
                            prefs.edit().putBoolean(getString(R.string.pref_key_keep_screen_on), next).apply()
                            applyScreenOn(next)
                        },
                        onShareCsv = { shareLatestCsv() },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyScreenOn(readKeepScreenOn())
    }

    private fun applyScreenOn(enabled: Boolean) {
        val act = activity ?: return
        act.findViewById<View>(R.id.toolbar)?.keepScreenOn = enabled
        if (enabled) {
            act.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            act.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun shareLatestCsv() {
        val ctx = context ?: return
        if (FlightMonitor.isLogging()) FlightMonitor.flushLog()
        val file = FlightMonitor.latestLogFile(ctx)
        if (file == null) {
            Toast.makeText(ctx, "Nessun CSV di volo da condividere", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.provider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Condividi ${file.name}"))
        } catch (e: Exception) {
            Toast.makeText(ctx, "Impossibile condividere: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val TAG = "FlightFragment"
    }
}
