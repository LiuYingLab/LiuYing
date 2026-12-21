package cn.liuying.player;

import android.app.*;
import android.os.*;
import android.media.MediaMetadataRetriever;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import jcifs.CIFSContext;
import cn.liuying.player.Library.Item;

final class LibraryTools {
    final Main a;
    int duration,resolution,size,age,unknown;
    final ExecutorService metadata=Executors.newSingleThreadExecutor();
    LibraryTools(Main app){a=app;}
    void close(){metadata.shutdownNow();}
    boolean active(){return duration+resolution+size+age!=0;}
    void reset(){duration=resolution=size=age=unknown=0;}
    long length(Item item){return item.duration>0?item.duration:Shelf.number(a.marks,"length:"+item.id);}
    void retrieved(Item item,MediaMetadataRetriever r){
        try{
            long ms=Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            int width=Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int height=Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            record(item,ms,width,height);
        }catch(RuntimeException ignored){}
    }
    void record(Item item,long ms,int w,int h){
        try{VideoIndex.get(a).record(item,ms,w,h);}catch(android.database.sqlite.SQLiteException ignored){}
    }
    static final int[] days={0,1,7,30,90,365};
    static int bucket(long value,long lo,long mid,long high){
        return value<lo?1:value<mid?2:value<high?3:4;
    }
    void apply(List<Item> items){
        unknown=0;
        if(!active())return;
        long since=System.currentTimeMillis()-86400000L*days[age];
        items.removeIf(item->{
            if(item.directory()||age>0&&item.added<since)return true;
            if(size>0&&(item.size<=0||size!=bucket(item.size,100000000,500000000,2000000000)))return true;
            long ms=length(item);
            if(duration>0&&ms<=0||resolution>0&&item.pixels<=0){unknown++;return true;}
            return duration>0&&duration!=bucket(ms,300000,1200000,3600000)||
                resolution>0&&resolution!=bucket(item.pixels,720,1080,2160);
        });
    }
    Spinner row(LinearLayout pane,String name,int selected,String... options){
        TextView heading=a.label(name,13,a.mint);heading.setPadding(a.dp(6),a.dp(8),0,0);pane.addView(heading);
        Spinner s=new Spinner(a);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(a,android.R.layout.simple_spinner_item,options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(adapter);s.setSelection(selected);pane.addView(s,-1,a.dp(44));return s;
    }
    void filters(){
        if(!a.groups.ready())return;
        LinearLayout pane=a.box(true);pane.setPadding(a.dp(18),0,a.dp(18),a.dp(8));
        ScrollView scroll=new ScrollView(a);scroll.addView(pane);
        Spinner time=row(pane,"时长",duration,"不限","不足 5 分钟","5 至 20 分钟","20 至 60 分钟","1 小时及以上");
        Spinner pixels=row(pane,"分辨率 · 按短边",resolution,"不限","低于 720p","720 至 1079p","1080 至 2159p","2160p 及以上");
        Spinner bytes=row(pane,"大小",size,"不限","不足 100 MB","100 至 500 MB","500 MB 至 2 GB","2 GB 及以上");
        Spinner date=row(pane,"添加时间 · 共享文件按首次收录",age,"不限","24 小时内","7 天内","30 天内","90 天内","365 天内");
        TextView note=a.label("缺少时长或分辨率的项目不会匹配对应条件。可在「视频统计」中补全。",13,a.muted);
        note.setPadding(a.dp(6),a.dp(6),a.dp(6),0);pane.addView(note);
        new AlertDialog.Builder(a).setTitle("高级筛选").setView(scroll).setNegativeButton("取消",null)
            .setNeutralButton("重置",(d,i)->{reset();a.paintTabs();a.filter();})
            .setPositiveButton("应用",(d,i)->{
                duration=time.getSelectedItemPosition();resolution=pixels.getSelectedItemPosition();
                size=bytes.getSelectedItemPosition();age=date.getSelectedItemPosition();
                boolean was=a.exploring();
                if(a.shelf==Shelf.BROWSE&&active())a.shelf=Shelf.VIDEOS;
                a.paintTabs();a.applyView(was);if(a.canExpand())a.startSearch();
            }).show();
    }
    void stats(){
        if(a.shelf.cached()){
            long bytes=0,time=0,watched=0;int known=0;
            for(Item item:a.visible){
                bytes+=Math.max(0,item.size);
                if(length(item)>0){time+=length(item);known++;}
                watched+=Shelf.number(a.marks,"watched:"+item.id);
            }
            new AlertDialog.Builder(a).setTitle("当前列表 · "+a.visible.size()+" 个视频")
                .setMessage("容量    "+android.text.format.Formatter.formatFileSize(a,bytes)+"\n已知总时长    "+Playback.stamp(time)+"  ("+known+"/"+a.visible.size()+")\n观看时长    "+Playback.stamp(watched)+"\n\n进入具体目录后可补全视频信息。")
                .setPositiveButton("关闭",null).show();
            return;
        }
        if(!a.groups.ready())return;
        if(a.hasChildren&&(a.catalog==null||a.incremental||a.searchTask!=null&&!a.verifying)){
            if(a.shelf==Shelf.BROWSE)a.chooseShelf(Shelf.VIDEOS);
            if(a.failedDirs!=0){a.toast("目录未读取完整，请先重试");return;}
            if(a.canExpand())a.startSearch();
            if(a.searchTask!=null){
                int token=a.version;
                AlertDialog wait=new AlertDialog.Builder(a).setMessage("正在整理目录信息…").setNegativeButton("关闭",null).show();
                a.list.post(new Runnable(){public void run(){
                    if(a.isDestroyed()||!wait.isShowing())return;
                    if(a.version!=token){wait.dismiss();return;}
                    if(a.searchTask!=null){a.list.postDelayed(this,200);return;}
                    wait.dismiss();if(a.catalog!=null)stats();
                }});return;
            }
        }
        List<Item> source=a.catalog==null?a.all:a.catalog;
        List<Item> missing=new ArrayList<>();
        long total=0,time=0,watched=0;int count=0,known=0,done=0;
        for(Item item:source)if(!item.directory()){
            count++;total+=Math.max(0,item.size);
            long ms=length(item);
            if(ms>0){known++;time+=ms;}
            if(ms<=0||item.pixels<=0)missing.add(item);
            if(Shelf.done(a.marks,item.id))done++;
            watched+=Shelf.number(a.marks,"watched:"+item.id);
        }
        String body="当前目录和子目录"+(a.failedDirs!=0?"（部分未读取）":"")+"\n\n视频    "+count+" 个    ·    已看完 "+done+" 个\n容量    "+
            android.text.format.Formatter.formatFileSize(a,total)+"\n已知总时长    "+Playback.stamp(time)+"  ("+known+"/"+count+")"+
            "\n实际观看    "+Playback.stamp(watched)+"  (自 0.18 起)\n\n"+
            (missing.isEmpty()?"时长与分辨率信息已齐全":"还有 "+missing.size()+" 个视频缺少时长或分辨率。补全会逐个读取视频信息，可能耗时较长，可随时停止，下次跳过已完成项。");
        AlertDialog.Builder d=new AlertDialog.Builder(a).setTitle("视频统计").setMessage(body).setNegativeButton("关闭",null);
        if(!missing.isEmpty())d.setPositiveButton("补全信息",(dialog,i)->fill(missing));
        d.show();
    }
    void fill(List<Item> items){
        int token=a.version;
        CIFSContext auth=Source.session;
        AlertDialog d=new AlertDialog.Builder(a).setTitle("补全视频信息").setMessage("准备中…").setNegativeButton("停止",null).show();
        final Future<?> task=metadata.submit(()->{
            int n=0;
            for(Item item:items){
                synchronized(a.foreground){
                    try{while(!a.browsing&&a.version==token)a.foreground.wait();}
                    catch(InterruptedException e){return;}
                }
                if(Thread.currentThread().isInterrupted()||a.version!=token)break;
                try{
                    VideoInfo info=VideoInfo.read(a,item,auth);
                    record(item,info.duration,info.width,info.height);
                }catch(Exception ignored){}
                int current=++n;
                if(current%10==0||current<=10)a.runOnUiThread(()->{
                    if(d.isShowing())d.setMessage("已检查 "+current+" / "+items.size()+"\n"+item.name);
                });
            }
            a.runOnUiThread(()->{
                if(a.isDestroyed()||!d.isShowing())return;
                d.dismiss();if(token==a.version)stats();
            });
        });
        d.setOnDismissListener(x->{task.cancel(true);if(!a.isDestroyed()&&token==a.version)a.refilterHere();});
    }
}
