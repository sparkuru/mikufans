package android.content;

import android.content.pm.PackageManager;

public class Context {
    public String getPackageName() { return "com.bilibili.app.in"; }
    public PackageManager getPackageManager() { return new PackageManager(); }
    public ClassLoader getClassLoader() { return getClass().getClassLoader(); }
}
