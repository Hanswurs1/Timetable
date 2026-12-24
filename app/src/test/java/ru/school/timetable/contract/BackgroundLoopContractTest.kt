package ru.school.timetable.contract

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Контракт §0 «никаких фоновых циклов»: в продакшн-коде нет периодических
 * планировщиков, а единственные `delay()`/`while (true)` живут в UI-тикерах
 * (строго внутри `repeatOnLifecycle(RESUMED)`) и в ограниченном по времени
 * проигрывании сигнала (не дольше 10 секунд).
 */
class BackgroundLoopContractTest {

    private val mainSourceRoot: File = listOf(
        File("src/main/java"),
        File("app/src/main/java"),
    ).firstOrNull { File(it, "ru/school/timetable").isDirectory }
        ?: error("Cannot locate app/src/main/java from ${File(".").absolutePath}")

    private val packageRoot = File(mainSourceRoot, "ru/school/timetable")

    private fun productionSources(): Map<String, String> =
        packageRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .associate { file ->
                file.relativeTo(packageRoot).invariantSeparatorsPath to file.readText()
            }

    private val allowedLoopFiles = setOf(
        "ui/components/Common.kt",
        "ui/screens/HomeScreen.kt",
        "service/SignalPlayer.kt",
    )

    @Test
    fun `no periodic background scheduler apis are used in production code`() {
        val forbidden = listOf(
            Regex("""\bTimer\s*\("""),
            Regex("""ScheduledExecutorService"""),
            Regex("""Executors\.newScheduled"""),
            Regex("""\bHandler\s*\("""),
            Regex("""postDelayed"""),
            Regex("""setRepeating\s*\("""),
            Regex("""setInexactRepeating\s*\("""),
            Regex("""scheduleAtFixedRate"""),
            Regex("""scheduleWithFixedDelay"""),
            Regex("""Thread\.sleep\s*\("""),
        )
        val violations = productionSources().flatMap { (path, source) ->
            forbidden.mapNotNull { regex ->
                regex.find(source)?.let { "${path}: ${it.value}" }
            }
        }

        assertTrue("Forbidden scheduling APIs: $violations", violations.isEmpty())
    }

    @Test
    fun `coroutine delays only exist in resumed ui tickers and bounded signal playback`() {
        val delayRegex = Regex("""\bdelay\s*\(""")
        val filesWithDelay = productionSources()
            .filterValues { delayRegex.containsMatchIn(it) }
            .keys

        assertTrue(
            "Unexpected coroutine delays: $filesWithDelay",
            filesWithDelay == allowedLoopFiles,
        )
    }

    @Test
    fun `infinite loops are limited to ui tickers and bounded signal playback`() {
        val loopRegex = Regex("""while\s*\(\s*true\s*\)""")
        val filesWithInfiniteLoop = productionSources()
            .filterValues { loopRegex.containsMatchIn(it) }
            .keys

        assertTrue(
            "Unexpected while(true): $filesWithInfiniteLoop",
            filesWithInfiniteLoop == allowedLoopFiles,
        )
    }

    @Test
    fun `ui tickers are guarded by resumed lifecycle`() {
        val sources = productionSources()

        listOf("ui/components/Common.kt", "ui/screens/HomeScreen.kt").forEach { path ->
            val source = sources.getValue(path)
            val resumedIndex = source.indexOf("repeatOnLifecycle(Lifecycle.State.RESUMED)")
            val loopIndex = source.indexOf("while (true)")
            assertTrue("$path must guard its ticker with repeatOnLifecycle(RESUMED)", resumedIndex >= 0)
            assertTrue("$path must contain while (true)", loopIndex >= 0)
            assertTrue("$path loop must be inside RESUMED block", loopIndex > resumedIndex)
        }
    }

    @Test
    fun `signal playback loop is bounded by duration and wake lock budget`() {
        val source = productionSources().getValue("service/SignalPlayer.kt")

        assertTrue(source.contains("elapsed >= durationMs"))
        assertTrue(source.contains("delay(250)"))
        assertTrue(source.contains("effectiveSignalDurationSeconds"))
    }

    @Test
    fun `all production wake locks are acquired with a finite timeout`() {
        val allSources = productionSources()
        val acquireCalls = allSources.flatMap { (path, source) ->
            Regex("""\.acquire\s*\(([^)]*)\)""").findAll(source).map { match ->
                path to match.value
            }
        }

        assertTrue("Expected wake lock acquires in production code", acquireCalls.isNotEmpty())
        val unbounded = acquireCalls.filter { (_, call) ->
            val args = call.substringAfter("(").substringBefore(")")
            !args.contains("EnergyContract.MAX_WAKE_LOCK_MS") &&
                !args.contains("WAKE_LOCK_TIMEOUT_MS")
        }
        assertTrue("Unbounded wake lock acquire: $unbounded", unbounded.isEmpty())
    }

    @Test
    fun `homework reminder stays a single inexact allow-while-idle alarm`() {
        val source = productionSources().getValue("alarm/HomeworkReminderScheduler.kt")

        assertTrue(source.contains("setAndAllowWhileIdle"))
        assertTrue(!source.contains("setAlarmClock"))
        assertTrue(!source.contains("setExact"))
        assertTrue(!source.contains("setRepeating"))
    }
}
