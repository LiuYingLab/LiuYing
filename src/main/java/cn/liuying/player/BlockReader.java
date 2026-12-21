package cn.liuying.player;

import java.io.*;
import java.util.*;

final class BlockReader {
    // Small aligned blocks let interleaved audio, video and sample tables share the same cache.
    static final int BLOCK=64*1024;
    final long length;
    final Mp4.Read input;
    final LinkedHashMap<Long,byte[]> cache=new LinkedHashMap<>(64,0.75f,true);
    BlockReader(long length,Mp4.Read input){this.length=length;this.input=input;}
    Mp4 metadata;
    int cached(long pos,byte[] out,int offset,int size){
        long start=pos-pos%BLOCK;
        byte[] bytes=cache.get(start);
        if(bytes==null)return -1;
        int index=(int)(pos-start),n=Math.min(size,bytes.length-index);
        System.arraycopy(bytes,index,out,offset,n);
        return n;
    }
    int read(long pos,byte[] out,int offset,int size)throws IOException{
        if(size==0)return 0;
        if(pos>=length)return -1;
        if(metadata!=null&&pos>=metadata.start&&pos<metadata.start+metadata.bytes.length){
            int i=(int)(pos-metadata.start),n=Math.min(size,metadata.bytes.length-i);
            System.arraycopy(metadata.bytes,i,out,offset,n);return n;
        }
        long start=pos-pos%BLOCK;
        byte[] bytes=cache.get(start);
        if(bytes==null){
            int count=(int)Math.min(length-start,BLOCK);
            if(cache.size()>=48){
                Iterator<byte[]> it=cache.values().iterator();
                bytes=it.next();it.remove();
            }
            if(bytes==null||bytes.length!=count)bytes=new byte[count];
            if(!Mp4.fill(input,start,bytes,0,count))throw new EOFException("SMB 文件提前结束");
            cache.put(start,bytes);
        }
        int index=(int)(pos-start),n=Math.min(size,bytes.length-index);
        System.arraycopy(bytes,index,out,offset,n);
        return n;
    }
}
