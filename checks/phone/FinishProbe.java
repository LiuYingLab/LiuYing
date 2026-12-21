package cn.liuying.player;

import android.content.Intent;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.*;
import org.videolan.libvlc.MediaPlayer;
import cn.liuying.player.Library.Item;

public class FinishProbe extends GestureProbe {
    @Override void runSuite()throws Exception{
        if(!Build.PRODUCT.startsWith("sdk_gphone"))throw new AssertionError("emulator only");
        getTargetContext().getSharedPreferences("settings",0).edit().clear().putInt("buffer",2).commit();
        getTargetContext().getSharedPreferences("progress",0).edit().clear().commit();
        browser=(Browser)startActivitySync(new Intent(getTargetContext(),Browser.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Library lib=new Library(browser,"local","test");
        for(String name:new String[]{"drift","tracks"}){
            File file=new File(browser.getCacheDir(),name+".mp4");
            try(InputStream in=browser.getAssets().open(name+".mp4");OutputStream out=new FileOutputStream(file)){
                byte[] data=new byte[65536];int n;
                while((n=in.read(data))>0)out.write(data,0,n);
            }
            lib.items.add(lib.item(Uri.fromFile(file).toString(),"测试/",file.getName(),file.length(),file.lastModified(),false,null,null));
        }
        runOnMainSync(()->{
            browser.root="content://test/";browser.all=lib.items;browser.filter();
            browser.list.performItemClick(null,0,0);
        });
        ready(0);
        await("indexed-local",()->current.frames()>=4&&current.title.getText().toString().startsWith("已索引"),5000);
        runOnMainSync(()->{if(current.beginDrag())current.dragTo(27000);});
        await("mapped-preview",()->current.still.isShown(),6000);
        runOnMainSync(()->current.endDrag(27000));
        int before=current.frames();
        await("mapped-seek",()->current.frames()>before+3&&current.video.getTime()>26000,6000);
        Watch initial=current;
        runOnMainSync(()->{current.partialPlayback=true;current.indexReady=true;});
        await("early-handoff-position",()->current!=initial&&current.started&&current.video.getTime()>26000&&
            current.getIntent().getBooleanExtra("fullIndex",false)&&current.frames()>2,12000);
        Watch prior=current;
        SubtitleTrack cues=SubtitleTrack.read(new ByteArrayInputStream(
            "1\n00:00:00,000 --> 00:00:47,000\n测试字幕\n".getBytes("UTF-8")));
        runOnMainSync(()->{
            current.tools.display(cues);current.tools.offset=500;current.tools.endAfter=true;
            current.switchDecoder(true);
        });
        await("decoder-reopen",()->current!=prior&&current.started&&current.software&&current.video.getTime()>25500&&current.frames()>2,11000);
        await("preserve-options",()->current.tools.endAfter&&current.tools.offset==500&&"测试字幕".contentEquals(current.tools.text.getText()),2200);
        runOnMainSync(()->{current.tools.endAfter=false;current.tools.display(null);PlayerOptions.applyAspect(current,3);});
        await("aspect-16-9",()->current.video.getVideoScale()==MediaPlayer.ScaleType.SURFACE_16_9,2500);
        for(float rate:new float[]{0.25f,4f,1f}){
            runOnMainSync(()->{current.rate=rate;current.video.setRate(rate);});
            await("speed-"+rate,()->Math.abs(current.video.getRate()-rate)<0.001f,1200);
        }
        await("decoder-seekable",()->current.duration>30000&&current.bar.isEnabled()&&current.video.isPlaying(),3000);
        for(int target:new int[]{4000,23000,8000,15000}){
            runOnMainSync(()->{
                if(!current.beginDrag()){report.putString("blocked","at="+target);return;}
                current.dragTo(target);current.endDrag(target);
                if(current.dragPaused)report.putString("blocked","unexpected pause");
            });
            if(report.containsKey("blocked"))throw new AssertionError(report.getString("blocked"));
            SystemClock.sleep(75);
        }
        await("rapid-release",()->current.video.isPlaying()&&Math.abs(current.video.getTime()-15000)<1800,5000);
        runOnMainSync(()->{
            if(!current.beginDrag())return;
            current.dragTo(12000);
        });
        await("hold-pauses",()->current.dragPaused&&!current.video.isPlaying()&&current.prepared==12000,2500);
        runOnMainSync(()->current.endDrag(12000));
        await("hold-releases",()->current.video.isPlaying()&&Math.abs(current.video.getTime()-12000)<1800,4500);
        runOnMainSync(()->{
            if(!current.beginDrag())return;
            current.dragTo(18000);current.endDrag(18000);
            current.ui.postDelayed(()->{if(current.video.isPlaying())current.video.pause();},300);
        });
        SystemClock.sleep(650);
        int pictures=current.frames();
        await("late-pause-resumed",()->current.video.isPlaying()&&current.video.getTime()>18500&&current.frames()>pictures+4,5000);
        runOnMainSync(()->{
            if(!current.beginDrag())return;
            current.dragTo(9000);current.endDrag(9000);current.toggle.performClick();
        });
        SystemClock.sleep(900);
        await("user-pause-wins",()->current.pausedByUser&&!current.video.isPlaying()&&Math.abs(current.video.getTime()-9000)<800,4500);
        click("下一个视频");ready(1);
        await("tracks-found",()->current.video.getAudioTracksCount()>=2&&current.video.getSpuTracksCount()>=1,5000);
        int[] ids={-1,-1};
        runOnMainSync(()->{
            for(MediaPlayer.TrackDescription tr:current.video.getAudioTracks())if(tr.id>=0&&tr.id!=current.video.getAudioTrack())ids[0]=tr.id;
            for(MediaPlayer.TrackDescription tr:current.video.getSpuTracks())if(tr.id>=0)ids[1]=tr.id;
            current.video.setAudioTrack(ids[0]);current.video.setSpuTrack(ids[1]);
        });
        await("tracks-switched",()->ids[0]>=0&&ids[1]>=0&&current.video.getAudioTrack()==ids[0]&&current.video.getSpuTrack()==ids[1],4000);
        runOnMainSync(()->{current.video.setAudioDelay(100000);current.video.setSpuDelay(-200000);});
        await("sync",()->current.video.getAudioDelay()==100000&&current.video.getSpuDelay()==-200000,2000);
        runOnMainSync(()->{current.video.setAudioDelay(0);current.video.setSpuDelay(0);current.video.setSpuTrack(-1);});
        for(int i=0;i<10;i++){
            int n=i%2;
            click(n==0?"上一个视频":"下一个视频");ready(n);
            int target=2000+(i*7171)%30000;
            runOnMainSync(()->current.jump(target));
            int previous=current.frames();
            await("switch-seek-"+i,()->current.frames()>previous+3&&Math.abs(current.video.getTime()-target)<3500,8000);
        }
        runOnMainSync(()->current.finish());
        await("return-to-list",()->browser.playing==null&&browser.browsing,5000);
        runOnMainSync(()->browser.settings());SystemClock.sleep(650);screenshot("settings20");
        getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
        SystemClock.sleep(450);
        runOnMainSync(()->browser.discovery.menu());SystemClock.sleep(650);screenshot("search20");
    }
}
