package cn.liuying.player;

import android.app.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.graphics.*;
import android.net.Uri;
import java.util.*;
import java.util.concurrent.*;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.util.VLCVideoLayout;
import org.videolan.libvlc.interfaces.IVLCVout;

public class Watch extends Activity implements IVLCVout.Callback {
    private static java.lang.ref.WeakReference<Watch> smallWindow=new java.lang.ref.WeakReference<>(null);
    static void closeSmallWindow(){
        Watch player=smallWindow.get();
        if(player!=null&&!player.isFinishing()&&!player.isDestroyed()&&player.isInPictureInPictureMode()){
            player.leavePlayback();player.finish();
        }
        smallWindow.clear();
    }
    final Handler ui=new Handler(Looper.getMainLooper());
    final ExecutorService work=Executors.newSingleThreadExecutor();
    LibVLC engine;
    MediaPlayer video;
    VLCVideoLayout layout;
    VrPlayer vr;
    AudioDisconnect disconnect;
    boolean outputReady;
    long redrawAt=-1;
    ParcelFileDescriptor fd;
    String path,key;
    volatile jcifs.CIFSContext auth;
    jcifs.CIFSContext owned;
    TextView clock;
    ImageView still;
    PreviewFrames previews;
    PreviewSource.Factory previewFactory;
    long prepared=-1;
    int overlayGeneration;
    boolean missedFrame,software,frameWarning;
    long checkFrom=-1,checkTime,seekGoal=-1;
    boolean recovering,temporarySoftware;
    int checkFrames=-1,lastPictures=-1;
    long lastPictureChange;
    ImageButton toggle;
    LinearLayout top;
    TextView speed,feedback,remaining;
    LinearLayout feedbackPanel;
    ProgressBar gestureLevel;
    float rate=1f;
    final int accent=0xff7de6cb;
    LinearLayout controls;
    SeekBar bar;
    boolean dragging,started,foreground,ended,resumeAfterDrag,pausedByUser;
    final Runnable settlePause=this::honorPause;
    long dragPlayUntil;
    final Runnable settleDrag=this::resumeDrag;
    boolean dragPaused;
    // A short flick uses a single seek. Only hold playback for sustained scrubbing.
    final Runnable holdDrag=()->{
        if(dragging&&foreground&&resumeAfterDrag&&!pausedByUser&&video!=null&&video.isPlaying()){
            dragPaused=true;video.pause();
        }
    };
    void cancelDragResume(){
        dragPlayUntil=0;
        ui.removeCallbacks(settleDrag);
    }
    void resumeDrag(){
        // A short swipe can release before VLC finishes pausing for the drag.
        if(dragPlayUntil<=SystemClock.uptimeMillis()||video==null||!foreground||isFinishing()
                ||pausedByUser||dragging||ended||waitingForIndex||failed)return;
        if(video.getPlayerState()==Media.State.Paused){
            cancelDragResume();
            video.play();
        }
    }
    long pauseTarget=-1;
    final Runnable checkPausedSeek=this::verifyPausedSeek;
    void expectPauseAt(long time){
        ui.removeCallbacks(checkPausedSeek);pauseTarget=time;
        if(time>=0)ui.postDelayed(checkPausedSeek,240);
    }
    void verifyPausedSeek(){
        if(!pausedByUser||pauseTarget<0||!foreground||dragging||ended||video==null||isFinishing())return;
        if(video.isPlaying())return; // the Paused event schedules a check once decoding settles
        if(video.isSeekable()&&Math.abs(video.getTime()-pauseTarget)>650){
            // A pending seek can be overtaken by an older keyframe on pause.
            // Correct it once on the now-paused decoder without starting playback.
            pending=pauseTarget;pendingUntil=SystemClock.uptimeMillis()+2500;
            video.setTime(pauseTarget,false);
        }
        pauseTarget=-1;
    }
    void honorPause(){
        if(video!=null&&foreground&&pausedByUser&&!ended&&video.isPlaying())video.pause();
    }
    volatile boolean cancelled;
    long pending=-1,pendingUntil;
    boolean partialPlayback,indexReady,waitingForIndex;
    long prefixEnd;
    TextView title;
    static final int CHANGE=Activity.RESULT_FIRST_USER,REPLAY=CHANGE+1,REPAIR=CHANGE+2;
    FrameLayout picture;
    View touch;
    ScreenGestures gestures;
    TextView unlock,autoplay,nextUp;
    int index,count;
    boolean locked,boosting,autoNext,failed;
    long dragOrigin,advanceAt;
    final Runnable hideUnlock=()->unlock.setVisibility(View.GONE);
    final Runnable advance=this::updateCountdown;
    void transform(float zoom,float x,float y){
        float maxX=Math.max(0,(zoom-1)*picture.getWidth()/2f);
        float maxY=Math.max(0,(zoom-1)*picture.getHeight()/2f);
        picture.setScaleX(zoom);picture.setScaleY(zoom);
        picture.setTranslationX(Playback.clamp(x,-maxX,maxX));
        picture.setTranslationY(Playback.clamp(y,-maxY,maxY));
    }
    void hint(String text){
        ui.removeCallbacks(clearFeedback);
        feedback.setText(text);
        feedbackPanel.setVisibility(View.VISIBLE);gestureLevel.setVisibility(View.GONE);
    }
    void level(String text,int percent){
        hint(text);gestureLevel.setVisibility(View.VISIBLE);gestureLevel.setProgress(percent);
    }
    void timeLabels(long position){
        clock.setText(stamp(Math.max(0,position))+"  /  "+stamp(Math.max(0,duration)));
        remaining.setText(duration>0?"剩余 "+stamp(Math.max(0,duration-position)):"");
    }
    void fadeFeedback(){
        ui.removeCallbacks(clearFeedback);ui.postDelayed(clearFeedback,700);
    }
    boolean beginBoost(){
        if(locked||!foreground||!started||ended||dragging||video==null||!video.isPlaying())return false;
        boosting=true;video.setRate(boostRate());hint("快放   "+PlayerOptions.rate(boostRate()));
        return true;
    }
    void endBoost(){
        if(!boosting)return;
        boosting=false;
        if(video!=null)video.setRate(rate);
        feedbackPanel.setVisibility(View.GONE);
    }
    void setLocked(boolean enable){
        gestures.cancel();
        locked=enable;
        ui.removeCallbacks(hideUnlock);
        feedbackPanel.setVisibility(View.GONE);
        if(locked){
            hideControls();revealUnlock();
        }else{
            unlock.setVisibility(View.GONE);show();
        }
    }
    void revealUnlock(){
        unlock.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideUnlock);ui.postDelayed(hideUnlock,3300);
    }
    @Override public void onBackPressed(){
        if(vr!=null&&vr.panel!=null)vr.closePanel();
        else if(locked)revealUnlock();
        else super.onBackPressed();
    }
    void help(){
        stopCountdown();
        if(vr.panorama()){
            new AlertDialog.Builder(this).setTitle("全景播放手势")
                .setMessage("单指拖动画面看四周，双指捏合调整视野。点「回正」或长按 VR 恢复正前方。\n\n拖动底部进度条调整进度。双击左右两侧后退或快进 10 秒，双击中间暂停或播放。\n\n点 VR 可以切换片源格式、开启跟随手机转动，或选择「普通播放」退出。")
                .setPositiveButton("知道了",null).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("播放手势")
            .setMessage("左右滑动    预览并调整进度\n左侧上下滑    调亮度\n右侧上下滑    调媒体音量\n长按画面    临时 2 倍速，松手恢复\n双指捏合    缩放画面，放大后可双指移动\n\n双击左右两侧    后退或快进 10 秒\n双击中间    暂停或播放\n\n点锁形按钮防误触。锁定后轻点画面，再长按「解锁」。\n连播按打开时的列表顺序播放，最后一条播完停止。")
            .setPositiveButton("知道了",null).show();
    }
    void updateAuto(){
        autoplay.setText(autoNext?"连续播放":"单集播放");
        autoplay.setContentDescription(autoNext?"自动连播已开启，点击关闭":"自动连播已关闭，点击开启");
        autoplay.setTextColor(autoNext?accent:0xffc2ccd4);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(14));bg.setColor(autoNext?0xb01a4745:0x8039434d);
        autoplay.setBackground(bg);
    }
    void stopCountdown(){
        ui.removeCallbacks(advance);
        nextUp.setVisibility(View.GONE);
    }
    void countdown(){
        stopCountdown();
        if(pausedByUser||tools.endAfter||isInPictureInPictureMode()||!autoNext||!ended||!foreground||failed||index+1>=count||isFinishing())return;
        advanceAt=SystemClock.uptimeMillis()+3000;
        nextUp.setVisibility(View.VISIBLE);
        updateCountdown();
    }
    void updateCountdown(){
        if(isInPictureInPictureMode()||!foreground||!ended||!autoNext||failed||isFinishing())return;
        long ms=advanceAt-SystemClock.uptimeMillis();
        if(ms<=0){change(1);return;}
        nextUp.setText(((ms+999)/1000)+" 秒后播放   "+getIntent().getStringExtra("nextName")+"     ×");
        ui.postDelayed(advance,Math.min(ms,1000));
    }
    void change(int step){
        if(isFinishing()||!foreground||index+step<0||index+step>=count||dragging)return;
        stopCountdown();
        android.content.Intent result=new android.content.Intent()
            .putExtra("timer",tools.until).putExtra("startBookmark",step==0?bookmarkStart:-1L)
            .putExtra("step",step).putExtra("rate",rate).putExtra("locked",locked)
            .putExtra("rotation",step!=0&&vr.active()&&vr.format.split?vr.orientation:getRequestedOrientation())
            .putExtra("brightness",getWindow().getAttributes().screenBrightness);
        if(step==0){
            // Open a fresh descriptor. VLC may leave the previous one at EOF after playback ends.
            if(vr.active())result.putExtra("vr",vr.save());
            result.putExtra("fullIndex",partialPlayback);
            result.putExtra("temporarySoftware",recovering||temporarySoftware);
            result.putExtra("recoveredNow",recovering);
            if(!ended&&started)tools.saveOptions(result);
            result.putExtra("copy",getIntent().getBooleanExtra("copy",false));
            result.putExtra("detectTs",getIntent().getBooleanExtra("detectTs",false));
            setResult(REPLAY,result);
        }else setResult(CHANGE,result);
        finish();overridePendingTransition(0,0);
    }
    void complete(){
        if(ended||failed||isFinishing())return;
        vr.closePanel();
        if(partialPlayback){
            prefixEnd=Math.max(0,duration-150);
            waitingForIndex=true;bar.setEnabled(false);show();
            clock.setText("已播到索引边界，正在读取后续分片…");
            return;
        }
        ended=true;pending=-1;
        stopPreview();clearOverlay();gestures.cancel();endBoost();
        save(0);
        if(tools.endAfter||isInPictureInPictureMode()){finish();return;}
        bar.setEnabled(false);bar.setProgress(10000);
        remaining.setText("");
        clock.setText(index+1==count?"列表播放完毕":"播放完毕");
        setPlayingIcon();
        if(locked&&(!autoNext||index+1>=count))setLocked(false);
        show();countdown();
    }
    boolean beginDrag(){
        if(dragging||locked||ended||waitingForIndex||video==null||!started||duration<=0||!video.isSeekable())return false;
        expectPauseAt(-1);
        dragOrigin=pending>=0&&SystemClock.uptimeMillis()<pendingUntil?pending:Math.max(0,video.getTime());
        clearOverlay();
        dragging=true;checkFrom=-1;pending=-1;prepared=-1;missedFrame=false;
        ui.removeCallbacks(hide);scrub.begin();
        boolean running=video.isPlaying();
        resumeAfterDrag=!pausedByUser&&(running||dragPlayUntil>SystemClock.uptimeMillis());
        cancelDragResume();
        dragPaused=false;
        if(resumeAfterDrag)ui.postDelayed(holdDrag,180);
        return true;
    }
    void dragTo(long time){
        if(!dragging||video==null)return;
        timeLabels(time);
        scrub.move(time,SystemClock.uptimeMillis());
        ui.removeCallbacks(preview);previewFrame();
    }
    void endDrag(long time){
        if(!dragging||video==null)return;
        stopPreview();
        int before=frames();
        if(time!=prepared)jump(time);
        else {pending=time;pendingUntil=SystemClock.uptimeMillis()+2500;monitorSeek();}
        if(still.isShown())waitForPicture(++overlayGeneration,before,SystemClock.uptimeMillis()+420);
        if(resumeAfterDrag&&foreground&&!pausedByUser){
            dragPlayUntil=SystemClock.uptimeMillis()+2500;
            if(dragPaused||!video.isPlaying())video.play();
            ui.postDelayed(settleDrag,240);
        }else if(pausedByUser)expectPauseAt(time);
        show();
    }
    int frames(){
        org.videolan.libvlc.interfaces.IMedia m=video.getMedia();
        if(m==null)return -1;
        try{
            org.videolan.libvlc.interfaces.IMedia.Stats stats=m.getStats();
            return stats==null?-1:stats.displayedPictures;
        }finally{m.release();}
    }
    float boostRate(){return rate<2?2:Math.min(4,rate*1.5f);}
    void monitorSeek(){checkFrom=-1;seekGoal=pending;}
    void inspectFrames(long time){
        if(frameWarning||failed||ended||!foreground||dragging||pausedByUser||pending>=0||
                !video.isPlaying()||isInPictureInPictureMode()){checkFrom=-1;return;}
        long now=SystemClock.uptimeMillis();
        if(seekGoal>=0&&time-seekGoal>12000)seekGoal=-1;
        if(checkFrom>=0&&now-checkFrom<(seekGoal>=0?2500:5500))return;
        int displayed=frames();
        // A decoder flush can deliver a small burst of frames from the old position.
        // Distinguish it from sustained playback, including low frame rate video.
        if(checkFrom<0||lastPictures!=displayed){
            lastPictures=displayed;lastPictureChange=now;
        }
        boolean fewFrames=seekGoal>=0&&checkFrames>=0&&displayed>=checkFrames&&displayed-checkFrames<5;
        if(checkFrom>=0&&displayed>=0&&(displayed==checkFrames||fewFrames)){
            if(now-lastPictureChange<1250)return;
            // VLC can report the requested timestamp before decoding resumes. Wait for the
            // clock to advance, so slow network reads alone never trigger a decoder change.
            if(time-checkTime<750)return;
            if(video.getVideoTracksCount()<=0){checkFrom=now;return;}
            if(!software&&!tools.settings.contains("software:"+key)&&video.isSeekable()
                    &&!partialPlayback&&!isFinishing()&&!recovering){
                recovering=true;
                bookmarkStart=seekGoal>=0?seekGoal:Math.max(0,checkTime);
                change(0);
                return;
            }
            frameWarning=true;
            if(!locked){
                show();hint(software?"画面未更新，可在视频菜单中修复索引":"画面未更新，可在播放工具中切换软件解码");
                ui.removeCallbacks(clearFeedback);ui.postDelayed(clearFeedback,4200);
            }
        }
        if(checkFrom>=0&&displayed!=checkFrames&&!fewFrames)seekGoal=-1;
        checkFrom=now;checkFrames=displayed;checkTime=time;
    }
    void switchDecoder(Boolean soft){
        android.content.SharedPreferences.Editor e=tools.settings.edit();
        if(soft==null)e.remove("software:"+key);else e.putBoolean("software:"+key,soft);
        e.apply();
        boolean value=soft==null?tools.settings.getBoolean("software",false):soft;
        temporarySoftware=false;
        if(value==software)return;
        bookmarkStart=!started?-1:ended?0:tools.now();
        change(0);
    }
    long duration,lastCheckpoint,bookmarkStart=-1;
    WatchTools tools;
    final Runnable hide=()->{if(!dragging&&video!=null&&video.isPlaying())hideControls();};
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    void hideControls(){controls.setVisibility(View.GONE);top.setVisibility(View.GONE);if(tools!=null)tools.position();}
    void show(){
        if(locked||isInPictureInPictureMode()||tools!=null&&tools.pipEntering||vr!=null&&vr.panel!=null)return;
        top.setVisibility(View.VISIBLE);controls.setVisibility(View.VISIBLE);
        if(tools!=null)tools.position();
        ui.removeCallbacks(hide);ui.postDelayed(hide,3800);
    }
    TextView button(LinearLayout row,String label,Runnable click){
        TextView b=new TextView(this);b.setText(label);b.setTextSize(16);b.setTextColor(Color.WHITE);
        b.setGravity(Gravity.CENTER);b.setBackgroundResource(android.R.drawable.list_selector_background);
        row.addView(b,new LinearLayout.LayoutParams(0,dp(52),1));
        b.setOnClickListener(v->{show();if(video!=null)click.run();});return b;
    }
    ImageButton icon(LinearLayout row,int drawable,String name,Runnable click){
        ImageButton b=new ImageButton(this);b.setImageResource(drawable);b.setContentDescription(name);
        b.setBackgroundResource(android.R.drawable.list_selector_background);
        row.addView(b,dp(48),dp(48));
        b.setOnClickListener(v->{show();if(video!=null)click.run();});return b;
    }
    void setPlayingIcon(){
        boolean playing=!ended&&!pausedByUser&&video.isPlaying();
        toggle.setImageResource(playing?R.drawable.ic_pause:R.drawable.ic_play);
        toggle.setContentDescription(ended?"重播":playing?"暂停":"播放");
    }
    void togglePlay(){
        if(video==null||fd==null||locked||dragging)return;
        if(waitingForIndex){
            if(pausedByUser){pausedByUser=false;clock.setText("正在读取后续分片…");}
            return;
        }
        stopCountdown();
        if(ended){change(0);return;}
        ui.removeCallbacks(settlePause);
        // A seek can still deliver a late Playing event. Preserve the user's last tap.
        pausedByUser=!pausedByUser&&(video.isPlaying()||pending>=0&&resumeAfterDrag||dragPlayUntil>SystemClock.uptimeMillis());
        cancelDragResume();
        if(pausedByUser){
            expectPauseAt(pending>=0?pending:video.getTime());honorPause();
        }else{
            expectPauseAt(-1);
            if(!started){clearOverlay();if(previews!=null)previews.cancel();}
            if(outputReady&&foreground)video.play();
        }
        setPlayingIcon();show();
    }
    void chooseSpeed(){
        stopCountdown();
        PlayerOptions.speed(this,rate,i->{
            if(video==null)return;
            rate=PlayerOptions.RATES[i];video.setRate(rate);speed.setText(PlayerOptions.rate(rate));show();
        });
    }
    final Runnable clearFeedback=()->feedbackPanel.setVisibility(View.GONE);
    void skip(int direction){
        if(video==null||!started||ended||locked||dragging)return;
        jump(Playback.skip(SystemClock.uptimeMillis(),video.getTime(),pending,pendingUntil,direction,duration));
        if(!video.isSeekable())return;
        hint(direction>0?"快进 10 秒":"后退 10 秒");
        ui.removeCallbacks(clearFeedback);ui.postDelayed(clearFeedback,700);
    }
    void fullScreen(){
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController c=getWindow().getInsetsController();
            if(c!=null){
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.systemBars());
            }
        }else getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }
    public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)fullScreen();else if(gestures!=null)gestures.cancel();}
    protected void onCreate(Bundle state){
        super.onCreate(state);
        path=getIntent().getStringExtra("path");
        if(state!=null){
            pausedByUser=state.getBoolean("paused");
            if(state.containsKey("position"))getIntent().putExtra("startBookmark",state.getLong("position"));
        }
        key=Playback.key(getIntent().getStringExtra("key"));
        android.content.SharedPreferences prefs=getSharedPreferences("settings",0);
        temporarySoftware=getIntent().getBooleanExtra("temporarySoftware",false);
        software=temporarySoftware||prefs.getBoolean("software:"+key,prefs.getBoolean("software",false));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        index=getIntent().getIntExtra("index",0);
        count=getIntent().getIntExtra("count",1);
        autoNext=getSharedPreferences("settings",0).getBoolean("autoNext",true);
        rate=getIntent().getFloatExtra("rate",getSharedPreferences("settings",0).getFloat("defaultRate",1f));
        if(getIntent().hasExtra("rotation"))setRequestedOrientation(getIntent().getIntExtra("rotation",-1));
        float brightness=getIntent().getFloatExtra("brightness",-1f);
        if(brightness>=0){
            WindowManager.LayoutParams attrs=getWindow().getAttributes();
            attrs.screenBrightness=brightness;getWindow().setAttributes(attrs);
        }
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        FrameLayout root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);
        root.setMotionEventSplittingEnabled(false);
        picture=new FrameLayout(this);root.addView(picture,-1,-1);
        layout=new VLCVideoLayout(this);picture.addView(layout,-1,-1);
        still=new ImageView(this);
        still.setScaleType(ImageView.ScaleType.FIT_CENTER);
        still.setBackgroundColor(Color.BLACK);
        still.setVisibility(View.GONE);
        picture.addView(still,-1,-1);
        picture.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol||b-t!=ob-ot)transform(picture.getScaleX(),0,0);
        });
        tools=new WatchTools(this,root);
        vr=new VrPlayer(this,state);
        touch=new View(this);root.addView(touch,-1,-1);
        gestures=new ScreenGestures(this,touch);
        feedbackPanel=new LinearLayout(this);feedbackPanel.setGravity(Gravity.CENTER);
        feedbackPanel.setOrientation(LinearLayout.VERTICAL);
        feedbackPanel.setPadding(dp(20),dp(13),dp(20),dp(13));feedbackPanel.setVisibility(View.GONE);
        feedback=new TextView(this);feedback.setTextColor(Color.WHITE);feedback.setTextSize(16);
        feedback.setGravity(Gravity.CENTER);feedback.setTypeface(Typeface.DEFAULT_BOLD);
        feedbackPanel.addView(feedback);
        gestureLevel=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        gestureLevel.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        gestureLevel.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x405a727e));
        gestureLevel.setMax(100);gestureLevel.setVisibility(View.GONE);
        feedbackPanel.addView(gestureLevel,dp(144),dp(16));
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(16));bg.setColor(0xe310202a);bg.setStroke(1,0x5583dbc9);
        feedbackPanel.setBackground(bg);
        root.addView(feedbackPanel,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xe0060b12,0x00060b12}));
        root.addView(top,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        icon(top,R.drawable.ic_back,"返回",this::finish);
        title=new TextView(this);title.setSingleLine();title.setTextSize(16);title.setTextColor(Color.WHITE);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);title.setText(getIntent().getStringExtra("name"));
        LinearLayout caption=new LinearLayout(this);caption.setOrientation(LinearLayout.VERTICAL);
        caption.setPadding(dp(4),0,dp(10),0);
        title.setTypeface(Typeface.DEFAULT_BOLD);caption.addView(title);
        title.setShadowLayer(dp(4),0,dp(1),0xe0000000);
        if(count>1){
            TextView sequence=new TextView(this);sequence.setTextSize(12);sequence.setTextColor(0xffb4c9ce);
            sequence.setShadowLayer(dp(4),0,dp(1),0xff000000);
            sequence.setText("播放列表   "+(index+1)+" / "+count);caption.addView(sequence);
        }
        top.addView(caption,new LinearLayout.LayoutParams(0,-2,1));
        autoplay=new TextView(this);autoplay.setTextSize(13);autoplay.setGravity(Gravity.CENTER);
        autoplay.setOnClickListener(v->{
            if(vr.active()){vr.reset();show();return;}
            autoNext=!autoNext;getSharedPreferences("settings",0).edit().putBoolean("autoNext",autoNext).apply();
            updateAuto();show();countdown();
        });
        top.addView(autoplay,dp(74),dp(36));updateAuto();
        vr.addButton();
        icon(top,R.drawable.ic_more,"播放工具",tools::menu);
        icon(top,R.drawable.ic_lock,"锁定画面",()->setLocked(true));
        unlock=new TextView(this);unlock.setText("长按解锁");unlock.setTextSize(15);unlock.setTextColor(accent);
        unlock.setGravity(Gravity.CENTER);unlock.setPadding(dp(15),0,dp(15),0);
        unlock.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_unlock,0,0,0);
        unlock.setCompoundDrawablePadding(dp(8));
        android.graphics.drawable.GradientDrawable unlockBg=new android.graphics.drawable.GradientDrawable();
        unlockBg.setCornerRadius(dp(28));unlockBg.setColor(0xdf132632);unlock.setBackground(unlockBg);
        unlock.setVisibility(View.GONE);
        unlock.setOnTouchListener((v,e)->{
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN)ui.removeCallbacks(hideUnlock);
            if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){
                if(locked)ui.postDelayed(hideUnlock,3000);
            }
            return false;
        });
        unlock.setOnLongClickListener(v->{setLocked(false);return true;});
        root.addView(unlock,new FrameLayout.LayoutParams(-2,dp(56),Gravity.CENTER));
        controls=new LinearLayout(this);controls.setOrientation(LinearLayout.VERTICAL);
        controls.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,new int[]{0xf0060b12,0xb0060b12,0x00060b12}));
        root.addView(controls,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        top.setPadding(dp(6),dp(8),dp(16),dp(16));controls.setPadding(dp(14),dp(24),dp(14),dp(12));
        if(Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,w)->{
            Insets in=w.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout()|WindowInsets.Type.navigationBars());
            top.setPadding(in.left+dp(6),in.top+dp(8),in.right+dp(16),dp(16));
            controls.setPadding(in.left+dp(14),dp(24),in.right+dp(14),in.bottom+dp(8));return w;
        });
        nextUp=new TextView(this);nextUp.setTextColor(accent);nextUp.setGravity(Gravity.CENTER);
        nextUp.setTextSize(15);nextUp.setSingleLine();nextUp.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        nextUp.setVisibility(View.GONE);nextUp.setContentDescription("取消本次连播");
        nextUp.setOnClickListener(v->stopCountdown());
        controls.addView(nextUp,-1,dp(48));
        clock=new TextView(this);clock.setText("正在打开视频…");clock.setTextColor(Color.WHITE);clock.setTypeface(Typeface.MONOSPACE);
        LinearLayout timing=new LinearLayout(this);timing.setPadding(dp(12),0,dp(12),0);timing.setGravity(Gravity.CENTER_VERTICAL);
        clock.setTextSize(14);clock.setSingleLine();clock.setTextColor(accent);
        timing.addView(clock,new LinearLayout.LayoutParams(0,-2,1));
        remaining=new TextView(this);remaining.setTextSize(12);remaining.setTextColor(0xffd6e2eb);
        clock.setShadowLayer(dp(4),0,dp(1),0xff000000);remaining.setShadowLayer(dp(4),0,dp(1),0xff000000);
        timing.addView(remaining);controls.addView(timing);
        bar=new SeekBar(this);bar.setMax(10000);bar.setEnabled(false);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        controls.addView(bar,-1,dp(40));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){beginDrag();}
            public void onProgressChanged(SeekBar s,int p,boolean user){
                if(!user||video==null||duration<=0||ended)return;
                long time=Math.min(duration-1,duration*p/10000);
                if(!dragging){jump(time);show();return;}
                dragTo(time);
            }
            public void onStopTrackingTouch(SeekBar s){
                if(dragging)endDrag(Math.min(duration-1,duration*s.getProgress()/10000));
            }
        });
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rowParams=new LinearLayout.LayoutParams(-1,dp(58));
        rowParams.gravity=Gravity.CENTER_HORIZONTAL;controls.addView(row,rowParams);
        controls.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int width=Math.min(dp(480),r-l-controls.getPaddingLeft()-controls.getPaddingRight());
            if(width>0&&rowParams.width!=width){rowParams.width=width;row.setLayoutParams(rowParams);}
        });
        speed=button(row,PlayerOptions.rate(rate),this::chooseSpeed);
        speed.setTextSize(14);speed.setSingleLine();speed.setTextColor(accent);
        ImageButton previous=icon(row,R.drawable.ic_prev_track,"上一个视频",()->change(-1));
        previous.setEnabled(index>0);previous.setAlpha(index>0?1f:0.3f);
        icon(row,R.drawable.ic_back10,"后退十秒",()->skip(-1));
        toggle=icon(row,R.drawable.ic_pause,"暂停",this::togglePlay);
        android.graphics.drawable.GradientDrawable disc=new android.graphics.drawable.GradientDrawable();
        disc.setShape(android.graphics.drawable.GradientDrawable.OVAL);disc.setColor(accent);
        toggle.setBackground(disc);toggle.setColorFilter(0xff092426);
        toggle.setLayoutParams(new LinearLayout.LayoutParams(dp(54),dp(54)));
        icon(row,R.drawable.ic_forward10,"快进十秒",()->skip(1));
        ImageButton next=icon(row,R.drawable.ic_next_track,"下一个视频",()->change(1));
        next.setEnabled(index+1<count);next.setAlpha(index+1<count?1f:0.3f);
        icon(row,R.drawable.ic_landscape,"切换横竖屏",()->{
            if(vr.active()&&vr.format.split){vr.reset();return;}
            boolean wide=getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            setRequestedOrientation(wide?android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT:
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        });
        for(int i=0;i<row.getChildCount();i++){
            View item=row.getChildAt(i);
            if(item!=toggle)item.setLayoutParams(new LinearLayout.LayoutParams(0,dp(52),1));
        }
        setContentView(root);
        if(getIntent().getBooleanExtra("locked",false))setLocked(true);
        engine=new LibVLC(this,new ArrayList<>(Arrays.asList("--no-video-title-show","--file-caching="+PlayerOptions.MILLIS[PlayerOptions.buffer(prefs)])));
        video=new MediaPlayer(engine);
        video.getVLCVout().addCallback(this);
        attachOutput();
        disconnect=new AudioDisconnect(this,null,this::pauseForDisconnect);
        video.setEventListener(event->{
            if(video==null||isFinishing())return;
            if(event.type==MediaPlayer.Event.EncounteredError)error("无法解码或网络读取中断");
            if(event.type==MediaPlayer.Event.Playing&&previews==null&&fd!=null)
                previews=new PreviewFrames(this,path,previewFactory,this::displayFrame);
            if(event.type==MediaPlayer.Event.EndReached)complete();
            if(event.type==MediaPlayer.Event.Paused){
                if(pausedByUser&&pauseTarget>=0)expectPauseAt(pauseTarget);
                else if(!dragging&&dragPlayUntil>SystemClock.uptimeMillis()){
                    ui.removeCallbacks(settleDrag);ui.postDelayed(settleDrag,120);
                }
            }
            if(event.type==MediaPlayer.Event.Playing){
                if(!foreground){if(video.isPlaying())video.pause();return;}
                if(pausedByUser){ui.removeCallbacks(settlePause);ui.postDelayed(settlePause,120);return;}
                float effective=boosting?boostRate():rate;
                if(Math.abs(video.getRate()-effective)>0.01f)video.setRate(effective);
                if(!started){
                    started=true;
                    getSharedPreferences("progress",0).edit().putLong("recent:"+key,System.currentTimeMillis()).apply();
                    long last=getIntent().getLongExtra("startBookmark",-1);
                    if(last<0)last=getSharedPreferences("progress",0).getLong(key,0);
                    if(last>0&&video.isSeekable()){
                        // VR may replace the output before VLC reports the bookmarked time.
                        // Give surface restoration the requested position, not a stale zero.
                        pending=last;pendingUntil=SystemClock.uptimeMillis()+2500;
                        video.setTime(last,false);seekGoal=last;
                    }
                    tools.restoreOptions();
                    ui.postDelayed(vr::restore,120);
                    if(getIntent().getBooleanExtra("recoveredNow",false)){
                        hint("画面未更新，已临时切换软件解码");
                        ui.postDelayed(clearFeedback,3000);
                    }
                }
                show();
            }
        });
        work.execute(()->{
            try{
                if(path.startsWith("smb:"))openRemote();
                else openLocal();
            }catch(Exception e){
                runOnUiThread(()->{if(!cancelled&&!isFinishing())error("读取失败，请检查视频来源。\n"+e.getMessage());});
            }
        });
    }
    boolean detect(){return getIntent().getBooleanExtra("detectTs",false);}
    void requestRepair(int result){
        runOnUiThread(()->{if(video!=null&&!isFinishing()){setResult(result);finish();}});
    }
    void indexProgress(int pct){
        runOnUiThread(()->{
            if(video==null||isFinishing())return;
            if(partialPlayback)title.setText("索引 "+pct+"% · 可在已读范围内拖动");
            else clock.setText("正在建立分片索引  "+pct+"%");
        });
    }
    void deliver(ParcelFileDescriptor opened,PreviewSource.Factory factory,boolean indexed,boolean partial){
        runOnUiThread(()->{
            if(video==null||isFinishing()||fd!=null){
                try{opened.close();}catch(Exception ignored){}
                return;
            }
            previewFactory=factory;fd=opened;partialPlayback=partial;
            if(indexed){
                title.setText(partial?"正在索引 · 可在已读范围内拖动":"已索引 · "+getIntent().getStringExtra("name"));
                clock.setText("正在打开…");
            }
            Media m=new Media(engine,fd.getFileDescriptor());
            m.setHWDecoderEnabled(!software,false);
            video.setMedia(m);m.release();
            resumeOutput();
            ui.post(this::tick);
        });
    }
    void openLocal()throws Exception{
        Uri uri=Uri.parse(path);
        ParcelFileDescriptor local=getContentResolver().openFileDescriptor(uri,"r");
        if(local==null)throw new java.io.IOException("文件不可用");
        boolean transferred=false;
        try{
            if(detect()){
                LocalIndex reader=new LocalIndex(local);
                byte[] head=new byte[8192];int n=reader.probe(head);
                if(FlatIndex.candidate(head,n)){
                    byte[] prefix=Source.Reader.buildIndex(this,path,reader.length,getIntent().getLongExtra("modified",0),
                        head,reader::read,this::indexProgress,()->cancelled,null);
                    if(prefix==null){requestRepair(REPAIR);return;}
                    deliver(reader.descriptor(this,prefix),reader.preview(getApplicationContext(),uri,prefix),true,false);
                    transferred=true;return;
                }
                if(Transport.detect(head,n)!=null){requestRepair(RESULT_OK);return;}
            }
            deliver(local,null,false,false);transferred=true;
        }finally{if(!transferred)local.close();}
    }
    void openRemote()throws Exception{
        boolean separate=getIntent().getBooleanExtra("otherShare",false);
        auth=separate?null:Source.session;
        // The OS can recreate the player before Main restores the in-memory session.
        if(auth==null)auth=owned=new SavedShares(getSharedPreferences("settings",0)).connectFor(path);
        Source.Reader stream=new Source.Reader(path,auth);
        boolean transferred=false;
        try{
            if(getIntent().getBooleanExtra("fromResume",false)&&
                    !key.equals(VideoFiles.identity(path,stream.length,stream.originalTime)))
                throw new java.io.IOException("文件已更换，请刷新所在目录");
            stream.notice=text->runOnUiThread(()->{
                if(!cancelled&&foreground&&!isFinishing()){hint(text);fadeFeedback();}
            });
            if(detect()){
                byte[] head=new byte[8192];int n=stream.readAt(0,head,0,head.length);
                if(FlatIndex.candidate(head,n)){
                    EarlyStart early=new EarlyStart(stream);
                    if(!stream.index(this,head,this::indexProgress,()->cancelled,early)){
                        requestRepair(REPAIR);return;
                    }
                    if(early.opened){
                        // The first descriptor is immutable. Reopen the completed, cached header at the same position.
                        runOnUiThread(()->{
                            indexReady=true;
                            if(!isFinishing())title.setText("索引完成 · "+getIntent().getStringExtra("name"));
                        });
                        return;
                    }
                }else if(Transport.detect(head,n)!=null){requestRepair(RESULT_OK);return;}
            }
            if(cancelled)return;
            deliver(stream.descriptor(this),stream.previewFactory(path,auth),stream.prefix.length>0,false);
            transferred=true;
        }finally{if(!transferred)stream.close();}
    }
    final class EarlyStart implements FlatIndex.Early {
        final long begin=SystemClock.elapsedRealtime();
        final Source.Reader index;
        final boolean enabled;
        boolean opened;
        EarlyStart(Source.Reader reader){
            index=reader;
            enabled=reader.originalTime>0&&tools.settings.getBoolean("progressive",false)
                &&!getIntent().getBooleanExtra("fullIndex",false)&&getIntent().getLongExtra("startBookmark",-1)<=0
                &&tools.progress.getLong(key,0)<=0;
        }
        public boolean ready(long ms){
            return enabled&&!cancelled&&ms>=15000&&SystemClock.elapsedRealtime()-begin>=1600;
        }
        public void open(byte[] prefix){
            Source.Reader playback=null;
            try{
                playback=new Source.Reader(path,auth);
                if(playback.originalTime!=index.originalTime||playback.length!=index.length||cancelled)return;
                playback.prefix=prefix;playback.notice=index.notice;
                deliver(playback.descriptor(Watch.this),playback.previewFactory(path,auth),true,true);
                opened=true;
            }catch(java.io.IOException|RuntimeException ignored){
                // Some shares cannot open a second handle. Continue building the full index.
            }finally{if(!opened&&playback!=null)try{playback.close();}catch(Exception ignored){}}
        }
    }
    final Scrub scrub=new Scrub();
    final Runnable preview=this::previewFrame;
    void previewFrame(){
        if(!dragging||video==null||!foreground)return;
        long now=SystemClock.uptimeMillis();
        long delay=scrub.delay(now);
        if(delay==0){
            boolean fast=scrub.send(now);
            if(fast){
                prepared=-1;
                if(previews!=null&&!vr.active())previews.request(scrub.target);
            }else{
                // Prepare the exact frame once when stationary. Do not repeat this seek on release.
                prepared=scrub.target;
                video.setTime(prepared,false);
            }
            delay=scrub.delay(now);
        }
        if(delay>0)ui.postDelayed(preview,delay);
    }
    void displayFrame(long ms,Bitmap image){
        if(!foreground||video==null||vr.active()||!dragging&&(started||!pausedByUser))return;
        if(image!=null){
            still.setImageBitmap(image);
            still.setVisibility(View.VISIBLE);
            missedFrame=false;
        }else{
            missedFrame=true;
            clearOverlay();
        }
    }
    void clearOverlay(){
        overlayGeneration++;
        still.setVisibility(View.GONE);
        still.setImageDrawable(null);
    }
    void waitForPicture(int token,int before,long deadline){
        ui.postDelayed(()->{
            if(token!=overlayGeneration||dragging||video==null)return;
            if(SystemClock.uptimeMillis()>=deadline||!resumeAfterDrag||
                    (frames()>before&&Math.abs(video.getTime()-scrub.target)<1200))clearOverlay();
            else waitForPicture(token,before,deadline);
        },80);
    }
    void stopPreview(){
        if(previews!=null)previews.cancel();
        dragging=false;
        ui.removeCallbacks(holdDrag);
        ui.removeCallbacks(preview);
    }
    void error(String message){
        if(failed)return;
        failed=true;stopPreview();vr.closePanel();
        stopCountdown();
        if(locked)setLocked(false);
        if(!isFinishing()&&!isDestroyed()){
            AlertDialog.Builder dialog=new AlertDialog.Builder(this).setMessage(message).setPositiveButton("返回",(d,n)->finish());
            if(!software&&fd!=null)dialog.setNegativeButton("软件解码",(d,n)->switchDecoder(true));
            if(path.startsWith("smb:"))dialog.setNeutralButton("重新连接",(d,n)->change(0));
            dialog.show();
        }
    }
    void jump(long t){
        if(video.isSeekable()&&duration>0){
            pending=Math.min(duration-1,Math.max(0,t));
            if(pausedByUser)expectPauseAt(pending);
            video.setTime(pending,false);
            pendingUntil=SystemClock.uptimeMillis()+2500;
            monitorSeek();
            clock.setText("定位到 "+stamp(pending)+" …");
        }
        else Toast.makeText(this,"此视频暂时无法定位",Toast.LENGTH_SHORT).show();
    }
    String stamp(long t){
        return Playback.stamp(t);
    }
    void tick(){
        if(video==null||isFinishing())return;
        tools.meter();vr.restore();
        if(partialPlayback&&indexReady&&foreground&&!isFinishing()&&!failed&&!dragging&&!pausedByUser&&
                (waitingForIndex||started&&video.isPlaying())){
            bookmarkStart=waitingForIndex?prefixEnd:tools.now();
            change(0);return;
        }
        if(ended||dragging||waitingForIndex){ui.postDelayed(this::tick,250);return;}
        duration=video.getLength();
        boolean seek=duration>0&&video.isSeekable();
        bar.setEnabled(seek);
        setPlayingIcon();
        if(!dragging&&started){
            long t=video.getTime();
            if(pending>=0){
                if(Math.abs(t-pending)<700||SystemClock.uptimeMillis()>=pendingUntil)pending=-1;
                else t=pending;
            }
            inspectFrames(t);timeLabels(t);if(!seek)remaining.setText("暂不可定位");
            if(seek)bar.setProgress((int)(t*10000/duration));
            long now=SystemClock.uptimeMillis();
            if(lastCheckpoint==0)lastCheckpoint=now;
            if(foreground&&pending<0&&t>0&&video.isPlaying()&&now-lastCheckpoint>=20000){
                save(t);lastCheckpoint=now;
            }
        }
        ui.postDelayed(this::tick,500);
    }
    void save(long position){
        android.content.SharedPreferences.Editor editor=getSharedPreferences("progress",0).edit().putLong(key,position)
            .putLong("recent:"+key,System.currentTimeMillis()).putBoolean("done:"+key,ended);
        if(duration>0&&!partialPlayback)editor.putLong("length:"+key,duration);
        tools.flush(editor);editor.apply();
    }
    void pauseForDisconnect(){
        if(video==null||isFinishing()||failed)return;
        stopCountdown();
        if(ended||pausedByUser)return;
        pausedByUser=true;resumeAfterDrag=false;cancelDragResume();endBoost();
        ui.removeCallbacks(hide);
        if(video.isPlaying())video.pause();
        if(!started||waitingForIndex)clock.setText("已暂停 · 点播放继续");
        setPlayingIcon();
        if(foreground)show();
    }
    // VLC drops the entire vout binding when either SurfaceView is destroyed.
    // Keep the media/descriptor alive and bind the layout again, including subtitles.
    void attachOutput(){
        if(video==null||isFinishing()||video.getVLCVout().areViewsAttached())return;
        if(vr.active()){vr.attach();return;}
        video.detachViews();
        video.attachViews(layout,null,true,false);
        video.setVideoScale(PlayerOptions.SCALE[PlayerOptions.aspect(tools.settings)]);
    }
    @Override public void onSurfacesDestroyed(IVLCVout output){
        outputReady=false;
        if(video==null||isFinishing())return;
        if(started&&!ended&&redrawAt<0)redrawAt=tools.now();
        // Surface loss may also occur while the activity stays resumed.
        ui.post(()->{if(foreground)attachOutput();});
    }
    @Override public void onSurfacesCreated(IVLCVout output){
        outputReady=true;
        // VLC enables its video track after notifying callbacks.
        ui.post(this::resumeOutput);
    }
    void resumeOutput(){
        if(video==null||isFinishing()||!foreground||!outputReady||fd==null||ended||failed||waitingForIndex||dragging)return;
        if(redrawAt>=0){
            long time=redrawAt;redrawAt=-1;
            video.setVideoTrackEnabled(true);
            video.updateVideoSurfaces();
            if(video.isSeekable()){
                video.setTime(time,false);
                if(pausedByUser)expectPauseAt(time);
            }
            checkFrom=-1;
        }
        if(pausedByUser){
            if(!started){
                // A recreated activity has no paused frame. Use the independent preview
                // reader instead of briefly starting the audio to obtain one.
                long at=getIntent().getLongExtra("startBookmark",tools.progress.getLong(key,0));
                if(previews==null)previews=new PreviewFrames(this,path,previewFactory,this::displayFrame);
                previews.request(Math.max(0,at));
                clock.setText("已暂停 · 点播放继续");
            }
            setPlayingIcon();show();return;
        }
        if(!video.isPlaying())video.play();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putBoolean("paused",pausedByUser);
        out.putBundle("vr",vr.save());
        if(started&&!ended&&video!=null)out.putLong("position",redrawAt>=0?redrawAt:tools.now());
    }
    protected void onResume(){
        super.onResume();foreground=true;tools.checkAlarm();
        if(isFinishing())return;
        disconnect.check();
        attachOutput();resumeOutput();vr.track(true);
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(request==WatchTools.PICK&&result==RESULT_OK&&data!=null&&data.getData()!=null)tools.load(data.getData(),null);
    }
    @Override public void onPictureInPictureModeChanged(boolean small,android.content.res.Configuration config){
        super.onPictureInPictureModeChanged(small,config);
        if(tools==null)return;
        tools.pipEntering=false;
        vr.track(!small&&foreground);
        if(small)smallWindow=new java.lang.ref.WeakReference<>(this);
        else if(smallWindow.get()==this)smallWindow.clear();
        if(small){
            vr.closePanel();foreground=true;hideControls();feedbackPanel.setVisibility(View.GONE);stopCountdown();
        }else if(!isFinishing())show();
        tools.position();
    }
    protected void onPause(){
        if(isFinishing()||!tools.pipEntering&&!isInPictureInPictureMode())leavePlayback();
        super.onPause();
    }
    protected void onStop(){
        if(foreground)leavePlayback();
        if(vr.active())vr.stop();
        else if(video!=null&&!isFinishing())video.detachViews();
        super.onStop();
    }
    void leavePlayback(){
        if(!foreground)return;
        vr.track(false);
        tools.meter();tools.heartbeat=0;foreground=false;checkFrom=-1;cancelDragResume();
        stopCountdown();gestures.cancel();endBoost();stopPreview();clearOverlay();
        if(video!=null){
            long time=recovering?bookmarkStart:pending>=0&&SystemClock.uptimeMillis()<pendingUntil?pending:video.getTime();
            if(started&&!ended&&time>0)save(time);
            if(video.isPlaying())video.pause();
        }
    }
    protected void onDestroy(){
        cancelled=true;
        if(smallWindow.get()==this)smallWindow.clear();
        vr.stop();
        if(previews!=null)previews.release();
        ui.removeCallbacksAndMessages(null);
        disconnect.close();
        MediaPlayer old=video;video=null;
        old.getVLCVout().removeCallback(this);
        old.setEventListener(null);old.detachViews();
        work.execute(()->{
            old.stop();old.release();engine.release();
            if(fd!=null)try{fd.close();}catch(Exception ignored){}
            SmbAccess.release(owned);
        });
        work.shutdown();super.onDestroy();
    }
}
