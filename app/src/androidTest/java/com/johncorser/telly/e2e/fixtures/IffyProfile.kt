package com.johncorser.telly.e2e.fixtures

/** Malformed or unknown profile text — a typo must never test the happy path. */
class IffyProfileError(
    message: String,
) : IllegalArgumentException(message)

/**
 * Kotlin port of tools/iffy-stream/profiles.py, the fault-profile grammar of
 * docs/stream-resilience.md: `name[;key=value...]`, composed with `+`
 * (`realtime;rate=0.9+wrong-type+unaligned`). Unknown names or keys, a
 * profile given twice, a non-numeric value for a numeric key and two
 * pacing owners (`realtime` + `starve`) all raise [IffyProfileError], which
 * the fixture host answers with 400.
 */
class IffyProfile private constructor(
    val names: List<String>,
    private val opts: Map<String, Map<String, String>>,
) {
    fun has(name: String): Boolean = name in opts

    fun str(
        name: String,
        key: String,
    ): String = opts.getValue(name).getValue(key)

    fun num(
        name: String,
        key: String,
    ): Double = str(name, key).toDouble()

    fun int(
        name: String,
        key: String,
    ): Int = num(name, key).toInt()

    /** Any member that implies real-time delivery (the reference's PACED set). */
    val paced: Boolean get() = names.any { it in PACED }

    /** The pacing owner's rate (`realtime` or `starve`), 1.0 otherwise. */
    val rate: Double get() = PACING_OWNERS.firstOrNull(::has)?.let { num(it, "rate") } ?: 1.0

    /** The profile text minus one member (redirect targets). */
    fun without(name: String): String {
        val rest = names.filter { it != name }.joinToString("+", transform = ::render)
        return rest.ifEmpty { "clean" }
    }

    /** Canonical text: defaults omitted, so equal profiles share fail-first counters and HLS clocks. */
    fun text(): String = names.joinToString("+", transform = ::render)

    private fun render(name: String): String {
        val defaults = CATALOG.getValue(name)
        val extras =
            opts
                .getValue(name)
                .filterNot { (key, value) -> sameValue(defaults.getValue(key), value) }
                .entries
                .joinToString(";") { "${it.key}=${it.value}" }
        return if (extras.isEmpty()) name else "$name;$extras"
    }

    companion object {
        val CATALOG: Map<String, Map<String, String>> =
            mapOf(
                "clean" to emptyMap(),
                "realtime" to mapOf("rate" to "1.0", "preroll" to "0.0"),
                "slow-ramp" to mapOf("ramp" to "1.0", "fraction" to "0.1"),
                "stall" to mapOf("at" to "10.0", "for" to "8.0"),
                "drop" to mapOf("at" to "10.0"),
                "reset" to mapOf("at" to "10.0"),
                "dead" to emptyMap(),
                "eof" to emptyMap(),
                "slow-ttfb" to mapOf("ms" to "5000"),
                "fail-first" to mapOf("n" to "1", "status" to "503"),
                "redirect" to mapOf("scheme" to "http", "hops" to "1"),
                "wrong-type" to mapOf("type" to "video/mp4"),
                "unaligned" to mapOf("offset" to "4"),
                "starve" to mapOf("rate" to "0.7"),
                "hls-404" to mapOf("seq" to "2"),
                "hls-stale" to mapOf("at" to "10.0", "for" to "15.0"),
            )

        val PACED: Set<String> = setOf("realtime", "slow-ramp", "stall", "drop", "reset", "slow-ttfb", "starve")
        private val PACING_OWNERS = listOf("realtime", "starve")

        fun parse(text: String): IffyProfile {
            val names = mutableListOf<String>()
            val opts = linkedMapOf<String, Map<String, String>>()
            for (member in text.split("+")) {
                val parts = member.split(";")
                val name = parts.first()
                val defaults = CATALOG[name] ?: throw IffyProfileError("unknown profile '$name'")
                if (name in opts) throw IffyProfileError("profile '$name' given twice")
                val values = defaults.toMutableMap()
                for (pair in parts.drop(1)) {
                    val key = pair.substringBefore("=")
                    val raw = pair.substringAfter("=", missingDelimiterValue = "")
                    val default = values[key] ?: throw IffyProfileError("unknown key '$key' for profile '$name'")
                    if (default.toDoubleOrNull() != null && raw.toDoubleOrNull() == null) {
                        throw IffyProfileError("key '$key' of profile '$name' needs a number, got '$raw'")
                    }
                    values[key] = raw
                }
                names += name
                opts[name] = values
            }
            if (names.count { it in PACING_OWNERS } > 1) throw IffyProfileError("realtime and starve both own pacing")
            return IffyProfile(names, opts)
        }

        /** Numeric keys compare as numbers ("1" is the default "1.0"), the rest as text. */
        private fun sameValue(
            default: String,
            value: String,
        ): Boolean = default.toDoubleOrNull()?.let { it == value.toDoubleOrNull() } ?: (default == value)
    }
}
