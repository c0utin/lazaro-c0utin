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

val muscleGroups = listOf("Chest", "Back", "Shoulders", "Quads", "Hamstrings", "Glutes", "Biceps", "Triceps", "Calves", "Core", "Full body")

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
