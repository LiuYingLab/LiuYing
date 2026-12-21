package cn.liuying.player;

import android.media.MediaDataSource;
import android.net.Uri;
import android.os.*;
import android.os.storage.StorageManager;
import android.system.*;
import android.content.Context;
import java.io.*;
import java.util.*;
import jcifs.*;
import jcifs.smb.*;

final class Source {
    static volatile CIFSContext session;

    // A positional read serves both thumbnail extraction and Android's seekable proxy descriptor.
    static final class Reader extends MediaDataSource {
        SmbFile file;
        SmbRandomAccessFile remote;
        final String path;
        final CIFSContext auth;
        CIFSContext owned;
        final long originalTime;
        java.util.function.Consumer<String> notice;
        volatile boolean closed;
        final long length;
        final BlockReader blocks;
        volatile boolean failed;
        Reader(String path,CIFSContext auth) throws IOException {
            this.path=path;this.auth=auth;
            for(int attempt=0;;attempt++)try{open(false);break;}
            catch(IOException ex){
                if(attempt>=2||!SmbAccess.transientFailure(ex))throw ex;
                SmbAccess.waitRetry(attempt);
                owned=SmbAccess.fresh(auth);
            }
            try{length=file.length();originalTime=file.lastModified();}
            catch(IOException ex){close();throw ex;}
            blocks=new BlockReader(length,this::readRemote);
        }
        void open(boolean reconnect)throws IOException{
            if(reconnect)owned=SmbAccess.fresh(auth);
            try{
                file=new SmbFile(path,owned==null?auth:owned);
                if(reconnect&&(file.length()!=length||(originalTime>0&&file.lastModified()!=originalTime)))
                    throw new IOException("视频已更换，请刷新目录");
                remote=new SmbRandomAccessFile(file,"r");
            }catch(IOException e){disconnect();throw e;}
        }
        void disconnect(){
            if(remote!=null)try{remote.close();}catch(IOException ignored){}
            remote=null;
            if(file!=null)file.close();
            file=null;
            SmbAccess.release(owned);owned=null;
        }
        int readRemote(long pos,byte[] out,int offset,int count)throws IOException{
            for(int attempt=0;;attempt++){
                if(closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                try{
                    if(remote==null)open(true);
                    remote.seek(pos);
                    int n=remote.read(out,offset,count);
                    if(n<0&&pos<length)throw new EOFException("SMB 连接中断");
                    if(attempt>0&&notice!=null)notice.accept("已重新连接");
                    return n;
                }catch(IOException e){
                    if(closed||attempt>=3||!SmbAccess.transientFailure(e))throw e;
                    if(notice!=null)notice.accept("连接中断，正在重连  "+(attempt+1)+" / 3");
                    disconnect();SmbAccess.waitRetry(attempt);
                }
            }
        }
        public long getSize(){return length;}
        public synchronized int readAt(long pos,byte[] out,int offset,int size) throws IOException {
            try{
                if(size==0)return 0;
                if(pos>=length)return -1;
                int total=(int)Math.min(length-pos,size),done=0;
                while(done<total){
                    int n=blocks.read(pos+done,out,offset+done,total-done);
                    if(n<=0)throw new EOFException("SMB 短读");
                    done+=n;
                }
                return total;
            }
            catch(IOException e){failed=true;throw e;}
        }
        public void close() throws IOException {
            closed=true;
            synchronized(this){disconnect();}
        }
        byte[] prefix=new byte[0];
        PreviewSource.Factory previewFactory(String path,CIFSContext auth){
            byte[] index=prefix;
            long originalLength=length;
            return ()->{
                Reader separate=new Reader(path,auth);
                if(separate.length!=originalLength||(originalTime>0&&originalTime!=separate.originalTime)){
                    separate.close();
                    throw new IOException("视频已改变，请刷新目录");
                }
                return new PreviewSource(index,originalLength,separate::readAt,separate);
            };
        }
        boolean index(Context c,byte[] head,java.util.function.IntConsumer progress,
                      java.util.function.BooleanSupplier cancelled,FlatIndex.Early early)throws IOException{
            byte[] result=buildIndex(c,path,length,originalTime,head,this::readRemote,progress,cancelled,early);
            if(result==null)return false;
            prefix=result;return true;
        }
        static byte[] buildIndex(Context c,String path,long length,long modified,byte[] head,Mp4.Read input,
                                 java.util.function.IntConsumer progress,java.util.function.BooleanSupplier cancelled,
                                 FlatIndex.Early early)throws IOException{
            byte[] prefix;
            String identity=path+"|"+length+"|"+modified+"|"+Arrays.hashCode(head);
            File dir=new File(c.getCacheDir(),"flat4");
            File index=new File(dir,UUID.nameUUIDFromBytes(identity.getBytes()).toString());
            if(modified>0&&index.isFile()&&index.length()>64&&index.length()<12*1024*1024){
                try(DataInputStream in=new DataInputStream(new FileInputStream(index))){
                    byte[] saved=new byte[(int)index.length()];
                    in.readFully(saved);
                    if(java.nio.ByteBuffer.wrap(saved).getLong(saved.length-8)==length+16){
                        index.setLastModified(System.currentTimeMillis());return saved;
                    }
                }catch(IOException ignored){}
            }
            try{
                // Fetch the next fragment header and its sample table in one SMB request.
                byte[] readAhead=head.clone();
                Mp4.Read small=new Mp4.Read(){
                    long at=0;
                    int size=readAhead.length,last=-1;
                    public int read(long p,byte[] b,int o,int n)throws IOException{
                        if(cancelled.getAsBoolean())throw new InterruptedIOException();
                        if(p<at||p>=at+size){
                            size=input.read(p,readAhead,0,(int)Math.min(readAhead.length,length-p));
                            if(size<=0)throw new EOFException();
                            at=p;
                            int pct=(int)(p*100.0/length);
                            if(pct!=last){last=pct;progress.accept(pct);}
                        }
                        int offset=(int)(p-at),take=Math.min(n,size-offset);
                        System.arraycopy(readAhead,offset,b,o,take);return take;
                    }
                };
                prefix=new FlatIndex().build(small,length,head,early);
            }catch(FlatIndex.Unsupported|IllegalArgumentException|IndexOutOfBoundsException|java.nio.BufferUnderflowException ex){
                if(cancelled.getAsBoolean())throw new InterruptedIOException();
                return null;
            }
            if(modified>0&&(dir.isDirectory()||dir.mkdirs())){
                try{
                    File tmp=File.createTempFile("new",".tmp",dir);
                    try(FileOutputStream out=new FileOutputStream(tmp)){out.write(prefix);}
                    if(!tmp.renameTo(index))tmp.delete();
                    File[] entries=dir.listFiles();
                    if(entries!=null){
                        Arrays.sort(entries,Comparator.comparingLong(File::lastModified).reversed());
                        long total=0;
                        for(File f:entries)if(!f.getName().endsWith(".tmp")&&(total+=f.length())>128L*1024*1024)f.delete();
                    }
                }catch(IOException ignored){}
            }
            return prefix;
        }
        ParcelFileDescriptor descriptor(Context c) throws IOException {
            // Probe only data already requested by the decoder. Never issue SMB reads for a probe.
            File dir=new File(c.getCacheDir(),"mp4");
            long modified=originalTime;
            String key=UUID.nameUUIDFromBytes((file.getPath()+"|"+length+"|"+modified).getBytes()).toString();
            boolean mp4=prefix.length==0&&modified>0&&file.getName().toLowerCase(Locale.ROOT).endsWith(".mp4");
            if(mp4)blocks.metadata=Mp4.prepare(dir,key,blocks::cached,length);
            HandlerThread io=new HandlerThread("SMB-read");
            io.start();
            try {
                return c.getSystemService(StorageManager.class).openProxyFileDescriptor(
                    ParcelFileDescriptor.MODE_READ_ONLY,new ProxyFileDescriptorCallback(){
                    int requests;
                    public long onGetSize(){return length+prefix.length;}
                    public int onRead(long pos,int size,byte[] data)throws ErrnoException{
                        try{
                            int n=FlatIndex.mappedRead(prefix,length,Reader.this::readAt,pos,data,size);
                            if(mp4&&blocks.metadata==null&&++requests<=64&&(requests&(requests-1))==0)
                                blocks.metadata=Mp4.prepare(dir,key,blocks::cached,length);
                            return n;
                        }
                        catch(IOException e){throw new ErrnoException("SMB",OsConstants.EIO,e);}
                    }
                    public void onRelease(){
                        try{close();}catch(IOException ignored){}
                        io.quitSafely();
                    }
                },new android.os.Handler(io.getLooper()));
            }catch(IOException|RuntimeException e){io.quitSafely();close();throw e;}
        }
    }
}
