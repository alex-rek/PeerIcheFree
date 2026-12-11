package com.arcticfoxapps.peerichefree.translation

/** Read the actual pinned runtime catalog, rather than advertising unavailable ML Kit languages. */
object BergamotCatalog {
    val directions: Set<Direction> by lazy {
        requireNotNull(javaClass.getResourceAsStream("/io/github/yinvoker/foxlet/models.tsv")).bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith('#') }.map { it.split('\t') }
                .map { Direction(it[0],it[1]) }.toSet()
        }
    }
    val languages: List<String> by lazy {
        listOf("en") + directions.filter { it.target=="en" && Direction("en",it.source) in directions }.map { it.source }.distinct().sorted()
    }
    fun supports(source: String,target: String): Boolean = runCatching { translationRoute(source,target).all { it in directions } }.getOrDefault(false)
}
