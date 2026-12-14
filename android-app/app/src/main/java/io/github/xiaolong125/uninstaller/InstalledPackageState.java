package io.github.xiaolong125.uninstaller;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

/** Queries the exact package and user; OEM command-line lists may omit installed packages. */
public final class InstalledPackageState {
    private InstalledPackageState() {}

    public static boolean isInstalled(Object packageManager, String pkg) throws Exception {
        return isInstalled(packageManager, pkg, 0);
    }

    public static boolean isInstalled(Object packageManager, String pkg, int userId) throws Exception {
        ApplicationInfo info = getApplicationInfo(packageManager, pkg, userId, true);
        if (info == null) return false;
        if (!pkg.equals(info.packageName)) throw new IllegalStateException("系统返回的包名与查询目标不一致");
        return (info.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
    }

    public static ApplicationInfo getApplicationInfo(Object packageManager, String pkg, int userId, boolean matchUninstalled) throws Exception {
        Class<?> api = Class.forName("android.content.pm.IPackageManager");
        Method query;
        Object flags;
        int rawFlags = matchUninstalled ? PackageManager.MATCH_UNINSTALLED_PACKAGES : 0;
        try {
            query = api.getMethod("getApplicationInfo", String.class, long.class, int.class);
            flags = Long.valueOf(rawFlags);
        } catch (NoSuchMethodException olderApi) {
            query = api.getMethod("getApplicationInfo", String.class, int.class, int.class);
            flags = Integer.valueOf(rawFlags);
        }
        // Include retained system APKs, but distinguish their per-user installed flag.
        // Query failures propagate: an unreadable state must never count as successful removal.
        return (ApplicationInfo) query.invoke(packageManager, pkg, flags, userId);
    }

    @SuppressWarnings("unchecked")
    public static List<ApplicationInfo> getInstalledApplications(Object packageManager, int userId) throws Exception {
        Class<?> api = Class.forName("android.content.pm.IPackageManager");
        Object slice;
        try {
            Method query = api.getMethod("getInstalledApplications", long.class, int.class);
            slice = query.invoke(packageManager, 0L, userId);
        } catch (NoSuchMethodException olderApi) {
            Method query = api.getMethod("getInstalledApplications", int.class, int.class);
            slice = query.invoke(packageManager, 0, userId);
        }
        if (slice == null) return Collections.emptyList();
        List<ApplicationInfo> list = (List<ApplicationInfo>) slice.getClass().getMethod("getList").invoke(slice);
        return list == null ? Collections.emptyList() : list;
    }
}
