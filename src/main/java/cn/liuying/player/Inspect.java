package cn.liuying.player;

import java.io.*;
import java.util.*;

final class Inspect {
    final List<Long> starts=new ArrayList<>();
    long payload;
    Transport timeline;
    boolean fragmented,transport,complete;
    String summary(){
        if(transport)return "MPEG-TS · 检测到 "+timeline.resets+" 次时间跳变，估计 "+timeline.millis()/1000+" 秒";
        if(!complete)return "未能完整识别 MP4 结构";
        return (fragmented?"分片 MP4":"MP4")+" · "+starts.size()+" 段";
    }
    static Inspect read(File f)throws IOException{
        Inspect r=new Inspect();
        try(RandomAccessFile in=new RandomAccessFile(f,"r")){
            long end=in.length(),p=0;
            byte[] head=new byte[(int)Math.min(8192,end)];
            in.readFully(head);
            r.timeline=Transport.detect(head,head.length);
            if(r.timeline!=null){
                r.transport=true;r.timeline.scan(f);r.payload=r.timeline.payload;return r;
            }
            int movies=0;
            for(int i=0;i<100000&&end-p>=8;i++){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                in.seek(p);
                long size=Integer.toUnsignedLong(in.readInt());
                int type=in.readInt(),header=8;
                if(size==1){if(end-p<16)return r;size=in.readLong();header=16;}
                if(size==0)size=end-p;
                if(size<header||size>end-p)return r;
                if(type==0x66747970)r.starts.add(p);
                if(type==0x6d6f6f76)movies++;
                if(type==0x6d646174)r.payload+=size-header;
                if(type==0x6d6f6f66)r.fragmented=true;
                p+=size;
            }
            r.complete=p==end&&movies==r.starts.size()&&movies>0&&r.starts.get(0)==0&&r.payload>0;
        }
        return r;
    }
    // Each standalone movie in a byte-concatenated file has its own offsets and timestamps.
    static File split(File dir,File source,Inspect report)throws Exception{
        if(report.starts.size()>2048)throw new IOException("独立片段过多");
        File list=new File(dir,"parts.ffconcat");
        try(RandomAccessFile in=new RandomAccessFile(source,"r");PrintWriter writer=new PrintWriter(list,"UTF-8")){
            writer.println("ffconcat version 1.0");
            byte[] buf=new byte[131072];
            for(int i=0;i<report.starts.size();i++){
                long end=i+1<report.starts.size()?report.starts.get(i+1):source.length();
                File part=new File(dir,"clip"+i+".mp4");
                try(FileOutputStream out=new FileOutputStream(part)){
                    while(in.getFilePointer()<end){
                        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        int n=(int)Math.min(buf.length,end-in.getFilePointer());
                        in.readFully(buf,0,n);out.write(buf,0,n);
                    }
                }
                writer.println("file "+part.getName());
            }
            if(writer.checkError())throw new IOException("无法保存片段清单");
        }
        return list;
    }
    static void verify(long sourceBytes,long outputBytes,long expectedMs,long actualMs,int keyframes)throws IOException{
        if(outputBytes<sourceBytes*0.85)throw new IOException("只保留了约 "+(int)(100.0*outputBytes/sourceBytes)+"% 的数据，已拒绝短副本");
        if(actualMs<=0||expectedMs>actualMs+Math.max(1200,expectedMs/25))
            throw new IOException("副本时长不足，未采用（"+actualMs/1000+" 秒）");
        if(keyframes<2)throw new IOException("缺少可用于跳转的关键帧");
    }
}
