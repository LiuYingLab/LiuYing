package cn.liuying.player;
import java.io.*;
import java.nio.file.*;
public class IndexCheck {
    public static void main(String[] args)throws Exception{
        File file=new File(args[0]);long[] bytes={0};
        try(RandomAccessFile in=new RandomAccessFile(file,"r")){
            byte[] h=new byte[8192];in.readFully(h);
            byte[] prefix=new FlatIndex().build((p,b,o,n)->{in.seek(p);bytes[0]+=n;return in.read(b,o,n);},in.length(),h);
            System.out.println("read="+bytes[0]+" header="+prefix.length);
            if(args.length==1)return;
            try(RandomAccessFile virtual=new RandomAccessFile(args[1],"r")){
                if(virtual.length()!=prefix.length+in.length())throw new AssertionError();
                byte[] actual=new byte[131072],reference=new byte[131072];
                Mp4.Read raw=(p,b,o,n)->{in.seek(p);return in.read(b,o,n);};
                long pos=0;
                while(pos<virtual.length()){
                    int n=FlatIndex.mappedRead(prefix,in.length(),raw,pos,actual,actual.length);
                    virtual.readFully(reference,0,n);
                    if(n<=0||!java.util.Arrays.equals(actual,0,n,reference,0,n))throw new AssertionError();
                    pos+=n;
                }
                System.out.println("Mapped stream matches verified reference at all offsets");
            }
        }
    }
}
