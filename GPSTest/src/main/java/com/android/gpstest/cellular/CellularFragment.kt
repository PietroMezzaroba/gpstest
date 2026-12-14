package com.android.gpstest.cellular

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import com.android.gpstest.ui.theme.AppTheme

class CellularFragment : Fragment() {

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val ctx = context ?: return@registerForActivityResult
        if (CellMonitor.hasRequiredPermissions(ctx)) {
            CellMonitor.start(ctx)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) isForceDarkAllowed = false
            setContent {
                AppTheme(darkTheme = true) {
                    val state by CellMonitor.state.collectAsState()
                    CellularScreen(
                        state = state,
                        onRequestPermissions = {
                            permLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                    Manifest.permission.READ_PHONE_STATE,
                                )
                            )
                        },
                        onToggleLog = { CellMonitor.toggleLogging(requireContext()) },
                        onShareCsv = {
                            if (!CellMonitor.shareLatestCsv(requireContext())) {
                                Toast.makeText(requireContext(), "Nessun CSV cellulare salvato", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onClearTrail = { CellMonitor.clearTrail() },
                        onResetSecurity = { CellMonitor.resetSecurityStats() },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isHidden) {
            CellMonitor.start(requireContext())
        }
    }

    override fun onPause() {
        super.onPause()
        CellMonitor.stopIfNotLogging()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        val ctx = context ?: return
        if (hidden) {
            CellMonitor.stopIfNotLogging()
        } else {
            CellMonitor.start(ctx)
        }
    }

    companion object {
        const val TAG = "CellularFragment"
    }
}
