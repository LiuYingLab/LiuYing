package cn.liuying.player;

import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

final class Mp4 {
    interface Read {
        int read(long position,byte[] data,int offset,int length)throws IOException;
    }
    final long start;
    final byte[] bytes;
    final boolean tail;
    private Mp4(long pos,byte[] data,boolean after){start=pos;bytes=data;tail=after;}
    static final int MAX=8*1024*1024;
    static boolean fill(Read reader,long pos,byte[] data,int offset,int length)throws IOException{
        while(length>0){
            int n=reader.read(pos,data,offset,length);
            if(n<=0)return false;
            pos+=n;offset+=n;length-=n;
        }
        return true;
    }
    // Only walk top-level boxes. Never guess a start address inside compressed media.
    static Mp4 locate(Read reader,long length)throws IOException{
        long pos=0;
        boolean after=false;
        ByteBuffer header=ByteBuffer.allocate(16);
        for(int i=0;i<64&&length-pos>=8;i++){
            if(!fill(reader,pos,header.array(),0,8))return null;
            long size=Integer.toUnsignedLong(header.getInt(0));
            int type=header.getInt(4),minimum=8;
            if(size==1){
                if(length-pos<16||!fill(reader,pos+8,header.array(),8,8))return null;
                size=header.getLong(8);minimum=16;
            }else if(size==0)size=length-pos;
            if(size<minimum||size>length-pos)return null;
            if(type==0x6d6f6f76){ // moov
                if(size>MAX)return null;
                byte[] data=new byte[(int)size];
                return fill(reader,pos,data,0,data.length)?new Mp4(pos,data,after):null;
            }
            if(type==0x6d646174)after=true;
            pos+=size;
        }
        return null;
    }
    static Mp4 prepare(File dir,String key,Read reader,long length)throws IOException{
        File file=new File(dir,key+".moov");
        if(file.isFile()){
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
                long pos=in.readLong();
                boolean after=in.readBoolean();
                int n=in.readInt();
                if(pos>=0&&n>=8&&n<=MAX&&pos<=length-n){
                    byte[] data=new byte[n];in.readFully(data);
                    file.setLastModified(System.currentTimeMillis());
                    return new Mp4(pos,data,after);
                }
            }catch(IOException ignored){}
        }
        Mp4 info=locate(reader,length);
        if(info==null)return null;
        if(dir.mkdirs()||dir.isDirectory()){
            try{
                File temp=File.createTempFile("mp4",".tmp",dir);
                try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(temp)))){
                    out.writeLong(info.start);out.writeBoolean(info.tail);
                    out.writeInt(info.bytes.length);out.write(info.bytes);
                }
                if(!temp.renameTo(file))temp.delete();
                File[] files=dir.listFiles();
                if(files!=null){
                    Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());
                    long used=0;
                    for(File entry:files)if(entry.getName().endsWith(".moov")&&(used+=entry.length())>64L*1024*1024)entry.delete();
                }
            }catch(IOException ignored){}
        }
        return info;
    }
}
