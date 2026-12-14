package io.github.xiaolong125.uninstaller

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.VersionedPackage
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import androidx.annotation.Keep
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/** Runs only inside the Shizuku shell process, never as an exported Android service. */
@Keep
class UninstallService(private val appContext: Context) : IUninstallService.Stub() {
    private val ownerAppId: Int =
        appContext.packageManager.getApplicationInfo(BuildConfig.APPLICATION_ID, 0).uid % 100000

    private fun enforceCaller() {
        val uid = Binder.getCallingUid()
        val appId = uid % 100000
        if (appId != ownerAppId && uid != 2000 && uid != 0) {
            throw SecurityException("调用方未获授权")
        }
    }

    override fun getUid(): Int {
        enforceCaller()
        return Process.myUid()
    }

    override fun destroy() {
        enforceCaller()
        exitProcess(0)
    }

    private fun packageManager(): Any {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, "package") as IBinder
        return Class.forName("android.content.pm.IPackageManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)
    }

    private fun userManager(): Any {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, "user") as IBinder
        return Class.forName("android.os.IUserManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)
    }

    override fun listUsers(): String {
        enforceCaller()
        return try {
            val users = ArrayList<PackageRules.UserProfile>()
            try {
                val um = userManager()
                val api = Class.forName("android.os.IUserManager")
                val raw = try {
                    api.getMethod(
                        "getUsers",
                        Boolean::class.javaPrimitiveType,
                        Boolean::class.javaPrimitiveType,
                        Boolean::class.javaPrimitiveType,
                    ).invoke(um, true, true, true) as? List<*>
                } catch (_: NoSuchMethodException) {
                    api.getMethod("getUsers", Boolean::class.javaPrimitiveType)
                        .invoke(um, true) as? List<*>
                }
                val isRunning = try {
                    api.getMethod("isUserRunning", Int::class.javaPrimitiveType)
                } catch (_: NoSuchMethodException) {
                    null
                }
                raw?.forEach { info ->
                    if (info != null) {
                        val id = info.javaClass.getField("id").getInt(info)
                        val name = info.javaClass.getField("name").get(info) as? String ?: ""
                        val running = isRunning?.let {
                            runCatching { it.invoke(um, id) == true }.getOrDefault(false)
                        } ?: false
                        users.add(PackageRules.UserProfile(id = id, name = name, running = running))
                    }
                }
            } catch (_: Exception) {
                // Fallback to `pm list users` if IUserManager signature differs on this OEM.
            }
            if (users.isEmpty()) {
                val process = Runtime.getRuntime().exec(arrayOf("pm", "list", "users"))
                val output = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
                process.waitFor(5, TimeUnit.SECONDS)
                users.addAll(PackageRules.parsePmUsers(output))
            }
            if (users.isEmpty()) {
                users.add(PackageRules.UserProfile(id = 0, name = "主用户", running = true))
            }
            buildString {
                append("OK\n")
                for (u in users.sortedBy { it.id }) {
                    append(u.id).append('\t')
                        .append(PackageRules.sanitizeField(u.name)).append('\t')
                        .append(if (u.running) '1' else '0').append('\n')
                }
            }
        } catch (error: Exception) {
            val cause = (error as? InvocationTargetException)?.targetException ?: error
            "ERROR\n${cause.javaClass.simpleName}: ${cause.message}"
        }
    }

    override fun listPackagesForUser(userId: Int): String {
        enforceCaller()
        return try {
            require(userId >= 0) { "无效的用户 ID：$userId" }
            val pm = packageManager()
            val localPm = appContext.packageManager
            val infos = InstalledPackageState.getInstalledApplications(pm, userId)
            buildString {
                append("OK\n")
                for (info in infos) {
                    val pkg = info.packageName ?: continue
                    val label = runCatching { localPm.getApplicationLabel(info).toString() }.getOrDefault(pkg)
                    val system = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    append(pkg).append('\t')
                        .append(if (system) '1' else '0').append('\t')
                        .append(PackageRules.sanitizeField(label)).append('\n')
                }
            }
        } catch (error: Exception) {
            val cause = (error as? InvocationTargetException)?.targetException ?: error
            "ERROR\n${cause.javaClass.simpleName}: ${cause.message}"
        }
    }

