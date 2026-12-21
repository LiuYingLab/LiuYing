package cn.liuying.player;
import android.app.Instrumentation;
import android.media.MediaMetadataRetriever;
import android.os.*;
import android.os.storage.StorageManager;
import android.system.*;
import java.io.*;
import java.util.*;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import android.media.ImageReader;
import java.util.concurrent.atomic.AtomicInteger;

public class StreamProbe extends Instrumentation {
    final Bundle report=new Bundle();
    final HandlerThread io=new HandlerThread("test-proxy");
    public void onCreate(Bundle b){super.onCreate(b);mode=b.getString("mode","all");start();}
    byte[] load(String name)throws IOException{
        try(InputStream in=getTargetContext().getAssets().open(name+".mp4")){
            ByteArrayOutputStream output=new ByteArrayOutputStream();
            byte[] buf=new byte[65536];int n;
            while((n=in.read(buf))>0)output.write(buf,0,n);
            return output.toByteArray();
        }
    }
    ParcelFileDescriptor proxy(byte[] data)throws Exception{
        return proxy(data,0);
    }
    PreviewSource.Factory independent(byte[] data,int prefixLength){
        return ()->{
            BlockReader read=new BlockReader(data.length-prefixLength,(p,b,o,n)->{
                SystemClock.sleep(5);
                System.arraycopy(data,prefixLength+(int)p,b,o,n);return n;
            });
            return new PreviewSource(Arrays.copyOf(data,prefixLength),data.length-prefixLength,read::read,()->{});
        };
    }
    ParcelFileDescriptor proxy(byte[] data,int prefixLength)throws Exception{
        byte[] prefix=Arrays.copyOf(data,prefixLength);
        BlockReader blocks=new BlockReader(data.length-prefixLength,(p,b,o,n)->{
            SystemClock.sleep(5);
            System.arraycopy(data,prefixLength+(int)p,b,o,n);return n;
        });
        return getTargetContext().getSystemService(StorageManager.class).openProxyFileDescriptor(
            ParcelFileDescriptor.MODE_READ_ONLY,new ProxyFileDescriptorCallback(){
                public void onRelease(){}
                public long onGetSize(){return data.length;}
                public int onRead(long p,int n,byte[] b)throws ErrnoException{
                    try{return FlatIndex.mappedRead(prefix,data.length-prefixLength,blocks::read,p,b,n);}
                    catch(IOException e){throw new ErrnoException("proxy",OsConstants.EIO,e);}
                }
            },new Handler(io.getLooper()));
    }
    void stress(String name,byte[] data)throws Exception{
        // The front-indexed fixture is served as a split virtual stream, the tail-indexed one raw.
        int prefix=name.equals("start")?65571:0;
        try(ParcelFileDescriptor fd=proxy(data,prefix)){
            AtomicInteger shown=new AtomicInteger(),missing=new AtomicInteger(),wrong=new AtomicInteger();
            PreviewFrames preview=new PreviewFrames(getTargetContext(),"smb://test",independent(data,prefix),(t,b)->{
                if(b==null)missing.incrementAndGet();else shown.incrementAndGet();
            });
            long begin=SystemClock.uptimeMillis();
            Random rng=new Random(89);
            byte[] out=new byte[8192];
            for(int i=0;i<600;i++){
                int offset=rng.nextInt(data.length-out.length);
                Os.lseek(fd.getFileDescriptor(),offset,OsConstants.SEEK_SET);
                if(i%5==0){
                    long ms=i*281L%41000;
                    runOnMainSync(()->preview.request(ms));
                }
                int got=Os.read(fd.getFileDescriptor(),out,0,out.length);
                if(got!=out.length||!Arrays.equals(out,Arrays.copyOfRange(data,offset,offset+out.length)))wrong.incrementAndGet();
                if(i%50==49)runOnMainSync(preview::cancel);
            }
            runOnMainSync(preview::release);
            report.putString(name+"_stress","600 reads; 120 requests; wrong="+wrong+" frames="+shown+" null="+missing+" ms="+(SystemClock.uptimeMillis()-begin));
        }
    }
    void playback(String name,byte[] data,boolean fixed)throws Exception{
        String key=name+(fixed?"_new":"_old");
        final AtomicInteger pictures=new AtomicInteger(),previews=new AtomicInteger(),errors=new AtomicInteger();
        LibVLC engine=new LibVLC(getTargetContext(),new ArrayList<>(Arrays.asList("--no-video-title-show","--file-caching=280")));
        MediaPlayer vlc=new MediaPlayer(engine);
        ImageReader sink=ImageReader.newInstance(640,360,android.graphics.ImageFormat.PRIVATE,5);
        sink.setOnImageAvailableListener(r->{
            try(android.media.Image img=r.acquireLatestImage()){if(img!=null)pictures.incrementAndGet();}
            catch(IllegalStateException ignored){}
        },new Handler(Looper.getMainLooper()));
        try(ParcelFileDescriptor fd=proxy(data,name.equals("start")?65571:0);
            MediaMetadataRetriever old=new MediaMetadataRetriever()){
            runOnMainSync(()->{
                vlc.getVLCVout().setVideoSurface(sink.getSurface(),null);
                vlc.getVLCVout().setWindowSize(640,360);
                vlc.getVLCVout().attachViews();
            });
            Media media=new Media(engine,fd.getFileDescriptor());
            media.setHWDecoderEnabled(true,false);
            vlc.setMedia(media);
            vlc.setEventListener(e->{if(e.type==MediaPlayer.Event.EncounteredError)errors.incrementAndGet();});
            PreviewFrames preview=new PreviewFrames(getTargetContext(),"smb://synthetic",independent(data,name.equals("start")?65571:0),(t,b)->{
                if(b!=null)previews.incrementAndGet();
            });
            try{
                vlc.play();
                for(int i=0;i<100&&!vlc.isPlaying();i++)SystemClock.sleep(30);
                if(!fixed)old.setDataSource(fd.getFileDescriptor());
                SystemClock.sleep(1300);
                int startup=pictures.get(),ok=0;
                for(int ms:new int[]{11500,26800,3200,35700}){
                    vlc.pause();
                    for(int j=0;j<5;j++){
                        int req=(ms+j*5700)%41000;
                        if(fixed)runOnMainSync(()->preview.request(req));
                        else{
                            android.graphics.Bitmap b=old.getScaledFrameAtTime(req*1000L,2,640,360);
                            if(b!=null)b.recycle();
                        }
                        SystemClock.sleep(90);
                    }
                    runOnMainSync(preview::cancel);
                    int before=pictures.get();
                    vlc.setTime(ms,false);vlc.play();
                    for(int i=0;i<30;i++){
                        SystemClock.sleep(70);
                        if(Math.abs(vlc.getTime()-ms)<1700&&pictures.get()-before>=5){ok++;break;}
                    }
                }
                IMedia.Stats stats=media.getStats();
                report.putString(key+"_playback","startup="+startup+" jumps="+ok+"/4 pictures="+pictures+" previews="+previews+" errors="+errors+
                    (stats==null?"":" decoded="+stats.decodedVideo+" displayed="+stats.displayedPictures));
            }finally{
                runOnMainSync(preview::release);
                vlc.stop();media.release();
            }
        }finally{
            runOnMainSync(()->vlc.getVLCVout().detachViews());
            vlc.release();engine.release();sink.close();
        }
    }
    String mode;

