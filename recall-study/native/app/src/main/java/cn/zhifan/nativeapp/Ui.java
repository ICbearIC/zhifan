package cn.zhifan.nativeapp;

import android.animation.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.*;
import android.view.animation.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.function.Consumer;
import static android.view.ViewGroup.LayoutParams.*;

final class Ui {
    final Context c;
    final float density;
    // Existing preferences used 0 for light, 1 for paper and 2 for dark.
    // Keep the choice distinct from the resolved palette used by render caches.
    static final int LIGHT=0,DARK=2,SYSTEM=-1;
    int ink,muted,blue,soft,surface,bg,line,green,red,amber,tint;
    boolean dark,glass;
    int mode,theme,button,wash;
    final GlassLight light;
    final PathInterpolator smooth=new PathInterpolator(.2f,.8f,.2f,1);
    static int preference(SharedPreferences prefs){
        int saved=prefs.getInt("theme",SYSTEM);
        if(saved==1||saved==3)return LIGHT;
        return saved==LIGHT||saved==DARK?saved:SYSTEM;
    }
    static boolean night(Configuration config){
        return (config.uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    }
    Ui(Context c,int mode){
        this.c=c;
        density=c.getResources().getDisplayMetrics().density;
        light=new GlassLight(this);
        apply(mode,c.getSharedPreferences("app",0).getBoolean("glass",true),night(c.getResources().getConfiguration()));
    }
    void apply(int mode,boolean glass,boolean systemDark){
        this.mode=mode;this.glass=glass;
        dark=mode==DARK||(mode==SYSTEM&&systemDark);
        theme=dark?DARK:LIGHT;
        bg=dark?0xff08090b:0xfff3f4f7;
        ink=dark?0xfff7f7f9:0xff111215;
        muted=dark?0xffaeb1ba:0xff60646d;
        surface=dark?0xff1b1c20:0xffffffff;
        blue=dark?0xff64adff:0xff0062cc;
        button=dark?0xff0961cb:0xff005ed0;
        soft=dark?0xff202b39:0xffeaf2ff;
        tint=glass?(dark?0xff101115:0xffe4edf8):bg;
        wash=glass?(dark?0xff151922:0xffcedbee):bg;
        line=dark?0xff363840:0xffe3e5eb;
        green=dark?0xff7ee6ae:0xff12663b; red=dark?0xffffa6a2:0xffb12429; amber=dark?0xffffcf72:0xff824605;
        if(light!=null)light.refresh();
    }
    void floatView(View v,float dp){
        if(!glass)return;
        v.setElevation(dp(dp));
        if(android.os.Build.VERSION.SDK_INT>=28){v.setOutlineAmbientShadowColor(0x77304056);v.setOutlineSpotShadowColor(0x763a5269);}
    }
    int dp(float d){return Math.round(density*d);}
    void pad(View v,int l,int t,int r,int b){v.setPadding(dp(l),dp(t),dp(r),dp(b));}
    static int alpha(int color,int a){return (color&0xffffff)|(a<<24);}
    LinearLayout col(){LinearLayout v=new LinearLayout(c);v.setOrientation(LinearLayout.VERTICAL);v.setClipChildren(false);v.setClipToPadding(false);return v;}
    LinearLayout row(){LinearLayout v=new LinearLayout(c);v.setGravity(Gravity.CENTER_VERTICAL);v.setClipChildren(false);v.setClipToPadding(false);return v;}
    TextView text(String s,float sp,int color,boolean bold){
        TextView t=new TextView(c);
        t.setText(FormulaText.format(s));t.setTextSize(sp);t.setTextColor(color);
        t.setIncludeFontPadding(false);t.setLineSpacing(dp(1),1.08f);
        t.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        t.setHighlightColor(Color.TRANSPARENT);
        t.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        return t;
    }
    GradientDrawable round(int color,float radiusDp){
        if(glass&&radiusDp>=14&&(color==surface||color==bg||color==soft))
            return new Surface(this,color,dp(radiusDp));
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radiusDp));return g;
    }
    GradientDrawable well(float radiusDp){return well(radiusDp,0);}
    GradientDrawable well(float radiusDp,int accent){
        if(glass){
            int base=accent==0?(dark?0xff14171e:bg):(dark?0xff14171e:surface);
            return new Surface(this,base,dp(radiusDp),accent);
        }
        GradientDrawable g=new GradientDrawable();
        g.setColor(accent==0?bg:mix(surface,accent,dark?.20f:.10f));
        g.setCornerRadius(dp(radiusDp));
        if(accent!=0)g.setStroke(Math.max(1,dp(.8f)),alpha(accent,96));
        return g;
    }
    LinearLayout card(){
        LinearLayout v=col();
        decorateCard(v);
        return v;
    }
    void decorateCard(LinearLayout v){
        GradientDrawable bg=round(surface,24);
        v.setBackground(bg);v.setClipToOutline(true);
        if(bg instanceof Surface)((Surface)bg).bind(v);
        floatView(v, dark?3f:6.5f);
        pad(v,18,18,18,18);
    }
    View gap(int h){
        View v=new View(c);v.setLayoutParams(new LinearLayout.LayoutParams(1,dp(h)));return v;
    }
    View space(int w){
        View v=new View(c);v.setLayoutParams(new LinearLayout.LayoutParams(dp(w),1));return v;
    }
    void weight(LinearLayout row,View v){row.addView(v,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));}
    void rule(LinearLayout parent,int inset){
        View v=new View(c);v.setBackgroundColor(line);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(MATCH_PARENT,Math.max(1,dp(.55f)));
        params.leftMargin=dp(inset);v.setLayoutParams(params);parent.addView(v);
    }
    void press(View v,Runnable run){
        GlassPress.quiet(v,run);
    }
    TextView button(String label,boolean primary,Runnable run){
        int color=primary?Color.WHITE:(glass?(dark?0xffeef2f8:ink):blue);
        TextView t=text(label,16,color,true);
        t.setGravity(Gravity.CENTER);pad(t,12,10,12,10);t.setMinHeight(dp(48));
        if(primary)Liquid.install(this,t,button,Liquid.TINT,run);
        else if(glass)Liquid.install(this,t,surface,Liquid.CLEAR_NEUTRAL,run);
        else{t.setBackground(round(soft,24));press(t,run);}
        return t;
    }
    TextView clearButton(String label,Runnable run){
        TextView t=text(label,16,blue,true);
        t.setGravity(Gravity.CENTER);pad(t,12,10,12,10);t.setMinHeight(dp(48));
        Liquid.install(this,t,surface,Liquid.CLEAR,run);
        return t;
    }
    TextView pill(String label,Runnable run){
        TextView t=text(label,14,blue,true);t.setGravity(Gravity.CENTER);pad(t,14,7,14,7);
        t.setMinHeight(dp(38));
        if(glass){
            Liquid.install(this,t,surface,Liquid.CLEAR,run);
            floatView(t,dark?2.2f:3f);
        }else{
            t.setBackground(round(surface,22));press(t,run);
        }
        return t;
    }
    TextView chip(String label,int accent,Runnable run){
        TextView t=text(label,13,accent==0?muted:accent,true);
        t.setGravity(Gravity.CENTER);
        pad(t,11,5,11,5);
        t.setMinHeight(dp(30));
        Liquid.installAccent(this,t,accent,15,run);
        return t;
    }
    static final class SearchBox {
        final LinearLayout root;
        final EditText input;
        final View clear;
        SearchBox(LinearLayout root,EditText input,View clear){
            this.root=root;this.input=input;this.clear=clear;
        }
    }
    SearchBox searchBox(MainActivity a,String initial,String hint,Consumer<String> onText,Runnable onSubmit){
        String start=initial==null?"":initial;
        LinearLayout field=row();
        field.setBackground(well(22));
        pad(field,15,0,5,0);
        field.addView(icon("search",muted,18),dp(18),dp(18));
        EditText input=new EditText(a);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setSingleLine();
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setTextSize(15);
        input.setTextColor(ink);
        input.setHintTextColor(muted);
        input.setHint(hint);
        input.setText(start);
        input.setSelection(start.length());
        input.setMinHeight(dp(46));
        input.setBackground(null);
        pad(input,10,7,4,7);
        weight(field,input);
        FrameLayout clear=new FrameLayout(a);
        clear.setContentDescription("清空搜索");
        clear.addView(icon("close",muted,17),new FrameLayout.LayoutParams(dp(17),dp(17),Gravity.CENTER));
        clear.setVisibility(start.isEmpty()?View.INVISIBLE:View.VISIBLE);
        Liquid.installGhost(this,clear,20,2,2,()->input.setText(""));
        field.addView(clear,dp(40),dp(42));
        input.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int st,int c,int n){}
            @Override public void onTextChanged(CharSequence s,int st,int b,int c){}
            @Override public void afterTextChanged(Editable e){
                String value=e.toString();
                clear.setVisibility(value.isEmpty()?View.INVISIBLE:View.VISIBLE);
                if(onText!=null)onText.accept(value);
            }
        });
        input.setOnEditorActionListener((v,id,key)->{
            if(id!=EditorInfo.IME_ACTION_SEARCH)return false;
            if(onSubmit!=null)onSubmit.run();
            return true;
        });
        return new SearchBox(field,input,clear);
    }
    int mix(int a,int b,float p){
        return Color.rgb((int)(Color.red(a)*(1-p)+Color.red(b)*p),(int)(Color.green(a)*(1-p)+Color.green(b)*p),(int)(Color.blue(a)*(1-p)+Color.blue(b)*p));
    }
    View icon(String name,int color,int size){return new Glyph(name,color,size);}
    final class Glyph extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final String name;
        final Path path=new Path();
        final int size;
        Glyph(String name,int color,int size){
            super(c);this.name=name;this.size=dp(size);
            paint.setStrokeWidth(1.8f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);paint.setColor(color);paint.setStyle(Paint.Style.STROKE);
        }
        protected void onMeasure(int w,int h){setMeasuredDimension(resolveSize(size,w),resolveSize(size,h));}
        void lines(Canvas g,float... a){
            path.reset();path.moveTo(a[0],a[1]);for(int i=2;i<a.length;i+=2)path.lineTo(a[i],a[i+1]);g.drawPath(path,paint);
        }
        void box(Canvas g,float x,float y,float w,float h,float r){g.drawRoundRect(x,y,x+w,y+h,r,r,paint);}
        protected void onDraw(Canvas g){
            g.scale(getWidth()/24f,getHeight()/24f);Paint p=paint;
            switch(name){
                case "right":lines(g,9,5,16,12,9,19);break;
                case "back":case "left":lines(g,15,5,8,12,15,19);break;
                case "close":lines(g,6,6,18,18);lines(g,6,18,18,6);break;
                case "check":lines(g,4,12,10,18,20,6);break;
                case "star":case "starFill":
                    path.reset();
                    for(int i=0;i<10;i++){double a=i*Math.PI/5;float r=i%2==0?10.2f:5.4f,x=12+(float)Math.sin(a)*r,y=12.5f-(float)Math.cos(a)*r;if(i==0)path.moveTo(x,y);else path.lineTo(x,y);}
                    path.close();if(name.endsWith("Fill"))p.setStyle(Paint.Style.FILL_AND_STROKE);g.drawPath(path,p);break;
                case "eye":path.reset();path.moveTo(2,12);path.cubicTo(7,3,17,3,22,12);path.cubicTo(17,21,7,21,2,12);g.drawPath(path,p);g.drawCircle(12,12,3,p);break;
                case "photo":box(g,2.5f,4,19,16,3);g.drawCircle(8,9,1.5f,p);lines(g,5,19,15,10,21,16);break;
                case "library":case "bank":
                    box(g,3,3,7,8,1.6f);box(g,14,3,7,5,1.6f);box(g,3,15,7,6,1.6f);box(g,14,12,7,9,1.6f);break;
                case "cards":box(g,7,3,14,15,3);lines(g,3,7,3,19,5,21,16,21);lines(g,11,8,17,8);lines(g,11,12,15,12);break;
                case "calendar":box(g,3,5,18,16,3);lines(g,7,3,7,7);lines(g,17,3,17,7);lines(g,3,10,21,10);lines(g,9,15,11,17,15,13);break;
                case "history":g.drawArc(3,3,21,21,208,290,false,p);lines(g,2.5f,3,2.5f,8,7,8); lines(g,12,7,12,12,16,14);break;
                case "stats":lines(g,4,19,4,13);lines(g,12,19,12,5);lines(g,20,19,20,9);break;
                case "clock":g.drawCircle(12,12,9,p);lines(g,12,6,12,12,16,14);break;
                case "person":p.setStyle(isSelected()?Paint.Style.FILL_AND_STROKE:Paint.Style.STROKE);g.drawCircle(12,7.5f,4,p);g.drawArc(4,14,20,26,180,180,false,p);lines(g,4,20,20,20);break;
                case "book":p.setStyle(isSelected()?Paint.Style.FILL_AND_STROKE:Paint.Style.STROKE);path.reset();path.moveTo(12,6);path.quadTo(7,3,2,5);path.lineTo(2,19);path.quadTo(7,17,12,20);path.quadTo(17,17,22,19);path.lineTo(22,5);path.quadTo(17,3,12,6);path.lineTo(12,20);g.drawPath(path,p);
                    if(isSelected()){p.setStyle(Paint.Style.STROKE);int old=p.getColor();p.setColor(surface);p.setStrokeWidth(1.2f);lines(g,12,5,12,20);p.setColor(old);p.setStrokeWidth(1.8f);}break;
                case "switch":lines(g,3,7,20,7,16,3);lines(g,21,17,4,17,8,21);break;
                case "bookmark":lines(g,5,21,5,5,7,3,17,3,19,5,19,21,12,16,5,21);break;
                case "theme":g.drawCircle(12,12,9,p);p.setStyle(Paint.Style.FILL);g.drawArc(3,3,21,21,90,180,true,p);p.setStyle(Paint.Style.STROKE);break;
                case "settings":lines(g,3,7,6,7);g.drawCircle(9,7,3,p);lines(g,12,7,21,7);lines(g,3,17,12,17);g.drawCircle(15,17,3,p);lines(g,18,17,21,17);break;
                case "search":g.drawCircle(10.5f,10.5f,6.6f,p);lines(g,15.5f,15.5f,20.5f,20.5f);break;
                case "bell":path.reset();path.moveTo(6,10);path.cubicTo(6,6,8.7f,3.5f,12,3.5f);path.cubicTo(15.3f,3.5f,18,6,18,10);path.lineTo(18,14.5f);path.lineTo(20,17);path.lineTo(4,17);path.lineTo(6,14.5f);path.close();g.drawPath(path,p);g.drawArc(9.6f,17.2f,14.4f,21f,10,160,false,p);break;
                case "plan":lines(g,4,7.2f,5.8f,9,8.8f,5.5f);lines(g,11.5f,7.2f,20,7.2f);g.drawCircle(6,12.2f,1.3f,p);lines(g,11.5f,12.2f,20,12.2f);g.drawCircle(6,17.2f,1.3f,p);lines(g,11.5f,17.2f,17.5f,17.2f);break;
                case "dot":p.setStyle(Paint.Style.FILL);g.drawCircle(12,12,4.8f,p);p.setStyle(Paint.Style.STROKE);break;
                case "ring":g.drawCircle(12,12,6.2f,p);break;
                case "chevronDown":lines(g,6.5f,9.5f,12,15,17.5f,9.5f);break;
                case "update":g.drawCircle(12,12,9,p);lines(g,12,16.5f,12,7.5f);lines(g,8.5f,11,12,7.5f,15.5f,11);break;
                case "trash":
                    lines(g,4.5f,6.5f,19.5f,6.5f);
                    lines(g,9,6.5f,9,4.2f,15,4.2f,15,6.5f);
                    lines(g,6.5f,6.5f,7.5f,19.5f,16.5f,19.5f,17.5f,6.5f);
                    lines(g,10,10.2f,10,16.2f);
                    lines(g,14,10.2f,14,16.2f);
                    break;
                default:g.drawCircle(12,12,8,p);g.drawCircle(12,12,3,p);
            }
        }
    }
}
