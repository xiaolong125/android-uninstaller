package io.github.xiaolong125.uninstaller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageRulesTest {
    @Test
    fun searchesChineseName() {
        assertTrue(PackageRules.matches("微信输入法", "com.tencent.wetype", "微信"))
    }

    @Test
    fun searchesEnglishIgnoringCase() {
        assertTrue(PackageRules.matches("Google Play Store", "com.android.vending", " PLAY STORE "))
    }

    @Test
    fun searchesPackage() {
        assertTrue(PackageRules.matches("相册", "com.google.android.apps.photos", "APPS.PHOTOS"))
    }

    @Test
    fun emptyQueryShowsApps() {
        assertTrue(PackageRules.matches("应用", "com.example.app", "  "))
    }

    @Test
    fun rejectsShellInjection() {
        assertFalse(PackageRules.valid("com.example.app; rm -rf /"))
        assertFalse(PackageRules.valid("com.app\nother"))
        assertFalse(PackageRules.valid("android"))
        assertFalse(PackageRules.valid(null))
    }

    @Test
    fun checksExactPackage() {
        assertFalse(PackageRules.containsExact("package:com.example.app.extra\n", "com.example.app"))
        assertTrue(PackageRules.containsExact("package:com.example.app\r\npackage:com.other.app", "com.example.app"))
    }

    @Test
    fun parsesPmUsers() {
        val users = PackageRules.parsePmUsers(
            "Users:\n\tUserInfo{0:机主:c13} running\n\tUserInfo{10:手机分身:10} running\n\tUserInfo{999:XSpace:800010}\n",
        )
        assertEquals(3, users.size)
        assertEquals(0, users[0].id)
        assertTrue(users[0].running)
        assertEquals(10, users[1].id)
        assertEquals("手机分身", users[1].cleanName)
        assertEquals("用户 10（手机分身）", users[1].shortLabel())
        assertEquals(999, users[2].id)
        assertFalse(users[2].running)
    }

    @Test
    fun parsesSerializedUsers() {
        val users = PackageRules.parseSerializedUsers("10\t手机分身\t1\n0\t机主\t1\n")
        assertEquals(2, users.size)
        assertEquals(0, users[0].id)
        assertEquals(10, users[1].id)
    }

    @Test
    fun identifiesRestorablePackages() {
        val systemFlag = 1
        assertTrue(PackageRules.isRestorable(systemFlag, "/system/priv-app/Browser/Browser.apk"))
        assertTrue(PackageRules.isRestorable(0, "/data/app/com.example.app/base.apk"))
        assertFalse(PackageRules.isRestorable(PackageRules.FLAG_INSTALLED or systemFlag, "/system/app/A/A.apk"))
        assertFalse(PackageRules.isRestorable(PackageRules.FLAG_IS_DATA_ONLY, "/data/app/com.example.app/base.apk"))
        assertFalse(PackageRules.isRestorable(systemFlag, null))
        assertFalse(PackageRules.isRestorable(systemFlag, "   "))
    }

    @Test
    fun parsesSerializedPackages() {
        val items = PackageRules.parseSerializedPackages(
            "com.example.sys\t1\t系统工具\ncom.example.user\t0\t\ninvalid_line\n",
        )
        assertEquals(2, items.size)
        assertEquals("com.example.sys", items[0].pkg)
        assertTrue(items[0].system)
        assertEquals("系统工具", items[0].name)
        assertEquals("com.example.user", items[1].pkg)
        assertFalse(items[1].system)
        assertEquals("com.example.user", items[1].name)
    }

    @Test
    fun restorableFilterPlacedRightOfSystem() {
        val filters = AppFilter.entries
        val systemIndex = filters.indexOf(AppFilter.SYSTEM)
        assertEquals(systemIndex + 1, filters.indexOf(AppFilter.RESTORABLE))
        assertEquals("可恢复", AppFilter.RESTORABLE.label)
    }
}
