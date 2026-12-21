package cn.liuying.player;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import java.util.*;
import jcifs.CIFSContext;
import cn.liuying.player.Library.Item;

/** Open a separate positional stream only when the user asks for details. */
final class VideoInfo {
    long duration;
    int width,height;
    String codec="",audio="";
    static String format(String mime){
        if(mime==null)return "";
        switch(mime){
            case "video/avc":return "H.264 / AVC";
            case "video/hevc":return "H.265 / HEVC";
            case "video/mp4v-es":return "MPEG-4 Visual";
            case "video/av01":return "AV1";
            case "video/x-vnd.on2.vp9":return "VP9";
            case "video/x-vnd.on2.vp8":return "VP8";
            case "audio/mp4a-latm":return "AAC";
            case "audio/mpeg":return "MP3";
            default:return mime.substring(mime.indexOf('/')+1).toUpperCase(Locale.ROOT);
        }
    }
    static VideoInfo read(Context ctx,Item item,CIFSContext auth)throws Exception{
        VideoInfo info=new VideoInfo();
        boolean smb=item.path.startsWith("smb:");
        try(Source.Reader r=smb?new Source.Reader(item.path,auth):null){
            MediaExtractor extractor=new MediaExtractor();
            try{
                if(smb)extractor.setDataSource(r);
                else extractor.setDataSource(ctx,Uri.parse(item.path),null);
                for(int i=0;i<extractor.getTrackCount();i++){
                    MediaFormat f=extractor.getTrackFormat(i);
                    String mime=f.getString(MediaFormat.KEY_MIME);
                    if(mime==null)continue;
                    if(f.containsKey(MediaFormat.KEY_DURATION))info.duration=Math.max(info.duration,f.getLong(MediaFormat.KEY_DURATION)/1000);
                    if(mime.startsWith("video/")&&info.codec.isEmpty()){
                        info.codec=format(mime);
                        info.width=f.getInteger(MediaFormat.KEY_WIDTH,0);
                        info.height=f.getInteger(MediaFormat.KEY_HEIGHT,0);
                        if(f.getInteger(MediaFormat.KEY_ROTATION,0)%180!=0){
                            int w=info.width;info.width=info.height;info.height=w;
                        }
                    }else if(mime.startsWith("audio/")&&info.audio.isEmpty())info.audio=format(mime);
                }
            }finally{extractor.release();}
        }
        return info;
    }
    String describe(long fallback){
        long ms=duration>0?duration:fallback;
        return "时长    "+(ms>0?Playback.stamp(ms):"未知")+
            "\n分辨率    "+(width>0&&height>0?width+" × "+height:"未知")+
            "\n视频编码    "+(codec.isEmpty()?"未知":codec)+(audio.isEmpty()?"":"\n音频编码    "+audio);
    }
}
