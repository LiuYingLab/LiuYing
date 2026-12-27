package cn.liuying.player;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;
import jcifs.CIFSContext;

/** Offline only. Check rendered pixels as well as the player clock after a real task stop. */
public class ResumeProbe extends GestureProbe {
    static final String HOME="smb://demo/影库/";
    public static class GateBrowser extends Browser {
        volatile boolean hold=true,fail,entered;
        @Override Library smbLibrary(String path,String account){
            return new Library(getApplicationContext(),path,account){
                @Override void readLevel(String parent,String folder,CIFSContext auth,Consumer<Item> out)throws IOException,InterruptedException{
                    entered=true;
                    while(hold)Thread.sleep(20);
                    if(fail)throw new IOException("fixture");
                    out.accept(item(parent+"新目录/",folder,"新目录",0,1,true,null,null));
                }
            };
        }
    }
    volatile SystemWatch system;
    @Override public void callActivityOnResume(Activity activity){
        super.callActivityOnResume(activity);
        if(activity instanceof SystemWatch)system=(SystemWatch)activity;
    }
    void front(){
        getTargetContext().getSystemService(ActivityManager.class).getAppTasks().get(0).moveToFront();
    }
    void directory()throws Exception{
        Context c=getTargetContext();
        c.getSharedPreferences("settings",0).edit().clear().putString("mount",HOME).commit();
        Library lib=new Library(c,HOME,"");
        VideoIndex.get(c).store(VideoIndex.scope(HOME,""),HOME,1,Collections.singletonList(
            lib.item(HOME+"旧目录/","","旧目录",0,1,true,null,null)));
        GateBrowser app=(GateBrowser)startActivitySync(new Intent(c,GateBrowser.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        browser=app;
        await("cold-connecting",()->app.busy&&app.entered,8000);
        SystemClock.sleep(850);
        await("no-cache",()->app.visible.isEmpty()&&app.list.getChildCount()==0&&app.all.isEmpty(),300);
        app.hold=false;
        await("live-only",()->!app.busy&&app.visible.size()==1&&app.visible.get(0).name.equals("新目录"),5000);
        app.hold=true;app.entered=false;app.fail=true;
        runOnMainSync(()->app.moveTaskToBack(true));
        await("browser-stopped",()->!app.browsing&&app.stoppedFolder>=0,5000);
        front();
        await("warm-empty",()->app.browsing&&app.entered&&app.busy&&app.list.getChildCount()==0&&app.visible.isEmpty(),5000);
        app.hold=false;
        await("failure-empty",()->!app.busy&&app.visible.isEmpty()&&app.all.isEmpty()&&app.list.getChildCount()==0,4000);
        runOnMainSync(app::finish);
        await("gate-closed",app::isDestroyed,5000);
    }
    void picture(String name){
        long until=SystemClock.uptimeMillis()+5000;
        do{
            SystemClock.sleep(220);
            Bitmap shot=getUiAutomation().takeScreenshot();
            if(shot==null)continue;
            int w=shot.getWidth(),h=shot.getHeight(),color=0,n=0;
            for(int y=h/2-h/16;y<h/2+h/16;y+=9)for(int x=w/4;x<3*w/4;x+=9){
                int p=shot.getPixel(x,y);
                if(Math.abs(((p>>16)&255)-((p>>8)&255))>55||Math.abs((p&255)-((p>>8)&255))>55)color++;
                n++;
            }
            shot.recycle();
            if(color>n/4){passed.add(name+"-color");return;}
        }while(SystemClock.uptimeMillis()<until);
        throw new AssertionError(name+" black screen");
    }
    void background(boolean paused,boolean unplug){
        Watch w=current;
        runOnMainSync(()->w.moveTaskToBack(true));
        await("player-stopped",()->!w.foreground&&!w.video.isPlaying()&&!w.outputReady,6000);
        long at=w.video.getTime();
        int before=w.frames();
        if(unplug)noisy();
        front();
        await("same-surface-owner",()->w==current&&w.foreground&&w.outputReady&&w.video.getVLCVout().areViewsAttached(),6000);
        if(paused||unplug){
            SystemClock.sleep(900);
            await("stay-paused",()->w.pausedByUser&&!w.video.isPlaying()&&Math.abs(w.video.getTime()-at)<1000,3500);
        }else{
            await("resumed-frames",()->w.video.isPlaying()&&w.frames()>before+4&&w.video.getTime()>at+180&&w.video.getTime()<at+4500,6000);
        }
        picture(paused||unplug?"still":"moving");
    }
    void noisy(){
        runOnMainSync(()->{
            current.disconnect.observe(MediaOutput.HEADPHONES);
            current.disconnect.onReceive(current,new Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        });
    }
    @Override void runSuite()throws Exception{
        if(!Build.PRODUCT.startsWith("sdk_gphone"))throw new AssertionError("emulator only");
        directory();
        Context c=getTargetContext();
        c.getSharedPreferences("settings",0).edit().clear().putBoolean("software",immediate).commit();
        c.getSharedPreferences("progress",0).edit().clear().commit();
        browser=(Browser)startActivitySync(new Intent(c,Browser.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Library lib=new Library(c,"local","");
        File file=new File(c.getCacheDir(),"continuous.mp4");
        try(InputStream in=c.getAssets().open(file.getName());OutputStream out=new FileOutputStream(file)){
            byte[] buf=new byte[65536];int n;
            while((n=in.read(buf))>0)out.write(buf,0,n);
        }
        lib.items.add(lib.item(Uri.fromFile(file).toString(),"","连续.mp4",file.length(),0,false,null,null));
        runOnMainSync(()->{
            browser.root="content://test/";browser.all=lib.items;browser.filter();
            browser.list.performItemClick(null,0,0);
        });
        ready(0);
        await("initial-frames",()->current.frames()>6&&current.video.getTime()>1000,8000);
        picture("initial");
        runOnMainSync(()->{
            AudioDisconnect d=current.disconnect;
            d.observe(MediaOutput.SPEAKER);
            d.observe(MediaOutput.of(android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES));
            d.observe(MediaOutput.of(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP));
            d.observe(MediaOutput.of(android.media.AudioDeviceInfo.TYPE_USB_DEVICE));
            if(current.pausedByUser)throw new AssertionError("headphones hand-off");
            d.observe(MediaOutput.UNKNOWN);
            d.observe(MediaOutput.SPEAKER);
        });
        await("usb-to-speaker",()->current.pausedByUser&&!current.video.isPlaying(),3000);
        runOnMainSync(()->current.togglePlay());
        ready(0);
        background(false,false);
        background(false,false);
        runOnMainSync(()->current.togglePlay());
        await("manual-pause",()->current.pausedByUser&&!current.video.isPlaying(),3000);
        background(true,false);
        runOnMainSync(()->current.togglePlay());
        ready(0);
        background(false,true);
        runOnMainSync(()->current.togglePlay());
        ready(0);
        noisy();noisy();
        await("noisy-pause",()->current.pausedByUser&&!current.video.isPlaying(),3000);
        runOnMainSync(()->current.togglePlay());
        ready(0);
        runOnMainSync(()->{if(current.beginDrag())current.dragTo(25000);});
        await("holding",()->current.dragPaused,2500);
        noisy();
        runOnMainSync(()->current.endDrag(25000));
        SystemClock.sleep(2700);
        await("no-resume-after-drag",()->current.pausedByUser&&!current.video.isPlaying()&&current.dragPlayUntil==0,1500);
        runOnMainSync(()->current.togglePlay());
        ready(0);
        await("manual-restart",()->current.video.getTime()>25300,6000);
        picture("restarted");
        Watch old=current;
        long at=old.video.getTime();
        noisy();
        await("paused-before-recreation",()->!old.video.isPlaying(),3000);
        runOnMainSync(old::recreate);
        await("recreated-paused",()->current!=old&&current.foreground&&current.pausedByUser&&
            !current.video.isPlaying()&&current.still.isShown(),10000);
        picture("recreated");
        runOnMainSync(()->current.togglePlay());
        ready(0);
        await("restored-position",()->current.video.getTime()>=at-500&&current.video.getTime()<at+5000&&current.frames()>3,6000);
        runOnMainSync(()->current.finish());
        await("return",()->browser.playing==null&&browser.browsing,6000);
        runOnMainSync(()->browser.system(lib.items.get(0),false));
        await("system-playing",()->system!=null&&system.isPlaying()&&system.getCurrentPosition()>500,10000);
        runOnMainSync(()->system.moveTaskToBack(true));
        await("system-background",()->!system.foreground&&!system.attached&&!system.isPlaying(),6000);
        front();
        await("system-resumed",()->system.foreground&&system.attached&&system.isPlaying(),6000);
        picture("system");
        runOnMainSync(()->{
            system.disconnect.observe(MediaOutput.of(android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET));
            system.disconnect.onReceive(system,new Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        });
        await("system-noisy",()->!system.auto&&!system.isPlaying(),3000);
        runOnMainSync(()->system.moveTaskToBack(true));
        await("system-stopped",()->!system.attached,6000);
        front();
        await("system-still",()->system.foreground&&system.attached&&!system.auto&&!system.isPlaying(),6000);
        picture("system-paused");
        runOnMainSync(()->system.finish());
    }
}
