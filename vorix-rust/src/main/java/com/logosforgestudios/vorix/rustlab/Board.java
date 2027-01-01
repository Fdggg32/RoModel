package com.logosforgestudios.vorix.rustlab;

import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;

abstract class Board extends FrameLayout {
    final StudioActivity host;
    final SharedPreferences prefs;
    final Bitmap sheet;
    final Typeface regular,heading;
    Bitmap cover;
    float sx,sy,u;
    final int paper=0xfff6fbff, night=0xff001524;
    int bg, ink, muted, panel, edge, accent;
    static final int[] COLORS={0xff16e9f4,0xff459cff,0xffb58aff,0xffff9a63,0xff6be898};
    boolean light;
    static final int CENTER=Gravity.CENTER, RIGHT=Gravity.RIGHT|Gravity.CENTER_VERTICAL, LEFT=Gravity.LEFT|Gravity.CENTER_VERTICAL;
    Board(StudioActivity a){
        super(a);host=a;prefs=a.prefs;
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        regular=getResources().getFont(R.font.noto_regular);
        heading=getResources().getFont(R.font.noto_bold);
        sheet=a.artwork();
        setFocusableInTouchMode(true);
    }
    abstract void render();
    @Override protected void onSizeChanged(int x,int y,int oldX,int oldY) {
        if(x==0||y==0)return;
        sx=x/880f;sy=y/400f;u=Math.min(sx,sy);
        post(() -> { if(host.desk==this)render(); });
    }
    void palette(int theme,int tint){
        light=theme==1 || theme==2 && (getResources().getConfiguration().uiMode & 48)==Configuration.UI_MODE_NIGHT_NO;
        bg=light?0xffedf5fa:night;
        ink=light?0xff0a2439:paper;
        muted=light?0xff3d5a70:0xffbfd3e3;
        panel=light?0xfffafdff:0xee0b2a40;
        edge=light?0xffb8cedc:0xff34546a;
        accent=COLORS[tint];
        setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                light?new int[]{0xffdcecf2,bg}:new int[]{0xff061b2e,0xff003551,0xff001828,0xff00101e}));
    }
    int px(float n){return Math.round(n*u);}
    <T extends View> T at(T v,int x,int y,int w,int h){
        int l=Math.round(x*sx),t=Math.round(y*sy);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.round((x+w)*sx)-l,Math.round((y+h)*sy)-t);
        lp.leftMargin=l;lp.topMargin=t;
        addView(v,lp);return v;
    }
    GradientDrawable box(int color,int border,float radius){
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(px(radius));d.setColor(color);
        if(border!=0)d.setStroke(Math.max(1,px(.85f)),border);
        return d;
    }
    View block(int x,int y,int w,int h,int fill,int line,int r){
        View v=at(new View(host),x,y,w,h);v.setBackground(box(fill,line,r));return v;
    }
    void click(View v,String label,Runnable task){
        v.setContentDescription(label);
        v.setOnClickListener(it->{if(it.isAttachedToWindow()) task.run();}); v.setFocusable(true);
        v.setOnTouchListener((it,event)->{
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN || action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL){
                boolean down=action==MotionEvent.ACTION_DOWN;
                float k=down?(it.getWidth()>px(160)?.985f:.94f):1f;
                if(android.animation.ValueAnimator.areAnimatorsEnabled())
                    it.animate().scaleX(k).scaleY(k).setDuration(down?65:115).start();
                else {it.setScaleX(1f);it.setScaleY(1f);}
            }
            return false;
        });
        v.setForeground(new RippleDrawable(ColorStateList.valueOf(0x418eefff),null,box(0xffffffff,0,10)));
        if(prefs.getBoolean("tips",true))v.setTooltipText(label);
    }
    TextView txt(String text,int x,int y,int w,int h,int size,int color,int gravity,boolean bold){
        TextView t=at(new TextView(host),x,y,w,h);
        t.setGravity(gravity); t.setText(text); t.setTextColor(color);t.setIncludeFontPadding(false);
        t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTypeface(bold?heading:regular);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX,u*size);return t;
    }
    TextView btn(String text,int x,int y,int w,int h,boolean main,Runnable task){
        TextView b=txt(text,x,y,w,h,15,main?night:ink,CENTER,true);
        b.setBackground(box(main?accent:panel,main?0:edge,12));
        click(b,text,task);return b;
    }
    TextView link(String text,int x,int y,int w,int h,boolean active,Runnable task){
        TextView b=txt(text,x,y,w,h,15,active?ink:muted,CENTER,active);
        if(active)block(x+10,y+h-4,w-20,3,light?0xff077e93:accent,0,2);
        click(b,text,task);return b;
    }
    EditText input(String hint,String value,int x,int y,int w,int h,int type,int limit){
        EditText t=at(new EditText(host),x,y,w,h);
        t.setSingleLine();t.setInputType(type);t.setTypeface(regular);t.setIncludeFontPadding(false);t.setHint(hint);t.setText(value);
        t.setContentDescription(hint);t.setGravity(RIGHT); t.setTextColor(ink);
        t.setHintTextColor(muted);t.setBackground(box(light?paper:0xad021729,edge,11));
        t.setPadding(px(14),0,px(14),0); t.setTextSize(TypedValue.COMPLEX_UNIT_PX,16*u);
        t.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});t.setSaveEnabled(false);
        t.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        return t;
    }
    void keyboardOff(){
        InputMethodManager im=host.getSystemService(InputMethodManager.class);
        if(im!=null)im.hideSoftInputFromWindow(getWindowToken(),0);
        requestFocus();
    }
    // Draw only the selected cell. Android retains one decoded sheet for this window.
    View art(int cell,Bitmap custom,int x,int y,int w,int h,int radius,boolean fade){
        Bitmap bitmap=custom==null?sheet:custom;
        Rect source;
        if(custom==null){
            int l=512*(cell%3),t=512*(cell/3);
            source=new Rect(l+2,t+2,l+510,t+510);
        }else source=new Rect(0,0,bitmap.getWidth(),bitmap.getHeight());
        View v=at(new View(host){
            final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
            final Path path=new Path();
            final RectF destination=new RectF();
            @Override protected void onDraw(Canvas c){
                int width=getWidth(),height=getHeight();float r=px(radius);
                path.reset();path.addRoundRect(0,0,width,height,r,r,Path.Direction.CW);
                c.save();c.clipPath(path);
                float zoom=Math.max(width/(float)source.width(),height/(float)source.height());
                if (custom==null && width>height*1.1 && radius<60) {
                    // Reserve vertical room for the mascot in wide landscape cards.
                    zoom=Math.min(zoom,height*1.09f/source.height());
                }
                float dx=(width-zoom*source.width())/2,dy=(height-zoom*source.height())/2;
                p.setShader(null);c.drawColor(0xff002039);
                destination.set(dx,dy,width-dx,height-dy);c.drawBitmap(bitmap,source,destination,p);
                if(dx>0){
                    for(int i=0;i<2;i++){
                        if(i==1)c.scale(-1,1,width/2f,0);
                        p.setShader(new LinearGradient(dx,0,dx+width*.11f,0,0xff002039,0,Shader.TileMode.CLAMP));
                        c.drawRect(0,0,dx+width*.11f,height,p);
                    }
                    c.scale(-1,1,width/2f,0);
                }
                if(fade){
                    p.setShader(new LinearGradient(0,height*.59f,0,height,0,0xfc001325,Shader.TileMode.CLAMP));
                    c.drawRect(0,0,width,height,p);
                }
                c.restore();
            }
        },x,y,w,h);
        return v;
    }
    void fade(int x,int y,int w,int h,boolean horizontal,int from,int to){
        View v=at(new View(host),x,y,w,h);
        v.setBackground(new GradientDrawable(horizontal?GradientDrawable.Orientation.LEFT_RIGHT:
            GradientDrawable.Orientation.TOP_BOTTOM,new int[]{from,to}));
    }
    View icon(String kind,String label,int x,int y,int size,boolean on,Runnable task) {
        View v=at(new Symbol(host,kind,on?accent:ink,px(23)),x,y,size,size);
        if(on)v.setBackground(box(0x4000b8d5,accent,12));
        if(task!=null) click(v,label,task);
        return v;
    }
    static final class Symbol extends View{
        String name;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final int size;
        Symbol(Context c,String name,int color,int size){
            super(c);this.name=name;this.size=size;p.setColor(color);p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.7f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
        }
        void line(Canvas c,float... xy){
            Path q=new Path();q.moveTo(xy[0],xy[1]);
            for(int i=2;i<xy.length;i+=2)q.lineTo(xy[i],xy[i+1]);c.drawPath(q,p);
        }
        @Override public void onDraw(Canvas c){
            c.translate((getWidth()-size)*.5f,(getHeight()-size)*.5f);c.scale(size/24f,size/24f);
            switch(name){
            case "home":line(c,3,10,12,2,21,10,21,21,15,21,15,14,9,14,9,21,3,21,3,10);break;
            case "folder":line(c,2,6,2,20,22,20,22,7,12,7,10,4,2,4,2,6);break;
            case "grid":for(int i=0;i<4;i++){int x=3+(i%2)*11,y=3+(i/2)*11;c.drawRoundRect(x,y,x+7,y+7,1.5f,1.5f,p);}break;
            case "gear":
                c.drawCircle(12,12,3,p);
                for(int i=0;i<8;i++){line(c,9,4,10,2,14,2,15,4,15.54f,4.22f);c.rotate(45,12,12);}break;
            case "search":c.drawCircle(10,10,7,p);line(c,15,15,21,21);break;
            case "add":line(c,12,3,12,21);line(c,3,12,21,12);break;
            case "mail":c.drawRoundRect(2,5,22,19,2,2,p);line(c,3,6,12,13,21,6);break;
            case "eye":case "hidden":
                line(c,2,12,6,7,12,5,18,7,22,12,18,17,12,19,6,17,2,12);
                c.drawCircle(12,12,3,p);
                if(name.equals("hidden"))line(c,3,3,21,21);break;
            case "lock":c.drawRoundRect(4,10,20,21,2,2,p);c.drawArc(7,2,17,17,180,180,false,p);break;
            case "user":c.drawCircle(12,7,4,p);c.drawArc(3,14,21,26,180,180,false,p);break;
            case "back":line(c,8,4,16,12,8,20);break;
            case "next":line(c,16,4,8,12,16,20);break;
            case "list":for(int i=5;i<=19;i+=7){line(c,3,i,4,i);line(c,8,i,21,i);}break;
            case "more":for(int i=5;i<=19;i+=7)c.drawCircle(i,12,1,p);break;
            case "sort":line(c,6,20,6,4,2,8);line(c,17,4,17,20,21,16);break;
            case "camera":line(c,2,8,7,8,9,4,15,4,17,8,22,8,22,20,2,20,2,8);c.drawCircle(12,13,4,p);break;
            case "pin":p.setStyle(Paint.Style.FILL);p.setColor(0xffffd347); // fall through
            case "star":line(c,12,2,15,8.5f,22,9.5f,17,14.5f,18.3f,21.5f,12,18,5.7f,21.5f,7,14.5f,2,9.5f,9,8.5f,12,2);break;
            case "move":for(int i=0;i<4;i++){line(c,12,12,12,2);line(c,8,6,12,2,16,6);c.rotate(90,12,12);}break;
            case "rotate":c.drawArc(4,4,20,20,-45,285,false,p);line(c,13,7,19,7,19,1);break;
            case "scale":c.drawRect(3,3,21,21,p);line(c,6,18,18,6);line(c,12,6,18,6,18,12);break;
            case "pen":line(c,2,22,7,8,16,4,20,8,16,17,2,22,10,14);c.drawCircle(11,13,2,p);break;
            default:line(c,4,2,20,12,13,14,10,21,4,2);
            }
        }
    }
}
