package com.lazarus.training

import android.os.Bundle
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lazarus.training.ui.LazarusApp
import com.lazarus.training.ui.LazarusTheme

class MainActivity : ComponentActivity() {
    private var openBackupRequest by mutableIntStateOf(0)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent.getBooleanExtra("openBackup", false)) openBackupRequest++
        setContent { LazarusTheme { LazarusApp(viewModel(), openBackupRequest) } }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("openBackup", false)) openBackupRequest++
    }
}
