package com.pocketjarvis.app.memory

/** Pure ranking logic for local memory recall (JVM-testable). */
object MemorySearch {

    data class Hit(val key: String, val value: String, val score: Int)

    fun tokenize(text: String): List<String> =
        text.toLowerCase().split(Regex("[^a-z0-9]+")).filter { it.length > 1 }

    fun score(query: String, key: String, value: String): Int {
        val q = tokenize(query)
        if (q.isEmpty()) return 0
        val k = key.lowercase()
        val v = value.lowercase()
        var score = 0
        q.forEach { term ->
            when {
                k == term -> score += 100
                k.contains(term) -> score += 45
                v.contains(term) -> score += 25
                else -> score -= 2
            }
        }
        if (q.all { k.contains(it) || v.contains(it) }) score += 30
        if (query.trim().length <= 3) score /= 2
        return score
    }

    fun rank(query: String, facts: List<Pair<String, String>>, limit: Int = 8): List<Hit> =
        facts.map { Hit(it.first, it.second, score(query, it.first, it.second)) }
            .filter { it.score > 0 }
            .sortedByDescending { it.score }
            .take(limit)
}