    override fun listRestorablePackagesForUser(userId: Int): String {
        enforceCaller()
        return try {
            require(userId >= 0) { "无效的用户 ID：$userId" }
            val pm = packageManager()
            val localPm = appContext.packageManager
            val infos = InstalledPackageState.getInstalledApplications(pm, userId, matchUninstalled = true)
                .filter { InstalledPackageState.isRestorable(it) }
            buildString {
                append("OK\n")
                for (info in infos) {
                    val pkg = info.packageName ?: continue
                    val label = runCatching { localPm.getApplicationLabel(info).toString() }.getOrDefault(pkg)
                    val system = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    append(pkg).append('\t')
                        .append(if (system) '1' else '0').append('\t')
                        .append(PackageRules.sanitizeField(label)).append('\n')
                }
            }
        } catch (error: Exception) {
            val cause = (error as? InvocationTargetException)?.targetException ?: error
            "ERROR\n${cause.javaClass.simpleName}: ${cause.message}"
        }
    }

    override fun isRestorableForUser(pkg: String, userId: Int): Boolean {
        enforceCaller()
        if (!PackageRules.valid(pkg) || userId < 0) return false
        return try {
            val pm = packageManager()
            InstalledPackageState.isRestorable(pm, pkg, userId)
        } catch (_: Exception) {
            false
        }
    }

