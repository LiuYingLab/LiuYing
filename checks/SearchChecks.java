package cn.liuying.player;

import java.io.IOException;
import java.util.*;
import cn.liuying.player.Library.Item;

/** Local fixtures only. No network connection or Android storage is required. */
public class SearchChecks {
    static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
    static final Map<String,String> han=Map.of("流","liu","影","ying","电","dian","视","shi","剧","ju","集","ji");
    static Search.Text text(String s){
        return new Search.Text(s,k->han.getOrDefault(k,k),null,null);
    }
    static Item entry(String dir,String name,boolean folder){
        return entry(dir,name,folder,0);
    }
    static Item entry(String dir,String name,boolean folder,long time){
        return new Item("smb://unit/USB/"+dir+name+(folder?"/":""),dir,name,0,time,
            new Search.Text(name,k->han.getOrDefault(k,k),null,null,!folder),text(dir),folder);
    }
    static void checkFolderOrder(){
        Item a=entry("","旅行",true),b=entry("","旅行2",true,99000),c=entry("","旅行10",true);
        Item empty=entry("","空",true,99000),unknown=entry("","其他",true);
        Item low=entry("","a.mp4",false,40),high=entry("","b.mp4",false,9000);
        Item mid=entry("旅行/","相册",true),sub=entry("旅行/相册/","深处",true);
        Item nested=entry("旅行/相册/深处/","夜景.mp4",false,500);
        String key=nested.key();
        List<Item> level=new ArrayList<>(List.of(low,c,b,empty,high,unknown,a));
        List<Item> tree=new ArrayList<>(level);
        Collections.addAll(tree,sub,nested,mid,entry("旅行/","早晨.mp4",false,50),
            entry("旅行2/","相册",true),entry("旅行2/相册/","夜景.mp4",false,300),
            entry("旅行10/","视频.mp4",false,300),entry("其他/","无时间.mp4",false));
        Collections.shuffle(tree,new Random(14));
        Map<String,Long> dates=Library.latestVideos(tree);
        check(dates.get(a.path)==500&&dates.get(mid.path)==500&&dates.get(sub.path)==500,"deep maximum");
        check(dates.get(b.path)==300&&dates.get(empty.path)==Library.NO_VIDEO&&dates.get(unknown.path)==0,
            "isolate prefix and same-named branches, distinguish unknown and empty");
        check(key.equals(nested.key())&&b.time==99000,"immutable playback key and folder metadata");
        level.sort(Library.order(Library.MODIFIED,dates));
        check(level.equals(List.of(a,b,c,unknown,empty,high,low)),"newest video wins, numeric tie and files");
        tree.remove(nested);
        level.sort(Library.order(Library.MODIFIED,Library.latestVideos(tree)));
        check(level.equals(List.of(b,c,a,unknown,empty,high,low)),"deleting newest falls back to direct video");
        System.out.println("Folder dates passed: descendants, ties, unknown, empty, removal and file order");
    }
    static int matches(List<Item> files,String value){
        Search query=new Search(value);
        int count=0;
        for(Item a:files)if(query.matches(a.title,a.location))count++;
        return count;
    }
    public static void main(String[] args)throws Exception{
        checkFolderOrder();
        Search.Text place=new Search.Text("重庆音乐.mp4",k->k,"old","old",true);
        check(new Search("cqyy").matches(place,text(""))&&new Search("chongqingyinyue").matches(place,text("")),"phrase search");
        Item aShort=entry("","短.mp4",false),aLong=entry("","长.mp4",false),aUnknown=entry("","未知.mp4",false);
        aShort.duration=45000;
        List<Item> byTime=new ArrayList<>(List.of(aUnknown,aShort,aLong));
        Map<String,Long> durations=Map.of("length:"+aLong.id,94000L,"recent:"+aShort.id,200L);
        Library.sortProgress(byTime,Library.LONGEST,durations);
        check(byTime.equals(List.of(aLong,aShort,aUnknown)),"longest first");
        Library.sortProgress(byTime,Library.SHORTEST,durations);
        check(byTime.equals(List.of(aShort,aLong,aUnknown)),"shortest first");
        Library.sortProgress(byTime,Library.FRESH,durations);
        check(byTime.get(2)==aShort,"unplayed first");
        check(SmbAccess.shareName("C$/")==null&&SmbAccess.shareName("ADMIN$")==null&&
            SmbAccess.shareName("IPC$")==null&&SmbAccess.shareName("../")==null&&
            "家庭视频".equals(SmbAccess.shareName("家庭视频/")),"share list: normal names only");
        Item example=entry("电影/剧集/","【流_影】－Ｓ０２.E07.mp4",false);
        for(String q:new String[]{"流影","流 影","  LIUying  ","ly","Ｓ０２ e07","ｌｙＳ０２","ly-s02","电影 ly","dianying liuying","DY JJ e07","流_影","s02e07","【",""}){
            check(matches(List.of(example),q)==1,q);
        }
        for(String q:new String[]{"ly e08","!","不存在","ly 电视剧","流影 2025"})check(matches(List.of(example),q)==0,q);
        check(new Search("　 ").empty(),"blank query");
        check(new Search("ly").matches(new Search.Text("流影",null,"liuying","ly"),text("")),"saved pinyin");
        check(Library.video("01.MP4")&&!Library.video("01.mp4.tmp"),"file types");
        check(matches(List.of(example),"4")==0&&matches(List.of(example),"mp4")==1,"ignore partial extension");
        check(matches(List.of(entry("","04.mp4",false)),"4")==1,"episode number");
        Item a=entry("","电影",true),b=entry("","电视剧",true),bad=entry("","locked",true);
        List<Item> files=new ArrayList<>();
        Set<String> visited=new HashSet<>();
        int[] batches={0};
        int errors=Library.searchBelow(List.of(a,b,a,bad,example),(dir,emit)->{
            check(visited.add(dir.path),"duplicate directory");
            if(dir==bad)throw new IOException("inaccessible");
            String folder=dir.folder+dir.name+"/";
            if(dir==a||dir==b){
                for(int i=0;i<48;i++)emit.accept(entry(folder,"集"+i,true));
            }else{
                for(int i=0;i<100;i++)emit.accept(entry(folder,"流-影_"+i+".mp4",false));
            }
        },batch->{batches[0]++;files.addAll(batch);});
        check(errors==1&&visited.size()==99,"one unreadable folder");
        check(batches[0]>1&&files.size()==9696,"incremental results");
        List<Item> catalog=new ArrayList<>(files);
        Collections.addAll(catalog,a,b,bad,entry("电视剧/集47/","最新.mp4",false,1234));
        Map<String,Long> dates=Library.latestVideos(catalog);
        check(dates.get(b.path)==1234&&dates.get(a.path)==0&&dates.size()==99,"large tree rollup");
        files.sort(Library.order(0));
        check(files.get(0).directory()&&files.get(96).name.equals("流-影_0.mp4"),"folders first");
        check(matches(files,"ly")==9600&&matches(files,"电影 ly")==4800,"initials + folder");
        check(matches(files,"dianshiju liuying99")==48,"relative path");
        check(matches(files,"电视剧 集47 流影99")==1,"unique match");
        check(matches(files,"电影 电视剧")==0,"no match");
        try{
            Library.searchBelow(List.of(a,b),(dir,emit)->Thread.currentThread().interrupt(),batch->{});
            throw new AssertionError("cancellation");
        }catch(InterruptedException expected){Thread.interrupted();}
        System.out.println("Search passed: 9600 synthetic files, 99 directories, partial results, cancellation, names, pinyin, initials and relative paths");
    }
}
