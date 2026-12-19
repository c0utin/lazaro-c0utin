package com.lazarus.training.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.lazarus.training.LazarusApplication
import com.lazarus.training.data.Backup
import com.lazarus.training.data.BackupCodec
import com.lazarus.training.data.MuscleContribution
import com.lazarus.training.data.SetField
import com.lazarus.training.data.TrainingData
import com.lazarus.training.data.WorkoutSet
import com.lazarus.training.data.HistoryEdit
import com.lazarus.training.data.SessionRevision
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
    private val turso = (application as LazarusApplication).turso
    private val _data = MutableStateFlow<TrainingData?>(null)
    val data = _data.asStateFlow()
    private val _pending = MutableStateFlow(0)
    val pending = _pending.asStateFlow()
    private val _failure = MutableStateFlow<String?>(null)
    val failure = _failure.asStateFlow()
    private val _restore = MutableStateFlow<RestorePreview?>(null)
    val restore = _restore.asStateFlow()
    private val _historyEdit = MutableStateFlow<HistoryEdit?>(null)
    val historyEdit = _historyEdit.asStateFlow()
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
        submit {
            _historyEdit.value = repository.historyEdit()
            _historyEdit.value?.let { openWorkout(it.original.workout.id) }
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
    fun createExercise(name: String, groups: List<MuscleContribution>) = submit { repository.addExercise(name, groups) }
    fun beginHistoryEdit(id: String) = submit {
        dismissRecord()
        val edit = repository.beginHistoryEdit(id)
        if (selectedWorkout.value != id && !edit.changed) repository.discardHistoryEdit()
        else { _historyEdit.value = edit; openWorkout(id) }
    }
    fun saveHistoryEdit() = submit {
        repository.saveHistoryEdit()
        _data.value = repository.snapshot()
        _historyEdit.value = null
        cloud.scheduleBackup()
        turso.schedule()
        feedbackChannel.send(Feedback("Session updated"))
    }
    fun discardHistoryEdit() = submit { repository.discardHistoryEdit(); _historyEdit.value = null }
    private suspend fun revise(change: (SessionRevision) -> SessionRevision) { _historyEdit.value = repository.changeHistoryEdit(change) }
    fun editSessionInfo(title: String? = null, notes: String? = null) = submit {
        require(title == null || title.length <= 100)
        require(notes == null || notes.length <= 10_000)
        revise { it.copy(workout = it.workout.copy(title = title ?: it.workout.title, notes = notes ?: it.workout.notes)) }
    }
    fun addExercise(workoutId: String, exerciseId: String) = submit {
        if (_historyEdit.value?.draft?.workout?.id == workoutId) revise { it.addExercise(exerciseId) }
        else repository.addToWorkout(workoutId, exerciseId)
    }
    fun removeExercise(entryId: String) = submit {
        if (_historyEdit.value?.draft?.entries?.any { it.id == entryId } == true) revise { it.removeExercise(entryId) }
        else repository.removeExercise(entryId)
        dismissRecord()
    }
    fun addSet(entryId: String) = submit {
        if (_historyEdit.value?.draft?.entries?.any { it.id == entryId } == true) revise { it.addSet(entryId) } else repository.addSet(entryId)
    }
    fun editSet(id: String, field: SetField, value: String) = submit {
        require(value.length <= 12)
        if (_historyEdit.value?.draft?.sets?.any { it.id == id } == true) revise { revision -> revision.updateSet(id) { row -> when (field) {
            SetField.Weight -> row.copy(weight = value)
            SetField.Reps -> row.copy(reps = value)
            SetField.Rir -> row.copy(rir = value)
        } } } else repository.editSet(id, field, value)
    }
    fun toggleWarmup(id: String) = submit {
        if (_historyEdit.value?.draft?.sets?.any { it.id == id } == true) revise { it.updateSet(id) { row -> row.copy(warmup = !row.warmup) } }
        else repository.toggleWarmup(id)
    }
    fun toggleCompleted(id: String) = submit {
        if (_historyEdit.value?.draft?.sets?.any { it.id == id } == true) {
            revise { it.updateSet(id) { row -> row.copy(completed = !row.completed) } }
            return@submit
        }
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
        turso.schedule()
        feedbackChannel.send(Feedback("Session deleted"))
    }
    fun removeSet(id: String) = submit {
        dismissRecord()
        if (_historyEdit.value?.draft?.sets?.any { it.id == id } == true) {
            revise { it.copy(sets = it.sets.filterNot { row -> row.id == id }) }
            return@submit
        }
        val row = repository.removeSet(id)
        feedbackChannel.send(Feedback("Set removed", row))
    }
    fun undoRemove(row: WorkoutSet) = submit { repository.undoRemove(row) }
    fun finishWorkout(id: String) = submit {
        repository.finishWorkout(id)
        closeWorkout()
        cloud.scheduleBackup()
        turso.schedule()
        feedbackChannel.send(Feedback("Workout saved"))
    }
    fun discardWorkout(id: String) = submit { repository.discardWorkout(id); closeWorkout() }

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
            cloud.restore(preview.cloudOwner) { turso.restore { repository.restore(preview.backup) } }
            _historyEdit.value = null
            closeWorkout()
            dismissRecord()
            savedState["recordFeedback"] = arrayListOf<String>()
            feedbackChannel.send(Feedback("Backup restored"))
        }
    }
}

data class Feedback(val message: String, val deletedSet: WorkoutSet? = null)
data class RestorePreview(val backup: Backup, val cloudOwner: String? = null)
