package com.lazarus.training.data

import androidx.room.withTransaction
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class TrainingRepository(private val db: LazarusDatabase) {
    private val dao = db.trainingDao()
    val data: Flow<TrainingData> = db.invalidationTracker.createFlow("exercises", "workouts", "workout_exercises", "workout_sets")
        .map { snapshot() }

    suspend fun snapshot(): TrainingData = db.withTransaction {
        TrainingData(dao.exercises(), dao.workouts(), dao.entries(), dao.sets())
    }

    suspend fun seed() = db.withTransaction {
        if (dao.initialized() == 0) {
            if (dao.exercises().isEmpty()) dao.insertExercises(starterExercises)
            dao.markInitialized(AppMetadata())
        }
    }

    suspend fun startWorkout(): String = db.withTransaction {
        dao.workouts().firstOrNull { it.completedAt == null }?.id ?: newId().also {
            dao.insertWorkouts(listOf(Workout(it, "Workout", System.currentTimeMillis())))
        }
    }

    suspend fun addExercise(name: String, groups: List<MuscleContribution>) = db.withTransaction {
        val clean = name.trim()
        require(clean.length in 1..100) { "Use an exercise name between 1 and 100 characters." }
        require(groups.all { it.isValid() } && groups.map { it.muscleGroup }.distinct().size == groups.size) { "Invalid muscle contributions." }
        val primary = requireNotNull(groups.firstOrNull { it.priority == "primary" }) { "Choose at least one primary muscle." }
        require(dao.exercises().none { it.name.equals(clean, ignoreCase = true) }) { "An exercise with that name already exists." }
        val now = System.currentTimeMillis()
        dao.insertExercises(listOf(Exercise(newId(), clean, muscleLabels.getValue(primary.muscleGroup), groups, createdAt = now, updatedAt = now)))
    }

    private suspend fun activeWorkout(id: String): Workout {
        val workout = requireNotNull(dao.workout(id)) { "This workout no longer exists." }
        require(workout.completedAt == null) { "This workout is already finished." }
        return workout
    }

    private suspend fun editableSet(id: String): WorkoutSet {
        val set = requireNotNull(dao.set(id)) { "This set no longer exists." }
        activeWorkout(requireNotNull(dao.entry(set.entryId)).workoutId)
        return set
    }

    suspend fun addToWorkout(workoutId: String, exerciseId: String) = db.withTransaction {
        activeWorkout(workoutId)
        val current = snapshot()
        require(current.exercises.any { it.id == exerciseId }) { "Exercise not found." }
        if (current.entriesFor(workoutId).any { it.exerciseId == exerciseId }) return@withTransaction
        val entry = WorkoutExercise(newId(), workoutId, exerciseId, (current.entriesFor(workoutId).maxOfOrNull { it.position } ?: -1) + 1, createdAt = System.currentTimeMillis())
        dao.insertEntries(listOf(entry))
        val previous = current.previousSets(exerciseId, workoutId)
        val rows = if (previous.isEmpty()) listOf(WorkoutSet(newId(), entry.id, 0, createdAt = System.currentTimeMillis())) else previous.mapIndexed { index, set ->
            set.copy(id = newId(), entryId = entry.id, position = index, completed = false, rir = "", createdAt = System.currentTimeMillis(), convexSourceJson = null)
        }
        dao.insertSets(rows)
    }

    suspend fun removeExercise(entryId: String) = db.withTransaction {
        val entry = requireNotNull(dao.entry(entryId)) { "This exercise is no longer in the session." }
        activeWorkout(entry.workoutId)
        dao.deleteEntry(entryId)
    }

    suspend fun historyEdit(): HistoryEdit? = dao.historyDraft()?.let { HistoryEdit.decode(it.payload) }

    suspend fun beginHistoryEdit(id: String): HistoryEdit = db.withTransaction {
        historyEdit()?.let {
            require(it.original.workout.id == id) { "Save or discard the other session's edits first." }
            return@withTransaction it
        }
        val original = SessionRevision.capture(snapshot(), id)
        require(original.workout.completedAt != null) { "This session is still active." }
        HistoryEdit(original).also { dao.saveHistoryDraft(SessionEditDraft(payload = HistoryEdit.encode(it))) }
    }

    suspend fun changeHistoryEdit(change: (SessionRevision) -> SessionRevision): HistoryEdit = db.withTransaction {
        val current = requireNotNull(historyEdit()) { "Open edit mode first." }
        current.copy(draft = change(current.draft)).also {
            require(it.draft.workout.id == current.original.workout.id)
            dao.saveHistoryDraft(SessionEditDraft(payload = HistoryEdit.encode(it)))
        }
    }

    suspend fun discardHistoryEdit() = dao.clearHistoryDraft()

    suspend fun saveHistoryEdit() = db.withTransaction {
        val edit = requireNotNull(historyEdit()) { "No session edits to save." }
        val current = snapshot()
        require(SessionRevision.capture(current, edit.original.workout.id) == edit.original) { "The original session changed. Discard these edits and reopen it." }
        val draft = edit.draft
        require(draft.entries.all { it.workoutId == draft.workout.id } && draft.sets.all { set -> draft.entries.any { it.id == set.entryId } }) { "Edits must belong to this session." }
        require(draft.workout.copy(title = edit.original.workout.title, notes = edit.original.workout.notes) == edit.original.workout) { "Session dates and completion state must not change." }
        require(draft.workout.title.isNotBlank()) { "Enter a session title." }
        require(draft.sets.any { it.completed }) { "Keep at least one completed set, or delete the session instead." }
        draft.sets.filter { it.completed }.forEach { require(setError(it) == null) { setError(it).orEmpty() } }
        val candidate = draft.overlay(current)
        Backup(exercises = candidate.exercises, workouts = candidate.workouts, entries = candidate.entries, sets = candidate.sets).validate()
        dao.updateWorkout(draft.workout)
        dao.deleteWorkoutEntries(draft.workout.id)
        dao.insertEntries(draft.entries)
        dao.insertSets(draft.sets)
        dao.clearHistoryDraft()
    }

    suspend fun addSet(entryId: String) = db.withTransaction {
        val entry = requireNotNull(dao.entry(entryId))
        activeWorkout(entry.workoutId)
        val last = dao.sets().filter { it.entryId == entryId }.maxByOrNull { it.position }
        dao.insertSets(listOf(WorkoutSet(newId(), entryId, (last?.position ?: -1) + 1, last?.weight.orEmpty(), last?.reps.orEmpty(), createdAt = System.currentTimeMillis())))
    }

    suspend fun editSet(id: String, field: SetField, value: String) = db.withTransaction {
        require(value.length <= 12) { "That number is too long." }
        val row = editableSet(id)
        require(!row.completed) { "Uncheck the set before editing it." }
        val edited = when (field) {
            SetField.Weight -> row.copy(weight = value)
            SetField.Reps -> row.copy(reps = value)
            SetField.Rir -> row.copy(rir = value)
        }
        dao.updateSet(edited)
    }

    suspend fun toggleWarmup(id: String) = db.withTransaction {
        val row = editableSet(id)
        dao.updateSet(row.copy(warmup = !row.warmup))
    }

    suspend fun toggleCompleted(id: String): List<String> = db.withTransaction {
        val row = editableSet(id)
        if (!row.completed) require(setError(row) == null) { setError(row).orEmpty() }
        val records = if (!row.completed) snapshot().recordsFor(row) else emptyList()
        dao.updateSet(row.copy(completed = !row.completed))
        records
    }

    suspend fun removeSet(id: String): WorkoutSet = db.withTransaction {
        editableSet(id).also { dao.deleteSet(id) }
    }

    suspend fun undoRemove(row: WorkoutSet) = db.withTransaction {
        val entry = requireNotNull(dao.entry(row.entryId)) { "The workout no longer exists." }
        activeWorkout(entry.workoutId)
        if (dao.set(row.id) == null) {
            // A newly added set may have reused this position while Undo was visible.
            dao.sets().filter { it.entryId == row.entryId && it.position >= row.position }
                .forEach { dao.updateSet(it.copy(position = it.position + 1)) }
            dao.insertSets(listOf(row))
        }
    }

    suspend fun finishWorkout(id: String) = db.withTransaction {
        val workout = activeWorkout(id)
        require(snapshot().workoutSets(id).any { it.completed }) { "Complete at least one set before finishing." }
        dao.updateWorkout(workout.copy(completedAt = System.currentTimeMillis(), restEndsAt = null))
    }

    suspend fun discardWorkout(id: String) = db.withTransaction {
        activeWorkout(id)
        dao.deleteWorkout(id)
    }

    suspend fun deleteFinishedWorkout(id: String) = db.withTransaction {
        val workout = requireNotNull(dao.workout(id)) { "This workout no longer exists." }
        require(workout.completedAt != null) { "Use Discard for an active workout." }
        dao.deleteWorkout(id) // Foreign keys cascade to this workout's entries and sets only.
        if (historyEdit()?.original?.workout?.id == id) dao.clearHistoryDraft()
    }

    /**
     * Adds agent-logged sets as completed sets in one finished "Muse" workout per local day.
     * Set IDs come from the agent, so importing a set twice is a no-op. Never reopens a
     * workout, never emits PR feedback, and validates the whole result before writing.
     * Returns how many sets were added.
     */
    suspend fun importAgentSets(rows: List<AgentSet>, zone: ZoneId = ZoneId.systemDefault()): Int = db.withTransaction {
        val current = snapshot()
        val editing = historyEdit()?.original?.workout?.id
        val now = System.currentTimeMillis()
        val exercises = current.exercises.toMutableList()
        val workouts = current.workouts.associateBy { it.id }.toMutableMap()
        val entries = current.entries.toMutableList()
        val setIds = current.sets.mapTo(HashSet()) { it.id }
        val nextPosition = mutableMapOf<String, Int>()
        val newExercises = mutableListOf<Exercise>()
        val newEntries = mutableListOf<WorkoutExercise>()
        val newSets = mutableListOf<WorkoutSet>()
        val touched = mutableSetOf<String>()
        for (row in rows) {
            if (row.id.isBlank() || row.id.length > 128 || row.id in setIds) continue
            val candidate = WorkoutSet(row.id, "", 0, row.weight, row.reps, row.rir, completed = true, createdAt = row.performedAt)
            if (setError(candidate) != null || row.performedAt !in 1..253402300799999L) continue
            val workoutId = "muse-" + Instant.ofEpochMilli(row.performedAt).atZone(zone).toLocalDate()
            check(workoutId != editing) { "Save or discard your edits to the Muse session; agent sets will import after that." }
            val exercise = exercises.firstOrNull { it.id == row.exerciseId }
                ?: exercises.firstOrNull { it.name.equals(row.exerciseName.trim(), ignoreCase = true) }
                ?: Exercise(row.exerciseId.takeIf { it.isNotBlank() && it.length <= 128 } ?: newId(), row.exerciseName.trim().take(100),
                    row.muscle.takeIf { it in muscleGroups } ?: "Full body", createdAt = now, updatedAt = now).also { exercises += it; newExercises += it }
            val workout = workouts[workoutId]
            workouts[workoutId] = if (workout == null) Workout(workoutId, "Muse", row.performedAt, row.performedAt)
            else workout.copy(startedAt = minOf(workout.startedAt, row.performedAt), completedAt = maxOf(workout.completedAt ?: row.performedAt, row.performedAt))
            touched += workoutId
            val entry = entries.firstOrNull { it.workoutId == workoutId && it.exerciseId == exercise.id }
                ?: WorkoutExercise(newId(), workoutId, exercise.id, (entries.filter { it.workoutId == workoutId }.maxOfOrNull { it.position } ?: -1) + 1, createdAt = row.performedAt)
                    .also { entries += it; newEntries += it }
            val position = nextPosition[entry.id] ?: ((current.sets.filter { it.entryId == entry.id }.maxOfOrNull { it.position } ?: -1) + 1)
            nextPosition[entry.id] = position + 1
            newSets += candidate.copy(entryId = entry.id, position = position)
            setIds += row.id
        }
        if (newSets.isEmpty()) return@withTransaction 0
        Backup(exercises = exercises, workouts = workouts.values.toList(), entries = entries, sets = current.sets + newSets).validate()
        dao.insertExercises(newExercises)
        for (id in touched) {
            val workout = workouts.getValue(id)
            if (current.workouts.none { it.id == id }) dao.insertWorkouts(listOf(workout)) else dao.updateWorkout(workout)
        }
        dao.insertEntries(newEntries)
        dao.insertSets(newSets)
        newSets.size
    }

    suspend fun backup(): Backup = snapshot().let { Backup(exercises = it.exercises, workouts = it.workouts, entries = it.entries, sets = it.sets) }

    // Validation happens before the first DELETE. Room rolls the entire replacement back on error.
    suspend fun restore(backup: Backup) {
        backup.validate()
        db.withTransaction {
            if (dao.initialized() == 0) dao.markInitialized(AppMetadata())
            dao.clearHistoryDraft()
            dao.clearSets()
            dao.clearEntries()
            dao.clearWorkouts()
            dao.clearExercises()
            dao.insertExercises(backup.exercises)
            dao.insertWorkouts(backup.workouts)
            dao.insertEntries(backup.entries)
            dao.insertSets(backup.sets)
        }
    }

    private fun newId() = UUID.randomUUID().toString()
}

enum class SetField { Weight, Reps, Rir }
