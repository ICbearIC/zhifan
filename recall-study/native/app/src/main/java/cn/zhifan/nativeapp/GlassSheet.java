package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.Drawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Shared app-owned choices and confirmations. Preserve the native Dialog
 * lifecycle, back/outside cancellation, and system document picker. */
final class GlassSheet {
    private final MainActivity a;
    private final Ui u;
    private final Dialog dialog;
    private String title,message,yes,no,other;
    private DialogInterface.OnClickListener confirm,cancel,neutral;
    private boolean cancelable=true;
    private View content;
    private BooleanSupplier valid;
    private String[] choices;
    private int selected=-1;
    private boolean[] flags;
    private DialogInterface.OnClickListener select;
    private DialogInterface.OnMultiChoiceClickListener toggle;

    GlassSheet(MainActivity a) {
        this.a=a;
        u=a.u;
        dialog=new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    }
    GlassSheet setTitle(String s){title=s;return this;}
    GlassSheet setMessage(String s){message=s;return this;}
    GlassSheet setView(View v){content=v;return this;}
    GlassSheet setCancelable(boolean v){cancelable=v;return this;}
    GlassSheet setOnCancelListener(DialogInterface.OnCancelListener l){dialog.setOnCancelListener(l);return this;}
    GlassSheet setPositiveButton(String label,DialogInterface.OnClickListener action){
        yes=label;confirm=action;return this;
    }
    GlassSheet setNegativeButton(String label,DialogInterface.OnClickListener action){
        no=label;cancel=action;return this;
    }
    GlassSheet setNeutralButton(String label,DialogInterface.OnClickListener action){
        other=label;neutral=action;return this;
    }
    GlassSheet setSingleChoiceItems(String[] labels,int chosen,DialogInterface.OnClickListener l){
        choices=labels;selected=chosen;select=l;return this;
    }
    GlassSheet setItems(String[] labels,DialogInterface.OnClickListener l){
        return setSingleChoiceItems(labels,-1,l);
    }
    GlassSheet setMultiChoiceItems(String[] labels,boolean[] checked,DialogInterface.OnMultiChoiceClickListener l){
        choices=labels;flags=checked;toggle=l;return this;
    }
    private void commit(DialogInterface.OnClickListener listener,int which) {
        if(!dialog.isShowing())return;
        if(which==DialogInterface.BUTTON_POSITIVE && valid!=null && !valid.getAsBoolean())return;
        dialog.dismiss();
        if(listener!=null)listener.onClick(dialog,which);
    }

    private final class Option extends LinearLayout {
        final TextView label;
        final View tick;
        private int index;
        Option() {
            super(a);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(u.dp(50));
            u.pad(this,14,10,14,10);
            label=u.text("",16,u.ink,false);
            u.weight(this,label);
            addView(u.space(10));
            tick=u.icon(selected<0 && flags==null?"right":"check",selected<0 && flags==null?u.muted:u.blue,19);
            addView(tick,u.dp(19),u.dp(19));
            if(u.glass)Liquid.installGhost(u,this,18,0,0,()->chooseOption(index,this));
        }
        void bind(int i) {
            index=i;
            boolean on=flags==null ? i==selected : flags[i];
            setSelected(on);
            label.setText(choices[i]);
            label.setTextColor(on?u.blue:u.ink);
            tick.setVisibility(on||selected<0&&flags==null?VISIBLE:INVISIBLE);
            if(u.glass){
                if(on)Liquid.setAccent(u,this,u.blue,18);
                else Liquid.setGhost(u,this,18,0,0);
            }else{
                setBackground(on?u.well(18,u.blue):null);
            }
            // Setting a background can reset the padding on recycled rows.
            u.pad(this,14,10,14,10);
        }
    }

    private void chooseOption(int i,Option row){
        if(flags==null)commit(select,i);
        else{
            flags[i]=!flags[i];
            toggle.onClick(dialog,i,flags[i]);
            row.bind(i);
        }
    }

    private View list(){
        ListView view=new ListView(a);
        view.setDivider(new ColorDrawable(Color.TRANSPARENT));
        view.setDividerHeight(u.dp(u.glass?4:2));
        view.setSelector(u.glass?new ColorDrawable(Color.TRANSPARENT):u.round(Ui.alpha(u.blue,25),18));
        if(u.glass){
            view.setClipChildren(false);
            view.setClipToPadding(false);
        }
        view.setVerticalScrollBarEnabled(false);
        view.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        view.setAdapter(new BaseAdapter(){
            @Override public int getCount(){return choices.length;}
            @Override public String getItem(int i){return choices[i];}
            @Override public long getItemId(int i){return i;}
            @Override public View getView(int i,View recycled,ViewGroup parent){
                Option row=recycled instanceof Option?(Option)recycled:new Option();
                row.bind(i);
                return row;
            }
        });
        view.setOnItemClickListener((parent,row,i,id)->chooseOption(i,(Option)row));
        if(selected>0)view.setSelection(selected);
        return view;
    }

