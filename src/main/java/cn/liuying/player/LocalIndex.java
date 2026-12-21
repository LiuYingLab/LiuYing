package cn.liuying.player;

import android.content.Context;
import android.net.Uri;
import android.os.*;
import android.os.storage.StorageManager;
import android.system.*;
import java.io.*;

// Positional reads only. Pipes and providers with no known length stay on the original path.
final class LocalIndex {
    final ParcelFileDescriptor file;
    final long length;
    LocalIndex(ParcelFileDescriptor file){
        this.file=file;length=file.getStatSize();
    }
    int read(long pos,byte[] data,int offset,int count)throws IOException{
        try{return Os.pread(file.getFileDescriptor(),data,offset,count,pos);}
        catch(ErrnoException ex){throw new IOException(ex);}
    }
    int probe(byte[] head){
        if(length<head.length)return 0;
        try{return Mp4.fill(this::read,0,head,0,head.length)?head.length:0;}
        catch(IOException ex){return 0;}
    }
    PreviewSource mapped(byte[] prefix){
        return new PreviewSource(prefix,length,this::read,file);
    }
    PreviewSource.Factory preview(Context app,Uri uri,byte[] prefix){
        return ()->{
            ParcelFileDescriptor fresh=app.getContentResolver().openFileDescriptor(uri,"r");
            if(fresh==null)throw new IOException("无法打开预览");
            LocalIndex another=new LocalIndex(fresh);
            if(another.length!=length){fresh.close();throw new IOException("文件已改变");}
            return another.mapped(prefix);
        };
    }
    ParcelFileDescriptor descriptor(Context app,byte[] prefix)throws IOException{
        PreviewSource source=mapped(prefix);
        HandlerThread io=new HandlerThread("Local-index");io.start();
        try{
            return app.getSystemService(StorageManager.class).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY,new ProxyFileDescriptorCallback(){
                    public long onGetSize(){return source.getSize();}
                    public int onRead(long pos,int size,byte[] data)throws ErrnoException{
                        try{return Math.max(0,source.readAt(pos,data,0,size));}
                        catch(IOException e){throw new ErrnoException("Local-index",OsConstants.EIO,e);}
                    }
                    public void onRelease(){
                        try{source.close();}catch(IOException ignored){}
                        io.quitSafely();
                    }
                },new Handler(io.getLooper()));
        }catch(IOException|RuntimeException e){io.quitSafely();throw e;}
    }
}
