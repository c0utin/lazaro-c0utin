package com.lazarus.training.cloud

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.lazarus.training.LazarusApplication
import com.lazarus.training.MainActivity
import com.lazarus.training.ui.LazarusTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class AuthCallbackActivity : ComponentActivity() {
    private var exchange: Job? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LazarusTheme {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                    Text("Finishing cloud sign-in…")
                }
            }
        }
        handle(intent)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }
    private fun handle(intent: Intent) {
        if (exchange?.isActive == true) return
        exchange = lifecycleScope.launch {
            try { (application as LazarusApplication).cloud.finishSignIn(intent.dataString.orEmpty()) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { /* CloudManager exposes a safe error; never log callback codes. */ }
            startActivity(Intent(this@AuthCallbackActivity, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("openBackup", true))
            finish()
        }
    }
}
