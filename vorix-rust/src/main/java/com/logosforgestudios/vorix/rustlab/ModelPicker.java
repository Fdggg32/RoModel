package com.logosforgestudios.vorix.rustlab;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.JSONArray;

/** Read-only Storage Access Framework documents, without storage permissions. */
final class ModelPicker {
    private static final int LIMIT=16*1024*1024;
    private static final String HELP="اختر ملف OBJ أو STL أو GLB أو GLTF. إذا كان معه ملف BIN فحدّدهما معًا بالضغط المطوّل.\n\nسيُفتح كمشروع مستقل قابل للتعديل، بدون خامات المصدر أو التحريك. الحد الإجمالي 16 MB.";
    static void choose(StudioActivity a){
        new AlertDialog.Builder(a).setTitle("استيراد مجسّم").setMessage(HELP)
            .setPositiveButton("اختيار الملفات",(dialog,which)->{
                Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
                try {a.startActivityForResult(i,73);}
                catch(ActivityNotFoundException e){a.note("لا يوجد تطبيق لاختيار الملفات");}
            }).setNegativeButton("إلغاء",null).show();
    }
    private static String name(ContentResolver r,Uri uri) throws IOException {
        if(!"content".equals(uri.getScheme()))throw new IOException();
        try(Cursor c=r.query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()&&!c.isNull(0))return c.getString(0);
        }
        throw new IOException();
    }
    static void load(StudioActivity a,Intent result){
        ArrayList<Uri> list=new ArrayList<>();
        ClipData clips=result.getClipData();
        if(clips!=null){
            if(clips.getItemCount()>17){a.note("اختر مجسّمًا واحدًا وملفاته فقط");return;}
            for(int i=0;i<clips.getItemCount();i++)list.add(clips.getItemAt(i).getUri());
        }else if(result.getData()!=null)list.add(result.getData());
        if(list.isEmpty())return;
        AlertDialog progress=new AlertDialog.Builder(a).setTitle("جارٍ استيراد المجسّم…")
            .setView(new ProgressBar(a)).setCancelable(false).create();
        progress.setButton(DialogInterface.BUTTON_NEGATIVE,"إلغاء",(dialog,which)->{});
        progress.show();
        java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean();
        progress.getButton(DialogInterface.BUTTON_NEGATIVE).setOnClickListener(v->{
            if(cancelled.compareAndSet(false,true))progress.dismiss();
        });
        a.io.execute(()->{
            String message="تعذّرت قراءة الملف. تأكد من توفره على الجهاز";
            File stage=null;
            try {
                stage=java.nio.file.Files.createTempDirectory(a.getCacheDir().toPath(),"model-").toFile();
                ContentResolver r=a.getContentResolver();
                JSONArray names=new JSONArray();
                int remaining=LIMIT;
                byte[] block=new byte[32768];
                String title="مجسّم";
                for(Uri uri:list){
                    if(cancelled.get()||a.isDestroyed())return;
                    String file=name(r,uri);
                    if(file.length()>512)throw new IOException();
                    if(!file.toLowerCase(Locale.ROOT).endsWith(".bin")){
                        int dot=file.lastIndexOf('.');
                        title=(dot>0?file.substring(0,dot):file).trim();
                    }
                    File copy=new File(stage,Integer.toString(names.length()));
                    names.put(file);
                    try(InputStream in=r.openInputStream(uri);OutputStream out=new FileOutputStream(copy)){
                        if(in==null)throw new IOException();
                        int n;
                        while((n=in.read(block))!=-1){
                            if(cancelled.get()||a.isDestroyed())return;
                            if(n>remaining){message="حجم الملفات يتجاوز 16 MB";throw new IOException();}
                            out.write(block,0,n);remaining-=n;
                        }
                    }
                }
                if(a.isDestroyed()||!cancelled.compareAndSet(false,true))return;
                a.runOnUiThread(()->progress.getButton(DialogInterface.BUTTON_NEGATIVE).setEnabled(false));
                String value=StudioActivity.importModel(a.getFilesDir().getAbsolutePath(),stage.getAbsolutePath(),names.toString());
                if(value!=null && value.matches("[0-9]+")){
                    long id=Long.parseLong(value);
                    if(!title.isEmpty())a.prefs.edit().putString("name."+id,title.substring(0,Math.min(title.length(),36))).apply();
                    a.runOnUiThread(()->{
                        if(a.isDestroyed()||a.isFinishing())return;
                        progress.dismiss();a.send(id);
                    });
                    return;
                }
                if(value!=null)message=value;
            }catch(IOException|RuntimeException ignored){
                // Keep the original display name and paths out of logs.
            }finally{
                if(stage!=null){
                    File[] files=stage.listFiles();
                    if(files!=null)for(File f:files)f.delete();
                    stage.delete();
                }
            }
            String error=message;
            a.runOnUiThread(()->{
                if(a.isDestroyed()||a.isFinishing()||!progress.isShowing())return;
                progress.dismiss();a.note(error);
            });
        });
    }
}
