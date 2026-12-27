package cn.liuying.player;

import android.app.*;
import android.os.*;
import android.widget.*;
import android.view.*;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import java.util.concurrent.*;
import java.util.UUID;

// Independent Android decoder and extractor, bypassing both VLC and proxy file descriptors.
public class SystemWatch extends Activity implements MediaController.MediaPlayerControl, SurfaceHolder.Callback {
    final ExecutorService work=Executors.newSingleThreadExecutor();
    final MediaPlayer player=new MediaPlayer();
    FrameLayout root;
    SurfaceView surface;
    MediaController controls;
    AudioDisconnect disconnect;
    TextView message;
    volatile boolean closed;
    boolean ready,foreground,attached,starting,auto=true;
    String key;
    Source.Reader reader;
    public void onCreate(Bundle state){
        super.onCreate(state);
        key=UUID.nameUUIDFromBytes(getIntent().getStringExtra("key").getBytes()).toString();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);
        surface=new SurfaceView(this);root.addView(surface,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        message=new TextView(this);message.setGravity(Gravity.CENTER);message.setText("系统播放器 · 正在打开…");root.addView(message,-1,-1);
        setContentView(root);
        controls=new MediaController(this);controls.setMediaPlayer(this);controls.setAnchorView(root);
        root.setOnClickListener(v->{if(ready){if(controls.isShowing())controls.hide();else controls.show(4000);}});
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(ready)resize();});
        player.setOnErrorListener((p,a,b)->{failure("系统无法解码或读取此文件（"+a+" / "+b+"）");return true;});
        player.setOnVideoSizeChangedListener((p,w,h)->{if(ready)resize();});
        player.setOnPreparedListener(p->{
            if(closed)return;
            ready=true;message.setVisibility(View.GONE);resize();
            if(attached&&foreground)resumeOutput();
        });
        player.setOnCompletionListener(p->{auto=false;if(!closed&&foreground)controls.show(0);});
        disconnect=new AudioDisconnect(this,player,this::pause);
        surface.getHolder().addCallback(this);
    }
    void resize(){
        int w=player.getVideoWidth(),h=player.getVideoHeight();
        if(w<=0||h<=0)return;
        float scale=Math.min(root.getWidth()/(float)w,root.getHeight()/(float)h);
        int width=Math.round(w*scale),height=Math.round(h*scale);
        if(width>0&&height>0&&(surface.getWidth()!=width||surface.getHeight()!=height))
            surface.setLayoutParams(new FrameLayout.LayoutParams(width,height,Gravity.CENTER));
    }
    void failure(String s){
        if(closed||isFinishing())return;
        ready=false;controls.hide();
        new AlertDialog.Builder(this).setMessage(s).setPositiveButton("返回",(d,n)->finish()).setOnCancelListener(d->finish()).show();
    }
    public void surfaceCreated(SurfaceHolder h){
        attached=true;player.setDisplay(h);
        if(starting){if(ready&&foreground)resumeOutput();return;}
        starting=true;
        String path=getIntent().getStringExtra("path");
        work.execute(()->{
            try{
                if(path.startsWith("smb:")){
                    reader=new Source.Reader(path,Source.session);
                    player.setDataSource(reader);
                }else player.setDataSource(this,Uri.parse(path));
                if(!closed)player.prepareAsync();
            }catch(Exception e){runOnUiThread(()->failure("无法打开视频 · "+e.getMessage()));}
        });
    }
    public void surfaceChanged(SurfaceHolder h,int format,int w,int height){}
    public void surfaceDestroyed(SurfaceHolder h){attached=false;if(!closed)player.setDisplay(null);}
    void resumeOutput(){
        if(auto)start();
        else{
            seekTo(getCurrentPosition());
            controls.show(0);
        }
    }
    public void start(){if(ready&&foreground&&attached){auto=true;player.start();controls.show(3500);}}
    public void pause(){
        auto=false;
        if(isPlaying())player.pause();
        if(ready&&foreground)controls.show(0);
    }
    public int getDuration(){return ready?player.getDuration():0;}
    public int getCurrentPosition(){return ready?player.getCurrentPosition():0;}
    public void seekTo(int ms){if(ready)player.seekTo(ms,MediaPlayer.SEEK_CLOSEST);}
    public boolean isPlaying(){return ready&&player.isPlaying();}
    public boolean canPause(){return true;}
    public boolean canSeekBackward(){return getDuration()>0;}
    public boolean canSeekForward(){return getDuration()>0;}
    public int getBufferPercentage(){return 0;}
    public int getAudioSessionId(){return player.getAudioSessionId();}
    protected void onResume(){super.onResume();foreground=true;disconnect.check();if(ready&&attached)resumeOutput();}
    protected void onPause(){foreground=false;controls.hide();if(isPlaying())player.pause();super.onPause();}
    protected void onDestroy(){
        closed=true;ready=false;disconnect.close();controls.hide();
        work.execute(()->{player.release();if(reader!=null)try{reader.close();}catch(Exception ignored){}});
        work.shutdown();super.onDestroy();
    }
}
