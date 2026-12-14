package io.github.xiaolong125.uninstaller;
interface IUninstallService {
    int getUid() = 0;
    String uninstall(String packageName) = 1;
    String listUsers() = 2;
    String listPackagesForUser(int userId) = 3;
    String uninstallForUser(String packageName, int userId) = 4;
    byte[] getAppIcon(String packageName, int userId) = 5;
    String listRestorablePackagesForUser(int userId) = 6;
    String restoreForUser(String packageName, int userId) = 7;
    boolean isRestorableForUser(String packageName, int userId) = 8;
    void destroy() = 16777114;
}
