package android.app;

import android.content.Intent;

public class Activity {
    protected void onResume() {}
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {}
    public void startActivityForResult(Intent intent, int requestCode) {}
    public String getPackageName() { return "com.bilibili.app.in"; }
}
