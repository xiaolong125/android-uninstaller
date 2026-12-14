package io.github.xiaolong125.uninstaller

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** Queries the exact package and user; OEM command-line lists may omit installed packages. */
object InstalledPackageState {
    @JvmStatic
    @JvmOverloads
    @Throws(Exception::class)
    fun isInstalled(packageManager: Any, pkg: String, userId: Int = 0): Boolean {
        val info = getApplicationInfo(packageManager, pkg, userId, matchUninstalled = true) ?: return false
        check(pkg == info.packageName) { "系统返回的包名与查询目标不一致" }
        return (info.flags and ApplicationInfo.FLAG_INSTALLED) != 0
    }

    @JvmStatic
    fun isRestorable(info: ApplicationInfo): Boolean =
        PackageRules.isRestorable(info.flags, info.sourceDir)

    @JvmStatic
    @JvmOverloads
    @Throws(Exception::class)
    fun isRestorable(packageManager: Any, pkg: String, userId: Int = 0): Boolean {
        val info = getApplicationInfo(packageManager, pkg, userId, matchUninstalled = true) ?: return false
        check(pkg == info.packageName) { "系统返回的包名与查询目标不一致" }
        return isRestorable(info)
    }

    @JvmStatic
    @Throws(Exception::class)
    fun getApplicationInfo(
        packageManager: Any,
        pkg: String,
        userId: Int,
        matchUninstalled: Boolean,
    ): ApplicationInfo? {
        val api = Class.forName("android.content.pm.IPackageManager")
        val rawFlags = if (matchUninstalled) PackageManager.MATCH_UNINSTALLED_PACKAGES else 0
        val (query, flagsArg: Any) = try {
            api.getMethod("getApplicationInfo", String::class.java, Long::class.javaPrimitiveType, Int::class.javaPrimitiveType) to rawFlags.toLong()
        } catch (_: NoSuchMethodException) {
            api.getMethod("getApplicationInfo", String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType) to rawFlags
        }
        // Include retained system APKs, but distinguish their per-user installed flag.
        // Query failures propagate: an unreadable state must never count as successful removal.
        return query.invoke(packageManager, pkg, flagsArg, userId) as? ApplicationInfo
    }

    @Suppress("UNCHECKED_CAST")
    @JvmStatic
    @JvmOverloads
    @Throws(Exception::class)
    fun getInstalledApplications(
        packageManager: Any,
        userId: Int,
        matchUninstalled: Boolean = false,
    ): List<ApplicationInfo> {
        val api = Class.forName("android.content.pm.IPackageManager")
        val rawFlags = if (matchUninstalled) PackageManager.MATCH_UNINSTALLED_PACKAGES else 0
        val slice = try {
            val query = api.getMethod("getInstalledApplications", Long::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            query.invoke(packageManager, rawFlags.toLong(), userId)
        } catch (_: NoSuchMethodException) {
            val query = api.getMethod("getInstalledApplications", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            query.invoke(packageManager, rawFlags, userId)
        } ?: return emptyList()
        return (slice.javaClass.getMethod("getList").invoke(slice) as? List<ApplicationInfo>).orEmpty()
    }
}
