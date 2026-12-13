package hu.civilosszefogas.ugykezelo

import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.civilosszefogas.ugykezelo.domain.RecordFilter
import hu.civilosszefogas.ugykezelo.ui.*
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: CivilViewModel by viewModels()
    private var unlocked by mutableStateOf(false)
    private var authenticating = false
    private var stoppedAt = 0L
    private val credential = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        authenticating = false
        unlocked = it.resultCode == RESULT_OK
    }
    override fun attachBaseContext(newBase: Context) {
        val locale = Locale("hu", "HU")
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration).apply { setLocale(locale) }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Keep member data out of screenshots and the recents preview in the delivered build.
        if (!BuildConfig.DEBUG) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (intent.getBooleanExtra("deadlines", false)) { viewModel.filter = RecordFilter(sortByDeadline = true, closedOnly = false); viewModel.screen = Screen.RECORDS }
        setContent {
            val data by viewModel.snapshot.collectAsStateWithLifecycle()
            CivilTheme(viewModel.settingsDraft?.theme ?: data.settings.theme) { if (unlocked) CivilRoot(viewModel) else LockScreen(::unlock) }
        }
        unlock()
    }
    private fun unlock() {
        val manager = getSystemService(KeyguardManager::class.java)
        val enabled = getSharedPreferences("security", MODE_PRIVATE).getBoolean("lock", true)
        if (!enabled || !manager.isDeviceSecure) { unlocked = true; return }
        if (authenticating) return
        val intent = manager.createConfirmDeviceCredentialIntent(getString(R.string.app_name), "A nyilvántartás megnyitásához oldd fel a készülékzárat.")
        if (intent != null) { authenticating = true; credential.launch(intent) }
    }
    override fun onStop() { viewModel.localSync.stop(); super.onStop(); if (!authenticating) stoppedAt = android.os.SystemClock.elapsedRealtime() }
    override fun onStart() {
        super.onStart()
        if (stoppedAt != 0L && android.os.SystemClock.elapsedRealtime() - stoppedAt >= 60000) { unlocked = false; unlock() }
        stoppedAt = 0
    }
}
