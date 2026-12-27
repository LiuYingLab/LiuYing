package cn.liuying.player;

import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.SeekBar;
import java.io.*;
import java.nio.file.*;
import static cn.liuying.player.VrFormat.*;

/** Run "edit", then "reopen" in a new instrumentation process. Only synthetic private files. */
public class VrSettingsProbe extends VrProbe {
    boolean reopen,cold;
    @Override public void onCreate(Bundle args){
        cold="cold".equals(args.getString("mode"));
        reopen=cold||"reopen".equals(args.getString("mode"));super.onCreate(args);
    }
    void preview(String label,float eye,int expected)throws Exception{
        await(label+"-panel",()->current.vr.panel!=null&&current.vr.view!=null&&current.vr.view.pictures>0,8000);
        SystemClock.sleep(350);
        float[] xy=new float[2];
        runOnMainSync(()->{
            xy[0]=eye*current.picture.getWidth()/current.touch.getWidth();
            xy[1]=0.5f*current.picture.getHeight()/current.touch.getHeight();
        });
        color(label,xy[0],xy[1],expected);
    }
    // Dispatch through the window so a view covering the preview cannot escape this test.
    private void touchPreview(int action,float y,float... xs){
        runOnMainSync(()->{
            int[] origin=new int[2];
            current.picture.getLocationInWindow(origin);
            long now=SystemClock.uptimeMillis();
            if(action==MotionEvent.ACTION_DOWN)down=now;
            MotionEvent.PointerProperties[] properties=new MotionEvent.PointerProperties[xs.length];
            MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[xs.length];
            for(int i=0;i<xs.length;i++){
                properties[i]=new MotionEvent.PointerProperties();
                properties[i].id=i;properties[i].toolType=MotionEvent.TOOL_TYPE_FINGER;
                coords[i]=new MotionEvent.PointerCoords();
                coords[i].x=origin[0]+xs[i]*current.picture.getWidth();
                coords[i].y=origin[1]+y*current.picture.getHeight();
                coords[i].pressure=1;coords[i].size=1;
            }
            MotionEvent event=MotionEvent.obtain(down,now,action,xs.length,properties,coords,
                    0,0,1,1,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0);
            try{current.dispatchTouchEvent(event);}finally{event.recycle();}
        });
    }
    private void tapPreview(){
        touchPreview(MotionEvent.ACTION_DOWN,.5f,.5f);
        touchPreview(MotionEvent.ACTION_UP,.5f,.5f);
    }
    private void dragPreview(float x,float endX,float endY){
        touchPreview(MotionEvent.ACTION_DOWN,.5f,x);
        touchPreview(MotionEvent.ACTION_MOVE,endY,endX);
        touchPreview(MotionEvent.ACTION_UP,endY,endX);
    }
    private void pinchPreview(){
        int second=1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT;
        touchPreview(MotionEvent.ACTION_DOWN,.5f,.35f);
        touchPreview(MotionEvent.ACTION_POINTER_DOWN|second,.5f,.35f,.65f);
        touchPreview(MotionEvent.ACTION_MOVE,.5f,.2f,.8f);
        touchPreview(MotionEvent.ACTION_POINTER_UP|second,.5f,.2f,.8f);
        touchPreview(MotionEvent.ACTION_UP,.5f,.2f);
    }
    @Override void runSuite() throws Exception {
        if(!Build.PRODUCT.startsWith("sdk_gphone"))throw new AssertionError("emulator only");
        Context c=getTargetContext();
        if(!reopen){
            for(String store:new String[]{"settings","progress","vr_formats"})
                c.getSharedPreferences(store,0).edit().clear().commit();
        }
        browser=(Browser)startActivitySync(new Intent(c,Browser.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Library lib=new Library(c,"local","");
        for(String sub:new String[]{"A","B"}){
            File file=new File(c.getCacheDir(),sub+"/same.mp4");
            file.getParentFile().mkdirs();
            try(InputStream src=c.getAssets().open("vr.mp4")){
                Files.copy(src,file.toPath(),StandardCopyOption.REPLACE_EXISTING);
            }
            lib.items.add(lib.item(Uri.fromFile(file).toString(),sub,"same.mp4",file.length(),0,false,null,null));
        }
        long start=c.getSharedPreferences("progress",0).getLong(lib.items.get(0).id,0);
        if(reopen)report.putLong("priorPosition",start);
        runOnMainSync(()->{
            browser.root="content://test/";browser.all=lib.items;browser.filter();
            browser.play(lib.items.get(0),false);
        });
        ready(0);
        if(reopen){
            await("saved-split",()->current.vr.active()&&current.vr.format.projection==HALF&&
                    current.vr.format.packing==SBS&&current.vr.format.split&&current.vr.format.swap&&
                    current.vr.format.spacing==1&&current.vr.format.gyro==(current.vr.rotation!=null)&&
                    current.touch.getWidth()>current.touch.getHeight(),10000);
            await("cold-decoding",()->current.video.isPlaying()&&current.vr.view!=null&&current.vr.view.pictures>=3,8000);
            color("saved-blue",.25f,.5f,Color.BLUE);
            color("saved-red",.75f,.5f,Color.RED);
            await("resume-position",()->current.video.getTime()>14000&&current.video.getTime()>=start-1000,5000);
            report.putLong("resumedAt",current.video.getTime());
            if(cold)return;
            click("VR 观看设置");click("普通播放");
            await("off-live",()->current.vr.panel!=null&&!current.vr.active()&&current.outputReady&&
                    current.video.isPlaying()&&current.touch.getHeight()>current.touch.getWidth(),8000);
            click("关闭 VR 设置");
            await("close",()->current.vr.panel==null&&current.picture.getHeight()==current.touch.getHeight(),2000);
            color("back-normal",.5f,.5f,Color.CYAN);
            runOnMainSync(()->current.change(1));ready(1);
            await("independent-second",()->current.vr.active()&&current.vr.format.packing==TB&&
                    current.vr.format.compressed&&!current.vr.format.split,7500);
            color("second-green",.5f,.5f,Color.GREEN);
            runOnMainSync(()->current.change(-1));ready(0);
            color("cleared",.5f,.5f,Color.CYAN);
            await("off-stays-off",()->!current.vr.active()&&!c.getSharedPreferences("vr_formats",0).contains(current.key),1200);
            return;
        }
        click("VR 观看设置");
        await("open-no-change",()->current.vr.panel!=null&&!current.vr.active(),2000);
        tapPreview();
        await("tap-keeps-panel",()->current.vr.panel!=null&&!current.vr.active(),1000);
        click("360° 全景");preview("mono-before-drag",.5f,Color.CYAN);
        tapPreview();tapPreview();
        dragPreview(.82f,.12f,.5f);
        await("preview-pan",()->current.vr.panel!=null&&current.vr.yaw>30&&!current.dragging&&current.video.isPlaying(),3000);
        preview("rotated-to-blue",.5f,Color.BLUE);
        pinchPreview();
        await("preview-zoom",()->current.vr.panel!=null&&Math.abs(current.vr.fov-42.5f)<1,1200);
        SystemClock.sleep(1000);
        click("180° 全景");click("左右");
        preview("live-red",.5f,Color.RED);
        screenshot("liveSettings");
        click("显示右眼画面");preview("live-blue",.5f,Color.BLUE);
        click("眼镜分屏");
        await("rotate-in-place",()->current.touch.getWidth()>current.touch.getHeight()&&
                current.picture.getWidth()<current.touch.getWidth(),7000);
        preview("split-left",.25f,Color.BLUE);preview("split-right",.75f,Color.RED);
        screenshot("splitSettings");
        dragPreview(.28f,.15f,.7f);
        await("split-pan",()->current.vr.panel!=null&&current.vr.yaw>5&&current.vr.pitch>5&&!current.dragging,1200);
        runOnMainSync(()->{
            SeekBar bar=(SeekBar)find(current.getWindow().getDecorView(),"双眼画面间距");
            android.graphics.Rect visible=new android.graphics.Rect();
            if(!bar.getGlobalVisibleRect(visible)||visible.height()<bar.getHeight())throw new AssertionError("spacing obscured");
            bar.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT,new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT));
        });
        await("spacing",()->current.vr.format.spacing==1,2000);
        if(current.vr.rotation!=null){
            click("跟随手机转动");
            await("follow",()->current.vr.format.gyro,1200);
        }
        getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
        await("back-keeps",()->current.vr.panel==null&&current.vr.active()&&
                current.picture.getWidth()==current.touch.getWidth(),3000);
        runOnMainSync(()->current.jump(18000));
        await("seek",()->current.video.getTime()>=17500,6000);
        runOnMainSync(()->current.change(1));ready(1);
        color("other-source",.5f,.5f,Color.CYAN);
        await("same-name-isolated",()->!current.vr.active(),1000);
        runOnMainSync(()->current.togglePlay());
        await("pause",()->current.pausedByUser&&!current.video.isPlaying(),3000);
        click("VR 观看设置");click("平面 3D");click("上下");click("还原半宽或半高的 3D 画面");
        preview("other-live",.5f,Color.GREEN);
        await("aspect",()->current.vr.format.compressed,1000);
        click("显示下半幅画面");preview("paused-lower",.5f,Color.YELLOW);
        click("显示下半幅画面");preview("paused-upper",.5f,Color.GREEN);
        tapPreview();tapPreview();dragPreview(.8f,.15f,.5f);
        pinchPreview();
        await("paused-flat-zoom",()->current.vr.panel!=null&&current.vr.zoom>1.9f&&!current.dragging,1200);
        click("360° 全景");dragPreview(.8f,.15f,.4f);
        await("paused-pan",()->current.vr.panel!=null&&current.vr.yaw>30&&current.vr.pitch<0,1200);
        click("平面 3D");
        await("still-paused",()->current.pausedByUser&&!current.video.isPlaying(),1000);
    }
}
