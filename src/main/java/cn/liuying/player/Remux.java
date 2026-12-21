package cn.liuying.player;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;
import jcifs.CIFSContext;
import com.arthenica.ffmpegkit.*;

final class Remux {
    static File target(Context c,Library.Item item){
        return new File(c.getCacheDir(),"verified3-"+UUID.nameUUIDFromBytes(item.key().getBytes())+".mp4");
    }
    static File legacy(Context c,Library.Item item){
        return new File(c.getCacheDir(),UUID.nameUUIDFromBytes(item.key().getBytes())+".mp4");
    }
    static void check()throws InterruptedIOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    }
    static void download(Context c,Library.Item item,CIFSContext auth,File file,Consumer<String> status)throws Exception{
        boolean smb=item.path.startsWith("smb:");
        try(Source.Reader src=smb?new Source.Reader(item.path,auth):null;
            InputStream in=smb?null:c.getContentResolver().openInputStream(Uri.parse(item.path));
            FileOutputStream out=new FileOutputStream(file)){
            if(smb&&src.getSize()!=item.size)throw new IOException("文件大小已改变，请刷新目录");
            long pos=0;
            byte[] buffer=new byte[65536];
            int prev=-1;
            while(pos<item.size){
                check();
                int count=(int)Math.min(buffer.length,item.size-pos);
                int n=smb?src.readAt(pos,buffer,0,count):in.read(buffer,0,count);
                if(n<=0)throw new EOFException("读取提前结束");
                out.write(buffer,0,n);pos+=n;
                int percent=(int)(100.0*pos/item.size);
                if(percent!=prev){status.accept("读取原片  "+percent+"%");prev=percent;}
            }
        }
        if(file.length()!=item.size)throw new IOException("原片读取不完整");
    }
    static String probe(File f){
        FFprobeSession probe=FFprobeKit.executeWithArguments(new String[]{
            "-v","error","-protocol_whitelist","file","-format_whitelist","mov,mpegts,matroska,avi,flv,h264,hevc",
            "-select_streams","v:0","-show_entries","format=format_name,duration:stream=codec_name,width,height,duration,nb_frames",
            "-of","default=nw=1",f.getPath()});
        return ReturnCode.isSuccess(probe.getReturnCode())?"FFprobe\n"+probe.getOutput():"FFprobe 无法识别视频轨道";
    }
    static long duration(File f){
        MediaMetadataRetriever r=new MediaMetadataRetriever();
        try{
            r.setDataSource(f.getPath());
            return Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        }catch(Exception e){return 0;}finally{try{r.release();}catch(Exception ignored){}}
    }
    static String verify(File file,long expected,long original,boolean encode)throws Exception{
        check();
        MediaExtractor e=new MediaExtractor();
        try{
            e.setDataSource(file.getPath());
            int track=-1;
            for(int i=0;i<e.getTrackCount();i++){
                if(e.getTrackFormat(i).getString(MediaFormat.KEY_MIME).startsWith("video/")){track=i;break;}
            }
            if(track<0)throw new IOException("没有视频轨道");
            e.selectTrack(track);
            int keys=0;
            long last=0;
            while(e.getSampleTrackIndex()>=0){
                check();
                if((e.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0)keys++;
                last=Math.max(last,e.getSampleTime());
                if(!e.advance())break;
            }
            long ms=duration(file);
            Inspect.verify(encode?0:original,file.length(),expected,ms,keys);
            if(last/1000+1500<ms)throw new IOException("视频比音频提前结束");
            e.seekTo(ms*750,MediaExtractor.SEEK_TO_CLOSEST_SYNC);
            if(e.getSampleTime()<=0||Math.abs(e.getSampleTime()-ms*750)>Math.max(ms*200,5000000L))
                throw new IOException("无法定位到视频后段");
            return "时长 "+ms/1000+" 秒 · "+keys+" 个关键帧";
        }finally{e.release();}
    }
    final static class Job {
        volatile FFmpegSession current;
        void cancel(){FFmpegSession s=current;if(s!=null)s.cancel();}
        void execute(File input,File out,boolean concat,boolean ts,boolean encode,Consumer<String> status)throws Exception{
            List<String> cmd=new ArrayList<>(Arrays.asList("-nostdin","-y","-v","error","-protocol_whitelist","file",
                "-fflags","+genpts","-f",concat?"concat":ts?"mpegts":"mov"));
            if(ts)Collections.addAll(cmd,"-dts_delta_threshold","1");
            if(concat)Collections.addAll(cmd,"-safe","1");
            Collections.addAll(cmd,"-i",input.getPath(),"-map","0:v:0","-map","0:a:0?");
            if(encode)Collections.addAll(cmd,"-vf","scale=trunc(iw/2)*2:trunc(ih/2)*2","-pix_fmt","yuv420p",
                "-c:v","mpeg4","-q:v","4","-g","30","-threads","3","-c:a","aac","-b:a","160k");
            else Collections.addAll(cmd,"-c","copy");
            Collections.addAll(cmd,"-movflags","+faststart","-f","mp4",out.getPath());
            current=FFmpegSession.create(cmd.toArray(new String[0]),null,null,
                stats->status.accept((encode?"重新编码":"整理音视频")+" · 已处理 "+(long)(stats.getTime()/1000)+" 秒"));
            check();
            FFmpegKitConfig.ffmpegExecute(current);
            check();
            if(!ReturnCode.isSuccess(current.getReturnCode()))throw new IOException("FFmpeg 无法处理该文件的轨道或时间戳");
        }
        String generate(Context c,Library.Item item,CIFSContext auth,boolean encode,Consumer<String> status)throws Exception{
            File out=target(c,item);
            if(item.size<=0||c.getCacheDir().getUsableSpace()<item.size*(encode?4:3)+256L*1024*1024)
                throw new IOException("空间不足或大小未知，请先释放手机空间");
            File dir=new File(c.getCacheDir(),"repair-"+UUID.randomUUID());
            if(!dir.mkdir())throw new IOException("无法创建临时目录");
            try{
                File source=new File(dir,"source.mp4"),temp=new File(dir,"result.mp4");
                download(c,item,auth,source,status);
                Inspect info=Inspect.read(source);
                boolean concat=info.complete&&info.starts.size()>1;
                status.accept(info.summary()+"\n正在分析时长…");
                File input=concat?Inspect.split(dir,source,info):source;
                long ms=0;
                if(concat){
                    for(int i=0;i<info.starts.size();i++){
                        check();long part=duration(new File(dir,"clip"+i+".mp4"));
                        if(part<=0)throw new IOException("无法确认第 "+(i+1)+" 段时长");
                        ms+=part;
                    }
                }else if(info.transport){
                    ms=info.timeline.millis();
                    if(ms<=0)ms=duration(source);
                }else ms=duration(source);
                execute(input,temp,concat,info.transport,encode,status);
                status.accept("正在检查时长与跳转…");
                long rendered=duration(temp);
                if(!info.transport&&item.size>32L*1024*1024&&rendered<=12000)
                    throw new IOException("仅生成 "+rendered/1000+" 秒，可能遗漏后续片段。请长按查看文件诊断");
                if(encode&&ms==0&&rendered<=0)throw new IOException("无法核实转码后的时长");
                String result=verify(temp,ms,info.complete||info.transport?info.payload:item.size,encode);
                check();
                if(!temp.renameTo(out))throw new IOException("无法保存新副本");
                return info.summary()+"\n"+result;
            }finally{
                File[] files=dir.listFiles();
                if(files!=null)for(File f:files)f.delete();
                dir.delete();
            }
        }
    }
}
