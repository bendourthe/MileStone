package com.bendourthe.milestone.ui.auth

import com.bendourthe.milestone.sync.extract.ChaseBenefitsReader
import java.io.File

/** Reads only Capture's serialized diagnostic format. The selected value stays in native memory. */
internal fun captureSavedBenefitsControl(directory: File): String? {
    val names = Regex("chase-[0-9]{13}\\.html")
    val candidates = directory.listFiles().orEmpty().filter { names.matches(it.name) }
        .sortedByDescending { it.name }.take(32)
    for (file in candidates) {
        if (!file.isFile || file.canonicalFile.parentFile != directory.canonicalFile || file.length() > 2_105_344) continue
        val html = file.inputStream().use { stream ->
            val bytes = ByteArray(2_105_345)
            var used = 0
            while (used < bytes.size) {
                val read = stream.read(bytes, used, bytes.size - used)
                if (read < 0) break
                used += read
            }
            if (used > 2_105_344) null else String(bytes, 0, used, Charsets.UTF_8)
        } ?: continue
        if (!html.startsWith("<html")) continue
        val rootEnd = html.indexOf('>').takeIf { it in 5..8192 } ?: continue
        val root = captureAttributes(html.substring(5, rootEnd)) ?: continue
        if (root["data-milestone-snapshot"] != "open-shadow-v1" ||
            !html.contains("data-testid=\"benefits-hub-page\"")) continue
        // Do not silently fall back to an older card when the latest Benefits selection is ambiguous.
        if (root["data-milestone-benefits-selected-control-count"] != "1") return null
        if (!html.contains("data-testid=\"card-selector-sheet\"")) return null
        val selected = mutableListOf<String>()
        for (input in Regex("<input\\b([^>]*)>").findAll(html)) {
            val attrs = captureAttributes(input.groupValues[1]) ?: return null
            if (attrs["type"] == "radio" && attrs.containsKey("checked")) {
                val id = attrs["id"] ?: return null
                if (id.length < 6 || !ChaseBenefitsReader.isControl(id)) return null
                selected += id
                if (selected.size > 1) return null
            }
        }
        return selected.singleOrNull()
    }
    return null
}

/** The serializer escapes quote/angle characters and uses double-quoted or valueless attributes. */
private fun captureAttributes(source: String): Map<String, String?>? {
    val token = Regex("\\s+([A-Za-z_:][A-Za-z0-9_:.\\-]*)(?:=\"([^\"]*)\")?")
    val result = mutableMapOf<String, String?>()
    var at = 0
    while (at < source.length) {
        if (source.substring(at).isBlank()) break
        val match = token.find(source, at)?.takeIf { it.range.first == at } ?: return null
        val name = match.groupValues[1]
        if (name in result) return null
        result[name] = match.groups[2]?.value
        at = match.range.last + 1
    }
    return result
}
