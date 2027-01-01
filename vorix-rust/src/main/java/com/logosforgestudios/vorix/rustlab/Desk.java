package com.logosforgestudios.vorix.rustlab;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.text.*;
import android.util.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;
import java.util.regex.*;
import java.io.*;

final class Desk extends Board {
    static final String[] TITLES={"","مشهد فارغ","روبوت","جزيرة الصنوبر","صاروخ","مشهد تجريبي"};
    static final int LOGIN=0, HOME=1, FILES=2, STARS=3, TEMPLATES=4, SETTINGS=5, PROFILE=6, EDIT=7;
    static final int[] ART={0,0,5,4,3,1};
    static final int[] LIMITS={0,30,45,60,90,120};
    final LocalAccount account;
    final boolean fromEditor;
    int page,tab,first,theme,tint,size,api,quality,lighting,limit;
    boolean tools,sceneList,coordinates,compass;
    boolean register,reset,running,lists,reverse,tips,meter,adaptive,saver,shadows,reflection,grid;
    String query="";
    final List<Project> projects=new ArrayList<>();
    final LruCache<String,Bitmap> thumbs=new LruCache<>(12);
    final Map<String,Bitmap> photos=new HashMap<>();
    final HashSet<String> loading=new HashSet<>();
    EditText name,handle,bio;
    final ArrayList<View> tiles = new ArrayList<>();
    Desk(StudioActivity a,int route){
        super(a);
        account=new LocalAccount(prefs);
        fromEditor=route==3;
        page=fromEditor?SETTINGS:!host.entered?LOGIN:route==2?FILES:HOME;
        loadOptions();
        catalog();
    }
    void transition(){
        render();
        animate().cancel();
        setAlpha(1f);setTranslationY(0f);
        if(android.animation.ValueAnimator.areAnimatorsEnabled()){
            setAlpha(.78f);setTranslationY(px(6));
            animate().alpha(1f).translationY(0f).setDuration(155)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
    }
    void render() {
        if(u<=0)return;
        removeAllViews();tiles.clear();
        palette(page==LOGIN?0:theme,tint);
        if(page==LOGIN){auth();return;}
        if(page==SETTINGS)options();
        else if(page==PROFILE || page==EDIT)profile();
        else gallery();
        rail();
    }
    void back(){
        if(page==SETTINGS && tab==5){tab=2;transition();return;}
        if(page==LOGIN){
            if(register||reset){register=false;reset=false;render();}
            else host.finish();
        }else if(page==EDIT)go(PROFILE);
        else if(fromEditor)host.send(-10);
        else if(page==HOME && query.isEmpty()) host.finish();
        else go(HOME);
    }
    void go(int target){
        keyboardOff();
        if(fromEditor && target!=SETTINGS) {host.send(-11);return;}
        if(page==SETTINGS && target!=SETTINGS)loadOptions();
        page=target;tab=0;first=0;query="";transition();
    }
    void login(){
        host.entered=false;host.identity="";
        register=false;reset=false;go(LOGIN);
    }
    void enter(String id){
        host.entered=true;host.identity=id;go(HOME);
    }
    String key(String suffix){return host.identity+"."+suffix;}
    void resetPassword(){ if(page==LOGIN && account.exists()){register=false;reset=true;render();} }
    void auth(){
        block(0,0,880,400,0xff021322,0,0);
        art(0,null,0,44,414,356,0,false);
        fade(366,44,48,356,true,0,0xff021322);
        block(0,0,880,46,0xff061321,0,0);
        block(0,45,880,1,edge,0,0);
        ImageView logo=at(new ImageView(host),15,4,38,38);logo.setImageResource(R.drawable.ic_vorix);
        txt("VORIX",57,0,78,45,21,paper,LEFT,true);
        txt("RUST",132,1,76,45,16,accent,LEFT,true);
        txt("الرئيسية",702,1,105,44,18,paper,RIGHT,true);
        icon("back","الرئيسية",816,1,44,false,()->enter("guest"));
        click(block(702,0,113,45,0,0,0),"الرئيسية",()->enter("guest"));
        String title=reset?"كلمة مرور جديدة":register?"إنشاء حساب محلي":"تسجيل الدخول";
        txt(title,453,51,384,52,30,paper,RIGHT,true);
        EditText email=input("البريد الإلكتروني",reset?prefs.getString("owner.email",""):"",465,110,372,45,
            InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,180);
        email.setEnabled(!reset); email.setImeOptions(EditorInfo.IME_ACTION_NEXT|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        EditText pass=input("كلمة المرور","",465,165,372,45,
            InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD,128);
        pass.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
        for(EditText t:new EditText[]{email,pass})t.setPadding(px(14),0,px(47),0);
        icon("mail","البريد الإلكتروني",792,110,44,false,null);
        icon("lock","كلمة المرور",792,165,44,false,null);
        pass.setPadding(px(47),0,px(47),0);
        Symbol eye=at(new Symbol(host,"eye",muted,px(19)),465,165,44,44);
        click(eye,"إظهار كلمة المرور",()->{
            boolean reveal=pass.getTransformationMethod()!=null;
            pass.setTransformationMethod(reveal?null:android.text.method.PasswordTransformationMethod.getInstance());
            pass.setSelection(pass.length());
            eye.name=reveal?"hidden":"eye";
            eye.setContentDescription(reveal?"إخفاء كلمة المرور":"إظهار كلمة المرور");eye.invalidate();
        });
        if(!register&&!reset){
            TextView recover=txt("نسيت كلمة المرور؟",642,211,194,35,14,accent,RIGHT,true);
            click(recover,"استعادة بكلمة مرور الجهاز",()->{
                if(account.exists())host.recover();else host.note("أنشئ حسابًا محليًا أولًا");
            });
            txt("على هذا الجهاز",465,211,166,35,13,muted,LEFT,false);
        }else txt("على هذا الجهاز فقط  ·  ٨ أحرف على الأقل",460,210,377,36,13,muted,RIGHT,false);
        TextView submit=btn(reset?"تحديث كلمة المرور":register?"إنشاء حساب":"دخول",465,247,372,44,true,()->{});
        Runnable apply=()->{
            if(running)return;
            String address=email.getText().toString().trim().toLowerCase(Locale.ROOT);
            if(!Patterns.EMAIL_ADDRESS.matcher(address).matches()){email.setError("تحقّق من البريد الإلكتروني");return;}
            if(pass.length()<8){pass.setError("اكتب ٨ أحرف على الأقل");return;}
            if(!register&&!account.exists()){host.note("أنشئ حسابًا على هذا الجهاز أولًا");return;}
            final boolean create=register, change=reset;
            char[] chars=new char[pass.length()];pass.getText().getChars(0,chars.length,chars,0);
            running=true;keyboardOff();pass.setText("");submit.setText("لحظة…");
            host.io.execute(()->{
                boolean ok;
                try{ ok=account.apply(address,chars,create,change); }
                catch(Exception e){ok=false;}
                final boolean accepted=ok;
                host.runOnUiThread(()->{
                    running=false;
                    if(host.desk!=this||page!=LOGIN||!submit.isAttachedToWindow())return;
                    if(accepted){register=false;reset=false;enter("owner");}
                    else {submit.setText(create?"إنشاء حساب":change?"تحديث":"دخول");host.note("تعذّر تسجيل الدخول، تحقّق من البيانات");}
                });
            });
        };
        submit.setOnClickListener(v->apply.run());
        pass.setOnEditorActionListener((t,id,event)->{if(id==EditorInfo.IME_ACTION_DONE)apply.run();return true;});
        btn("المتابعة كضيف",465,299,372,43,false,()->enter("guest"));
        TextView link=txt(register||reset?"العودة لتسجيل الدخول":account.exists()?"حساب محلي واحد على الجهاز":"ليس لديك حساب؟  إنشاء حساب",465,347,372,44,15,accent,CENTER,true);
        if(register||reset||!account.exists())click(link,"إنشاء حساب أو العودة",()->{register=!register&&!reset;reset=false;transition();});
    }
    void rail(){
        String imageKey=key("picture");
        File avatarFile=new File(host.getFilesDir(),imageKey);
        if(!photos.containsKey(imageKey)&&avatarFile.isFile())
            photos.put(imageKey,BitmapFactory.decodeFile(avatarFile.getPath()));
        block(818,10,50,380,light?0xf9ffffff:0xe60b2438,edge,25);
        ImageView brand=at(new ImageView(host),822,16,42,42);brand.setImageResource(R.drawable.ic_vorix);
        if(fromEditor){
            icon("back","العودة للمحرّر",822,82,42,false,()->host.send(-10));
            icon("home","مساحة العمل",822,142,42,false,()->host.send(-11));
            icon("gear","الإعدادات",822,244,42,true,null);
        }else{
            String[] ids={"home","folder","star","grid","gear"};
            String[] labels={"مساحة العمل","مشاريعي","المفضلة","القوالب","الإعدادات"};
            for(int i=0;i<5;i++){
                final int next=i+1;
                icon(ids[i],labels[i],822,64+i*44+(i==4?16:0),42,page==next,()->go(next));
            }
        }
        block(826,312,34,1,edge,0,0);
        block(822,329,42,42,0,page>=PROFILE?accent:edge,22);
        View avatar=art(2,photos.get(key("picture")),824,331,38,38,19,false);
        if(!fromEditor)click(avatar,"الملف الشخصي",()->go(PROFILE));
    }

    static final class Project {
        long id,stamp;
        Project(long i,long when){id=i;stamp=when;}
    }
    String title(long id){return id<0?TITLES[(int)-id]:prefs.getString("name."+id,"مشروع "+id);}
    boolean star(long id){return prefs.getBoolean("star."+id,false);}
    void catalog(){
        Map<Long,Long> times=new HashMap<>();
        Pattern valid=Pattern.compile("studio-([1-9][0-9]{0,9})\\.(json|bak)");
        File[] files=host.getFilesDir().listFiles();
        if(files!=null)for(File f:files){
            Matcher m=valid.matcher(f.getName());
            if(!m.matches())continue;
            long id=Long.parseLong(m.group(1));
            if(id<=4294967295L)times.put(id,Math.max(f.lastModified(),times.getOrDefault(id,0L)));
        }
        for(Long k:times.keySet())projects.add(new Project(k,times.get(k)));
        projects.sort((a,b)->Long.compare(b.stamp,a.stamp));
    }
    void gallery(){
        final boolean templates=page==TEMPLATES;
        String heading=templates?"مشروع جديد":page==STARS?"المفضلة":page==FILES?"مشاريعي":"مساحة العمل";
        btn("استيراد",331,11,96,40,false,()->ModelPicker.choose(host));
        txt(heading,429,4,335,48,24,ink,RIGHT,true);
        icon(templates?"back":"grid","مساحة العمل",765,8,42,false,()->go(HOME));
        if(templates){
            btn("مشهد فارغ  +",22,11,153,40,true,()->host.send(-1));
            btn("فتح المثال",185,11,126,40,false,()->host.send(-5));
            link("القوالب",696,56,100,41,true,()->{});
        }else {
            btn("مشروع جديد  +",166,11,153,40,true,()->go(TEMPLATES));
            btn("فتح مشروع",22,11,132,40,false,()->go(FILES));
            link("الأخيرة",697,57,99,41,page==HOME,()->go(HOME));
            link("الكل",613,57,80,41,page==FILES,()->go(FILES));
            link("المفضلة",500,57,101,41,page==STARS,()->go(STARS));
        }
        block(22,61,83,36,panel,edge,11);
        icon(lists?"grid":"list","طريقة العرض",23,59,39,false,()->{lists=!lists;first=0;refresh();});
        icon("sort","عكس الترتيب",64,59,39,false,()->{reverse=!reverse;first=0;refresh();});
        EditText search=input(templates?"بحث في القوالب":"بحث في المشاريع",query,117,60,209,38,InputType.TYPE_CLASS_TEXT,64);
        search.setPadding(px(10),0,px(37),0);search.setTextSize(TypedValue.COMPLEX_UNIT_PX,14*u);
        icon("search","بحث",287,60,38,false,()->{search.requestFocus();host.getSystemService(InputMethodManager.class).showSoftInput(search,0);});
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){query=s.toString();first=0;refresh();}
        });
        refresh();
    }
    void refresh(){
        for(View v:tiles)removeView(v); tiles.clear();
        int mark=getChildCount();
        List<Project> shown=new ArrayList<>();
        if(page!=TEMPLATES)shown.addAll(projects);
        if(page==TEMPLATES||page==HOME&&projects.size()<3) {
            for(int i=2;i<=4 && shown.size()<3;i++){
                final int type=i;
                if(page==HOME && projects.stream().anyMatch(p->prefs.getInt("template."+p.id,0)==type))continue;
                shown.add(new Project(-i,0));
            }
        }
        shown.removeIf(p->page==STARS&&!star(p.id)||!title(p.id).toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT)));
        if(reverse)Collections.reverse(shown);
        if(first>=shown.size())first=0;
        int n=Math.min(3,shown.size()-first);
        int height=shown.size()>3?230:268;
        if(n==0){
            String msg=!query.isEmpty()?"لا توجد نتائج":page==STARS?"اضغط النجمة لحفظ مشروع هنا":"لا توجد مشاريع بعد";
            txt(msg,65,161,693,54,23,ink,CENTER,true);
            btn(page==STARS?"مشاريعي":"مشروع جديد",325,237,166,47,true,()->go(page==STARS?FILES:TEMPLATES));
        }
        for(int i=0;i<n;i++){
            Project p=shown.get(i+first);
            if(lists)row(p,22,110+i*(height/3),780,height/3-6);
            else {
                int w=i==0&&page==HOME?320:page==HOME?217:252;
                int x=page==HOME?new int[]{481,251,22}[i]:550-i*264;
                card(p,x,110,w,height);
            }
        }
        if(shown.size()>3){
            if(first>0)icon("back","السابق",452,348,44,false,()->{first-=3;refresh();});
            txt((1+first/3)+" / "+((shown.size()+2)/3),362,349,86,42,16,ink,CENTER,true);
            if(first+3<shown.size())icon("next","التالي",314,348,44,false,()->{first+=3;refresh();});
        }
        for(int i=mark;i<getChildCount();i++)tiles.add(getChildAt(i));
    }
    void thumbnail(long id,int x,int y,int w,int h){
        String tag="p"+id;
        Bitmap cached=thumbs.get(tag);
        ImageView image=at(new ImageView(host),x,y,w,h);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if(cached!=null){image.setImageBitmap(cached);return;}
        image.setImageResource(R.drawable.ic_vorix);
        image.setTag(tag);
        if(!loading.add(tag))return;
        host.io.execute(()->{
            if(host.isDestroyed() || host.desk!=this)return;
            int[] a=StudioActivity.thumbnail(host.getFilesDir().getAbsolutePath(),id);
            Bitmap b=a!=null&&a.length>2 ? Bitmap.createBitmap(a,2,a[0],a[0],a[1],Bitmap.Config.ARGB_8888) : null;
            host.runOnUiThread(()->{
                loading.remove(tag);
                if(host.desk!=this || b==null)return;
                thumbs.put(tag,b);
                ImageView view=findViewWithTag(tag);
                if(view!=null)view.setImageBitmap(b);
            });
        });
    }
    void row(Project p,int x,int y,int w,int h){
        View base=block(x,y,w,h,panel,edge,16);
        click(base,title(p.id),()->host.send(p.id));
        if(p.id<0)art(ART[(int)-p.id],null,x+w-h,y+2,h-4,h-4,14,false);
        else thumbnail(p.id,x+w-h,y+4,h-8,h-8);
        txt(title(p.id),x+108,y+6,w-122-h,28,17,ink,RIGHT,true);
        txt(when(p),x+105,y+34,w-119-h,25,13,muted,RIGHT,false);
        if(p.id>0){favorite(p,x+8,y+h/2-20);more(p,x+56,y+h/2-20);}
    }
    String when(Project p){
        if(p.id<0)return "قالب قابل للتعديل";
        long min=Math.max(0,System.currentTimeMillis()-p.stamp)/60000;
        if(min==0)return "الآن";
        if(min==1)return "منذ دقيقة";
        if(min<60)return "منذ "+min+" د";
        if(min<1440)return "منذ "+(min/60)+" س";
        if(min<2880)return "أمس";
        return new java.text.SimpleDateFormat("yyyy/MM/dd",Locale.ROOT).format(new Date(p.stamp));
    }
    void favorite(Project p,int x,int y){
        block(x+4,y+4,32,32,0xc80a2339,0,16);
        Symbol star=at(new Symbol(host,star(p.id)?"pin":"star",paper,px(20)),x,y,40,40);
        click(star,"المفضلة",()->{boolean next=!star(p.id);prefs.edit().putBoolean("star."+p.id,next).apply();refresh();host.note(next?"أُضيف إلى المفضلة":"أُزيل من المفضلة");});
    }
    void more(Project p,int x,int y){
        View v=icon("more","خيارات المشروع",x,y,40,false,()->rename(p.id));
        v.setBackground(box(panel,edge,20));
    }
    void rename(long id){
        EditText t=new EditText(host); t.setText(title(id));t.setSelectAllOnFocus(true);
        t.setSingleLine();t.setGravity(RIGHT);t.setFilters(new InputFilter[]{new InputFilter.LengthFilter(36)});
        t.setTypeface(regular);t.setTextColor(ink);t.setBackground(box(bg,edge,12));
        t.setPadding(px(14),px(9),px(14),px(9));
        t.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        TextView title=new TextView(host);
        title.setText("تغيير اسم المشروع");title.setTypeface(heading);title.setTextColor(ink);
        title.setGravity(RIGHT);title.setTextSize(18);title.setPadding(px(18),px(14),px(18),px(9));
        FrameLayout field=new FrameLayout(host);field.setPadding(px(16),px(4),px(16),px(6));field.addView(t,-1,-2);
        AlertDialog dialog=new AlertDialog.Builder(host,light?android.R.style.Theme_Material_Light_Dialog_Alert:android.R.style.Theme_Material_Dialog_Alert)
            .setCustomTitle(title).setView(field)
            .setNegativeButton("إلغاء",null).setPositiveButton("حفظ",null).create();
        dialog.setOnShowListener(ignored->{
            dialog.getWindow().setBackgroundDrawable(box(panel,edge,18));
            Button save=dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            save.setTextColor(light?0xff006f7b:accent);save.setTypeface(heading);
            dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setTextColor(muted);
            save.setOnClickListener(v->{
                String value=t.getText().toString().trim();
                if(value.isEmpty()){t.setError("اكتب اسم المشروع");return;}
                prefs.edit().putString("name."+id,value).apply();
                dialog.dismiss();render();host.note("تم تغيير اسم المشروع");
            });
            t.setOnEditorActionListener((v,action,event)->action==EditorInfo.IME_ACTION_DONE && save.performClick());
        });
        dialog.show();
    }
    void card(Project p,int x,int y,int w,int h){
        View base=block(x,y,w,h,0xff063450,edge,19);
        if(p.id<0)art(ART[(int)-p.id],null,x+1,y+1,w-2,h-2,18,true);
        else{
            fade(x+10,y+20,w-20,h-30,false,0x00054860,0xe8001728);
            int side=Math.min(w-32,h-66);
            thumbnail(p.id,x+(w-side)/2,y+12,side,side);
        }
        click(base,title(p.id),()->host.send(p.id));
        boolean hero=page==HOME && x>460;
        int margin=hero?110:52;
        txt(title(p.id),x+margin,y+h-59,w-margin-12,31,18,paper,RIGHT,true);
        txt(when(p),x+margin,y+h-31,w-margin-12,25,12,0xffd5e5fb,RIGHT,false);
        if(p.id>0)favorite(p,x+w-47,y+5);
        if(hero){
            btn(p.id>0?"متابعة  ◀":"إنشاء  +",x+12,y+h-50,93,38,true,()->host.send(p.id));
            if(p.id>0)more(p,x+8,y+7);
        }else if(p.id>0)more(p,x+7,y+h-49);
        else {View v=icon("next","إنشاء "+title(p.id),x+8,y+h-51,39,false,()->host.send(p.id));v.setBackground(box(panel,edge,22));}
    }
    byte[] read(String file,byte... fallback){
        try(FileInputStream in=new AtomicFile(new File(host.getFilesDir(),file)).openRead()){
            byte[] data=new byte[fallback.length];
            new DataInputStream(in).readFully(data);
            return in.read()==-1?data:fallback;
        }catch(IOException e){return fallback;}
    }
    void write(String file,int... values)throws IOException{
        AtomicFile f=new AtomicFile(new File(host.getFilesDir(),file));
        FileOutputStream out=f.startWrite();
        try{for(int v:values)out.write(v);f.finishWrite(out);}
        catch(IOException e){f.failWrite(out);throw e;}
    }
    void defaults(){tools=sceneList=coordinates=compass=true;theme=tint=api=lighting=limit=0;size=100;quality=1;
        tips=meter=shadows=reflection=grid=true;adaptive=saver=false;}
    void loadOptions(){
        defaults();
        theme=prefs.getInt("theme",0);
        byte[] bars=read("bars",(byte)1,(byte)1,(byte)1,(byte)1);
        int mask=bars[0]|bars[1]|bars[2]|bars[3];
        if(mask==0 || mask==1){
            tools=bars[0]==1;sceneList=bars[1]==1;coordinates=bars[2]==1;compass=bars[3]==1;
        }
        byte[] g=read("graphics",(byte)0,(byte)1,(byte)0,(byte)1);
        api=g[0];quality=g[1];lighting=g[2];reflection=g[3]==1;
        byte[] f=read("performance",(byte)0,(byte)0,(byte)1);
        limit=f[0];saver=f[1]==1;shadows=f[2]==1;
        byte[] c=read("chrome",(byte)0,(byte)100,(byte)1,(byte)1,(byte)0);
        tint=c[0]>=0&&c[0]<5?c[0]:0;size=Math.min(115,Math.max(85,c[1]));
        tips=c[2]==1;meter=c[3]==1;adaptive=c[4]==1;
        grid=read("grid",(byte)'1')[0]!='0';
    }
    void save(){
        try{
            write("bars",tools?1:0,sceneList?1:0,coordinates?1:0,compass?1:0);
            write("chrome",tint,size,tips?1:0,meter?1:0,adaptive?1:0);
            write("performance",limit,saver?1:0,shadows?1:0);
            write("graphics",api,quality,lighting,reflection?1:0);
            write("grid",grid?'1':'0');
            prefs.edit().putInt("theme",theme).putBoolean("tips",tips).apply();
            host.note("تم حفظ الإعدادات");
            if(fromEditor)host.send(-10);else go(HOME);
        }catch(IOException e){host.note("تعذّر حفظ الإعدادات");}
    }
    interface Choose{void take(int v);}
    void choices(int x,int y,int w,String[] labels,int active,Choose set){
        int span=w/labels.length;
        block(x,y,w,42,panel,edge,12);
        for(int i=0;i<labels.length;i++){
            int pos=i,l=x+w-span*(i+1);
            TextView t=txt(labels[i],l+2,y+2,span-4,38,14,active==i?night:ink,CENTER,true);
            if(active==i)t.setBackground(box(accent,0,10));
            click(t,labels[i],()->{set.take(pos);render();});
        }
    }
    void label(String title,int y){txt(title,629,y,162,42,16,ink,RIGHT,true);}
    void toggle(String title,int y,boolean value,Runnable set){
        txt(title,470,y,321,42,16,ink,RIGHT,true);
        block(354,y+9,48,25,value?accent:edge,0,13);
        block(357+(value?22:0),y+12,19,19,paper,0,10);
        click(block(346,y,447,42,0,0,0),title+(value?" مفعّل":" متوقف"),()->{set.run();render();});
    }
    void options(){
        txt("الإعدادات",545,2,245,48,25,ink,RIGHT,true);
        btn("حفظ  ✓",20,10,87,40,true,this::save);
        btn("استعادة الافتراضي",117,10,157,40,false,()->{defaults();render();});
        String[] tabs={"المظهر","الأداء","التحكم","الحفظ","الحساب"};
        block(322,56,477,42,panel,edge,12);
        for(int i=0;i<5;i++){
            int n=i;
            link(tabs[i],701-i*94,56,94,42,(tab==5?2:tab)==i,()->{if(tab!=n){tab=n;transition();}});
        }
        art(1,null,7,68,303,303,0,false);
        fade(7,68,45,303,true,bg,0);fade(270,68,40,303,true,0,bg);
        fade(7,68,303,29,false,bg,0);fade(7,326,303,48,false,0,bg);
        txt("معاينة مباشرة",14,57,125,32,14,ink,CENTER,true);
        if(meter){
            TextView preview=txt(saver?"30 FPS":limit==0?"FPS  ·  تلقائي":limit+" FPS",24,95,98,31,13,ink,CENTER,true);
            preview.setBackground(box(panel,edge,10));
        }
        int button=42*size/100;
        block(161-button*5/2-5,357-button/2-4,button*5+10,button+8,panel,edge,18);
        for(int i=0;i<5;i++)icon(new String[]{"pen","scale","rotate","move","pointer"}[i],"",161-button*5/2+i*button,357-button/2,button,i==3,null);
        if(tips){
            TextView tip=txt("تحريك",161+button-32,357-button/2-34,64,26,13,ink,CENTER,true);
            tip.setBackground(box(panel,edge,9));
        }
        if(tab==0){
            label("السمة",124);
            for(int i=0;i<3;i++){
                int x=535-i*97,sel=i;
                int col=i==1?0xffdeecfb:0xff102f45;
                block(x,111,88,49,col,theme==i?accent:edge,9);
                if(i==2)block(x+44,112,42,47,0xffdce9fa,0,7);
                for(int j=0;j<3;j++)
                    block(x+12,121+j*11,64-j*8,5,j==0&&theme==i?0xff00caba:0xff7492a9,0,3);
                txt(new String[]{"داكن","فاتح","تلقائي"}[i],x,159,88,26,13,ink,CENTER,theme==i);
                click(block(x,110,88,75,0,0,0),"اختيار السمة",()->{theme=sel;render();});
            }
            label("لون التحديد",191);
            for(int i=0;i<COLORS.length;i++){
                int pos=i,x=579-55*i;
                block(x,196,31,31,COLORS[i],paper,17);
                TextView pick=txt(tint==i?"✓":"",x-6,190,43,43,20,night,CENTER,true);
                click(pick,"لون "+(i+1),()->{tint=pos;render();});
            }
            label("حجم الأزرار",238);
            txt(size+"%",327,238,60,42,14,ink,CENTER,true);
            btn("+",390,240,39,39,false,()->{size=Math.min(115,size+5);render();});
            SeekBar slider=at(new SeekBar(host),434,238,147,42);
            slider.setMax(30);slider.setProgress(size-85);
            slider.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onStartTrackingTouch(SeekBar s){}
                public void onProgressChanged(SeekBar s,int n,boolean user){size=85+n;}
                public void onStopTrackingTouch(SeekBar s){render();}
            });
            btn("−",586,240,39,39,false,()->{size=Math.max(85,size-5);render();});
            toggle("تلميحات الأدوات",287,tips,()->tips=!tips);
            toggle("عداد الإطارات",336,meter,()->meter=!meter);
        }else if(tab==1){
            label("محرك الرسومات",117);
            choices(322,117,322,new String[]{"تلقائي","Vulkan","GLES 3","GLES 2"},api==1?2:api==2?1:api,i->api=new int[]{0,2,1,3}[i]);
            label("معدل الإطارات",178);
            int k=0;for(int i=0;i<LIMITS.length;i++)if(limit==LIMITS[i])k=i;
            choices(322,178,320,new String[]{"تلقائي","30","45","60","90","120"},k,i->{limit=LIMITS[i];saver=false;});
            label("جودة الظلال",238);
            choices(322,238,317,new String[]{"خفيفة","متوسطة","عالية"},quality,i->{quality=i;saver=false;shadows=true;});
            toggle("دقة الظلال التكيفية",286,adaptive,()->adaptive=!adaptive);
            toggle("توفير الطاقة  ·  30 FPS",333,saver,()->saver=!saver);
        }else if(tab==2){
            btn("تخصيص الأشرطة",62,266,201,42,false,()->{tab=5;transition();});
            label("إضاءة المشهد",127);
            choices(330,127,302,new String[]{"استوديو","غروب","باردة"},lighting,i->lighting=i);
            toggle("إظهار الشبكة",189,grid,()->grid=!grid);
            toggle("الانعكاسات",249,reflection,()->reflection=!reflection);
            toggle("ظلال المجسمات",309,shadows,()->shadows=!shadows);
        }else if(tab==5){
            btn("العودة للتحكم",62,266,201,42,false,()->{tab=2;transition();});
            txt("أشرطة النمذجة",322,103,465,40,20,ink,RIGHT,true);
            toggle("شريط الأدوات عند الفتح",147,tools,()->tools=!tools);
            toggle("قائمة مجسّمات المشهد",199,sceneList,()->sceneList=!sceneList);
            toggle("شريط الإحداثيات",251,coordinates,()->coordinates=!coordinates);
            toggle("محاور الاتجاه",303,compass,()->compass=!compass);
            txt("السهم على اليسار يطوي الأدوات أو يعيدها",322,351,465,37,14,muted,RIGHT,false);
        }else if(tab==3){
            txt("الحفظ التلقائي مفعّل",322,133,464,48,23,ink,RIGHT,true);
            txt("تُحفظ المشاريع على هذا الجهاز بعد التعديل.",323,186,463,41,16,muted,RIGHT,false);
            txt("يمكنك تصدير المجسمات من ملف المشروع.",323,224,463,41,16,muted,RIGHT,false);
            if(!fromEditor)btn("مشاريعي",594,293,194,44,false,()->go(FILES));
        }else{
            txt(displayName(),332,122,456,51,24,ink,RIGHT,true);
            txt("المشاريع مشتركة على هذا الجهاز.",332,177,456,42,16,muted,RIGHT,false);
            if(fromEditor)btn("العودة لمساحة العمل",547,245,239,45,true,()->host.send(-11));
            else{
                btn("الملف الشخصي",573,232,215,44,true,()->go(PROFILE));
                btn(host.identity.equals("owner")?"تسجيل الخروج":"تسجيل الدخول",573,292,215,44,false,this::login);
            }
        }
    }
    String displayName(){
        return prefs.getString(key("name"),host.identity.equals("guest")?"ضيف":"مصمّم");
    }
    void importPhoto(Uri uri,boolean banner){
        String id=key(banner?"cover":"picture");
        host.io.execute(()->{
            try{
                BitmapFactory.Options opts=new BitmapFactory.Options();
                opts.inJustDecodeBounds=true;
                try(InputStream s=host.getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(s,null,opts);}
                opts.inJustDecodeBounds=false;
                int limit=banner?1800:512;
                for(opts.inSampleSize=1;Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>limit;opts.inSampleSize*=2){}
                Bitmap b;
                try(InputStream s=host.getContentResolver().openInputStream(uri)){b=BitmapFactory.decodeStream(s,null,opts);}
                if(b==null)throw new IOException();
                AtomicFile out=new AtomicFile(new File(host.getFilesDir(),id));
                FileOutputStream stream=out.startWrite();
                try{if(!b.compress(Bitmap.CompressFormat.PNG,100,stream))throw new IOException();out.finishWrite(stream);}
                catch(IOException e){out.failWrite(stream);throw e;}
                host.runOnUiThread(()->{
                    if(host.desk!=this)return;
                    photos.put(id,b);
                    if(page==EDIT||page==PROFILE){saveDraft();render();}
                });
            }catch(Exception e){host.runOnUiThread(()->host.note("تعذّر تحميل الصورة"));}
        });
    }
    String draftName,draftHandle,draftBio;
    void saveDraft(){
        if(page==EDIT && name!=null){draftName=name.getText().toString();draftHandle=handle.getText().toString();draftBio=bio.getText().toString();}
    }
    void profile(){
        for(String suffix:new String[]{"picture","cover"}){
            String id=key(suffix);
            File photo=new File(host.getFilesDir(),id);
            if(!photos.containsKey(id)&&photo.isFile())photos.put(id,BitmapFactory.decodeFile(photo.getPath()));
        }
        if(cover==null)cover=BitmapFactory.decodeResource(getResources(),R.drawable.sakura);
        boolean edit=page==EDIT;
        int span=edit?715:650,h=edit?400:217;
        Bitmap chosen=photos.get(key("cover"));
        art(0,chosen==null?cover:chosen,0,0,span,h,0,false);
        fade(span-245,0,245,h,true,0,bg);
        fade(0,h-67,span,68,false,0,bg);
        btn("تغيير الغلاف",21,12,134,40,false,()->host.photo(true));
        txt(edit?"تعديل الملف":"الملف الشخصي",525,6,edit?226:268,43,24,ink,RIGHT,true);
        if(edit)icon("back","إلغاء",758,6,42,false,()->go(PROFILE));
        int d=edit?154:112,x=edit?148:675,y=edit?176:56;
        block(x-3,y-3,d+6,d+6,accent,0,d);
        View portrait=art(2,photos.get(key("picture")),x,y,d,d,d/2,false);
        click(portrait,"تغيير الصورة",()->host.photo(false));
        View camera=icon("camera","تغيير الصورة",x+d-37,y+d-41,38,false,()->host.photo(false));
        camera.setBackground(box(panel,edge,22));
        if(edit){
            txt("الاسم",490,48,305,31,16,ink,RIGHT,true);
            name=input("الاسم",draftName,505,81,288,39,InputType.TYPE_CLASS_TEXT,26);
            txt("اسم المستخدم",490,124,305,30,16,ink,RIGHT,true);
            handle=input("اسم المستخدم",draftHandle,505,156,288,39,InputType.TYPE_CLASS_TEXT,22);
            txt("نبذة",490,199,305,31,16,ink,RIGHT,true);
            bio=input("اكتب نبذة عنك",draftBio,505,232,288,60,InputType.TYPE_CLASS_TEXT,72);
            bio.setSingleLine(false);bio.setMaxLines(2);
            btn("إلغاء",477,325,124,43,false,()->go(PROFILE));
            btn("حفظ التغييرات  ✓",615,325,178,43,true,()->{
                saveDraft();String n=draftName.trim(),k=draftHandle.replace("@","").trim();
                if(n.isEmpty()){name.setError("اكتب الاسم");return;}
                if(k.isEmpty()||k.contains(" ")){handle.setError("اكتب اسم مستخدم بدون مسافات");return;}
                prefs.edit().putString(key("name"),n).putString(key("handle"),"@"+k).putString(key("bio"),draftBio.trim()).apply();
                go(PROFILE);
            });
        }else{
            draftName=displayName();draftHandle=prefs.getString(key("handle"),host.identity.equals("owner")?"@creator":"@guest");
            draftBio=prefs.getString(key("bio"),"");
            txt(draftName,404,58,250,42,26,ink,RIGHT,true);
            txt(draftHandle,420,98,234,28,16,muted,RIGHT,false);
            btn("تعديل الملف",514,132,142,40,true,()->go(EDIT));
            icon("user","إعدادات الحساب",465,132,40,false,()->{tab=4;page=SETTINGS;render();}).setBackground(box(panel,edge,11));
            txt(draftBio,322,175,470,34,14,ink,RIGHT,false);
            txt("أعمال مختارة",519,213,275,37,21,ink,RIGHT,true);
            List<Project> featured=new ArrayList<>(projects);
            featured.sort((a,b)->Boolean.compare(star(b.id),star(a.id)));
            int total=0;for(Project p:projects)if(star(p.id))total++;
            link("المفضلة  "+total,24,211,131,39,false,()->go(STARS));
            link("المشاريع  "+projects.size(),158,211,131,39,false,()->go(FILES));
            int i=0;
            for(Project p:featured){
                if(i==3)break;
                int l=584-i++*226;
                View box=block(l,257,213,124,panel,edge,15);
                thumbnail(p.id,l+57,259,99,90);
                txt(title(p.id),l+8,345,195,32,15,ink,CENTER,true);
                click(box,title(p.id),()->host.send(p.id));
            }
            btn("+  إضافة",i==0?584:22,257,i==0?213:96,124,false,()->go(TEMPLATES));
        }
    }
}
