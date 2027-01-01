package com.logosforgestudios.vorix.rustlab;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.*;


/** The native window remains attached, including its undo chain, while a
 * separate Android window handles text input, accessibility and navigation. */
public final class StudioActivity extends NativeActivity {
    static { System.loadLibrary("vorix"); }
    static native void submit(long code);
    static native String importModel(String directory, String cache, String names);
    static native int[] thumbnail(String directory, long id);
    final ExecutorService io = Executors.newSingleThreadExecutor();
    SharedPreferences prefs;
    volatile Desk desk;
    private Bitmap artwork;
    private Toast toast;
    Bitmap artwork(){
        if(artwork==null) artwork=BitmapFactory.decodeResource(getResources(),R.drawable.studio_art);
        return artwork;
    }
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(level>=TRIM_MEMORY_RUNNING_LOW){
            artwork=null;
            if(desk!=null)desk.thumbs.evictAll();
        }
    }
    Dialog sheet;
    String identity = "";
    boolean entered;

    @Override public void onCreate(Bundle b) {
        prefs = getSharedPreferences("workspace", MODE_PRIVATE);
        super.onCreate(b);
        immersive(getWindow());
    }
    static void immersive(Window window) {
        window.getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) immersive(getWindow());
    }
    // Called by android_main after an accepted, committed template creation.
    public void created(long id, int template) {
        String name = Desk.TITLES[template];
        prefs.edit().putString("name."+id,name+" "+id).putInt("template."+id,template).apply();
    }
    public void workspace(int route, boolean failed) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || sheet != null) return;
            sheet = new Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen) {
                @Override public void onBackPressed() { if (desk != null) desk.back(); }
                @Override public void onWindowFocusChanged(boolean focus) {
                    super.onWindowFocusChanged(focus);
                    if (focus) immersive(getWindow());
                }
            };
            desk = new Desk(this, route);
            Window w = sheet.getWindow();
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xff001523));
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
            w.setWindowAnimations(0);
            sheet.setContentView(desk);
            sheet.setCanceledOnTouchOutside(false);
            immersive(w);
            sheet.show();
            w.setLayout(-1,-1);
            if (failed) note("تعذّر فتح المشروع أو حفظه");
        });
    }
    void note(String s) {
        if (isFinishing()||isDestroyed())return;
        if(toast!=null)toast.cancel();
        toast=Toast.makeText(this,s,Toast.LENGTH_SHORT);
        toast.show();
    }
    void send(long action) {
        if (sheet == null) return;
        Dialog old = sheet;
        sheet=null;
        desk=null;
        old.dismiss();
        submit(action);
    }
    void recover() {
        KeyguardManager km = getSystemService(KeyguardManager.class);
        Intent confirm = km.createConfirmDeviceCredentialIntent("VORIX Rust","تأكيد هوية مالك الجهاز");
        if(confirm==null) {note("فعّل قفل الشاشة أولًا لتأكيد هوية مالك الجهاز");return;}
        startActivityForResult(confirm, 70);
    }
    void photo(boolean cover) {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
            .addCategory(Intent.CATEGORY_OPENABLE);
        try {startActivityForResult(picker,cover ? 71 : 72);}
        catch (ActivityNotFoundException e) {note("لا يوجد تطبيق لاختيار الصور");}
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK || desk==null) return;
        if(request==73 && data!=null){ModelPicker.load(this,data);return;}
        if(request==70) { desk.resetPassword(); return; }
        if((request==71 || request==72) && data!=null && data.getData()!=null) {
            desk.importPhoto(data.getData(),request==71);
        }
    }
    @Override protected void onDestroy() {
        if(sheet!=null) sheet.dismiss();
        sheet=null;
        desk=null;
        if(toast!=null)toast.cancel();
        io.shutdownNow();
        super.onDestroy();
    }
}