    void show(){
        LinearLayout card=u.col();
        u.pad(card,16,16,16,16);
        if(title!=null){
            TextView heading=u.text(title,19,u.ink,true);
            u.pad(heading,6,3,6,14);
            card.addView(heading);
        }
        if(message!=null){
            TextView text=u.text(message,16,u.ink,false);
            text.setLineSpacing(u.dp(4),1);
            u.pad(text,6,4,6,6);
            ScrollView scroller=new ScrollView(a);
            scroller.addView(text,MATCH_PARENT,WRAP_CONTENT);
            content=scroller;
        }else if(choices!=null)content=list();
        if(content!=null)card.addView(content,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT,1f));
        if(no==null && choices!=null && flags==null)no="取消";
        LinearLayout actions=u.row();
        actions.setClipChildren(false);
        if(other!=null&&other.length()>2&&no!=null){
            card.addView(u.gap(12));
            card.addView(u.clearButton(other,()->commit(neutral,DialogInterface.BUTTON_NEUTRAL)));
        }else if(other!=null){
            u.weight(actions,u.button(other,false,()->commit(neutral,DialogInterface.BUTTON_NEUTRAL)));
            actions.addView(u.space(8));
        }
        if(no!=null)u.weight(actions,u.button(no,false,()->commit(cancel,DialogInterface.BUTTON_NEGATIVE)));
        if(yes!=null){
            if(no!=null)actions.addView(u.space(8));
            u.weight(actions,u.clearButton(yes,()->commit(confirm,DialogInterface.BUTTON_POSITIVE)));
        }
        if(actions.getChildCount()>0){
            card.addView(u.gap(14));
            card.addView(actions);
        }
        present(dialog,u,card,cancelable);
    }

    static void present(Dialog dialog,Ui u,LinearLayout card,boolean cancelable){
        dialog.setCancelable(cancelable);
        dialog.setCanceledOnTouchOutside(cancelable);
        // A translucent control can sit over a uniform card. A dialog may
        // cover other labels, so diffuse its interior against a solid backing
        // first, even on devices without cross-window blur.
        GradientDrawable backing=new GradientDrawable();
        backing.setCornerRadius(u.dp(26));
        backing.setColor(u.wash);
        Drawable cardBg=u.round(u.surface,26);
        card.setBackground(new LayerDrawable(new Drawable[]{backing,cardBg}));
        if(cardBg instanceof Surface)((Surface)cardBg).bind(card);
        card.setClickable(true);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        u.floatView(card,10);
        FrameLayout root=new FrameLayout(u.c){
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev){
                if(u.light!=null)u.light.onTouch(ev.getRawX(),ev.getRawY(),ev.getActionMasked());
                return super.dispatchTouchEvent(ev);
            }
            @Override protected void onMeasure(int ws,int hs){
                int available=MeasureSpec.getSize(ws)-getPaddingLeft()-getPaddingRight();
                card.getLayoutParams().width=Math.max(1,Math.min(available,u.dp(420)));
                super.onMeasure(ws,hs);
            }
        };
        root.setClipChildren(false);
        root.setClipToPadding(false);
        u.pad(root,16,16,16,18);
        if(cancelable)root.setOnClickListener(v->dialog.cancel());
        root.addView(card,new FrameLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT,Gravity.CENTER));
        dialog.setContentView(root);
        Window win=dialog.getWindow();
        if(win!=null){
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            win.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.WRAP_CONTENT);
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(u.dark?.58f:.28f);
        }
        if(ValueAnimator.areAnimatorsEnabled()){
            card.setAlpha(0f);card.setScaleX(.969f);card.setScaleY(.969f);
            card.setTranslationY(u.dp(22));
        }
        dialog.show();
        if(ValueAnimator.areAnimatorsEnabled()){
            card.animate().alpha(1).scaleX(1).scaleY(1).translationY(0)
                    .setDuration(235).setInterpolator(u.smooth).start();
            if(u.glass)FrameLight.illuminate(card,u,true,EdgeBeam.BLUE);
        }
    }

    static Dialog busy(MainActivity a){
        Ui u=a.u;
        Dialog dialog=new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        LinearLayout panel=u.card();
        panel.setGravity(Gravity.CENTER);
        ProgressBar spinner=new ProgressBar(a);
        spinner.setContentDescription("正在处理");
        spinner.setIndeterminateTintList(ColorStateList.valueOf(u.blue));
        panel.addView(spinner,u.dp(32),u.dp(32));
        dialog.setContentView(panel);
        Window window=dialog.getWindow();
        if(window!=null){
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(.23f);
            window.setLayout(u.dp(80),u.dp(80));
        }
        return dialog;
    }

    static Switch preference(Ui u,String label,boolean on){
        Switch sw=new Switch(u.c);
        sw.setText(label);
        sw.setTextSize(16);
        sw.setTextColor(u.ink);
        sw.setSwitchPadding(u.dp(12));
        sw.setMinHeight(u.dp(50));
        sw.setBackground(null);
        sw.setChecked(on);
        int[][] states={{android.R.attr.state_checked},{}};
        // Preserve the framework's drag, focus and accessibility semantics.
        sw.setShowText(false);
        sw.setSplitTrack(false);
        sw.setSwitchMinWidth(u.dp(50));
        sw.setThumbTintList(null);
        sw.setTrackTintList(null);
        GradientDrawable track=new GradientDrawable();
        track.setColor(new ColorStateList(states,new int[]{u.button,Ui.alpha(u.muted,80)}));
        track.setCornerRadius(u.dp(15));
        track.setSize(u.dp(50),u.dp(29));
        sw.setTrackDrawable(track);
        GradientDrawable thumb=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.WHITE,0xfffcfdff,0xffe6edf7});
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(u.dp(24),u.dp(24));
        sw.setThumbDrawable(new InsetDrawable(thumb,u.dp(2.5f)));
        return sw;
    }

    static void minutes(MainActivity a,int start,IntConsumer accept){
        Ui u=a.u;
        GlassSheet sheet=new GlassSheet(a);
        LinearLayout body=u.col(),row=u.row();
        u.pad(body,6,6,6,4);
        row.setClipChildren(false);
        EditText amount=new EditText(a);
        amount.setTextColor(u.ink);amount.setTextSize(24);
        amount.setSingleLine();
        amount.setInputType(InputType.TYPE_CLASS_NUMBER);
        amount.setImeOptions(EditorInfo.IME_ACTION_DONE);
        amount.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});
        amount.setSelectAllOnFocus(true);
        amount.setBackground(u.well(22));
        amount.setGravity(Gravity.CENTER);
        amount.setMinHeight(u.dp(54));
        amount.setContentDescription("每日分钟数");
        amount.setText(Integer.toString(start));
        java.util.function.IntSupplier value=()->{
            try{return Integer.parseInt(amount.getText().toString());}
            catch(NumberFormatException e){return 0;}
        };
        IntConsumer set=n->{
            amount.setText(Integer.toString(Math.max(5,Math.min(120,n))));
            amount.selectAll();
        };
        TextView less=u.button("−",false,()->set.accept(value.getAsInt()-1));
        TextView more=u.button("＋",false,()->set.accept(value.getAsInt()+1));
        less.setContentDescription("减少一分钟");more.setContentDescription("增加一分钟");
        row.addView(less,u.dp(48),u.dp(48));row.addView(u.space(10));u.weight(row,amount);
        row.addView(u.space(10));row.addView(more,u.dp(48),u.dp(48));
        body.addView(row);body.addView(u.gap(14));
        LinearLayout presets=u.row();
        presets.setClipChildren(false);
        for(int minutes:new int[]{10,15,30,45}){
            if(presets.getChildCount()>0)presets.addView(u.space(8));
            TextView key=u.pill(minutes+"",()->set.accept(minutes));
            key.setContentDescription(minutes+" 分钟");
            u.pad(key,5,5,5,5);u.weight(presets,key);
        }
        body.addView(presets);body.addView(u.gap(12));
        TextView hint=u.text("每天 5 至 120 分钟",14,u.muted,false);
        hint.setGravity(Gravity.CENTER);
        body.addView(hint);
        sheet.valid=()->{
            int n=value.getAsInt();
            if(n>=5&&n<=120)return true;
            hint.setText("请输入 5 至 120 之间的整数");
            hint.setTextColor(u.red);
            amount.selectAll();
            return false;
        };
        amount.setOnEditorActionListener((v,action,event)->{
            if(action!=EditorInfo.IME_ACTION_DONE)return false;
            sheet.commit(sheet.confirm,DialogInterface.BUTTON_POSITIVE);
            return true;
        });
        sheet.setTitle("每日分钟数").setView(a.scroll(body))
                .setPositiveButton("完成",(d,w)->accept.accept(value.getAsInt())).setNegativeButton("取消",null).show();
    }
}
