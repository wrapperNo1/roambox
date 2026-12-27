package io.nekohasekai.sfa.autotunnel

/**
 * Network name patterns. Without wildcards an entry matches only the identical name.
 * With wildcards: `*` any sequence, `?` one character, `!` excludes, `\` escapes.
 * One entry may chain terms, such as `*!Guest!Cafe*`.
 */
object WifiPattern {
    data class Term(val pattern: String, val negated: Boolean)

    data class Result(val matched: Boolean, val excluded: Boolean, val length: Int)

    fun terms(entry: String): List<Term> {
        val terms = mutableListOf<Term>()
        val current = StringBuilder()
        var negated = false
        var index = 0

        fun flush() {
            if (current.isNotEmpty()) terms += Term(current.toString(), negated)
            current.clear()
        }
        while (index < entry.length) {
            val char = entry[index]
            when {
                char == '\\' && index + 1 < entry.length -> {
                    current.append(char).append(entry[index + 1])
                    index++
                }

                char == '!' -> {
                    flush()
                    negated = true
                }

                else -> current.append(char)
            }
            index++
        }
        flush()
        return terms
    }

    private fun toRegex(pattern: String, ignoreCase: Boolean): Regex {
        val regex = StringBuilder()
        var index = 0
        while (index < pattern.length) {
            val char = pattern[index]
            when {
                char == '\\' && index + 1 < pattern.length -> {
                    regex.append(Regex.escape(pattern[index + 1].toString()))
                    index++
                }

                char == '*' -> regex.append(".*")
                char == '?' -> regex.append('.')
                else -> regex.append(Regex.escape(char.toString()))
            }
            index++
        }
        return if (ignoreCase) Regex(regex.toString(), RegexOption.IGNORE_CASE) else Regex(regex.toString())
    }

    /** Longest matching positive pattern, and whether any `!` term excludes the value. */
    fun evaluate(entries: List<String>, value: String, wildcards: Boolean, ignoreCase: Boolean = false): Result {
        if (!wildcards) {
            val matched = entries.any { it.equals(value, ignoreCase) }
            return Result(matched, excluded = false, length = if (matched) value.length else 0)
        }
        val terms = entries.flatMap(::terms)
        val matching = terms.filter { toRegex(it.pattern, ignoreCase).matches(value) }
        val excluded = matching.any { it.negated }
        val longest = matching.filterNot { it.negated }.maxOfOrNull { it.pattern.length }
        return Result(!excluded && longest != null, excluded, longest ?: 0)
    }

    private val BSSID_LIKE = Regex("^[0-9A-Fa-f*?]{1,2}(:[0-9A-Fa-f*?]{1,2}){2,5}\\*?$")

    fun looksLikeBssid(entry: String): Boolean = BSSID_LIKE.matches(entry.removePrefix("!"))
}
