package com.lazarus.training.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.lazarus.training.LazarusApplication
import com.lazarus.training.data.Backup
import com.lazarus.training.data.BackupCodec
import com.lazarus.training.data.SetField
import com.lazarus.training.data.TrainingData
import com.lazarus.training.data.WorkoutSet
import com.lazarus.training.data.load
import com.lazarus.training.data.repCount
import com.lazarus.training.cloud.CloudRestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TrainingViewModel(application: Application, private val savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val repository = (application as LazarusApplication).repository
    private val cloud = (application as LazarusApplication).cloud
    private val _data = MutableStateFlow<TrainingData?>(null)
    val data = _data.asStateFlow()
    private val _pending = MutableStateFlow(0)
    val pending = _pending.asStateFlow()
    private val _failure = MutableStateFlow<String?>(null)
    val failure = _failure.asStateFlow()
    private val _restore = MutableStateFlow<RestorePreview?>(null)
    val restore = _restore.asStateFlow()
    private val _record = MutableStateFlow<String?>(null)
    val record = _record.asStateFlow()
    fun dismissRecord() { _record.value = null }
    val selectedWorkout = savedState.getStateFlow<String?>("workoutId", null)
    private val feedbackChannel = Channel<Feedback>(Channel.UNLIMITED)
    val feedback = feedbackChannel.receiveAsFlow()
    // Serialize edits, completion, export, and restore. A queued keystroke cannot race
    // completion or overwrite a restored database after the restore finishes.
    private val commands = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        viewModelScope.launch {
            for (command in commands) {
                try { command() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) { _failure.value = error.message ?: "The operation failed. Please try again." }
                finally { _pending.value -= 1 }
            }
        }
        viewModelScope.launch {
            try {
                repository.seed()
                repository.data.collect { _data.value = it }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { _failure.value = "Could not open your training data: ${error.message}" }
        }
    }

    private fun submit(command: suspend () -> Unit) {
        _pending.value += 1
        commands.trySend(command)
    }

    fun clearFailure() { _failure.value = null }
    fun openWorkout(id: String) { savedState["workoutId"] = id }
    fun closeWorkout() { savedState["workoutId"] = null }
    fun startWorkout() = submit { openWorkout(repository.startWorkout()) }
    fun createExercise(name: String, muscle: String) = submit { repository.addExercise(name, muscle) }
    fun addExercise(workoutId: String, exerciseId: String) = submit { repository.addToWorkout(workoutId, exerciseId) }
    fun addSet(entryId: String) = submit { repository.addSet(entryId) }
    fun editSet(id: String, field: SetField, value: String) = submit { repository.editSet(id, field, value) }
    fun toggleWarmup(id: String) = submit { repository.toggleWarmup(id) }
    fun toggleCompleted(id: String) = submit {
        val records = repository.toggleCompleted(id)
        if (records.isNotEmpty()) {
            val snapshot = repository.snapshot()
            val set = snapshot.sets.first { it.id == id }
            val entry = snapshot.entries.first { it.id == set.entryId }
            val name = snapshot.exercises.first { it.id == entry.exerciseId }.name
            val key = "$id|${set.load}|${set.repCount}"
            val seen = savedState.get<ArrayList<String>>("recordFeedback") ?: arrayListOf()
            if (key !in seen) {
                savedState["recordFeedback"] = ArrayList((seen + key).takeLast(100))
                _record.value = "$name\n${set.weight} kg × ${set.reps} · ${records.joinToString(" · ")}"
            }
        }
    }
    fun deleteWorkout(id: String) = submit {
        repository.deleteFinishedWorkout(id)
        if (selectedWorkout.value == id) closeWorkout()
        cloud.scheduleBackup()
        feedbackChannel.send(Feedback("Session deleted. Records and analytics updated."))
    }
    fun removeSet(id: String) = submit {
        val row = repository.removeSet(id)
        feedbackChannel.send(Feedback("Set removed", row))
    }
    fun undoRemove(row: WorkoutSet) = submit { repository.undoRemove(row) }
    fun finishWorkout(id: String) = submit {
        repository.finishWorkout(id)
        closeWorkout()
        cloud.scheduleBackup()
        feedbackChannel.send(Feedback("Workout saved"))
    }
    fun discardWorkout(id: String) = submit { repository.discardWorkout(id); closeWorkout() }
    fun rest(id: String, deadline: Long?) = submit { repository.setRest(id, deadline) }

    fun exportBackup(uri: Uri) = submit {
        val text = withContext(Dispatchers.IO) { BackupCodec.encode(repository.backup()) }
        withContext(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            requireNotNull(resolver.openOutputStream(uri, "wt")) { "Could not open the backup destination." }
                .bufferedWriter(Charsets.UTF_8).use { it.write(text) }
        }
        feedbackChannel.send(Feedback("Backup written. Your file provider handles any cloud upload."))
    }

    fun inspectBackup(uri: Uri) = submit {
        val backup = withContext(Dispatchers.IO) {
            requireNotNull(getApplication<Application>().contentResolver.openInputStream(uri)) { "Could not open this file." }
                .use(BackupCodec::read)
        }
        _restore.value = RestorePreview(backup)
    }

    fun previewCloudRestore(value: CloudRestore) { _restore.value = RestorePreview(value.backup, value.owner) }
    fun cancelRestore() { _restore.value = null }
    fun confirmRestore() {
        val preview = _restore.value ?: return
        _restore.value = null
        submit {
            cloud.restore(preview.cloudOwner) { repository.restore(preview.backup) }
            closeWorkout()
            dismissRecord()
            savedState["recordFeedback"] = arrayListOf<String>()
            feedbackChannel.send(Feedback("Backup restored"))
        }
    }
}

data class Feedback(val message: String, val deletedSet: WorkoutSet? = null)
data class RestorePreview(val backup: Backup, val cloudOwner: String? = null)
