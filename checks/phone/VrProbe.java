package cn.liuying.player;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
import static cn.liuying.player.VrFormat.*;

/** Verify what is actually on screen, including which eye was sampled. */
public class VrProbe extends ResumeProbe {
    boolean tagged;
    @Override public void onCreate(Bundle args){
        tagged="tagged".equals(args.getString("mode"));super.onCreate(args);
    }
    void choose(int kind,int packing,boolean split,boolean swap){
        runOnMainSync(()->current.vr.apply(new VrFormat(kind,packing,split,swap,false,false,0)));
    }
    void color(String label,float x,float y,int expected)throws Exception{
        long end=SystemClock.uptimeMillis()+6000;
        int seen=0;
        do{
            SystemClock.sleep(240);
            Bitmap screen=getUiAutomation().takeScreenshot();
            if(screen==null)continue;
            int w=screen.getWidth(),h=screen.getHeight();
            int r=0,g=0,b=0;
            for(int i=-7;i<=7;i++)for(int j=-7;j<=7;j++){
                // Sample inside the patch, away from the white grid lines at each eye's center.
                int pixel=screen.getPixel((int)(w*x)-23+i,(int)(h*y)-20+j);
                r+=Color.red(pixel);g+=Color.green(pixel);b+=Color.blue(pixel);
            }
            screen.recycle();r/=225;g/=225;b/=225;
            seen=Color.rgb(r,g,b);
            if(Math.abs(r-Color.red(expected))<82&&Math.abs(g-Color.green(expected))<82&&Math.abs(b-Color.blue(expected))<82){
                passed.add(label);return;
            }
        }while(SystemClock.uptimeMillis()<end);
        screenshot("vrfail");
        runOnMainSync(()->{
            VrView view=current.vr.view;
            report.putString("vr","active="+current.vr.active()+" surface="+current.outputReady+
                " frames="+current.frames()+" textures="+(view==null?-1:view.pictures)+" clock="+current.video.getTime()+
                " playing="+current.video.isPlaying()+" software="+current.software);
        });
        throw new AssertionError(label+" pixel="+Integer.toHexString(seen));
    }
    @Override void runSuite()throws Exception{
        if(!Build.PRODUCT.startsWith("sdk_gphone"))throw new AssertionError("emulator only");
        Context c=getTargetContext();
        c.getSharedPreferences("vr_formats",0).edit().clear().commit();
        c.getSharedPreferences("settings",0).edit().clear().putBoolean("software",immediate).commit();
        c.getSharedPreferences("progress",0).edit().clear().commit();
        browser=(Browser)startActivitySync(new Intent(c,Browser.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Library lib=new Library(c,"local","");
        File file=new File(c.getCacheDir(),tagged?"sphere.mp4":"vr.mp4");
        try(InputStream in=c.getAssets().open(file.getName());OutputStream out=new FileOutputStream(file)){
            byte[] buf=new byte[65536];int n;
            while((n=in.read(buf))>0)out.write(buf,0,n);
        }
        lib.items.add(lib.item(Uri.fromFile(file).toString(),"","VR · 测试片.mp4",file.length(),0,false,null,null));
        runOnMainSync(()->{
            browser.root="content://test/";browser.all=lib.items;browser.filter();
            browser.list.performItemClick(null,0,0);
        });
        ready(0);
        await("default-flat",()->!current.vr.active()&&current.frames()>6,8000);
        color("source",.5f,.5f,Color.CYAN);
        click("VR 观看设置");SystemClock.sleep(650);screenshot("vrsettings");
        getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
        SystemClock.sleep(500);
        choose(FULL,MONO,false,false);
        color("360-center",.5f,.5f,Color.CYAN);
        await("vr-decoding",()->current.vr.active()&&current.vr.view!=null&&current.vr.view.pictures>5&&current.video.isPlaying(),7000);
        single(0,.8f,.5f);single(2,.1f,.5f);single(1,.1f,.5f);
        await("drag-look",()->current.vr.yaw>31&&!current.dragging,2000);
        color("look-right",.5f,.5f,Color.BLUE);
        click("视角回正");SystemClock.sleep(900);
        color("center-again",.5f,.5f,Color.CYAN);
        if(tagged){
            await("native-spherical",()->current.vr.nativeProjection,1500);
            runOnMainSync(()->current.vr.apply(null));ready(0);return;
        }
        choose(HALF,SBS,false,false);
        color("180-left",.5f,.5f,Color.RED);
        choose(FISHEYE,SBS,false,true);
        color("fish-right",.5f,.5f,Color.BLUE);
        choose(FLAT,TB,false,false);
        color("upper",.5f,.5f,Color.GREEN);
        choose(FLAT,TB,false,true);
        color("lower",.5f,.5f,Color.YELLOW);
        choose(HALF,SBS,true,false);
        await("landscape",()->current.touch.getWidth()>current.touch.getHeight(),6000);
        color("eye-left",.25f,.5f,Color.RED);color("eye-right",.75f,.5f,Color.BLUE);
        choose(HALF,SBS,true,true);
        color("swap-left",.25f,.5f,Color.BLUE);color("swap-right",.75f,.5f,Color.RED);
        runOnMainSync(()->{current.jump(22000);current.hideControls();});
        await("seek-vr",()->current.video.getTime()>=21500&&current.video.getTime()<26500,7500);
        color("seek-picture",.25f,.5f,Color.BLUE);
        runOnMainSync(()->current.moveTaskToBack(true));
        await("vr-stopped",()->!current.foreground&&current.vr.view==null&&!current.video.isPlaying(),6000);
        front();
        await("vr-resumed",()->current.foreground&&current.video.isPlaying()&&current.outputReady,7000);
        color("resumed-left",.25f,.5f,Color.BLUE);
        noisy();await("headset",()->current.pausedByUser&&!current.video.isPlaying(),3500);
        runOnMainSync(()->current.vr.apply(null));
        await("off-paused",()->!current.vr.active()&&current.outputReady&&current.pausedByUser&&!current.video.isPlaying(),7000);
        color("mono-again",.5f,.5f,Color.CYAN);
        runOnMainSync(()->current.togglePlay());
        ready(0);
        choose(FLAT,SBS,false,false);color("flat-left",.5f,.5f,Color.RED);
        runOnMainSync(()->current.vr.apply(null));
        ready(0);color("normal",.5f,.5f,Color.CYAN);
    }
}
