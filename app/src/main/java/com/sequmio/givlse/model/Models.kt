package com.sequmio.givlse.model

data class InstalledApp(val packageName: String, val activityClass: String, val label: String)
enum class ExecutionMode { FIXED_DURATION, RUN_TEST_CASES, LOOP_TEST_CASES }

data class TestTarget(
    val packageName: String, val activityClass: String, val label: String,
    val durationSeconds: Int = 300,
    val scenarioJson: String? = null,
    val origin: String = "local",
    val executionMode: ExecutionMode = if (scenarioJson.isNullOrBlank())
        ExecutionMode.FIXED_DURATION else ExecutionMode.RUN_TEST_CASES,
    val scenarioTimeoutSeconds: Int = 0,
    val selectedCaseKeys: List<String>? = null,
    val ownerUid: String? = null,
    val publishedScenarioVersion: Long = 0L
)
enum class RepeatMode { ONCE, COUNT, ENDLESS }
data class TestPlan(
    val targets: List<TestTarget> = emptyList(),
    val repeatMode: RepeatMode = RepeatMode.ONCE,
    val repeatCount: Int = 3,
    val maxDurationMinutes: Int = 0
) {
    fun validate(): String? = when {
        targets.isEmpty() -> "Добавьте хотя бы одно приложение"
        targets.any { it.durationSeconds !in 1..7200 } -> "Время приложения: от 1 секунды до 120 минут"
        targets.any { it.scenarioTimeoutSeconds !in 0..14430 } -> "Invalid scenario timeout"
        targets.any { it.executionMode != ExecutionMode.FIXED_DURATION && it.scenarioJson.isNullOrBlank() } ->
            "Selected execution mode requires test cases"
        targets.any { it.executionMode != ExecutionMode.FIXED_DURATION && it.selectedCaseKeys?.isEmpty() == true } ->
            "Select at least one test case"
        repeatCount !in 1..999 -> "Количество циклов: от 1 до 999"
        maxDurationMinutes !in 0..10080 -> "Общий лимит: от 0 до 10080 минут"
        else -> null
    }
}
enum class RunPhase { IDLE, RUNNING, PAUSED, FINISHED }
data class RunEvent(val timestampMillis: Long, val message: String)
data class RunSnapshot(
    val phase: RunPhase = RunPhase.IDLE,
    val accessibilityReady: Boolean = false,
    val activeApp: String? = null,
    val currentIndex: Int = 0,
    val completedCycles: Int = 0,
    val elapsedSeconds: Long = 0,
    val remainingSeconds: Long = 0,
    val message: String = "",
    val success: Boolean? = null,
    val events: List<RunEvent> = emptyList(),
    val terminalStatus: String? = null
)
