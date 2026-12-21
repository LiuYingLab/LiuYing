package cn.liuying.player;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

// Only walks headers and sample tables. No source media is copied or decoded.
public final class FragmentChecks {
    static int word(byte[] data,int at){return ByteBuffer.wrap(data).getInt(at);}
    static long wide(byte[] data,int at){return ByteBuffer.wrap(data).getLong(at);}
    static void check(boolean condition){if(!condition)throw new AssertionError();}
    static List<Integer> boxes(byte[] bytes,int parent,String kind){
        List<Integer> offsets=new ArrayList<>();
        int end=parent+word(bytes,parent);
        for(int at=parent+8;at<end;at+=word(bytes,at)){
            check(word(bytes,at)>=8&&at+word(bytes,at)<=end);
            if(kind.equals(new String(bytes,at+4,4,StandardCharsets.US_ASCII)))offsets.add(at);
        }
        return offsets;
    }
    static int one(byte[] bytes,int parent,String kind){return boxes(bytes,parent,kind).get(0);}
    static int[] expand(byte[] h,int table,int count){
        int[] result=new int[count];
        int out=0;
        for(int i=0;i<word(h,table+12);i++){
            int end=out+word(h,table+16+8*i);
            Arrays.fill(result,out,end,word(h,table+20+8*i));
            out=end;
        }
        check(out==count);
        return result;
    }
    static Map<Long,Long> headers(RandomAccessFile file)throws IOException{
        Map<Long,Long> pointers=new HashMap<>();
        for(long pos=0;pos<file.length();){
            file.seek(pos);
            int n=file.readInt(),kind=file.readInt();
            check(n>=8);
            if(kind==0x6d6f6f66){
                byte[] bytes=new byte[n];file.seek(pos);file.readFully(bytes);
                int traf=one(bytes,0,"traf"),dt=one(bytes,traf,"tfdt"),run=one(bytes,traf,"trun");
                check(dt+20==run);
                pointers.put(pos+n+8,pos+dt);
            }
            pos+=n;
        }
        return pointers;
    }
    static void verify(RandomAccessFile input,byte[] h,int track,Map<Long,Long> pointers)throws IOException{
        int media=one(h,track,"mdia"),scale=word(h,one(h,media,"mdhd")+20);
        int stbl=one(h,one(h,media,"minf"),"stbl");
        int offsets=one(h,stbl,"co64"),sizes=one(h,stbl,"stsz"),chunks=one(h,stbl,"stsc");
        int samples=word(h,sizes+16),count=word(h,offsets+12);
        int[] durations=expand(h,one(h,stbl,"stts"),samples);
        boolean video=!boxes(h,stbl,"stss").isEmpty();
        int[] composition=video?expand(h,one(h,stbl,"ctts"),samples):null;
        int stss=video?one(h,stbl,"stss"):0;
        long origin=-1,time=0;
        int sample=0,keys=0;
        for(int i=0;i<count;i++){
            int len=word(h,chunks+20+12*i);
            long start=wide(h,offsets+16+8*i)-h.length;
            int stride=video?16:8;
            input.seek(pointers.get(start));
            byte[] data=new byte[20+20+stride*len];
            input.readFully(data);
            check(word(data,4)==0x74666474&&word(data,24)==0x7472756e);
            long tfdt=wide(data,12);
            if(i==0)origin=tfdt;
            check(time==tfdt-origin);
            int bytes=0;
            for(int j=0;j<len;j++,sample++){
                int at=40+j*stride;
                int size=word(data,at+4);
                check(size==word(h,sizes+20+4*sample));
                bytes+=size;
                int diff=durations[sample]-word(data,at);
                check(Math.abs(diff)<=(j==len-1?2:0));
                time+=durations[sample];
                if(video){
                    if((word(data,at+8)&65536)==0)check(word(h,stss+16+4*keys++)==sample+1);
                    check(word(data,at+12)==composition[sample]);
                }
            }
            input.seek(start-8);
            check(bytes+8==input.readInt()&&input.readInt()==0x6d646174);
        }
        check(sample==samples&&time==Integer.toUnsignedLong(word(h,one(h,media,"mdhd")+24)));
        if(video)check(keys==word(h,stss+12));
        System.out.println((video?"video":"audio")+" chunks="+count+" samples="+sample+" keys="+keys+" duration="+(time/(double)scale));
    }
    public static void main(String[] args)throws Exception{
        boolean fixture=args.length==0;
        File path=new File(fixture?"build/checks/drift19.mp4":args[0]);
        try(RandomAccessFile file=new RandomAccessFile(path,"r")){
            byte[] head=new byte[8192];file.readFully(head);
            Mp4.Read input=(p,b,o,n)->{file.seek(p);return file.read(b,o,n);};
            byte[] h=new FlatIndex().build(input,file.length(),head);
            if(fixture){
                final byte[][] early={null};
                byte[] completed=new FlatIndex().build(input,file.length(),head,new FlatIndex.Early(){
                    public boolean ready(long ms){return ms>=15000;}
                    public void open(byte[] partial){check(early[0]==null);early[0]=partial;}
                });
                check(early[0]!=null&&early[0].length<h.length&&Arrays.equals(completed,h));
                try(OutputStream out=new FileOutputStream("build/checks/partial20.mp4")){
                    out.write(early[0]);java.nio.file.Files.copy(path.toPath(),out);
                }
                System.out.println("early index and final index verified");
                try(OutputStream out=new FileOutputStream("build/checks/flat19.mp4")){
                    byte[] block=new byte[16384];
                    for(long p=0;p<h.length+file.length();){
                        int got=FlatIndex.mappedRead(h,file.length(),input,p,block,block.length);
                        check(got>0);out.write(block,0,got);p+=got;
                    }
                }
            }
            int moov=word(h,0);
            Map<Long,Long> pointers=headers(file);
            for(int track:boxes(h,moov,"trak"))verify(file,h,track,pointers);
            // Simulate a real discontinuity at the second tfdt. Reject it instead of stretching a frame.
            int track=boxes(h,moov,"trak").get(0);
            int stbl=one(h,one(h,one(h,track,"mdia"),"minf"),"stbl");
            long target=pointers.get(wide(h,one(h,stbl,"co64")+24)-h.length)+18;
            try{
                new FlatIndex().build((p,b,o,n)->{
                    int got=input.read(p,b,o,n);
                    if(p<=target&&target<p+got)b[o+(int)(target-p)]^=4;
                    return got;
                },file.length(),head);
                throw new AssertionError("accepted discontinuity");
            }catch(IOException expected){System.out.println("discontinuity rejected");}
        }
    }
}
