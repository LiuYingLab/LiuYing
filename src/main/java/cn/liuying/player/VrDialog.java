package cn.liuying.player;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

/** Dock next to the video so both eyes remain visible even when switching to landscape. */
final class VrDialog {
    private final VrPlayer vr;
    private final Watch a;
    private final FrameLayout root;
    private final LinearLayout dock,page;
    private final int[] selected=new int[3];
    private final TextView[][] choices=new TextView[3][];
    private final TextView[] headings=new TextView[3];
    private LinearLayout slider;
    private TextView normal,spacing,info;
    private CheckBox swap,compressed,gyro;
    private SeekBar distance;
    private final View.OnLayoutChangeListener layout=(v,l,t,r,b,ol,ot,or,ob)->{
        if(r-l!=or-ol||b-t!=ob-ot)place(r-l,b-t);
    };
    VrDialog(VrPlayer vr){
        this.vr=vr;a=vr.a;
        root=(FrameLayout)a.picture.getParent();
        dock=new LinearLayout(a);dock.setOrientation(LinearLayout.VERTICAL);
        dock.setBackgroundColor(0xff101b25);dock.setClickable(true);
        page=new LinearLayout(a);page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(a.dp(12),0,a.dp(12),a.dp(12));
    }
    private void place(int w,int h){
        if(w<=0||h<=0||vr.panel!=this)return;
        boolean side=w>h;
        int right=side?Math.min(a.dp(354),Math.round(w*.46f)):0;
        int bottom=side?0:Math.min(a.dp(434),Math.round(h*.58f));
        // Keep the spacing control in reach on a phone turned sideways.
        boolean compact=side&&h<a.dp(466);
        for(TextView heading:headings)heading.setVisibility(compact?View.GONE:View.VISIBLE);
        info.setVisibility(compact?View.GONE:View.VISIBLE);
        page.setPadding(a.dp(12),compact?a.dp(8):0,a.dp(12),a.dp(8));
        dock.setLayoutParams(new FrameLayout.LayoutParams(side?right:-1,side?-1:bottom,
                side?Gravity.RIGHT:Gravity.BOTTOM));
        WindowInsets insets=root.getRootWindowInsets();
        DisplayCutout cutout=insets==null?null:insets.getDisplayCutout();
        dock.setPadding(0,0,cutout==null?0:cutout.getSafeInsetRight(),
                cutout==null?0:cutout.getSafeInsetBottom());
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)a.picture.getLayoutParams();
        lp.setMargins(0,0,right,bottom);a.picture.setLayoutParams(lp);
        a.feedbackPanel.setTranslationX(-right/2f);a.feedbackPanel.setTranslationY(-bottom/2f);
        a.tools.position();
    }
    void close(){
        if(vr.panel!=this)return;
        a.gestures.cancel();
        vr.panel=null;
        root.removeOnLayoutChangeListener(layout);
        root.removeView(dock);
        a.feedbackPanel.setTranslationX(0);a.feedbackPanel.setTranslationY(0);
        a.picture.setLayoutParams(new FrameLayout.LayoutParams(-1,-1));
        a.tools.position();
        if(!a.isFinishing())a.show();
    }
    private TextView text(String title,int size,int color){
        TextView v=new TextView(a);v.setText(title);v.setTextSize(size);v.setTextColor(color);
        return v;
    }
    private TextView label(String title){
        TextView v=text(title,13,0xffa8becd);
        v.setPadding(a.dp(4),a.dp(8),0,a.dp(3));page.addView(v);return v;
    }
    private void style(TextView t,boolean on){
        t.setSelected(on);t.setTextColor(on?a.accent:0xffe1e9ef);
        GradientDrawable bg=new GradientDrawable();
        bg.setCornerRadius(a.dp(10));bg.setColor(on?0xff183e3b:0xff223240);
        if(on)bg.setStroke(a.dp(1),0xff529d91);
        t.setBackground(bg);
    }
    private void header(){
        LinearLayout bar=new LinearLayout(a);bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(a.dp(16),0,a.dp(4),0);dock.addView(bar,-1,a.dp(60));
        LinearLayout titles=new LinearLayout(a);titles.setOrientation(LinearLayout.VERTICAL);
        TextView name=text("VR 观看",17,0xffeff7fa);name.setTypeface(Typeface.DEFAULT_BOLD);
        titles.addView(name);titles.addView(text("实时预览 · 自动记住本片",12,0xff9cb1c0));
        bar.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        normal=text("普通播放",14,a.accent);normal.setGravity(Gravity.CENTER);
        normal.setContentDescription("普通播放");
        normal.setOnClickListener(v->{if(vr.apply(null))update();});
        bar.addView(normal,a.dp(86),a.dp(38));
        ImageButton close=new ImageButton(a);close.setImageResource(R.drawable.ic_clear);
        close.setContentDescription("关闭 VR 设置");close.setBackgroundResource(android.R.drawable.list_selector_background);
        close.setOnClickListener(v->close());bar.addView(close,a.dp(46),a.dp(48));
        View line=new View(a);line.setBackgroundColor(0xff263846);dock.addView(line,-1,1);
    }
    private void options(int group,String... titles){
        choices[group]=new TextView[titles.length];
        LinearLayout row=new LinearLayout(a);page.addView(row,-1,-2);
        for(int i=0;i<titles.length;i++){
            TextView t=text(titles[i],14,0xffe1e9ef);t.setGravity(Gravity.CENTER);
            t.setContentDescription(titles[i]);t.setSingleLine();
            t.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,a.dp(42),1);
            lp.setMargins(a.dp(3),a.dp(2),a.dp(3),a.dp(2));row.addView(t,lp);
            int value=i;
            t.setOnClickListener(v->{selected[group]=value;change();});
            choices[group][i]=t;
        }
    }
    private CheckBox option(String name,boolean checked){
        CheckBox b=new CheckBox(a);b.setText(name);b.setChecked(checked);b.setTextSize(14);
        b.setTextColor(0xffe1e9ef);b.setContentDescription(name);b.setOnClickListener(v->change());
        page.addView(b,-1,a.dp(42));return b;
    }
    private void change(){
        if(!vr.apply(new VrFormat(selected[0],selected[1],selected[2]==1,
                swap.isChecked(),compressed.isChecked(),gyro.isEnabled()&&gyro.isChecked(),distance.getProgress()-15))){
            a.tools.notice("请等视频画面出现后重试");return;
        }
        update();
    }
    private void update(){
        boolean active=vr.active();
        style(normal,!active);
        for(int i=0;i<choices.length;i++)for(int j=0;j<choices[i].length;j++)
            style(choices[i][j],selected[i]==j&&(i!=0||active));
        boolean pano=selected[0]!=0,stereo=selected[1]!=0,split=selected[2]==1;
        compressed.setVisibility(active&&!pano&&stereo?View.VISIBLE:View.GONE);
        swap.setVisibility(active&&stereo?View.VISIBLE:View.GONE);
        swap.setText(split?"交换左右眼":selected[1]==1?"显示右眼画面":"显示下半幅画面");
        swap.setContentDescription(swap.getText());
        gyro.setVisibility(active&&pano?View.VISIBLE:View.GONE);
        slider.setVisibility(active&&split?View.VISIBLE:View.GONE);
        info.setText(!active?"选择片源投影开始预览，点 × 收起设置。":
                pano?"单指拖动画面转向，双指缩放。":"双指缩放画面，点 × 收起设置。");
    }
    private void showSpacing(int value){
        spacing.setText("眼距  "+(value>0?"+":"")+value);
    }
    void show(){
        header();
        ScrollView scroll=new ScrollView(a);scroll.addView(page);
        dock.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        VrFormat f=vr.active()?vr.format:new VrFormat(VrFormat.FULL,VrFormat.MONO,false,false,false,false,0);
        selected[0]=f.projection;selected[1]=f.packing;selected[2]=f.split?1:0;
        headings[0]=label("片源投影");
        options(0,"平面 3D","180° 全景","360° 全景","180° 鱼眼");
        headings[1]=label("画面排列");
        options(1,"单画面","左右","上下");
        headings[2]=label("观看方式");
        options(2,"手机全屏","眼镜分屏");
        swap=option("交换左右眼",f.swap);
        compressed=option("还原半宽或半高的 3D 画面",f.compressed);
        gyro=option(vr.rotation==null?"设备不支持转动感应":"跟随手机转动",f.gyro);
        gyro.setEnabled(vr.rotation!=null);
        slider=new LinearLayout(a);slider.setGravity(Gravity.CENTER_VERTICAL);
        slider.setPadding(a.dp(5),0,0,0);page.addView(slider,-1,a.dp(44));
        spacing=text("",14,0xffe1e9ef);slider.addView(spacing,a.dp(78),-2);
        distance=new SeekBar(a);distance.setMax(30);distance.setProgress(f.spacing+15);
        distance.setKeyProgressIncrement(1);distance.setContentDescription("双眼画面间距");
        distance.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean fromUser){
                showSpacing(value-15);
                if(fromUser&&vr.active()){
                    VrFormat old=vr.format;
                    vr.apply(new VrFormat(old.projection,old.packing,old.split,old.swap,old.compressed,old.gyro,value-15));
                }
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        showSpacing(f.spacing);
        slider.addView(distance,new LinearLayout.LayoutParams(0,-1,1));info=label("");update();
        root.addView(dock);
        root.addOnLayoutChangeListener(layout);place(root.getWidth(),root.getHeight());
    }
}
