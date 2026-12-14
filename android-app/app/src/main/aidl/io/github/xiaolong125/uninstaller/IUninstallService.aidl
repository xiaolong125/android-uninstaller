package io.github.xiaolong125.uninstaller;
interface IUninstallService {
    int getUid() = 0;
    String uninstall(String packageName) = 1;
    String listUsers() = 2;
    String listPackagesForUser(int userId) = 3;
    String uninstallForUser(String packageName, int userId) = 4;
    byte[] getAppIcon(String packageName, int userId) = 5;
    void destroy() = 16777114;
}
