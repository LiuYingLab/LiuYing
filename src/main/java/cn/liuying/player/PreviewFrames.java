package cn.liuying.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.util.LruCache;
import java.util.concurrent.*;

// Only this worker extracts frames while the finger moves. It never seeks the playback descriptor.
final class PreviewFrames {
    interface Listener { void onFrame(long ms,Bitmap frame); }
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LruCache<Long,Bitmap> cache=new LruCache<Long,Bitmap>(16*1024*1024){
        protected int sizeOf(Long k,Bitmap frame){return frame.getAllocationByteCount();}
    };
    private final Listener listener;
    private final Context app;
    private final String path;
    private final PreviewSource.Factory factory;
    private MediaMetadataRetriever decoder;
    private PreviewSource source;
    private volatile boolean closed;
    private int generation;
    private long latest=-1;
    private boolean busy;
    private int failures;
    private long retryAt;
    PreviewFrames(Context c,String path,PreviewSource.Factory factory,Listener listener){
        this.app=c.getApplicationContext();this.path=path;this.factory=factory;this.listener=listener;
        // No extractor or remote reads until the first actual drag.
    }
    private boolean open(){
        if(decoder!=null)return true;
        MediaMetadataRetriever r=new MediaMetadataRetriever();
        try{
            if(factory!=null){
                source=factory.open();
                r.setDataSource(source);
            }else r.setDataSource(app,Uri.parse(path));
            decoder=r;
            return true;
        }catch(Exception e){
            try{r.release();}catch(Exception ignored){}
            closeSource();
            return false;
        }
    }
    void request(long ms){
        latest=ms;
        pump();
    }
    private void pump(){
        if(closed||latest<0)return;
        long ms=latest;
        Bitmap hit=cache.get(ms/500);
        if(hit!=null){
            latest=-1;generation++;
            listener.onFrame(ms,hit);
            return;
        }
        if(busy)return;
        if(SystemClock.uptimeMillis()<retryAt){
            latest=-1;
            listener.onFrame(ms,null);
            return;
        }
        busy=true;latest=-1;
        int token=generation;
        worker.execute(()->{
            Bitmap result=null;
            try{
                if(!closed&&open())result=decoder.getScaledFrameAtTime(ms*1000,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,640,360);
            }catch(RuntimeException ignored){}
            Bitmap frame=result;
            ui.post(()->{
                busy=false;
                if(closed)return;
                if(frame!=null){
                    cache.put(ms/500,frame);
                    failures=0;
                }else if(++failures>=3){
                    // A missing preview is optional. Keep the time readout and seek responsive.
                    retryAt=SystemClock.uptimeMillis()+30000;
                    failures=0;
                }
                if(token==generation)listener.onFrame(ms,frame);
                pump();
            });
        });
    }
    void cancel(){generation++;latest=-1;}
    private void closeSource(){
        if(source!=null)try{source.close();}catch(Exception ignored){}
        source=null;
    }
    void release(){
        closed=true;cancel();cache.evictAll();
        worker.execute(()->{
            if(decoder!=null)try{decoder.release();}catch(Exception ignored){}
            closeSource();
        });
        worker.shutdown();
    }
}
