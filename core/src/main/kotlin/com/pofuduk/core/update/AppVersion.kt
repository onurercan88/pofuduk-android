package com.pofuduk.core.update

/**
 * A version compared number by number, as the stores count: 1.0.9 comes before 1.0.10. Google Play gives a version code instead of
 * a name; a single number ("35") is a version here, too.
 */
@JvmInline
value class AppVersion private constructor(private val numbers: List<Long>) : Comparable<AppVersion> {
    /** To be read again by [parse], not to be shown: "1.0" comes back as "1". */
    internal val text: String get() = numbers.joinToString(".")

    override fun compareTo(other: AppVersion): Int {
        for (i in 0 until maxOf(numbers.size, other.numbers.size)) {
            val order = (numbers.getOrNull(i) ?: 0L).compareTo(other.numbers.getOrNull(i) ?: 0L)
            if (order != 0) return order
        }
        return 0
    }

    companion object {
        /** null for anything else than numbers with dots between them. */
        fun parse(text: String): AppVersion? {
            val numbers = text.split('.').map { part ->
                part.takeIf { p -> p.isNotEmpty() && p.all { it in '0'..'9' } }?.toLongOrNull() ?: return null
            }
            // Without the zeros at the end: 1.0 and 1.0.0 are the same version.
            return AppVersion(numbers.dropLastWhile { it == 0L }.ifEmpty { listOf(0L) })
        }

        /** Google Play's version code. */
        fun ofCode(code: Int): AppVersion? = parse(code.toString())
    }
}
