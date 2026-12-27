package cn.liuying.player;

import android.content.pm.ActivityInfo;
import android.hardware.*;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import org.videolan.libvlc.interfaces.*;

/** Save format by playback identity. Only a continuation restores the current viewing direction. */
final class VrPlayer implements SensorEventListener {
    final Watch a;
    final SensorManager sensors;
    final Sensor rotation;
    final float[] matrix=new float[9];
    volatile VrFormat format;
    volatile boolean nativeProjection;
    volatile float inputAspect=1,yaw,pitch,fov=85,zoom=1;
    private float heading,elevation;
    private boolean calibrated,listening;
    private long waitForFrameUntil;
    private int width,height;
    int orientation;
    VrView view;
    TextView button;
    private final android.content.SharedPreferences preferences;
    private Bundle pending;
    private VrFormat remembered;
    VrDialog panel;

    VrPlayer(Watch a,Bundle state){
        this.a=a;
        sensors=a.getSystemService(SensorManager.class);
        Sensor s=sensors==null?null:sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if(s==null&&sensors!=null)s=sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        rotation=s;
        preferences=a.getSharedPreferences("vr_formats",0);
        pending=state!=null?state.getBundle("vr"):a.getIntent().getBundleExtra("vr");
        if(pending==null)remembered=VrFormat.fromPreference(preferences.getInt(a.key,-1));
    }
    void addButton(){
        button=new TextView(a);
        button.setGravity(android.view.Gravity.CENTER);
        button.setTextSize(15);button.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        button.setText("VR");button.setContentDescription("VR 观看设置");
        button.setBackgroundResource(android.R.drawable.list_selector_background);
        button.setOnClickListener(v->{
            if(panel!=null||a.video==null||a.isFinishing())return;
            if(!a.started||a.ended||a.waitingForIndex||a.video.getCurrentVideoTrack()==null){
                a.tools.notice("请在视频开始播放后切换 VR");return;
            }
            restore();
            a.gestures.cancel();a.stopCountdown();a.hideControls();
            panel=new VrDialog(this);panel.show();
        });
        button.setOnLongClickListener(v->{if(!active())return false;reset();return true;});
        a.top.addView(button,a.dp(44),a.dp(44));paint();
    }
    void paint(){
        button.setTextColor(active()?a.accent:0xffeff5fa);
        if(active()){
            a.autoplay.setText("回正");a.autoplay.setTextColor(a.accent);
            a.autoplay.setContentDescription("视角回正");
        }else a.updateAuto();
    }
    boolean active(){return format!=null;}
    boolean panorama(){return active()&&format.projection!=VrFormat.FLAT;}
    void reset(){
        yaw=pitch=0;fov=85;zoom=1;calibrated=false;
        draw();a.hint("视角已回正");a.fadeFeedback();
    }
    void pan(float dx,float dy){
        if(!panorama())return;
        float w=Math.max(1,a.picture.getWidth()/(format.split?2:1));
        float h=Math.max(1,a.picture.getHeight());
        float degrees=fov/(float)Math.sqrt(w*h);
        rotate(-dx*degrees,dy*degrees);
    }
    private void rotate(float x,float y){
        yaw=format.yaw(yaw+x);pitch=VrFormat.pitch(pitch+y);draw();
    }
    void pinch(float value){
        if(panorama()){
            fov=Playback.clamp(value,35f,110f);
            a.hint("视野  "+Math.round(fov)+"°");
        }else{
            zoom=Playback.clamp(value,0.5f,3f);
            a.hint("缩放  "+Math.round(zoom*100)+"%");
        }
        draw();
    }
    private void draw(){
        if(nativeProjection&&a.video!=null&&a.outputReady)
            a.video.updateViewpoint(yaw,pitch,0,fov,true);
        if(view!=null)view.requestRender();
    }
    void track(boolean enable){
        boolean use=enable&&panorama()&&format.gyro&&rotation!=null&&!a.isInPictureInPictureMode();
        if(use==listening)return;
        calibrated=false;
        if(use)listening=sensors.registerListener(this,rotation,SensorManager.SENSOR_DELAY_GAME);
        else {sensors.unregisterListener(this);listening=false;}
    }
    @Override public void onAccuracyChanged(Sensor sensor,int accuracy){}
    @Override public void onSensorChanged(SensorEvent e){
        if(!listening||!a.foreground||!panorama())return;
        SensorManager.getRotationMatrixFromVector(matrix,e.values);
        // Camera points through the back of the screen (-Z), independent of screen rotation.
        float az=(float)Math.toDegrees(Math.atan2(-matrix[2],-matrix[5]));
        float el=(float)Math.toDegrees(Math.asin(Playback.clamp(-matrix[8],-1,1)));
        if(calibrated)rotate(VrFormat.wrap(az-heading),el-elevation);
        heading=az;elevation=el;calibrated=true;
    }
    void closePanel(){
        if(panel!=null)panel.close();
    }
    // Only deliberate edits change the preference. A temporary renderer failure is not an opt-out.
    boolean apply(VrFormat next){
        if(!display(next))return false;
        pending=null;remembered=null;
        if(next==null)preferences.edit().remove(a.key).apply();
        else preferences.edit().putInt(a.key,next.preference()).apply();
        return true;
    }
    private boolean display(VrFormat next){
        if(a.video==null||a.isFinishing()||a.failed||a.dragging)return false;
        if(next!=null&&(!a.started||a.ended||a.waitingForIndex))return false;
        VrFormat old=format;
        if(old==null&&next==null)return true;
        if(old!=null&&next!=null&&old.preference()==next.preference())return true;
        if(old==null){
            IMedia.VideoTrack t=a.video.getCurrentVideoTrack();
            if(t==null||t.width<=0||t.height<=0)return false;
            width=t.width;height=t.height;
            if(t.orientation>=4){width=t.height;height=t.width;}
            inputAspect=(float)width/height;
            nativeProjection=t.projection!=IMedia.VideoTrack.Projection.Rectangular;
        }
        if(old==null||next==null){
            a.gestures.cancel();a.clearOverlay();a.transform(1,0,0);
        }
        if(next!=null&&next.split&&(old==null||!old.split)){
            orientation=a.getRequestedOrientation();
            a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }else if(old!=null&&old.split&&(next==null||!next.split)){
            a.setRequestedOrientation(orientation);
        }
        boolean switchSurface=old==null||next==null;
        if(switchSurface){
            if(a.redrawAt<0)a.redrawAt=a.tools.now();
            a.checkFrom=-1;
            // Swap the video output without pausing the player. A delayed VLC pause event can
            // otherwise arrive after the new surface is ready and strand it on a black frame.
            if(old==null)a.video.detachViews();
            else stop();
        }
        format=next;
        if(next==null){
            if(nativeProjection)a.video.updateViewpoint(0,0,0,80,true);
            a.layout.setVisibility(View.VISIBLE);
        }else{
            if(old==null||old.projection!=next.projection){
                yaw=pitch=0;fov=85;zoom=1;calibrated=false;
            }
            a.layout.setVisibility(View.GONE);
        }
        if(switchSurface){paint();a.attachOutput();}
        track(a.foreground);draw();a.show();
        return true;
    }
    void attach(){
        if(!active()||a.video==null||!a.foreground||a.isFinishing())return;
        if(view==null){
            view=new VrView(this,width,height);
            a.picture.addView(view,0,new android.widget.FrameLayout.LayoutParams(-1,-1));
            return;
        }
        IVLCVout output=a.video.getVLCVout();
        if(view.surface==null||!view.surface.isValid()||output.areViewsAttached())return;
        VrView target=view;
        try{
            a.video.setScale(0);a.video.setAspectRatio(null);
            output.setWindowSize(width,height);
            output.setVideoSurface(target.surface,null);
            output.attachViews((out,w,h,vw,vh,num,den)->{
                if(view==target&&vw>0&&vh>0){
                    inputAspect=(float)vw/vh*(num>0&&den>0?(float)num/den:1);
                    target.requestRender();
                }
            });
            a.video.setVideoTrackEnabled(true);
            draw();
        }catch(IllegalArgumentException|IllegalStateException error){
            a.ui.post(()->failed(target));
        }
    }
    void detach(){
        if(a.video==null||!a.video.getVLCVout().areViewsAttached())return;
        a.video.setVideoTrackEnabled(false);
        a.video.getVLCVout().detachViews();
    }
    void stop(){
        track(false);
        if(view!=null){
            detach();view.close();view=null;
        }
    }
    void failed(VrView failed){
        if(failed!=view||a.isFinishing()||a.video==null)return;
        closePanel();display(null);a.tools.notice("VR 画面初始化失败，已切回普通播放");
    }
    Bundle save(){
        VrFormat f=format;
        if(f==null)return pending;
        Bundle b=new Bundle();
        b.putInt("kind",f.projection);b.putInt("packing",f.packing);
        b.putBoolean("split",f.split);b.putBoolean("swap",f.swap);
        b.putBoolean("compressed",f.compressed);b.putBoolean("gyro",f.gyro);
        b.putInt("spacing",f.spacing);b.putInt("orientation",orientation);
        b.putFloat("yaw",yaw);b.putFloat("pitch",pitch);b.putFloat("fov",fov);b.putFloat("zoom",zoom);
        return b;
    }
    void restore(){
        if((pending==null&&remembered==null)||!a.started||a.ended||!a.foreground||!a.outputReady)return;
        // Playing can precede the first decoded picture, especially when also seeking to a bookmark.
        // Allow devices without usable frame counters to fall back to the video track.
        long now=android.os.SystemClock.uptimeMillis();
        if(waitForFrameUntil==0)waitForFrameUntil=now+1500;
        if(a.frames()==0&&now<waitForFrameUntil)return;
        Bundle b=pending;
        VrFormat target=b==null?remembered:new VrFormat(b.getInt("kind"),b.getInt("packing"),
            b.getBoolean("split"),b.getBoolean("swap"),b.getBoolean("compressed"),b.getBoolean("gyro"),b.getInt("spacing"));
        // A track can appear before the decoder reports its dimensions. Retry on the next tick.
        if(!display(target))return;
        pending=null;remembered=null;
        if(b!=null){
            orientation=b.getInt("orientation");
            yaw=b.getFloat("yaw");pitch=b.getFloat("pitch");fov=b.getFloat("fov");zoom=b.getFloat("zoom");draw();
        }
    }
}
