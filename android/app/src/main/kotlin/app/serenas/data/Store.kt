package app.serenas.data

import android.content.Context
import app.serenas.core.DayReport
import app.serenas.core.Interval
import app.serenas.core.Kind
import app.serenas.core.LedgerDay
import app.serenas.core.Workout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

data class Run(val time: Long, val source: String, val ok: Boolean, val note: String)

/**
 * Local storage in plain JSON files (D38: device only + Android backup; D39: no package names).
 * Stage 1 keeps it simple; a database can replace this later without touching the core.
 */
class Store(private val context: Context) {

    private val dir = context.filesDir
    private val daysFile = File(dir, "days.json")
    private val healthFile = File(dir, "health.json")
    private val runsFile = File(dir, "runs.log")
    private val firstRunFile = File(dir, "first_run.txt")

    // ---------------- First run (D19, D93) ----------------

    /**
     * When the app first ran on any phone: the line between "before" and "with the app" (D19).
     * Kept in a file, not taken from the package manager, so a backup restore or a device
     * transfer keeps the original date instead of the day of the move.
     */
    @Synchronized
    fun firstRun(): Long {
        runCatching { firstRunFile.readText().trim().toLong() }.getOrNull()?.let { return it }
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
        atomicWrite(firstRunFile, installed.toString())
        return installed
    }

    // ---------------- Days ----------------

    @Synchronized
    fun loadDays(): MutableMap<LocalDate, LedgerDay> {
        val out = sortedMapOf<LocalDate, LedgerDay>()
        if (!daysFile.exists()) return out
        val arr = runCatching { JSONArray(daysFile.readText()) }.getOrElse { return out }
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val byKind = HashMap<Kind, Long>()
            val k = o.getJSONObject("byKind")
            for (name in k.keys()) runCatching { byKind[Kind.valueOf(name)] = k.getLong(name) }
            val report = DayReport(
                date = LocalDate.parse(o.getString("date")),
                start = o.getLong("start"),
                end = o.getLong("end"),
                complete = o.getBoolean("complete"),
                byKind = byKind,
                longestLived = o.getLong("longest"),
                sleepFromHealthConnect = o.getBoolean("hc"),
            )
            out[report.date] = LedgerDay(report, o.getBoolean("final"))
        }
        return out
    }

    @Synchronized
    fun saveDays(days: Map<LocalDate, LedgerDay>) {
        val arr = JSONArray()
        for ((_, d) in days.toSortedMap()) {
            val r = d.report
            arr.put(JSONObject().apply {
                put("date", r.date.toString())
                put("start", r.start)
                put("end", r.end)
                put("complete", r.complete)
                put("final", d.final)
                put("longest", r.longestLived)
                put("hc", r.sleepFromHealthConnect)
                put("byKind", JSONObject().apply { r.byKind.forEach { (k, v) -> put(k.name, v) } })
            })
        }
        atomicWrite(daysFile, arr.toString())
    }

    // ---------------- Health Connect cache ----------------
    // The background job may lack Health Connect access; it then reuses the last foreground read.

    @Synchronized
    fun loadHealth(): HealthData? {
        if (!healthFile.exists()) return null
        return runCatching {
            val o = JSONObject(healthFile.readText())
            val sleep = o.getJSONArray("sleep").let { a -> (0 until a.length()).map { a.getJSONArray(it).let { p -> Interval(p.getLong(0), p.getLong(1)) } } }
            val workouts = o.getJSONArray("workouts").let { a -> (0 until a.length()).map { a.getJSONArray(it).let { p -> Workout(p.getLong(0), p.getLong(1), p.getInt(2)) } } }
            HealthData(sleep, workouts, o.getLong("fetchedAt"))
        }.getOrNull()
    }

    @Synchronized
    fun saveHealth(h: HealthData) {
        val o = JSONObject().apply {
            put("fetchedAt", h.fetchedAt)
            put("sleep", JSONArray().apply { h.sleep.forEach { put(JSONArray().put(it.start).put(it.end)) } })
            put("workouts", JSONArray().apply { h.workouts.forEach { put(JSONArray().put(it.start).put(it.end).put(it.exerciseType)) } })
        }
        atomicWrite(healthFile, o.toString())
    }

    // ---------------- Run log (stage 1 criterion: no gaps over 1 h) ----------------

    @Synchronized
    fun logRun(source: String, ok: Boolean, note: String = "") {
        val line = "${System.currentTimeMillis()}\t$source\t${if (ok) "ok" else "fail"}\t${note.replace('\n', ' ').take(200)}\n"
        runsFile.appendText(line)
        if (runsFile.length() > 200_000) {
            val keep = runsFile.readLines().takeLast(2000)
            atomicWrite(runsFile, keep.joinToString("\n", postfix = "\n"))
        }
    }

    @Synchronized
    fun runs(): List<Run> {
        if (!runsFile.exists()) return emptyList()
        return runsFile.readLines().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size < 3) null else Run(p[0].toLongOrNull() ?: return@mapNotNull null, p[1], p[2] == "ok", p.getOrElse(3) { "" })
        }
    }

    private fun atomicWrite(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
