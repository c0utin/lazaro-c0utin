package com.lazarus.training.cloud

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lazarus.training.LazarusApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

sealed interface CloudEvent {
    data class OpenBrowser(val url: String) : CloudEvent
    data class Restore(val value: CloudRestore) : CloudEvent
}

class CloudViewModel(application: Application) : AndroidViewModel(application) {
    private val cloud = (application as LazarusApplication).cloud
    val state = cloud.state
    private val _backups = MutableStateFlow<List<CloudSnapshot>?>(null)
    val backups = _backups.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private val channel = Channel<CloudEvent>(Channel.BUFFERED)
    val events = channel.receiveAsFlow()
    private var operation: kotlinx.coroutines.Job? = null
    private fun run(block: suspend () -> Unit) {
        if (operation?.isActive == true) return
        operation = viewModelScope.launch {
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { _error.value = error.message ?: "Cloud request failed. Local workouts are unchanged." }
        }
    }
    fun signIn() = run { channel.send(CloudEvent.OpenBrowser(cloud.beginSignIn())) }
    fun signOut() = run {
        _backups.value = null
        cloud.signOut()?.let { channel.send(CloudEvent.OpenBrowser(it)) }
    }
    fun enable() = run { cloud.enable() }
    fun disable() = run { cloud.disable() }
    fun backupNow() { cloud.scheduleBackup(manual = true) }
    fun list() = run { _backups.value = cloud.list() }
    fun select(snapshot: CloudSnapshot) = run { channel.send(CloudEvent.Restore(cloud.download(snapshot))) }
    fun dismissList() { _backups.value = null }
    fun dismissError() { _error.value = null }
    fun browserUnavailable() { _error.value = "No browser could open sign-in. Install or enable a browser and try again." }
    fun reset() = run { cloud.reset(); _backups.value = null }
}
