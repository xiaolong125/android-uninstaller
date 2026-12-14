package io.github.xiaolong125.uninstaller;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.VersionedPackage;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.lang.reflect.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

/** Runs only inside the Shizuku shell process, never as an exported Android service. */
public final class UninstallService extends IUninstallService.Stub {
    private final Context appContext;
    private final int ownerAppId;
    public UninstallService(Context context) throws Exception {
        appContext = context;
        ownerAppId = context.getPackageManager().getApplicationInfo(BuildConfig.APPLICATION_ID, 0).uid % 100000;
    }
    private void enforceCaller() {
        int uid = Binder.getCallingUid();
        int appId = uid % 100000;
        if (appId != ownerAppId && uid != 2000 && uid != 0) throw new SecurityException("调用方未获授权");
    }
    @Override public int getUid() { enforceCaller(); return android.os.Process.myUid(); }
    @Override public void destroy() { enforceCaller(); System.exit(0); }
    private Object packageManager() throws Exception {
        Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "package");
        return Class.forName("android.content.pm.IPackageManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
    }
    private Object userManager() throws Exception {
        Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "user");
        return Class.forName("android.os.IUserManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
    }
    @Override public String listUsers() {
        enforceCaller();
        try {
            ArrayList<PackageRules.UserProfile> users = new ArrayList<>();
            try {
                Object um = userManager();
                Class<?> api = Class.forName("android.os.IUserManager");
                List<?> raw;
                try {
                    raw = (List<?>) api.getMethod("getUsers", boolean.class, boolean.class, boolean.class).invoke(um, true, true, true);
                } catch (NoSuchMethodException older) {
                    raw = (List<?>) api.getMethod("getUsers", boolean.class).invoke(um, true);
                }
                Method isRunning = null;
                try { isRunning = api.getMethod("isUserRunning", int.class); } catch (NoSuchMethodException ignored) {}
                if (raw != null) {
                    for (Object info : raw) {
                        int id = info.getClass().getField("id").getInt(info);
                        String name = (String) info.getClass().getField("name").get(info);
                        boolean running = false;
                        if (isRunning != null) {
                            try { running = Boolean.TRUE.equals(isRunning.invoke(um, id)); } catch (Exception ignored) {}
                        }
                        users.add(new PackageRules.UserProfile(id, name, running));
                    }
                }
            } catch (Exception ignored) {
                // Fallback to `pm list users` if IUserManager signature differs on this OEM.
            }
            if (users.isEmpty()) {
                Process process = Runtime.getRuntime().exec(new String[]{"pm", "list", "users"});
                StringBuilder out = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) out.append(line).append('\n');
                }
                process.waitFor(5, TimeUnit.SECONDS);
                users.addAll(PackageRules.parsePmUsers(out.toString()));
            }
            if (users.isEmpty()) {
                users.add(new PackageRules.UserProfile(0, "主用户", true));
            }
            StringBuilder sb = new StringBuilder("OK\n");
            for (PackageRules.UserProfile u : users) {
                sb.append(u.id).append('\t').append(PackageRules.sanitizeField(u.name)).append('\t').append(u.running ? '1' : '0').append('\n');
            }
            return sb.toString();
        } catch (Exception error) {
            Throwable cause = error instanceof InvocationTargetException ? ((InvocationTargetException) error).getTargetException() : error;
            return "ERROR\n" + cause.getClass().getSimpleName() + ": " + cause.getMessage();
        }
    }
    @Override public String listPackagesForUser(int userId) {
        enforceCaller();
        try {
            if (userId < 0) throw new IllegalArgumentException("无效的用户 ID：" + userId);
            Object pm = packageManager();
            PackageManager localPm = appContext.getPackageManager();
            List<ApplicationInfo> infos = InstalledPackageState.getInstalledApplications(pm, userId);
            StringBuilder sb = new StringBuilder("OK\n");
            for (ApplicationInfo info : infos) {
                if (info == null || info.packageName == null) continue;
                String label;
                try { label = localPm.getApplicationLabel(info).toString(); } catch (Exception e) { label = info.packageName; }
                boolean system = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                sb.append(info.packageName).append('\t').append(system ? '1' : '0').append('\t').append(PackageRules.sanitizeField(label)).append('\n');
            }
            return sb.toString();
        } catch (Exception error) {
            Throwable cause = error instanceof InvocationTargetException ? ((InvocationTargetException) error).getTargetException() : error;
            return "ERROR\n" + cause.getClass().getSimpleName() + ": " + cause.getMessage();
        }
    }
    @Override public byte[] getAppIcon(String pkg, int userId) {
        enforceCaller();
        if (!PackageRules.valid(pkg) || userId < 0) return null;
        try {
            Object pm = packageManager();
            ApplicationInfo info = InstalledPackageState.getApplicationInfo(pm, pkg, userId, false);
            if (info == null) return null;
            Drawable drawable = appContext.getPackageManager().getApplicationIcon(info);
            Bitmap bitmap = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888);
            try {
                Canvas canvas = new Canvas(bitmap);
                drawable.setBounds(0, 0, 72, 72);
                drawable.draw(canvas);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                bitmap.compress(Bitmap.CompressFormat.PNG, 90, bytes);
                return bytes.toByteArray();
            } finally {
                bitmap.recycle();
            }
        } catch (Exception ignored) {
            return null;
        }
    }
    @Override public synchronized String uninstall(String pkg) {
        return uninstallForUser(pkg, 0);
    }
    @Override public synchronized String uninstallForUser(String pkg, int userId) {
        enforceCaller();
        try {
            if (!PackageRules.valid(pkg)) throw new IllegalArgumentException("包名无效");
            if (userId < 0) throw new IllegalArgumentException("无效的用户 ID：" + userId);
            int callerUserId = Binder.getCallingUid() / 100000;
            if ((pkg.equals(BuildConfig.APPLICATION_ID) && userId == callerUserId)
                || (pkg.equals("moe.shizuku.privileged.api") && (userId == callerUserId || userId == 0))) {
                throw new IllegalArgumentException("不能卸载当前运行中的本工具或 Shizuku");
            }
            int uid = android.os.Process.myUid();
            if (uid != 2000 && uid != 0) throw new SecurityException("服务未取得 shell 权限");
            Object pm = packageManager();
            if (!InstalledPackageState.isInstalled(pm, pkg, userId)) return "ALREADY_ABSENT\n用户 " + userId + " 未安装此应用，无需卸载。";
            final String descriptor = "android.content.pm.IPackageDeleteObserver2";
            final CountDownLatch done = new CountDownLatch(1);
            final int[] result = {-999};
            final String[] detail = {""};
            Binder callback = new Binder() {
                @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                    if (code == IBinder.INTERFACE_TRANSACTION) { if (reply != null) reply.writeString(descriptor); return true; }
                    data.enforceInterface(descriptor);
                    if (code == 2) {
                        data.readString(); result[0] = data.readInt(); detail[0] = data.readString();
                        if (reply != null) reply.writeNoException(); done.countDown(); return true;
                    }
                    if (code == 1) { detail[0] = "系统要求用户操作，未执行自动确认。"; if (reply != null) reply.writeNoException(); done.countDown(); return true; }
                    return false;
                }
            };
            Class<?> observerClass = Class.forName(descriptor);
            Object observer = Proxy.newProxyInstance(observerClass.getClassLoader(), new Class<?>[]{observerClass}, (proxy, method, values) -> {
                if (method.getName().equals("asBinder")) return callback;
                throw new UnsupportedOperationException(method.getName());
            });
            Class.forName("android.content.pm.IPackageManager").getMethod("deletePackageVersioned", VersionedPackage.class, observerClass, int.class, int.class)
                .invoke(pm, new VersionedPackage(pkg, -1L), observer, userId, 4);
            if (!done.await(25, TimeUnit.SECONDS)) throw new IllegalStateException("等待卸载结果超时，请刷新列表核对应用状态。");
            if (result[0] != 1) throw new IllegalStateException("卸载未成功，系统返回 " + result[0] + "；" + detail[0]);
            if (InstalledPackageState.isInstalled(pm, pkg, userId)) throw new IllegalStateException("核对失败，用户 " + userId + " 仍安装此包。");
            return "SUCCESS\n卸载成功，已确认用户 " + userId + " 不再安装 " + pkg + "。";
        } catch (Exception error) {
            Throwable cause = error instanceof InvocationTargetException ? ((InvocationTargetException)error).getTargetException() : error;
            return "ERROR\n" + cause.getClass().getSimpleName() + ": " + cause.getMessage();
        }
    }
}
