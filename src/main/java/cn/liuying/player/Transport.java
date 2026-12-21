package cn.liuying.player;

import java.io.*;

// Estimate a continuous video timeline from PES decoding timestamps.
// Use DTS when available so B-frame presentation order does not inflate the estimate.
final class Transport {
    int stride,offset,resets,pid=-1;
    long ticks,previous=-1,payload;
    static Transport detect(byte[] bytes,int length){
        for(int size:new int[]{188,192,204}){
            for(int i=0;i+5*size<=length;i++){
                int j=0;
                for(;j<5;j++){
                    int at=i+size*j;
                    if(bytes[at]!=0x47||(bytes[at+3]&0x30)==0)break;
                }
                if(j==5){
                    Transport t=new Transport();t.stride=size;t.offset=i;return t;
                }
            }
        }
        return null;
    }
    long millis(){return ticks/90;}
    void scan(File source)throws IOException{
        byte[] packet=new byte[stride];
        try(DataInputStream input=new DataInputStream(new BufferedInputStream(new FileInputStream(source),262144))){
            input.skipBytes(offset);long length=source.length();
            for(long p=offset;p+188<=length;p+=stride){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                input.readFully(packet,0,(int)Math.min(stride,length-p));
                parse(packet);
            }
        }
    }
    void parse(byte[] b){
        if(b[0]!=0x47||(b[3]&16)==0||(b[1]&128)!=0)return;
        int id=(b[1]&31)*256+(b[2]&255);
        int a=(b[3]&32)!=0?5+(b[4]&255):4;
        if(a>=188||id==8191||id==0)return;
        if(id==pid)payload+=188-a;
        if((b[1]&64)==0||a+19>188||b[a]!=0||b[a+1]!=0||b[a+2]!=1||(b[a+3]&240)!=224)return;
        if((b[a+7]&128)==0)return;
        if(pid<0)pid=id;
        if(id!=pid)return;
        int k=a+((b[a+7]&64)!=0?14:9);
        long stamp=((long)(b[k]&14)<<29)|((long)(b[k+1]&255)<<22)|((b[k+2]&254)<<14)|((b[k+3]&255)<<7)|((b[k+4]&254)>>1);
        if(previous>=0){
            long delta=stamp-previous;
            if(delta<-(1L<<32))delta+=1L<<33;
            if(delta < -45000||delta>90000)resets++;
            else ticks+=delta;
        }
        previous=stamp;
    }
}

