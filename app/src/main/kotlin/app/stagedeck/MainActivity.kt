package app.stagedeck

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.stagedeck.ui.StageDeckApp

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        setContent { StageDeckApp(vm) }
    }

    override fun onStart() {
        super.onStart()
        bindToWifi()
        vm.setForeground(true)
    }

    override fun onStop() {
        vm.setForeground(false)
        unbindWifi()
        super.onStop()
    }

    /**
     * Mixer networks usually have no internet; Android may then prefer mobile data or drop the
     * Wi-Fi. Pinning the process to Wi-Fi keeps the console reachable.
     */
    private fun bindToWifi() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { cm.bindProcessToNetwork(network) }
        }
        runCatching {
            cm.requestNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb)
            wifiCallback = cb
        }
    }

    private fun unbindWifi() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        wifiCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        wifiCallback = null
        cm.bindProcessToNetwork(null)
    }
}