    void trial(String name,byte[] data,boolean isolated)throws Exception{
        String key=name+(isolated?"_independent":"_shared");
        try(ParcelFileDescriptor fd=proxy(data);PreviewSource preview=isolated?independent(data,0).open():null;
            MediaMetadataRetriever decoder=new MediaMetadataRetriever()){
            FileDescriptor file=fd.getFileDescriptor();
            Os.lseek(file,123456,OsConstants.SEEK_SET);
            if(isolated)decoder.setDataSource(preview);else decoder.setDataSource(file);
            report.putLong(key+"_after_open",Os.lseek(file,0,OsConstants.SEEK_CUR));
            int wrong=0,frames=0;
            for(int i=0;i<8;i++){
                int target=456789+i*77777;
                Os.lseek(file,target,OsConstants.SEEK_SET);
                android.graphics.Bitmap image=decoder.getScaledFrameAtTime(((i*13)%42)*1000000L,2,320,180);
                if(image!=null){frames++;image.recycle();}
                byte[] buf=new byte[4096];
                int got=Os.read(file,buf,0,buf.length);
                if(got!=buf.length||!Arrays.equals(buf,Arrays.copyOfRange(data,target,target+buf.length)))wrong++;
            }
            report.putInt(key+"_wrong_reads",wrong);report.putInt(key+"_frames",frames);
        }
    }
    public void onStart(){
        io.start();
        try{
            for(String name:new String[]{"start","tail"}){
                byte[] data=load(name);
                if(mode.equals("cursor")||mode.equals("all")){
                    for(boolean isolated:new boolean[]{false,true})trial(name,data,isolated);
                }
                if(mode.equals("stress")||mode.equals("all"))stress(name,data);
                if(mode.equals("new")||mode.equals("all"))playback(name,data,true);
                if(mode.equals("old"))playback(name,data,false);
            }
        }catch(Throwable t){report.putString("error",t.toString());}
        finally{io.quitSafely();finish(-1,report);}
    }
}


