import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.IBinder;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Read-only helper run as the ADB shell user; no installed companion app needed. */
public final class AppLabels {
    @SuppressWarnings("unchecked")
    private static List<ApplicationInfo> installedApplications(PackageManager pm, int userId) throws Exception {
        if (userId == 0) {
            return pm.getInstalledApplications(0);
        }
        Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "package");
        Object ipm = Class.forName("android.content.pm.IPackageManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
        Class<?> api = Class.forName("android.content.pm.IPackageManager");
        Object slice;
        try {
            Method query = api.getMethod("getInstalledApplications", long.class, int.class);
            slice = query.invoke(ipm, 0L, userId);
        } catch (NoSuchMethodException olderApi) {
            Method query = api.getMethod("getInstalledApplications", int.class, int.class);
            slice = query.invoke(ipm, 0, userId);
        }
        if (slice == null) return java.util.Collections.emptyList();
        return (List<ApplicationInfo>) slice.getClass().getMethod("getList").invoke(slice);
    }

    public static void main(String[] args) throws Exception {
        int userId = 0;
        if (args.length == 1) {
            userId = Integer.parseInt(args[0]);
            if (userId < 0) throw new IllegalArgumentException("Invalid userId: " + userId);
        } else if (args.length > 1) {
            throw new IllegalArgumentException("Usage: AppLabels [userId]");
        }
        android.os.Looper.prepareMainLooper();
        Class<?> threadClass = Class.forName("android.app.ActivityThread");
        Object thread = threadClass.getMethod("systemMain").invoke(null);
        Context context = (Context) threadClass.getMethod("getSystemContext").invoke(thread);
        PackageManager pm = context.getPackageManager();
        JSONArray apps = new JSONArray();
        for (ApplicationInfo info : installedApplications(pm, userId)) {
            if (info == null || info.packageName == null) continue;
            JSONObject item = new JSONObject();
            item.put("package", info.packageName);
            try {
                CharSequence rawLabel = pm.getApplicationLabel(info);
                String text = rawLabel == null ? "" : rawLabel.toString().trim();
                item.put("name", text.isEmpty() ? info.packageName : text);
            } catch (Throwable ignored) {
                item.put("name", info.packageName);
            }
            try {
                Drawable icon = pm.getApplicationIcon(info);
                Bitmap bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
                try {
                    Canvas canvas = new Canvas(bitmap);
                    icon.setBounds(0, 0, 64, 64);
                    icon.draw(canvas);
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    bitmap.compress(Bitmap.CompressFormat.PNG, 90, bytes);
                    item.put("icon", Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP));
                } finally { bitmap.recycle(); }
            } catch (Throwable ignored) { /* Keep the name even if an icon cannot be loaded. */ }
            apps.put(item);
        }
        System.out.println("APP_LABELS_JSON=" + apps.toString());
    }
}