    override fun getAppIcon(pkg: String, userId: Int): ByteArray? {
        enforceCaller()
        if (!PackageRules.valid(pkg) || userId < 0) return null
        return try {
            val pm = packageManager()
            val info = InstalledPackageState.getApplicationInfo(pm, pkg, userId, matchUninstalled = true) ?: return null
            val drawable = appContext.packageManager.getApplicationIcon(info)
            val bitmap = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                drawable.setBounds(0, 0, 72, 72)
                drawable.draw(canvas)
                ByteArrayOutputStream().use { bytes ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 90, bytes)
                    bytes.toByteArray()
                }
            } finally {
                bitmap.recycle()
            }
        } catch (_: Throwable) {
            null
        }
    }

    @Synchronized
    override fun uninstall(pkg: String): String = uninstallForUser(pkg, 0)

    @Synchronized
    override fun uninstallForUser(pkg: String, userId: Int): String {
        enforceCaller()
        return try {
            require(PackageRules.valid(pkg)) { "包名无效" }
            require(userId >= 0) { "无效的用户 ID：$userId" }
            val callerUserId = Binder.getCallingUid() / 100000
            if ((pkg == BuildConfig.APPLICATION_ID && userId == callerUserId) ||
                (pkg == "moe.shizuku.privileged.api" && (userId == callerUserId || userId == 0))
            ) {
                throw IllegalArgumentException("不能卸载当前运行中的本工具或 Shizuku")
            }
            val uid = Process.myUid()
            if (uid != 2000 && uid != 0) throw SecurityException("服务未取得 shell 权限")
            val pm = packageManager()
            if (!InstalledPackageState.isInstalled(pm, pkg, userId)) {
                return "ALREADY_ABSENT\n用户 $userId 未安装此应用，无需卸载。"
            }

            val descriptor = "android.content.pm.IPackageDeleteObserver2"
            val done = CountDownLatch(1)
            var result = -999
            var detail = ""

            val callback = object : Binder() {
                override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                    if (code == INTERFACE_TRANSACTION) {
                        reply?.writeString(descriptor)
                        return true
                    }
                    data.enforceInterface(descriptor)
                    if (code == 2) {
                        data.readString()
                        result = data.readInt()
                        detail = data.readString().orEmpty()
                        reply?.writeNoException()
                        done.countDown()
                        return true
                    }
                    if (code == 1) {
                        detail = "系统要求用户操作，未执行自动确认。"
                        reply?.writeNoException()
                        done.countDown()
                        return true
                    }
                    return false
                }
            }

            val observerClass = Class.forName(descriptor)
            val observer = Proxy.newProxyInstance(observerClass.classLoader, arrayOf(observerClass)) { _, method, _ ->
                if (method.name == "asBinder") callback else throw UnsupportedOperationException(method.name)
            }

            Class.forName("android.content.pm.IPackageManager")
                .getMethod(
                    "deletePackageVersioned",
                    VersionedPackage::class.java,
                    observerClass,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                )
                .invoke(pm, VersionedPackage(pkg, -1L), observer, userId, 4)

            check(done.await(25, TimeUnit.SECONDS)) { "等待卸载结果超时，请刷新列表核对应用状态。" }
            check(result == 1) { "卸载未成功，系统返回 $result；$detail" }
            check(!InstalledPackageState.isInstalled(pm, pkg, userId)) { "核对失败，用户 $userId 仍安装此包。" }
            "SUCCESS\n卸载成功，已确认用户 $userId 不再安装 $pkg。"
        } catch (error: Exception) {
            val cause = (error as? InvocationTargetException)?.targetException ?: error
            "ERROR\n${cause.javaClass.simpleName}: ${cause.message}"
        }
    }

    @Synchronized
    override fun restoreForUser(pkg: String, userId: Int): String {
        enforceCaller()
        return try {
            require(PackageRules.valid(pkg)) { "包名无效" }
            require(userId >= 0) { "无效的用户 ID：$userId" }
            val uid = Process.myUid()
            if (uid != 2000 && uid != 0) throw SecurityException("服务未取得 shell 权限")
            val pm = packageManager()
            if (InstalledPackageState.isInstalled(pm, pkg, userId)) {
                return "ALREADY_INSTALLED\n用户 $userId 已安装此应用，无需恢复。"
            }
            if (!InstalledPackageState.isRestorable(pm, pkg, userId)) {
                return "ERROR\n未在设备上找到 $pkg 的可恢复安装包。"
            }
            val result = invokeInstallExisting(pm, pkg, userId)
            check(result == 1) { "恢复未成功，系统返回 $result。" }
            check(InstalledPackageState.isInstalled(pm, pkg, userId)) { "核对失败，用户 $userId 仍未安装此包。" }
            "SUCCESS\n恢复成功，已确认用户 $userId 已重新安装 $pkg。"
        } catch (error: Exception) {
            val cause = (error as? InvocationTargetException)?.targetException ?: error
            "ERROR\n${cause.javaClass.simpleName}: ${cause.message}"
        }
    }

    private fun invokeInstallExisting(pm: Any, pkg: String, userId: Int): Int {
        val api = Class.forName("android.content.pm.IPackageManager")
        val installAllWhitelist = 0x00400000
        val installReasonUser = 4
        try {
            val method = api.getMethod(
                "installExistingPackageAsUser",
                String::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                List::class.java,
            )
            val firstTry = runCatching {
                method.invoke(pm, pkg, userId, installAllWhitelist, installReasonUser, null) as Int
            }.getOrNull()
            if (firstTry == 1) return firstTry
            return method.invoke(pm, pkg, userId, 0, installReasonUser, null) as Int
        } catch (_: NoSuchMethodException) {
            // Fall through to Android 9 signature.
        }
        try {
            val method = api.getMethod(
                "installExistingPackageAsUser",
                String::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
            return method.invoke(pm, pkg, userId, 0, installReasonUser) as Int
        } catch (_: NoSuchMethodException) {
            // Fallback to `pm install-existing` if OEM changed IPackageManager signature.
        }
        val process = ProcessBuilder("pm", "install-existing", "--user", userId.toString(), pkg)
            .redirectErrorStream(true)
            .start()
        val output = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }.trim()
        val finished = process.waitFor(25, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            throw IllegalStateException("等待恢复结果超时，请刷新列表核对应用状态。")
        }
        if (process.exitValue() == 0) return 1
        throw IllegalStateException(output.ifEmpty { "恢复命令退出码 ${process.exitValue()}" })
    }
}
