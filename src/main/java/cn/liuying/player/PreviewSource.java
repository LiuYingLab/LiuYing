package cn.liuying.player;

import android.media.MediaDataSource;
import java.io.Closeable;
import java.io.IOException;

// The preview decoder owns a separate reader. It must never receive VLC's descriptor:
// even dup() shares the file offset, and concurrent pread() can saturate AppFuse.
final class PreviewSource extends MediaDataSource {
    interface Factory { PreviewSource open() throws IOException; }
    private final byte[] prefix;
    private final long rawLength;
    private final Mp4.Read raw;
    private final Closeable owner;
    private boolean closed;

    PreviewSource(byte[] prefix,long length,Mp4.Read raw,Closeable owner){
        this.prefix=prefix;
        this.rawLength=length;
        this.raw=raw;
        this.owner=owner;
    }
    public long getSize(){return prefix.length+rawLength;}
    public synchronized int readAt(long position,byte[] buffer,int offset,int size)throws IOException{
        if(closed)throw new IOException("预览已关闭");
        if(position<0)throw new IOException("无效预览偏移");
        if(size==0)return 0;
        if(position>=getSize())return -1;
        return FlatIndex.mappedRead(prefix,rawLength,raw,position,buffer,offset,size);
    }
    public synchronized void close()throws IOException{
        if(!closed){
            closed=true;
            owner.close();
        }
    }
}
