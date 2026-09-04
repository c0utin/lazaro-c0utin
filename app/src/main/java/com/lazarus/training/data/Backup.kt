package com.lazarus.training.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class Backup(
    @Required val format: String = "lazarus-backup",
    @Required val version: Int = 2,
    val createdAt: Long = System.currentTimeMillis(),
    val exercises: List<Exercise>,
    val workouts: List<Workout>,
    val entries: List<WorkoutExercise>,
    val sets: List<WorkoutSet>,
) {
    fun validate() {
        require(format == "lazarus-backup") { "This is not a Lazarus backup." }
        require(version in 1..2) { "This backup needs a different app version. Supported formats: 1 and 2." }
        require(createdAt in 1..MAX_TIMESTAMP) { "Invalid backup date." }
        require(exercises.size <= 10_000 && workouts.size <= 20_000 && entries.size <= 100_000 && sets.size <= 200_000) { "This backup contains too many records." }
        fun checkIds(ids: List<String>) {
            require(ids.all { it.isNotBlank() && it.length <= 128 } && ids.distinct().size == ids.size) { "Backup contains invalid or duplicate IDs." }
        }
        checkIds(exercises.map { it.id })
        checkIds(workouts.map { it.id })
        checkIds(entries.map { it.id })
        checkIds(sets.map { it.id })
        require(workouts.count { it.completedAt == null } <= 1) { "Backup has more than one active workout." }
        require(exercises.all { it.name.isNotBlank() && it.name.length <= 100 && it.muscle in muscleGroups }) { "Backup contains an invalid exercise." }
        fun validDate(value: Long?) = value == null || value in 1..MAX_TIMESTAMP
        require(exercises.all { exercise ->
            validDate(exercise.createdAt) && validDate(exercise.updatedAt) && exercise.muscleGroups.size <= 32 &&
                exercise.muscleGroups.map { it.muscleGroup }.distinct().size == exercise.muscleGroups.size &&
                exercise.muscleGroups.all {
                    it.muscleGroup in muscleLabels &&
                        ((it.priority == "primary" && it.volumeMultiplier == 1.0) || (it.priority == "secondary" && it.volumeMultiplier == 0.5))
                }
        }) { "Backup contains invalid muscle contributions or exercise dates." }
        require(entries.all { validDate(it.createdAt) } && sets.all { validDate(it.createdAt) }) { "Backup contains invalid creation dates." }
        fun checkSource(source: String?, id: String) {
            if (source == null) return
            require(source.length <= 32_768) { "Imported source document is too large." }
            val original = Json.parseToJsonElement(source)
            require(original is JsonObject && original["_id"]?.jsonPrimitive?.content == id) { "Imported source document has a mismatched ID." }
        }
        exercises.forEach { checkSource(it.convexSourceJson, it.id) }
        workouts.forEach { checkSource(it.convexSourceJson, it.id) }
        entries.forEach { checkSource(it.convexSourceJson, it.id) }
        sets.forEach { checkSource(it.convexSourceJson, it.id) }
        require(workouts.all {
            (it.notes == null || it.notes.length <= 10_000) && it.title.length <= 100 && it.startedAt in 1..MAX_TIMESTAMP &&
                (it.completedAt == null || it.completedAt in it.startedAt..MAX_TIMESTAMP) &&
                (it.restEndsAt == null || it.restEndsAt in 1..MAX_TIMESTAMP)
        }) { "Backup contains an invalid workout." }
        val exerciseIds = exercises.map { it.id }.toSet()
        val workoutIds = workouts.map { it.id }.toSet()
        val entryIds = entries.map { it.id }.toSet()
        require(entries.all { it.workoutId in workoutIds && it.exerciseId in exerciseIds && it.position >= 0 }) { "Backup has a missing workout or exercise reference." }
        require(entries.map { it.workoutId to it.exerciseId }.distinct().size == entries.size) { "Backup contains duplicate exercises in a workout." }
        require(sets.all { it.entryId in entryIds && it.position >= 0 }) { "Backup has a missing set reference." }
        require(sets.all { it.weight.length <= 12 && it.reps.length <= 12 && it.rir.length <= 12 && (!it.completed || setError(it) == null) }) { "Backup contains an invalid completed set or oversized draft." }
    }

    companion object { private const val MAX_TIMESTAMP = 253402300799999L }
}

object BackupCodec {
    const val MAX_BYTES = 20 * 1024 * 1024
    private val json = Json { prettyPrint = true; encodeDefaults = true }

    fun encode(backup: Backup): String {
        backup.validate()
        return json.encodeToString(backup).also {
            require(it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Backup exceeds the 20 MB limit." }
        }
    }

    fun decode(text: String): Backup {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Backup exceeds the 20 MB limit." }
        return json.decodeFromString<Backup>(text).also { it.validate() }
    }

    fun read(input: InputStream): Backup {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            require(output.size() + count <= MAX_BYTES) { "Backup exceeds the 20 MB limit." }
            output.write(buffer, 0, count)
        }
        return decode(output.toString(Charsets.UTF_8.name()))
    }
}
