package io.github.linuxkernel44.optiq.update

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.linuxkernel44.optiq.ui.OptiqTheme

/** The update screen, the same in both apps. */
class UpdateActivity : ComponentActivity() {

    private val updater by lazy { Updater.of(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transparent = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = transparent, navigationBarStyle = transparent)
        // Opening this screen asks for news, unless it was just fetched.
        if (savedInstanceState == null && System.currentTimeMillis() - updater.state.value.checkedAt !in 0 until FRESH_MS) updater.check()
        setContent { OptiqTheme { UpdateScreen(updater, onBack = ::finish) } }
    }

    override fun onResume() {
        super.onResume()
        updater.screenVisible = true
        updater.resume()
    }

    override fun onPause() {
        updater.screenVisible = false
        super.onPause()
    }

    companion object {
        private const val FRESH_MS = 60_000L

        fun open(context: Context) = context.startActivity(Intent(context, UpdateActivity::class.java))
    }
}
