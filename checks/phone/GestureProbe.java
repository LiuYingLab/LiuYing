package cn.liuying.player;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Exercises the real player and browser using two silent, private fixtures only. */
public class GestureProbe extends Instrumentation {
    public static class Browser extends Main {
        @Override void sources(){} // No system picker and no network on the synthetic source.
    }
    volatile Watch current;
    Browser browser;
    Bundle report=new Bundle();
    final List<String> passed=new ArrayList<>();
    long down;
    boolean emulatorVolume,immediate;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        immediate="immediate".equals(args.getString("mode"));
        emulatorVolume="1".equals(args.getString("emulatorVolume"))&&android.os.Build.PRODUCT.startsWith("sdk_gphone");
        start();
    }
    @Override public void callActivityOnResume(Activity activity){
        super.callActivityOnResume(activity);
        if(activity instanceof Watch)current=(Watch)activity;
    }
    void await(String label,BooleanSupplier condition,long timeout){
        long until=SystemClock.uptimeMillis()+timeout;
        do{
            boolean[] ok={false};
            runOnMainSync(()->ok[0]=condition.getAsBoolean());
            if(ok[0]){passed.add(label);return;}
            SystemClock.sleep(60);
        }while(SystemClock.uptimeMillis()<until);
        runOnMainSync(()->{
            Watch w=current;
            if(browser!=null)report.putString("view","busy="+browser.busy+" itemCount="+browser.visible.size()+
                " rows="+browser.list.getChildCount()+" shelf="+browser.shelf+" status="+browser.status.getText()+
                " first="+browser.list.getFirstVisiblePosition()+" top="+(browser.list.getChildCount()>0?browser.list.getChildAt(0).getTop():0));
            if(w!=null)report.putString("player","index="+w.index+" started="+w.started+" fg="+w.foreground+
                " duration="+w.duration+" locked="+w.locked+" dragging="+w.dragging+" frame="+w.still.isShown()+
                " missed="+w.missedFrame+" target="+w.scrub.target+" prepared="+w.prepared+" ended="+w.ended+
                " pos="+(w.video!=null?w.video.getTime():-1)+" frames="+(w.video!=null?w.frames():-1)+
                " state="+(w.video!=null?w.video.getPlayerState():-1)+" text="+w.feedback.getText());
        });
        throw new AssertionError(label);
    }
    void ready(int i){
        await("ready"+i,()->current!=null&&current.index==i&&current.foreground&&current.started&&
            current.duration>30000&&current.bar.isEnabled()&&current.video.isPlaying(),15000);
    }
    void single(int action,float x,float y){
        runOnMainSync(()->{
            View target=current.touch;
            long now=SystemClock.uptimeMillis();
            if(action==MotionEvent.ACTION_DOWN)down=now;
            MotionEvent event=MotionEvent.obtain(down,now,action,x*target.getWidth(),y*target.getHeight(),0);
            target.dispatchTouchEvent(event);event.recycle();
        });
    }
    void pair(int action,float width){
        runOnMainSync(()->{
            View view=current.touch;
            MotionEvent.PointerProperties[] props=new MotionEvent.PointerProperties[2];
            MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[2];
            for(int i=0;i<2;i++){
                props[i]=new MotionEvent.PointerProperties();props[i].id=i;
                props[i].toolType=MotionEvent.TOOL_TYPE_FINGER;
                coords[i]=new MotionEvent.PointerCoords();
                coords[i].x=view.getWidth()*(0.5f+width*(i-0.5f));
                coords[i].y=view.getHeight()/2f;coords[i].pressure=1;coords[i].size=1;
            }
            MotionEvent event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,2,props,coords,0,0,1,1,0,0,0,0);
            view.dispatchTouchEvent(event);event.recycle();
        });
    }
    View find(View v,String name){
        if(name.contentEquals(String.valueOf(v.getContentDescription())))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){
                View hit=find(g.getChildAt(i),name);if(hit!=null)return hit;
            }
        }
        return null;
    }
    void click(String label){
        runOnMainSync(()->{
            current.show();
            View v=find(current.getWindow().getDecorView(),label);
            if(v!=null&&v.isEnabled())v.performClick();
        });
    }
    void volume(){
        android.media.AudioManager audio=getTargetContext().getSystemService(android.media.AudioManager.class);
        int music=android.media.AudioManager.STREAM_MUSIC;
        int before=audio.getStreamVolume(music);
        float end=before>audio.getStreamMaxVolume(music)/2?0.78f:0.22f;
        try{
            single(0,0.75f,0.5f);single(2,0.75f,end);single(1,0.75f,end);
            await("media-volume",()->audio.getStreamVolume(music)!=before,1500);
        }finally{audio.setStreamVolume(music,before,0);}
    }
    void screenshot(String name)throws Exception{
        android.graphics.Bitmap b=getUiAutomation().takeScreenshot();
        if(b==null)throw new AssertionError("capture");
        try(OutputStream out=browser.openFileOutput(name+".png",0)){b.compress(android.graphics.Bitmap.CompressFormat.PNG,95,out);}
        finally{b.recycle();}
    }
    void runSuite()throws Exception{
        getTargetContext().getSharedPreferences("progress",0).edit().clear().commit();
        getTargetContext().getSharedPreferences("settings",0).edit().clear().commit();
        browser=(Browser)startActivitySync(new Intent(getTargetContext(),Browser.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Library lib=new Library(getTargetContext(),"local","test");
        for(String which:new String[]{"start","tail"}){
            File file=new File(getTargetContext().getCacheDir(),which+".mp4");
            try(InputStream in=getTargetContext().getAssets().open(which+".mp4");OutputStream out=new FileOutputStream(file)){
                byte[] buf=new byte[32768];int n;
                while((n=in.read(buf))!=-1)out.write(buf,0,n);
            }
            lib.items.add(lib.item(Uri.fromFile(file).toString(),"测试目录/","流影 · "+which+".mp4",file.length(),0,false,null,null));
        }
        runOnMainSync(()->{
            browser.root="content://test/";browser.all=lib.items;browser.filter();
            browser.search.setText("测试 ly");
        });
        await("pinyin",()->browser.visible.size()==2,1000);
        if(emulatorVolume){
            runOnMainSync(()->browser.layoutMode(1));
            await("preview-cache",()->browser.cache.get(browser.visible.get(0).key())!=null,7000);
            runOnMainSync(()->{
                browser.layoutMode(0);browser.cache.evictAll();browser.layoutMode(1);
            });
            await("reload-cached-thumbnail",()->browser.cache.get(browser.visible.get(0).key())!=null,5000);
        }
        if(emulatorVolume){
            for(int n=2;n<=4;n++){
                final int columns=n;
                runOnMainSync(()->browser.layoutMode(columns));
                await("wall-"+n,()->browser.list.getChildCount()==2&&browser.list.getChildAt(0) instanceof Wall&&
                    ((android.widget.GridView)browser.list).getNumColumns()==columns,3000);
            }
            runOnMainSync(()->browser.layoutMode(2));
            await("cover-duration",()->browser.visible.get(0).duration>=40000&&browser.visible.get(1).duration>=40000,4000);
            runOnMainSync(()->{
                browser.search.setText("");
                browser.source.setText("本机视频 · 测试片");
                browser.progress.edit().putLong(browser.visible.get(0).id,7000).putBoolean("star:"+browser.visible.get(1).id,true).apply();
                browser.reloadMarks();
            });
            SystemClock.sleep(500);screenshot("wall");
            runOnMainSync(()->{browser.progress.edit().remove(browser.visible.get(0).id).apply();browser.reloadMarks();});
        }
        runOnMainSync(()->browser.list.performItemClick(null,0,0));
        ready(0);
        await("frames-at-start",()->current.frames()>4,4000);
        if(emulatorVolume){
            runOnMainSync(()->current.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            await("landscape-layout",()->current.touch.getWidth()>current.touch.getHeight()&&current.controls.isShown(),5000);
            SystemClock.sleep(700);
            runOnMainSync(()->current.show());
            await("time-labels",()->current.remaining.length()>0&&current.toggle.getWidth()>0,2000);
            android.graphics.Bitmap screen=getUiAutomation().takeScreenshot();
            if(screen!=null){
                try(OutputStream out=browser.openFileOutput("player.png",0)){
                    screen.compress(android.graphics.Bitmap.CompressFormat.PNG,95,out);
                }finally{screen.recycle();}
            }
            runOnMainSync(()->current.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
            await("portrait-layout",()->current.touch.getHeight()>current.touch.getWidth(),5000);
            SystemClock.sleep(550);
        }
        if(emulatorVolume){
            runOnMainSync(()->{
                current.tools.note(-1,2000,"第一处");current.tools.note(-1,2500,"第二处");current.tools.note(1,2500,"改过");
                current.tools.schedule(SystemClock.elapsedRealtime()+300000);
            });
            await("bookmarks",()->current.tools.notes().length()==2&&"改过".equals(current.tools.notes().optJSONArray(1).optString(1)),1200);
            File sub=new File(browser.getCacheDir(),"caption.srt");
            try(OutputStream out=new FileOutputStream(sub)){out.write("1\\n00:00:00,000 --> 00:00:40,000\\n流影字幕\\n".replace("\\n","\n").getBytes("UTF-8"));}
            runOnMainSync(()->current.tools.load(Uri.fromFile(sub),null));
            await("subtitles",()->"流影字幕".contentEquals(current.tools.text.getText())&&current.tools.text.isShown(),4500);
            SystemClock.sleep(250);screenshot("caption");
            runOnMainSync(()->current.tools.offset=50000);
            await("subtitle-delay",()->!current.tools.text.isShown(),1200);
            int previousPictures=current.frames();
            runOnMainSync(()->{current.tools.display(null);current.tools.note(-1,8400,"跳转测试");current.tools.jumpNote(current.tools.notes().optJSONArray(2).optLong(0));});
            await("bookmark-seek",()->current.video.getTime()>=8000,3000);
            if(!immediate)await("bookmark-frames",()->current.video.getTime()>=8000&&current.frames()>previousPictures+3,8000);
        }
        runOnMainSync(()->{current.rate=1.25f;current.video.setRate(1.25f);});
        single(0,0.5f,0.5f);
        await("hold2x",()->current.boosting&&current.video.getRate()==2f,2000);
        single(1,0.5f,0.5f);
        await("restore",()->!current.boosting&&current.video.getRate()==1.25f,1000);
        single(0,0.5f,0.5f);
        await("hold-again",()->current.boosting,2000);
        single(MotionEvent.ACTION_CANCEL,0.5f,0.5f);
        await("cancel-boost",()->!current.boosting&&current.video.getRate()==1.25f,1000);
        if(emulatorVolume)volume();
        single(0,0.25f,0.5f);single(2,0.25f,0.29f);single(1,0.25f,0.29f);
        await("brightness",()->current.getWindow().getAttributes().screenBrightness>0,500);
        single(0,0.4f,0.5f);
        pair(MotionEvent.ACTION_POINTER_DOWN|256,0.2f);
        pair(MotionEvent.ACTION_MOVE,0.4f);
        pair(MotionEvent.ACTION_POINTER_UP|256,0.4f);
        single(1,0.3f,0.5f);
        await("zoom",()->Math.abs(current.picture.getScaleX()-2)<0.01f&&!current.dragging,500);
        click("锁定画面");
        single(0,0.1f,0.5f);single(2,0.7f,0.5f);single(1,0.7f,0.5f);
        await("lock",()->current.locked&&!current.dragging&&current.unlock.isShown()&&!current.controls.isShown(),500);
        runOnMainSync(()->current.unlock.performLongClick());
        single(0,0.2f,0.5f);single(2,0.52f,0.5f);
        await("drag",()->!current.locked&&current.dragging&&current.scrub.target>12000,700);
        await("preview",()->current.dragging&&current.still.isShown(),5000);
        runOnMainSync(()->{
            current.previews.cancel();
            for(int i=0;i<12;i++)current.displayFrame(current.scrub.target,null);
        });
        await("silent-missing-frame",()->current.dragging&&!current.still.isShown()&&current.missedFrame,1000);
        single(1,0.52f,0.5f);
        await("swipe",()->!current.dragging&&current.video.getTime()>12000&&current.video.isPlaying(),5000);
        Watch owner=current;
        long expected=owner.scrub.target;
        int afterSeek=current.frames();
        long seekStart=SystemClock.elapsedRealtime();
        StringBuilder frameTrace=new StringBuilder();
        await("frames-after-seek",()->{
            long elapsed=SystemClock.elapsedRealtime()-seekStart;
            if(current.video==null||!current.started)return false;
            int pictures=current.frames();long t=current.video.getTime();
            if(frameTrace.length()<800){
                frameTrace.append(" ").append(elapsed).append("/").append(t).append("/").append(pictures);
                report.putString("seekStats",frameTrace.toString());
            }
            return pictures>(current==owner?afterSeek:0)+4&&t>=expected-1000&&t<=expected+10000&&current.video.isPlaying();
        },8000);
        long latency=SystemClock.elapsedRealtime()-seekStart;
        report.putLong("firstMovingPicturesMs",latency);
        // A real decoder restart has to release the locked codec and open a second activity.
        // Native seeks retain the original 4-second deadline.
        if(current==owner&&latency>4000)throw new AssertionError("slow seek without recovery");
        if(current!=owner){
            report.putBoolean("softwareRecovery",current.software);
            if(!owner.recovering||!current.software||current.tools.settings.contains("software:"+current.key)||current.tools.until<=0||
                    Math.abs(current.getIntent().getLongExtra("startBookmark",-1)-expected)>10)
                throw new AssertionError("unexpected recovery state");
        }
        if(immediate)return;
        long[] pauseAt={0};
        runOnMainSync(()->{
            pauseAt[0]=current.pending>=0?current.pending:current.video.getTime();current.toggle.performClick();
        });
        await("pause-button",()->current.pausedByUser&&"播放".contentEquals(current.toggle.getContentDescription()),500);
        // The decoder can report a keyframe timestamp before finishing a seek.
        // Assert against the requested destination once it settles, and check that it holds.
        StringBuilder trace=new StringBuilder("target="+pauseAt[0]);
        long startPause=SystemClock.elapsedRealtime();
        await("pause",()->{
            if(trace.length()<300)trace.append(" ").append(SystemClock.elapsedRealtime()-startPause)
                .append("/").append(current.video.getPlayerState()).append("/").append(current.video.getTime());
            report.putString("trace",trace.toString());
            return !current.video.isPlaying()&&Math.abs(current.video.getTime()-pauseAt[0])<800;
        },6000);
        SystemClock.sleep(620);
        long stopped=current.video.getTime();
        if(Math.abs(stopped-pauseAt[0])>800)throw new AssertionError("stopped at "+stopped+" requested "+pauseAt[0]);
        SystemClock.sleep(400);
        await("paused-still",()->!current.video.isPlaying()&&Math.abs(current.video.getTime()-stopped)<120,500);
        single(0,0.25f,0.5f);single(2,0.4f,0.5f);
        await("paused-scrub",()->current.dragging&&current.prepared>12000,2000);
        single(1,0.4f,0.5f);
        SystemClock.sleep(300);
        await("stay-paused",()->!current.dragging&&!current.video.isPlaying(),500);
        runOnMainSync(()->current.toggle.performClick());
        await("unpause",()->current.video.isPlaying(),2000);
        click("下一个视频");
        ready(1);
        if(emulatorVolume)await("timer-and-watch-stats",()->current.tools.until>0&&
            browser.progress.getLong("watched:"+browser.visible.get(0).id,0)>0,1500);
        await("settings",()->current.rate==1.25f&&current.getWindow().getAttributes().screenBrightness>0,800);
        click("上一个视频");
        ready(0);
        if(emulatorVolume)await("saved-bookmarks",()->current.tools.notes().length()==3,1500);
        await("resume",()->current.video.getTime()>12000,5000);
        runOnMainSync(()->current.jump(current.duration-1800));
        await("end",()->current.ended&&current.nextUp.isShown(),8000);
        runOnMainSync(()->current.nextUp.performClick());
        SystemClock.sleep(3300);
        await("cancel-once",()->current.index==0&&current.ended&&!current.nextUp.isShown()&&current.autoNext,500);
        runOnMainSync(()->current.toggle.performClick());
        await("replay",()->!current.ended&&current.foreground&&current.started&&current.duration>30000&&
            current.bar.isEnabled()&&current.video.isPlaying()&&current.video.getTime()<8000,10000);
        runOnMainSync(()->current.jump(current.duration-1800));
        await("countdown",()->current.ended&&current.nextUp.isShown(),8000);
        ready(1);
        await("clear",()->browser.progress.getLong(browser.resumeKey(browser.visible.get(0)),-1)==0,1000);
        await("watched",()->Shelf.done(browser.progress.getAll(),browser.visible.get(0).id),1000);
        runOnMainSync(()->current.autoplay.performClick());
        click("上一个视频");
        ready(0);
        await("remember-off",()->!current.autoNext,500);
        runOnMainSync(()->current.jump(current.duration-1800));
        await("manual-end",()->current.ended,8000);
        SystemClock.sleep(3200);
        await("no-advance",()->current.index==0&&current.ended&&!current.nextUp.isShown(),500);
        if(emulatorVolume){
            click("下一个视频");ready(1);
            runOnMainSync(()->{current.tools.endAfter=true;current.jump(current.duration-1500);});
            await("end-timer",()->browser.browsing&&browser.playing==null,8500);
            runOnMainSync(()->browser.list.performItemClick(null,1,1));
            ready(1);
            runOnMainSync(()->current.tools.mini());
            await("pip",()->current.isInPictureInPictureMode()&&current.video.isPlaying()&&!current.controls.isShown(),6000);
            int before=current.frames();
            SystemClock.sleep(2800);
            await("pip-frames",()->current.frames()>before+3,4000);
            await("pip-playing",()->current.isInPictureInPictureMode()&&current.foreground&&current.video.isPlaying(),1200);
            screenshot("pip");
            runOnMainSync(()->current.tools.schedule(SystemClock.elapsedRealtime()+650));
            await("pip-timer-exit",()->browser.browsing&&browser.playing==null,5000);
        }
    }
    @Override public void onStart(){
        try{runSuite();report.putString("result","PASS");}
        catch(Throwable t){report.putString("error",t.toString());}
        finally{
            report.putString("steps",passed.toString());
            runOnMainSync(()->{if(current!=null)current.finish();if(browser!=null)browser.finish();});
            finish(-1,report);
        }
    }
}
