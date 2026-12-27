package cn.liuying.player;

import android.media.AudioManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;

/** Single pointer drags choose one axis. A second pointer takes over until all fingers lift. */
final class ScreenGestures extends GestureDetector.SimpleOnGestureListener implements View.OnTouchListener {
    enum Mode { TAP, SEEK, BRIGHTNESS, VOLUME, SPEED, PINCH, LOOK, IGNORE }
    private final Watch player;
    private final View surface;
    private final GestureDetector taps;
    private final AudioManager audio;
    private final int slop;
    private Mode mode=Mode.IGNORE;
    private float startX,startY,level,span,scale,focusX,focusY;
    private int minVolume,maxVolume,lastVolume;
    private long origin,target;

    ScreenGestures(Watch player,View surface){
        this.player=player;this.surface=surface;
        taps=new GestureDetector(player,this);
        slop=ViewConfiguration.get(player).getScaledTouchSlop();
        audio=player.getSystemService(AudioManager.class);
        surface.setOnTouchListener(this);
    }
    @Override public boolean onDown(MotionEvent e){return true;}
    @Override public boolean onSingleTapConfirmed(MotionEvent e){
        if(!player.foreground)return true;
        if(player.locked)player.revealUnlock();
        else if(player.controls.isShown())player.hideControls();
        else player.show();
        return true;
    }
    @Override public boolean onDoubleTap(MotionEvent e){
        mode=Mode.IGNORE;
        if(player.locked||!player.foreground)return true;
        float x=e.getX()/Math.max(1,surface.getWidth());
        if(x<0.35f)player.skip(-1);else if(x>0.65f)player.skip(1);else player.togglePlay();
        return true;
    }
    @Override public void onLongPress(MotionEvent e){
        if(mode==Mode.TAP&&player.beginBoost())mode=Mode.SPEED;
    }
    private void cancelTaps(){
        long now=SystemClock.uptimeMillis();
        MotionEvent cancel=MotionEvent.obtain(now,now,MotionEvent.ACTION_CANCEL,0,0,0);
        taps.onTouchEvent(cancel);cancel.recycle();
    }
    void cancel(){
        cancelTaps();
        finish(false);
    }
    private void finish(boolean commit){
        if(mode==Mode.SEEK)player.endDrag(commit?target:origin);
        if(mode==Mode.SPEED)player.endBoost();
        else if(mode!=Mode.TAP&&mode!=Mode.IGNORE)player.fadeFeedback();
        mode=Mode.IGNORE;
    }
    private void startVertical(){
        if(startX<surface.getWidth()/2f){
            mode=Mode.BRIGHTNESS;
            level=player.getWindow().getAttributes().screenBrightness;
            if(level<0){
                int system=Settings.System.getInt(player.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,128);
                level=Playback.clamp(system/255f,0.05f,1);
            }
        }else{
            mode=Mode.VOLUME;
            if(audio==null||audio.isVolumeFixed()){unavailable("请使用设备音量键");return;}
            minVolume=audio.getStreamMinVolume(AudioManager.STREAM_MUSIC);
            maxVolume=audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            if(maxVolume<=minVolume){unavailable("设备音量固定");return;}
            lastVolume=audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            level=(float)(lastVolume-minVolume)/(maxVolume-minVolume);
        }
    }
    private void unavailable(String text){
        mode=Mode.IGNORE;player.hint(text);player.fadeFeedback();
    }
    private void vertical(float dy){
        float fraction=Playback.level(level,-dy/Math.max(1,surface.getHeight()),mode==Mode.BRIGHTNESS?0.05f:0f);
        if(mode==Mode.BRIGHTNESS){
            WindowManager.LayoutParams w=player.getWindow().getAttributes();
            w.screenBrightness=fraction;player.getWindow().setAttributes(w);
            player.level("亮度   "+Math.round(fraction*100)+"%",Math.round(fraction*100));
        }else{
            int volume=minVolume+Math.round(fraction*(maxVolume-minVolume));
            if(volume!=lastVolume){
                try{
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC,volume,0);
                    lastVolume=audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                }catch(SecurityException denied){unavailable("请使用设备音量键");return;}
            }
            int pct=Math.round(100f*(lastVolume-minVolume)/(maxVolume-minVolume));
            player.level(pct==0?"媒体静音":"音量   "+pct+"%",pct);
        }
    }
    private float span(MotionEvent e){
        return (float)Math.hypot(e.getX(1)-e.getX(0),e.getY(1)-e.getY(0));
    }
    private float midX(MotionEvent e){return (e.getX(0)+e.getX(1)-surface.getWidth())/2f;}
    private float midY(MotionEvent e){return (e.getY(0)+e.getY(1)-surface.getHeight())/2f;}
    private void pinch(MotionEvent e){
        if(player.vr.active()){
            float ratio=Math.max(0.01f,span(e)/span);
            player.vr.pinch(player.vr.panorama()?scale/ratio:scale*ratio);
            return;
        }
        float factor=Playback.zoom(scale*span(e)/span);
        float x=midX(e)-focusX*factor;
        float y=midY(e)-focusY*factor;
        player.transform(factor,x,y);
        player.hint(factor==1f?"适应屏幕":"缩放   "+Math.round(factor*100)+"%");
    }
    @Override public boolean onTouch(View v,MotionEvent e){
        int action=e.getActionMasked();
        if(player.locked){
            if(action==MotionEvent.ACTION_UP)player.revealUnlock();
            return true;
        }
        if(!player.foreground||player.isFinishing())return true;
        // While editing VR only adjust the view. Don't arm tap, hold, seek or volume gestures.
        boolean preview=player.vr.panel!=null;
        if(preview&&!player.vr.active())return true;
        if(action==MotionEvent.ACTION_DOWN){
            startX=e.getX();startY=e.getY();mode=Mode.TAP;
            if(preview)return true;
            taps.onTouchEvent(e);
            if(mode==Mode.IGNORE)cancelTaps();
        }else if(action==MotionEvent.ACTION_POINTER_DOWN){
            cancel();
            if(e.getPointerCount()==2&&span(e)>slop){
                mode=Mode.PINCH;span=span(e);
                if(player.vr.active()){
                    scale=player.vr.panorama()?player.vr.fov:player.vr.zoom;
                    return true;
                }
                scale=player.picture.getScaleX();
                focusX=(midX(e)-player.picture.getTranslationX())/scale;
                focusY=(midY(e)-player.picture.getTranslationY())/scale;
            }
        }else if(action==MotionEvent.ACTION_POINTER_UP){
            finish(false);
        }else if(action==MotionEvent.ACTION_MOVE){
            if(e.getPointerCount()>1){
                if(mode==Mode.PINCH)pinch(e);
                return true;
            }
            float dx=e.getX()-startX,dy=e.getY()-startY;
            if(mode==Mode.TAP){
                if(Math.hypot(dx,dy)<=slop){if(!preview)taps.onTouchEvent(e);return true;}
                if(!preview)cancelTaps();
                if(player.vr.panorama())mode=Mode.LOOK;
                else if(preview)mode=Mode.IGNORE;
                else if(Math.abs(dx)>Math.abs(dy)){
                    if(!player.beginDrag()){unavailable("此视频暂时无法定位");return true;}
                    mode=Mode.SEEK;origin=target=player.dragOrigin;player.show();
                }else startVertical();
            }
            if(mode==Mode.LOOK){
                player.vr.pan(dx,dy);startX=e.getX();startY=e.getY();
            }else if(mode==Mode.SEEK){
                target=Playback.slide(origin,dx/Math.max(1,v.getWidth()),player.duration);
                player.bar.setProgress((int)(target*10000/player.duration));
                player.dragTo(target);
                long delta=Math.round((target-origin)/1000f);
                player.hint(Playback.stamp(target)+"    "+(delta>=0?"+":"")+delta+" 秒");
            }else if(mode==Mode.VOLUME||mode==Mode.BRIGHTNESS)vertical(dy);
        }else if(action==MotionEvent.ACTION_UP){
            if(mode==Mode.TAP&&!preview)taps.onTouchEvent(e);
            finish(true);
        }else if(action==MotionEvent.ACTION_CANCEL)cancel();
        return true;
    }
}
