package cn.liuying.player;

import android.content.Intent;
import android.net.Uri;
import android.os.*;
import java.io.*;

// Uninterrupted playback before and after the periodic resume checkpoints.
public class SoakProbe extends GestureProbe {
    @Override void runSuite()throws Exception{
        if(!Build.PRODUCT.startsWith("sdk_gphone"))throw new AssertionError("emulator only");
        getTargetContext().getSharedPreferences("settings",0).edit().clear().commit();
        getTargetContext().getSharedPreferences("progress",0).edit().clear().commit();
        browser=(Browser)startActivitySync(new Intent(getTargetContext(),Browser.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        File file=new File(browser.getCacheDir(),"continuous.mp4");
        try(InputStream in=browser.getAssets().open("continuous.mp4");OutputStream out=new FileOutputStream(file)){
            byte[] block=new byte[65536];int n;
            while((n=in.read(block))>0)out.write(block,0,n);
        }
        Library lib=new Library(browser,"local","test");
        Library.Item item=lib.item(Uri.fromFile(file).toString(),"","continuous.mp4",file.length(),file.lastModified(),false,null,null);
        lib.items.add(item);
        runOnMainSync(()->{
            browser.root="content://test/";browser.all=lib.items;browser.filter();
            browser.list.performItemClick(null,0,0);
        });
        ready(0);
        long until=SystemClock.elapsedRealtime()+230000;
        int[] displayed={0};long[] time={0};
        while(time[0]<180000){
            SystemClock.sleep(5000);
            if(SystemClock.elapsedRealtime()>until)throw new AssertionError("slow playback");
            runOnMainSync(()->{
                int pictures=current.frames();long pos=current.video.getTime();
                if(pictures<=displayed[0]||pos<=time[0]||current.failed||current.frameWarning)report.putString("stalled","at "+pos);
                displayed[0]=pictures;time[0]=pos;
            });
            if(report.containsKey("stalled"))throw new AssertionError("stalled frames");
        }
        if(browser.progress.getLong(item.id,0)<140000)throw new AssertionError("missing checkpoint");
        report.putString("continuous","time="+time[0]+" displayed="+displayed[0]);
        runOnMainSync(current::finish);
        await("checkpoint",()->browser.browsing&&browser.playing==null&&browser.progress.getLong(item.id,0)>=179000,5000);
        runOnMainSync(()->browser.list.performItemClick(null,0,0));ready(0);
        await("resume-after-soak",()->current.video.getTime()>179000&&current.frames()>=5,6500);
    }
}
