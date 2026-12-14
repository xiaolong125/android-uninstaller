package io.github.xiaolong125.uninstaller

import java.util.Locale

object PackageRules {
    private val userInfoRegex = Regex("""UserInfo\{(\d+):([^:]*):([^}]*)\}""")
    private val validPackageRegex = Regex("""^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$""")

    data class UserProfile(
        val id: Int,
        val name: String,
        val running: Boolean,
    ) {
        val cleanName: String = name.trim()

        fun displayLabel(): String {
            val title = cleanName.ifEmpty { if (id == 0) "主用户" else "分身 / 子用户" }
            return "用户 $id · $title" + if (running) "" else "（未运行）"
        }

        fun shortLabel(): String {
            if (id == 0) return "用户 0"
            return if (cleanName.isEmpty()) "用户 $id" else "用户 $id（$cleanName）"
        }
    }

    @JvmStatic
    fun valid(name: String?): Boolean = name != null && validPackageRegex.matches(name)

    @JvmStatic
    fun matches(name: String, pkg: String, query: String): Boolean {
        val q = query.trim().lowercase(Locale.ROOT)
        return name.lowercase(Locale.ROOT).contains(q) || pkg.lowercase(Locale.ROOT).contains(q)
    }

    @JvmStatic
    fun containsExact(output: String, pkg: String): Boolean =
        output.lineSequence().any { it.trim() == "package:$pkg" }

    @JvmStatic
    fun parsePmUsers(output: String?): List<UserProfile> {
        if (output.isNullOrEmpty()) return emptyList()
        return output.lineSequence()
            .mapNotNull { line ->
                val match = userInfoRegex.find(line) ?: return@mapNotNull null
                val id = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val name = match.groupValues[2]
                val tail = line.substring(match.range.last + 1).lowercase(Locale.ROOT)
                UserProfile(id = id, name = name, running = tail.contains("running"))
            }
            .sortedBy { it.id }
            .toList()
    }

    @JvmStatic
    fun parseSerializedUsers(payload: String?): List<UserProfile> {
        if (payload.isNullOrEmpty()) return emptyList()
        return payload.lineSequence()
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val parts = line.split('\t', limit = 3)
                if (parts.size < 3) return@mapNotNull null
                val id = parts[0].toIntOrNull() ?: return@mapNotNull null
                UserProfile(id = id, name = parts[1], running = parts[2] == "1")
            }
            .sortedBy { it.id }
            .toList()
    }

    @JvmStatic
    fun sanitizeField(value: String?): String =
        value.orEmpty().replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()
}
