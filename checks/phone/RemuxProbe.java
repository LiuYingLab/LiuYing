package cn.liuying.player;

import android.content.Context;
import android.net.Uri;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Verify both FFmpegKit paths with local test assets, never the user's library. */
public class RemuxProbe extends GestureProbe {
    private void repairJoined(String asset,int seconds) throws Exception {
        Context context=getTargetContext();
        File in=new File(context.getCacheDir(),"joined.mp4");
        try {
            try(FileOutputStream stream=new FileOutputStream(in)){
                for(int i=0;i<2;i++){
                    try(InputStream part=context.getAssets().open(asset)){
                        byte[] buffer=new byte[65536];
                        for(int n;(n=part.read(buffer))!=-1;)stream.write(buffer,0,n);
                    }
                }
            }
            Library.Item item=new Library(context,"local","").item(Uri.fromFile(in).toString(),
                    "",in.getName(),in.length(),0,false,null,null);
            File out=Remux.target(context,item);
            try {
                String result=new Remux.Job().generate(context,item,null,false,ignored->{});
                long ms=Remux.duration(out);
                if(Math.abs(ms-2000L*seconds)>1000)throw new IOException(asset+" repaired to "+ms+" ms");
                passed.add(asset+" "+result.replace('\n',' '));
            } finally {
                out.delete();
            }
        } finally {
            in.delete();
        }
    }

    @Override void runSuite() throws Exception {
        File dir=getTargetContext().getCacheDir();
        File in=new File(dir,"probe-in.mp4"), out=new File(dir,"probe-out.mp4");
        try {
            try(InputStream src=getTargetContext().getAssets().open("tail.mp4")){
                Files.copy(src,in.toPath(),StandardCopyOption.REPLACE_EXISTING);
            }
            String probe=Remux.probe(in);
            if(!probe.contains("codec_name=h264"))throw new IOException(probe);
            passed.add("FFprobe H.264");
            for(boolean encode:new boolean[]{false,true}){
                new Remux.Job().execute(in,out,false,false,encode,ignored->{});
                String verified=Remux.verify(out,42000,in.length(),encode);
                String codec=encode?"mpeg4":"h264";
                if(!Remux.probe(out).contains("codec_name="+codec))throw new IOException("Expected "+codec);
                passed.add(codec+" "+verified);
                Files.delete(out.toPath());
            }
        } finally {
            in.delete();
            out.delete();
        }
        repairJoined("piece.ts",12);
        repairJoined("tail.mp4",42);
    }
}
