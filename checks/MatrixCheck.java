package cn.liuying.player;

import java.io.*;
import java.nio.file.Files;

public final class MatrixCheck {
    public static void main(String[] args)throws Exception{
        File dir=new File("build/checks");
        for(String name:new String[]{"combined","split","signed","dash","single","interleaved"}){
            File source=new File(dir,name+".mp4");
            try(RandomAccessFile file=new RandomAccessFile(source,"r")){
                byte[] head=new byte[8192];file.readFully(head);
                byte[] prefix=new FlatIndex().build((pos,b,o,n)->{
                    file.seek(pos);
                    return file.read(b,o,Math.min(n,103));
                },file.length(),head);
                try(OutputStream mapped=new FileOutputStream(new File(dir,name+"-mapped.mp4"))){
                    mapped.write(prefix);Files.copy(source.toPath(),mapped);
                }
                System.out.println(name+"  "+prefix.length+" bytes");
            }
        }
    }
}
