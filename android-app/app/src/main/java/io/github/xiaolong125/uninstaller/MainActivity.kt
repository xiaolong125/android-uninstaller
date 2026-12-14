package io.github.xiaolong125.uninstaller

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xiaolong125.uninstaller.ui.AppIcons
import io.github.xiaolong125.uninstaller.ui.CircleActionButton
import io.github.xiaolong125.uninstaller.ui.GradientAppTile
import io.github.xiaolong125.uninstaller.ui.LiftedCard
import io.github.xiaolong125.uninstaller.ui.LocalTaperColors
import io.github.xiaolong125.uninstaller.ui.SkyWashBackground
import io.github.xiaolong125.uninstaller.ui.UninstallerTheme
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

data class AppEntry(
    val pkg: String,
    val name: String,
    val icon: ImageBitmap?,
    val system: Boolean,
    val restorable: Boolean = false,
)

private data class SpaceApps(
    val installed: List<AppEntry>,
    val restorable: List<AppEntry>,
)

enum class AppFilter(val label: String) {
    ALL("全部"),
    USER("用户应用"),
    SYSTEM("系统应用"),
    RESTORABLE("可恢复"),
}

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val currentUserId = Process.myUid() / 100000
    private val spaceCache = HashMap<Int, SpaceApps>()

    private var service: IUninstallService? by mutableStateOf(null)
    private var shizukuAlive by mutableStateOf(false)
    private var binding by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var destroyed = false

    private val users = mutableStateListOf<PackageRules.UserProfile>()
    private var selectedUserId by mutableIntStateOf(currentUserId)
    private val apps = mutableStateListOf<AppEntry>()
    private val restorableApps = mutableStateListOf<AppEntry>()
    private var searchQuery by mutableStateOf("")
    private var appFilter by mutableStateOf(AppFilter.ALL)
    private var statusMessage by mutableStateOf("正在读取应用名称和图标…")
    private var statusError by mutableStateOf(false)
    private var logsText by mutableStateOf("")

    private var pendingConfirm by mutableStateOf<AppEntry?>(null)
    private var pendingRestoreConfirm by mutableStateOf<AppEntry?>(null)
    private var showLogsDialog by mutableStateOf(false)
    private var showInstallShizukuDialog by mutableStateOf(false)

    private lateinit var serviceArgs: Shizuku.UserServiceArgs

    private val receivedListener = Shizuku.OnBinderReceivedListener {
        mainHandler.post { updateConnectionState() }
    }

    private val deadListener = Shizuku.OnBinderDeadListener {
        mainHandler.post {
            service = null
            binding = false
            updateConnectionState()
            addLog("Shizuku 已断开，请重新启动后连接。")
        }
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, grant ->
        mainHandler.post {
            if (grant == PackageManager.PERMISSION_GRANTED) {
                connectShizuku()
            } else {
                setResult("未获 Shizuku 授权。可浏览应用；卸载需要授权。", error = true)
                updateConnectionState()
            }
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            mainHandler.post {
                if (destroyed) return@post
                binding = false
                val connected = IUninstallService.Stub.asInterface(binder)
                try {
                    val uid = connected.uid
                    if (uid != 2000 && uid != 0) throw SecurityException("服务权限异常：$uid")
                    service = connected
                    addLog("已连接卸载服务，UID=$uid")
                    loadUsers()
                    syncRestorableFromService(selectedUserId)
                } catch (e: Exception) {
                    service = null
                    setResult("连接服务失败：${e.message}", error = true)
                }
                updateConnectionState()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            mainHandler.post {
                binding = false
                service = null
                updateConnectionState()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        serviceArgs = Shizuku.UserServiceArgs(ComponentName(this, UninstallService::class.java))
            .daemon(false)
            .processNameSuffix("uninstall")
            .version(BuildConfig.VERSION_CODE)
            .tag("user0-uninstall")

        users.add(PackageRules.UserProfile(currentUserId, if (currentUserId == 0) "主用户" else "当前分身", true))

        Shizuku.addBinderReceivedListenerSticky(receivedListener)
        Shizuku.addBinderDeadListener(deadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)

        updateConnectionState()
        loadApps()

        setContent {
            UninstallerTheme {
                val visibleApps = if (appFilter == AppFilter.RESTORABLE) {
                    restorableApps.filter { app ->
                        PackageRules.matches(app.name, app.pkg, searchQuery)
                    }
                } else {
                    apps.filter { app ->
                        val matchesFilter = when (appFilter) {
                            AppFilter.ALL -> true
                            AppFilter.USER -> !app.system
                            AppFilter.SYSTEM -> app.system
                            AppFilter.RESTORABLE -> false
                        }
                        matchesFilter && PackageRules.matches(app.name, app.pkg, searchQuery)
                    }
                }
                val activeUser = users.firstOrNull { it.id == selectedUserId }
                    ?: PackageRules.UserProfile(selectedUserId, if (selectedUserId == 0) "主用户" else "分身 / 子用户", true)

                UninstallerScreen(
                    shizukuAlive = shizukuAlive,
                    serviceConnected = service != null,
                    binding = binding,
                    busy = busy,
                    users = users,
                    selectedUser = activeUser,
                    currentUserId = currentUserId,
                    visibleApps = visibleApps,
                    searchQuery = searchQuery,
                    appFilter = appFilter,
                    statusMessage = statusMessage,
                    statusError = statusError,
                    onConnectClick = ::connectShizuku,
                    onOpenShizukuClick = ::openShizuku,
                    onSelectUser = ::selectUser,
                    onSearchChange = { searchQuery = it },
                    onFilterChange = { appFilter = it },
                    onRefreshClick = ::loadApps,
                    onAppClick = { entry ->
                        if (entry.restorable) confirmRestore(entry) else confirmUninstall(entry)
                    },
                    onAppLongClick = { copyToClipboard("包名", it.pkg, "包名已复制") },
                    onShowLogs = { showLogsDialog = true },
                    isProtected = { isProtectedApp(it, selectedUserId) },
                )

                pendingConfirm?.let { targetApp ->
                    AlertDialog(
                        onDismissRequest = { pendingConfirm = null },
                        title = { Text("卸载“${targetApp.name}”？") },
                        text = {
                            Text(
                                buildString {
                                    append("目标空间：").append(activeUser.displayLabel()).append('\n')
                                    append("包名：").append(targetApp.pkg).append("\n\n")
                                    append("将卸载 ").append(activeUser.shortLabel()).append(" 下的此应用，并删除该空间内的应用数据，不影响其他空间。")
                                    if (targetApp.system) {
                                        append("\n这是系统应用，卸载可能影响系统功能；系统分区中的本体仍保留，后续可在「可恢复」列表中恢复安装。")
                                    } else {
                                        append("\n\n卸载后应用数据将被清除；仅当其他空间仍保留安装包时才可在「可恢复」中恢复。")
                                    }
                                }
                            )
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingConfirm = null }) { Text("取消") }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    pendingConfirm = null
                                    uninstall(targetApp, selectedUserId)
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LocalTaperColors.current.danger,
                                    contentColor = Color.White,
                                ),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            ) {
                                Text("确认卸载", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            }
                        },
                    )
                }

                pendingRestoreConfirm?.let { targetApp ->
                    AlertDialog(
                        onDismissRequest = { pendingRestoreConfirm = null },
                        title = { Text("恢复“${targetApp.name}”？") },
                        text = {
                            Text(
                                buildString {
                                    append("目标空间：").append(activeUser.displayLabel()).append('\n')
                                    append("包名：").append(targetApp.pkg).append("\n\n")
                                    append("将在 ").append(activeUser.shortLabel()).append(" 中重新安装设备保留的现有安装包。")
                                    if (targetApp.system) {
                                        append("\n这是系统应用，恢复后将重新出现在当前空间。")
                                    } else {
                                        append("\n这是其他空间保留的应用，恢复后将安装到当前空间。")
                                    }
                                }
                            )
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingRestoreConfirm = null }) { Text("取消") }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    pendingRestoreConfirm = null
                                    restore(targetApp, selectedUserId)
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LocalTaperColors.current.blue,
                                    contentColor = Color.White,
                                ),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            ) {
                                Text("确认恢复", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            }
                        },
                    )
                }

                if (showLogsDialog) {
                    AlertDialog(
                        onDismissRequest = { showLogsDialog = false },
                        title = { Text("执行日志") },
                        text = {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(280.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = logsText.ifEmpty { "暂无日志" },
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    )
                                }
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { copyToClipboard("卸载日志", logsText, "日志已复制") }) {
                                Text("复制")
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showLogsDialog = false }) { Text("关闭") }
                        },
                    )
                }

                if (showInstallShizukuDialog) {
                    AlertDialog(
                        onDismissRequest = { showInstallShizukuDialog = false },
                        title = { Text("需要安装 Shizuku") },
                        text = { Text("请从 Shizuku 官方网站安装，并按引导通过无线调试或电脑启动。手机重启后通常需要重新启动 Shizuku。") },
                        dismissButton = {
                            TextButton(onClick = { showInstallShizukuDialog = false }) { Text("取消") }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                showInstallShizukuDialog = false
                                runCatching {
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
                                }.onFailure {
                                    setResult("请访问 https://shizuku.rikka.app", error = true)
                                }
                            }) {
                                Text("打开官网")
                            }
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateConnectionState()
    }

    override fun onDestroy() {
        destroyed = true
        Shizuku.removeBinderReceivedListener(receivedListener)
        Shizuku.removeBinderDeadListener(deadListener)
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        runCatching { Shizuku.unbindUserService(serviceArgs, serviceConnection, false) }
        worker.shutdown()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun updateConnectionState() {
        if (destroyed) return
        shizukuAlive = Shizuku.pingBinder()
    }

    private fun isProtectedApp(pkg: String, userId: Int): Boolean {
        if (!PackageRules.valid(pkg)) return true
        if (pkg == packageName && userId == currentUserId) return true
        return pkg == "moe.shizuku.privileged.api" && (userId == currentUserId || userId == 0)
    }

    private fun openShizuku() {
        val launch = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if (launch != null) {
            startActivity(launch)
        } else {
            showInstallShizukuDialog = true
        }
    }

    private fun connectShizuku() {
        if (busy || binding) return
        try {
            if (!Shizuku.pingBinder()) {
                setResult("请先打开并启动 Shizuku，再回来连接。", error = true)
                return
            }
            if (Shizuku.isPreV11() || Shizuku.getVersion() < 13) {
                setResult("请升级到 Shizuku 13 或更新版本。", error = true)
                return
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                if (Shizuku.shouldShowRequestPermissionRationale()) {
                    setResult("请在 Shizuku 的应用管理中允许本工具使用权限。", error = true)
                    return
                }
                Shizuku.requestPermission(1)
                return
            }
            if (service != null) {
                updateConnectionState()
                return
            }
            binding = true
            updateConnectionState()
            Shizuku.bindUserService(serviceArgs, serviceConnection)
            mainHandler.postDelayed({
                if (!destroyed && binding) {
                    binding = false
                    setResult("连接服务超时，请检查 Shizuku 并重试。", error = true)
                    updateConnectionState()
                }
            }, 15000)
        } catch (e: Exception) {
            binding = false
            setResult("连接失败：${e.message}", error = true)
            updateConnectionState()
        }
    }

    private fun loadUsers() {
        val target = service ?: return
        worker.execute {
            runCatching {
                val response = target.listUsers()
                if (!response.startsWith("OK\n")) return@execute
                val loaded = PackageRules.parseSerializedUsers(response.substring(3))
                if (loaded.isEmpty()) return@execute
                mainHandler.post {
                    if (destroyed) return@post
                    users.clear()
                    users.addAll(loaded)
                    if (users.none { it.id == selectedUserId }) {
                        selectedUserId = users.first().id
                    }
                    if (users.size > 1) {
                        addLog("检测到 ${users.size} 个用户空间，可切换主用户或手机分身。")
                    }
                }
            }
        }
    }

    private fun selectUser(userId: Int) {
        if (busy || userId == selectedUserId) return
        selectedUserId = userId
        val cached = spaceCache[userId]
        if (cached != null) {
            apps.clear()
            apps.addAll(cached.installed)
            restorableApps.clear()
            restorableApps.addAll(cached.restorable)
            val label = users.firstOrNull { it.id == userId }?.shortLabel() ?: "用户 $userId"
            setResult("已切换至 $label · 缓存 ${cached.installed.size} 个应用、${cached.restorable.size} 个可恢复（点右上角可刷新）", error = false)
        } else {
            loadApps()
        }
    }

    private fun renderIcon(drawable: android.graphics.drawable.Drawable, iconSize: Int): ImageBitmap {
        val bmp = Bitmap.createBitmap(iconSize, iconSize, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, iconSize, iconSize)
        drawable.draw(Canvas(bmp))
        return bmp.asImageBitmap()
    }

    private fun loadLocalOrRemoteIcon(
        pm: PackageManager,
        pkg: String,
        iconSize: Int,
        targetService: IUninstallService?,
        targetUserId: Int,
    ): ImageBitmap? {
        val local = runCatching {
            val info = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            renderIcon(pm.getApplicationIcon(info), iconSize)
        }.getOrNull() ?: runCatching {
            renderIcon(pm.getApplicationIcon(pkg), iconSize)
        }.getOrNull()
        if (local != null) return local
        if (targetService == null) return null
        return runCatching {
            val png = targetService.getAppIcon(pkg, targetUserId)
            if (png != null && png.isNotEmpty()) {
                BitmapFactory.decodeByteArray(png, 0, png.size)?.asImageBitmap()
            } else {
                null
            }
        }.getOrNull()
    }

    private fun syncRestorableFromService(targetUserId: Int) {
        val targetService = service ?: return
        worker.execute {
            runCatching {
                val response = targetService.listRestorablePackagesForUser(targetUserId)
                if (!response.startsWith("OK\n")) return@execute
                val parsed = PackageRules.parseSerializedPackages(response.substring(3))
                val pm = packageManager
                val iconSize = (44 * resources.displayMetrics.density).toInt().coerceAtLeast(48)
                val order = Collator.getInstance()
                val currentCached = spaceCache[targetUserId]
                val installedPkgs = currentCached?.installed?.map { it.pkg }?.toHashSet().orEmpty()
                val existingByPkg = currentCached?.restorable?.associateBy { it.pkg }.orEmpty()
                val merged = LinkedHashMap<String, AppEntry>()
                for ((pkg, entry) in existingByPkg) {
                    if (pkg !in installedPkgs) merged[pkg] = entry
                }
                for (item in parsed) {
                    if (item.pkg in installedPkgs || item.pkg in merged) continue
                    val icon = loadLocalOrRemoteIcon(pm, item.pkg, iconSize, targetService, targetUserId)
                    merged[item.pkg] = AppEntry(item.pkg, item.name, icon, item.system, restorable = true)
                }
                val sorted = merged.values.sortedWith { a, b -> order.compare(a.name, b.name) }
                mainHandler.post {
                    if (destroyed) return@post
                    val latest = spaceCache[targetUserId]
                    if (latest != null) {
                        val latestInstalledPkgs = latest.installed.map { it.pkg }.toHashSet()
                        val filtered = sorted.filterNot { it.pkg in latestInstalledPkgs }
                        spaceCache[targetUserId] = latest.copy(restorable = filtered)
                        if (selectedUserId == targetUserId) {
                            restorableApps.clear()
                            restorableApps.addAll(filtered)
                        }
                    }
                }
            }
        }
    }

    private fun loadApps() {
        if (busy) return
        val targetUserId = selectedUserId
        val userLabel = users.firstOrNull { it.id == targetUserId }?.shortLabel() ?: "用户 $targetUserId"
        val targetService = service
        if (targetUserId != currentUserId && targetService == null) {
            setResult("读取 $userLabel 的应用需要先连接并授权 Shizuku。", error = true)
            return
        }
        busy = true
        setResult("正在读取 $userLabel 的应用名称和图标…", error = false)
        worker.execute {
            try {
                val pm = packageManager
                val iconSize = (44 * resources.displayMetrics.density).toInt().coerceAtLeast(48)
                val installedMap = LinkedHashMap<String, AppEntry>()
                val restorableMap = LinkedHashMap<String, AppEntry>()
                if (targetUserId == currentUserId) {
                    for (info in pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)) {
                        val isInstalled = (info.flags and ApplicationInfo.FLAG_INSTALLED) != 0
                        val isRestorable = !isInstalled && InstalledPackageState.isRestorable(info)
                        if (!isInstalled && !isRestorable) continue
                        val name = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(info.packageName)
                        val icon = runCatching { renderIcon(pm.getApplicationIcon(info), iconSize) }.getOrNull()
                        val system = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                        if (isInstalled) {
                            installedMap[info.packageName] = AppEntry(info.packageName, name, icon, system, restorable = false)
                        } else {
                            restorableMap[info.packageName] = AppEntry(info.packageName, name, icon, system, restorable = true)
                        }
                    }
                    if (targetService != null) {
                        runCatching {
                            val response = targetService.listRestorablePackagesForUser(targetUserId)
                            if (response.startsWith("OK\n")) {
                                for (item in PackageRules.parseSerializedPackages(response.substring(3))) {
                                    if (item.pkg in installedMap || item.pkg in restorableMap) continue
                                    val icon = loadLocalOrRemoteIcon(pm, item.pkg, iconSize, targetService, targetUserId)
                                    restorableMap[item.pkg] = AppEntry(item.pkg, item.name, icon, item.system, restorable = true)
                                }
                            }
                        }
                    }
                } else {
                    val response = targetService!!.listPackagesForUser(targetUserId)
                    if (!response.startsWith("OK\n")) {
                        val err = response.substringAfter('\n', "无法读取该空间应用列表")
                        error(err)
                    }
                    for (item in PackageRules.parseSerializedPackages(response.substring(3))) {
                        val icon = loadLocalOrRemoteIcon(pm, item.pkg, iconSize, targetService, targetUserId)
                        installedMap[item.pkg] = AppEntry(item.pkg, item.name, icon, item.system, restorable = false)
                    }
                    runCatching {
                        val restorableResponse = targetService.listRestorablePackagesForUser(targetUserId)
                        if (restorableResponse.startsWith("OK\n")) {
                            for (item in PackageRules.parseSerializedPackages(restorableResponse.substring(3))) {
                                if (item.pkg in installedMap || item.pkg in restorableMap) continue
                                val icon = loadLocalOrRemoteIcon(pm, item.pkg, iconSize, targetService, targetUserId)
                                restorableMap[item.pkg] = AppEntry(item.pkg, item.name, icon, item.system, restorable = true)
                            }
                        }
                    }
                }
                for (pkg in installedMap.keys) {
                    restorableMap.remove(pkg)
                }
                val order = Collator.getInstance()
                val installed = installedMap.values.sortedWith { a, b -> order.compare(a.name, b.name) }
                val restorable = restorableMap.values.sortedWith { a, b -> order.compare(a.name, b.name) }
                mainHandler.post {
                    if (destroyed) return@post
                    spaceCache[targetUserId] = SpaceApps(installed = installed, restorable = restorable)
                    if (selectedUserId == targetUserId) {
                        apps.clear()
                        apps.addAll(installed)
                        restorableApps.clear()
                        restorableApps.addAll(restorable)
                    }
                    busy = false
                    setResult("已读取 $userLabel 共 ${installed.size} 个应用、${restorable.size} 个可恢复", error = false)
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (!destroyed) {
                        busy = false
                        setResult("读取失败：${e.message}", error = true)
                    }
                }
            }
        }
    }

    private fun confirmUninstall(app: AppEntry) {
        if (busy) return
        if (isProtectedApp(app.pkg, selectedUserId)) {
            setResult("此应用不能通过本工具卸载。", error = true)
            return
        }
        if (service == null || !Shizuku.pingBinder()) {
            setResult("请先连接并授权 Shizuku。", error = true)
            return
        }
        pendingConfirm = app
    }

    private fun confirmRestore(app: AppEntry) {
        if (busy) return
        if (service == null || !Shizuku.pingBinder()) {
            setResult("恢复应用需要先连接并授权 Shizuku。", error = true)
            return
        }
        pendingRestoreConfirm = app
    }

    private fun uninstall(app: AppEntry, targetUserId: Int) {
        val target = service ?: return
        if (busy) return
        val space = users.firstOrNull { it.id == targetUserId }?.shortLabel() ?: "用户 $targetUserId"
        busy = true
        setResult("正在卸载并核对（$space）：${app.name}\n${app.pkg}", error = false)
        worker.execute {
            val response = try {
                target.uninstallForUser(app.pkg, targetUserId)
            } catch (e: Exception) {
                "ERROR\n服务已断开或调用失败，请刷新核对应用状态：${e.message}"
            }
            val ok = response.startsWith("SUCCESS\n") || response.startsWith("ALREADY_ABSENT\n")
            val nowRestorable = if (ok) {
                runCatching { target.isRestorableForUser(app.pkg, targetUserId) }.getOrDefault(app.system)
            } else {
                false
            }
            val order = Collator.getInstance()
            mainHandler.post {
                if (destroyed) return@post
                if (ok) {
                    val prev = spaceCache[targetUserId] ?: SpaceApps(apps.toList(), restorableApps.toList())
                    val updatedInstalled = prev.installed.filterNot { it.pkg == app.pkg }
                    val updatedRestorable = if (nowRestorable) {
                        (prev.restorable.filterNot { it.pkg == app.pkg } + app.copy(restorable = true))
                            .sortedWith { a, b -> order.compare(a.name, b.name) }
                    } else {
                        prev.restorable
                    }
                    spaceCache[targetUserId] = SpaceApps(updatedInstalled, updatedRestorable)
                    if (selectedUserId == targetUserId) {
                        apps.clear()
                        apps.addAll(updatedInstalled)
                        restorableApps.clear()
                        restorableApps.addAll(updatedRestorable)
                    }
                }
                busy = false
                val message = if ('\n' in response) response.substringAfter('\n') else response
                setResult(message, error = !ok)
            }
        }
    }

    private fun restore(app: AppEntry, targetUserId: Int) {
        val target = service ?: return
        if (busy) return
        val space = users.firstOrNull { it.id == targetUserId }?.shortLabel() ?: "用户 $targetUserId"
        busy = true
        setResult("正在恢复并核对（$space）：${app.name}\n${app.pkg}", error = false)
        worker.execute {
            val response = try {
                target.restoreForUser(app.pkg, targetUserId)
            } catch (e: Exception) {
                "ERROR\n服务已断开或调用失败，请刷新核对应用状态：${e.message}"
            }
            val ok = response.startsWith("SUCCESS\n") || response.startsWith("ALREADY_INSTALLED\n")
            val order = Collator.getInstance()
            mainHandler.post {
                if (destroyed) return@post
                if (ok) {
                    val prev = spaceCache[targetUserId] ?: SpaceApps(apps.toList(), restorableApps.toList())
                    val updatedRestorable = prev.restorable.filterNot { it.pkg == app.pkg }
                    val updatedInstalled = (prev.installed.filterNot { it.pkg == app.pkg } + app.copy(restorable = false))
                        .sortedWith { a, b -> order.compare(a.name, b.name) }
                    spaceCache[targetUserId] = SpaceApps(updatedInstalled, updatedRestorable)
                    if (selectedUserId == targetUserId) {
                        apps.clear()
                        apps.addAll(updatedInstalled)
                        restorableApps.clear()
                        restorableApps.addAll(updatedRestorable)
                    }
                }
                busy = false
                val message = if ('\n' in response) response.substringAfter('\n') else response
                setResult(message, error = !ok)
            }
        }
    }

    private fun copyToClipboard(label: String, value: String, toastMessage: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(this, toastMessage, Toast.LENGTH_SHORT).show()
    }

    private fun setResult(message: String, error: Boolean) {
        statusMessage = message
        statusError = error
        addLog(message)
    }

    private fun addLog(line: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date())
        val updated = "$logsText$time  $line\n"
        logsText = if (updated.length > 20000) updated.takeLast(16000) else updated
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UninstallerScreen(
    shizukuAlive: Boolean,
    serviceConnected: Boolean,
    binding: Boolean,
    busy: Boolean,
    users: List<PackageRules.UserProfile>,
    selectedUser: PackageRules.UserProfile,
    currentUserId: Int,
    visibleApps: List<AppEntry>,
    searchQuery: String,
    appFilter: AppFilter,
    statusMessage: String,
    statusError: Boolean,
    onConnectClick: () -> Unit,
    onOpenShizukuClick: () -> Unit,
    onSelectUser: (Int) -> Unit,
    onSearchChange: (String) -> Unit,
    onFilterChange: (AppFilter) -> Unit,
    onRefreshClick: () -> Unit,
    onAppClick: (AppEntry) -> Unit,
    onAppLongClick: (AppEntry) -> Unit,
    onShowLogs: () -> Unit,
    isProtected: (String) -> Boolean,
) {
    val focusManager = LocalFocusManager.current
    val colors = LocalTaperColors.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val isCloneSpace = selectedUser.id != 0
    val showUserSpaces = users.size > 1 || currentUserId != 0
    val filterBarIndex = if (showUserSpaces) 4 else 3
    val listState = rememberLazyListState()
    val filterScrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    val isFilterPinned by remember(listState, filterBarIndex) {
        derivedStateOf {
            listState.firstVisibleItemIndex >= filterBarIndex
        }
    }
    val handleFilterSelect: (AppFilter) -> Unit = { filter ->
        onFilterChange(filter)
        if (isFilterPinned) {
            coroutineScope.launch {
                listState.scrollToItem(filterBarIndex)
            }
        }
    }

    SkyWashBackground {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 18.dp,
                    end = 18.dp,
                    top = statusBarTop + 8.dp,
                    bottom = navBarBottom + 24.dp,
                ),
            ) {
                // 1. Sky Header
                item(key = "header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "卸载助手",
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp,
                                color = colors.ink,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(
                                            color = when {
                                                serviceConnected -> colors.mint
                                                shizukuAlive -> colors.amber
                                                else -> colors.tertiary
                                            },
                                            shape = CircleShape,
                                        ),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = when {
                                        serviceConnected -> "Shizuku 已连接 · ${selectedUser.shortLabel()}"
                                        binding -> "正在连接 Shizuku 服务…"
                                        shizukuAlive -> "Shizuku 已运行 · 等待授权"
                                        else -> "Shizuku 未运行 · 仅浏览"
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.text.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        CircleActionButton(
                            icon = Icons.Outlined.Refresh,
                            contentDescription = "刷新列表",
                            enabled = !busy,
                            tint = colors.blue,
                            onClick = onRefreshClick,
                        )
                        CircleActionButton(
                            icon = AppIcons.Terminal,
                            contentDescription = "执行日志",
                            onClick = onShowLogs,
                        )
                    }
                }

                // 2. Hero Shizuku Connection Card
                item(key = "shizuku_card") {
                    LiftedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GradientAppTile(
                                    icon = AppIcons.Shield,
                                    size = 42.dp,
                                    warm = !serviceConnected && shizukuAlive,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = when {
                                            !shizukuAlive -> "Shizuku 未运行"
                                            binding -> "正在连接卸载服务…"
                                            serviceConnected -> "已连接卸载服务"
                                            else -> "Shizuku 待连接授权"
                                        },
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.ink,
                                    )
                                    Text(
                                        text = if (serviceConnected) {
                                            "当前目标：${selectedUser.displayLabel()}"
                                        } else {
                                            "授权后可卸载或恢复主用户及手机分身应用"
                                        },
                                        fontSize = 13.sp,
                                        color = colors.secondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (serviceConnected) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .clip(CircleShape)
                                            .background(colors.mint.copy(alpha = if (colors.isDark) 0.22f else 0.14f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "已授权 · 可卸载 / 恢复",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.mint,
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .shadow(
                                                elevation = if (busy || binding) 0.dp else 8.dp,
                                                shape = CircleShape,
                                                ambientColor = colors.blue.copy(alpha = 0.28f),
                                                spotColor = colors.blue.copy(alpha = 0.28f),
                                            )
                                            .clip(CircleShape)
                                            .background(colors.blue.copy(alpha = if (busy || binding) 0.45f else 1f))
                                            .clickable(
                                                enabled = !busy && !binding,
                                                role = Role.Button,
                                                onClick = onConnectClick,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = if (binding) "连接中…" else "连接 / 授权",
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(CircleShape)
                                        .background(colors.surfaceMuted)
                                        .border(1.dp, colors.hairline, CircleShape)
                                        .clickable(role = Role.Button, onClick = onOpenShizukuClick)
                                        .padding(horizontal = 18.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "打开 Shizuku",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.ink,
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Multi-user / Phone Clone Space Switcher Pills
                if (showUserSpaces) {
                    item(key = "user_spaces") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            users.forEach { user ->
                                val selected = user.id == selectedUser.id
                                val isClone = user.id != 0
                                val accent = if (isClone) colors.amber else colors.blue
                                val fillColor = when {
                                    selected && isClone -> colors.amber.copy(alpha = if (colors.isDark) 0.26f else 0.20f)
                                    selected -> colors.blueWash
                                    else -> colors.surface
                                }
                                Row(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(CircleShape)
                                        .background(fillColor)
                                        .border(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) accent.copy(alpha = 0.85f) else colors.hairline,
                                            shape = CircleShape,
                                        )
                                        .clickable(enabled = !busy, role = Role.Tab) { onSelectUser(user.id) }
                                        .padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isClone) AppIcons.People else Icons.Outlined.Person,
                                        contentDescription = null,
                                        tint = if (selected) accent else colors.secondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = user.displayLabel(),
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected && !isClone) colors.blue else colors.ink,
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Search & Status Card
                item(key = "search_card") {
                    Spacer(modifier = Modifier.height(14.dp))
                    LiftedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            TextField(
                                value = searchQuery,
                                onValueChange = onSearchChange,
                                placeholder = {
                                    Text("搜索应用名称或包名", color = colors.secondary, fontSize = 15.sp)
                                },
                                singleLine = true,
                                leadingIcon = {
                                    Icon(Icons.Outlined.Search, contentDescription = null, tint = colors.secondary)
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { onSearchChange("") }) {
                                            Icon(Icons.Outlined.Clear, contentDescription = "清空搜索", tint = colors.secondary)
                                        }
                                    }
                                },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                                shape = RoundedCornerShape(14.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = colors.surfaceMuted,
                                    unfocusedContainerColor = colors.surfaceMuted,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    focusedTextColor = colors.ink,
                                    unfocusedTextColor = colors.ink,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            Text(
                                text = statusMessage,
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp,
                                color = if (statusError) colors.danger else colors.secondary,
                            )

                            if (busy) {
                                Spacer(modifier = Modifier.height(10.dp))
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape),
                                    color = colors.blue,
                                    trackColor = colors.blueWash,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                // 5. Filter Bar (pins as an overlay at the top once scrolled past)
                item(key = "filter_bar") {
                    FilterBarCard(
                        appFilter = appFilter,
                        scrollState = filterScrollState,
                        onFilterSelect = handleFilterSelect,
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(if (isFilterPinned) 0f else 1f),
                    )
                }

                // 5. Section Heading
                item(key = "list_heading") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp, bottom = 10.dp, start = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = when {
                                appFilter == AppFilter.RESTORABLE && isCloneSpace -> "${selectedUser.shortLabel()} 可恢复应用"
                                appFilter == AppFilter.RESTORABLE -> "可恢复应用"
                                isCloneSpace -> "${selectedUser.shortLabel()} 应用"
                                else -> "全部应用"
                            },
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.ink,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "长按可复制包名",
                            fontSize = 12.sp,
                            color = colors.secondary,
                        )
                    }
                }

                // 6. Grouped App List or Empty Card
                if (!busy && visibleApps.isEmpty()) {
                    item(key = "empty_card") {
                        val isRestorableTab = appFilter == AppFilter.RESTORABLE
                        LiftedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 36.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                GradientAppTile(
                                    icon = if (isRestorableTab && searchQuery.isBlank()) AppIcons.Restore else Icons.Outlined.Search,
                                    size = 52.dp,
                                    warm = isCloneSpace && !isRestorableTab,
                                    mint = isRestorableTab,
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = when {
                                        isRestorableTab && searchQuery.isNotBlank() -> "没有匹配的可恢复应用"
                                        isRestorableTab -> "暂无可恢复的应用"
                                        else -> "没有匹配的应用"
                                    },
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.ink,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = when {
                                        isRestorableTab && searchQuery.isNotBlank() -> "试试其他名称或包名"
                                        isRestorableTab -> "在当前空间卸载系统应用或保留安装包的应用后，会显示在这里"
                                        else -> "试试其他名称、包名或筛选条件"
                                    },
                                    fontSize = 13.5.sp,
                                    color = colors.secondary,
                                )
                            }
                        }
                    }
                } else {
                    itemsIndexed(visibleApps, key = { _, entry -> "${entry.restorable}:${entry.pkg}" }) { index, entry ->
                        val isFirst = index == 0
                        val isLast = index == visibleApps.lastIndex
                        val shape = RoundedCornerShape(
                            topStart = if (isFirst) 18.dp else 0.dp,
                            topEnd = if (isFirst) 18.dp else 0.dp,
                            bottomStart = if (isLast) 18.dp else 0.dp,
                            bottomEnd = if (isLast) 18.dp else 0.dp,
                        )
                        val protectedApp = !entry.restorable && isProtected(entry.pkg)
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = shape,
                            color = colors.surface,
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 72.dp)
                                        .combinedClickable(
                                            enabled = !busy,
                                            onClick = { onAppClick(entry) },
                                            onLongClick = { onAppLongClick(entry) },
                                        )
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (entry.icon != null) {
                                        Image(
                                            bitmap = entry.icon,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(11.dp)),
                                        )
                                    } else {
                                        GradientAppTile(
                                            icon = when {
                                                entry.restorable -> AppIcons.Restore
                                                protectedApp -> AppIcons.Shield
                                                else -> Icons.Outlined.Delete
                                            },
                                            size = 44.dp,
                                            warm = !entry.restorable && entry.system,
                                            mint = entry.restorable,
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.name,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = entry.pkg,
                                            fontSize = 12.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = colors.secondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(horizontalAlignment = Alignment.End) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(
                                                    when {
                                                        entry.restorable -> colors.mint.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
                                                        protectedApp -> colors.surfaceMuted
                                                        entry.system -> colors.amber.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
                                                        else -> colors.blueWash
                                                    }
                                                )
                                                .padding(horizontal = 8.dp, vertical = 3.dp),
                                        ) {
                                            Text(
                                                text = when {
                                                    entry.restorable -> "可恢复"
                                                    protectedApp -> "受保护"
                                                    entry.system -> "系统"
                                                    else -> "用户"
                                                },
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = when {
                                                    entry.restorable -> colors.mint
                                                    protectedApp -> colors.secondary
                                                    entry.system -> colors.amber
                                                    else -> colors.tick
                                                },
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Icon(
                                            imageVector = when {
                                                entry.restorable -> AppIcons.Restore
                                                protectedApp -> AppIcons.Shield
                                                else -> Icons.Outlined.Delete
                                            },
                                            contentDescription = null,
                                            tint = when {
                                                entry.restorable -> colors.mint
                                                protectedApp -> colors.tertiary
                                                else -> colors.secondary
                                            },
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                if (!isLast) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                                        thickness = 1.dp,
                                        color = colors.hairline,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isFilterPinned) {
                val skyGradientHeightPx = with(LocalDensity.current) { 420.dp.toPx() }
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(statusBarTop + 8.dp)
                            .background(
                                Brush.verticalGradient(
                                    0.0f to colors.skyTop,
                                    0.42f to colors.skyMid,
                                    1.0f to colors.canvas,
                                    startY = 0f,
                                    endY = skyGradientHeightPx,
                                ),
                            ),
                    )
                    FilterBarCard(
                        appFilter = appFilter,
                        scrollState = filterScrollState,
                        onFilterSelect = handleFilterSelect,
                        modifier = Modifier
                            .widthIn(max = 760.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterBarCard(
    appFilter: AppFilter,
    scrollState: ScrollState,
    onFilterSelect: (AppFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalTaperColors.current
    LiftedCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppFilter.entries.forEach { filter ->
                val selected = appFilter == filter
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 42.dp)
                        .clip(CircleShape)
                        .background(if (selected) colors.blueWash else colors.surfaceMuted)
                        .border(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) colors.blue.copy(alpha = 0.7f) else colors.hairline,
                            shape = CircleShape,
                        )
                        .clickable(role = Role.Tab) { onFilterSelect(filter) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = filter.label,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) colors.blue else colors.text,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun UninstallerPreviewLight() {
    UninstallerTheme(darkTheme = false) {
        UninstallerScreen(
            shizukuAlive = true,
            serviceConnected = true,
            binding = false,
            busy = false,
            users = listOf(
                PackageRules.UserProfile(0, "主用户", true),
                PackageRules.UserProfile(999, "XSpace", true),
            ),
            selectedUser = PackageRules.UserProfile(0, "主用户", true),
            currentUserId = 0,
            visibleApps = listOf(
                AppEntry("com.tencent.mm", "微信", null, system = false),
                AppEntry("com.mobiletools.systemhelper", "systemHelper", null, system = true),
            ),
            searchQuery = "",
            appFilter = AppFilter.ALL,
            statusMessage = "已读取 用户 0 共 2 个应用 · 点按卸载",
            statusError = false,
            onConnectClick = {},
            onOpenShizukuClick = {},
            onSelectUser = {},
            onSearchChange = {},
            onFilterChange = {},
            onRefreshClick = {},
            onAppClick = {},
            onAppLongClick = {},
            onShowLogs = {},
            isProtected = { false },
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun UninstallerPreviewDark() {
    UninstallerTheme(darkTheme = true) {
        UninstallerScreen(
            shizukuAlive = true,
            serviceConnected = false,
            binding = false,
            busy = false,
            users = listOf(
                PackageRules.UserProfile(0, "主用户", true),
                PackageRules.UserProfile(999, "XSpace", true),
            ),
            selectedUser = PackageRules.UserProfile(999, "XSpace", true),
            currentUserId = 0,
            visibleApps = listOf(
                AppEntry("com.tencent.mm", "微信", null, system = false),
            ),
            searchQuery = "",
            appFilter = AppFilter.ALL,
            statusMessage = "Shizuku 已运行 · 请连接授权",
            statusError = false,
            onConnectClick = {},
            onOpenShizukuClick = {},
            onSelectUser = {},
            onSearchChange = {},
            onFilterChange = {},
            onRefreshClick = {},
            onAppClick = {},
            onAppLongClick = {},
            onShowLogs = {},
            isProtected = { false },
        )
    }
}
