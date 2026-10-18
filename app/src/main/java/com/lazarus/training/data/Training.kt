package com.lazarus.training.data

fun parseWeight(value: String): Double? = value.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..2000.0 }

fun setError(set: WorkoutSet): String? = when {
    parseWeight(set.weight) == null -> "Enter a weight between 0 and 2,000 kg. Use 0 for bodyweight."
    set.reps.toIntOrNull()?.let { it in 1..1000 } != true -> "Enter between 1 and 1,000 reps."
    set.rir.isNotEmpty() && set.rir.toIntOrNull()?.let { it in 0..10 } != true -> "RIR must be empty or between 0 and 10."
    else -> null
}

fun estimatedOneRepMax(weight: Double, reps: Int): Double = when {
    weight <= 0 || reps <= 0 -> 0.0
    reps == 1 -> weight
    else -> weight * (1 + reps / 30.0)
}

fun tonnage(sets: List<WorkoutSet>): Double = sets.filter { it.completed && !it.warmup && setError(it) == null }
    .sumOf { (parseWeight(it.weight) ?: 0.0) * (it.reps.toIntOrNull() ?: 0) }

val muscleLabels = linkedMapOf(
    "chest" to "Chest", "back" to "Back", "shoulders" to "Shoulders",
    "front-delts" to "Front delts", "side-delts" to "Side delts", "rear-delts" to "Rear delts",
    "lats" to "Lats", "traps" to "Traps", "quads" to "Quads", "hamstrings" to "Hamstrings",
    "glutes" to "Glutes", "adductors" to "Adductors", "biceps" to "Biceps", "triceps" to "Triceps",
    "forearms" to "Forearms", "calves" to "Calves", "abs" to "Abs", "core" to "Core", "full-body" to "Full body",
)
val muscleGroups = muscleLabels.values.toList()

/** Contributions are either primary at 1× or secondary at 0.5×, matching the legacy Convex data. */
fun MuscleContribution.isValid() = muscleGroup in muscleLabels &&
    ((priority == "primary" && volumeMultiplier == 1.0) || (priority == "secondary" && volumeMultiplier == 0.5))

fun Exercise.contributions(): List<MuscleContribution> = this.muscleGroups.ifEmpty {
    listOf(MuscleContribution(muscleLabels.entries.first { it.value == muscle }.key, "primary", 1.0))
}

fun Exercise.muscleSummary(): String = contributions().joinToString(" · ") {
    muscleLabels.getValue(it.muscleGroup) + if (it.priority == "secondary") " ½" else ""
}

fun muscleVolume(data: TrainingData, workoutId: String): Map<String, Double> {
    val totals = mutableMapOf<String, Double>()
    for (entry in data.entriesFor(workoutId)) {
        val exercise = data.exercises.firstOrNull { it.id == entry.exerciseId } ?: continue
        val completed = data.setsFor(entry.id).count { it.completed && !it.warmup && setError(it) == null }
        if (completed == 0) continue
        for (group in exercise.contributions()) {
            totals[group.muscleGroup] = (totals[group.muscleGroup] ?: 0.0) + completed * group.volumeMultiplier
        }
    }
    return totals
}

val starterExercises = listOf(
    "Barbell bench press" to "Chest",
    "Incline dumbbell press" to "Chest",
    "Cable fly" to "Chest",
    "Push-up" to "Chest",
    "Lat pulldown" to "Back",
    "Pull-up" to "Back",
    "Seated cable row" to "Back",
    "Barbell row" to "Back",
    "Overhead press" to "Shoulders",
    "Dumbbell lateral raise" to "Shoulders",
    "Face pull" to "Shoulders",
    "Barbell squat" to "Quads",
    "Leg press" to "Quads",
    "Leg extension" to "Quads",
    "Bulgarian split squat" to "Quads",
    "Romanian deadlift" to "Hamstrings",
    "Leg curl" to "Hamstrings",
    "Deadlift" to "Full body",
    "Hip thrust" to "Glutes",
    "Dumbbell curl" to "Biceps",
    "Hammer curl" to "Biceps",
    "Triceps pushdown" to "Triceps",
    "Overhead triceps extension" to "Triceps",
    "Standing calf raise" to "Calves",
    "Cable crunch" to "Core",
    "Hanging leg raise" to "Core",
).mapIndexed { index, (name, muscle) -> Exercise("starter-$index", name, muscle) }
