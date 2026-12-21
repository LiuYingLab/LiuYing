package cn.liuying.player;

import java.util.*;
import cn.liuying.player.Library.Item;

// ResumeShelf supplies the authorized cross-directory timeline. Other tabs use the active folder.
enum Shelf {
    BROWSE("浏览","此目录没有可显示的内容"),
    CONTINUE("继续看","还没有未看完的视频"),
    FAVORITES("收藏","点视频右侧的星标，即可加入收藏"),
    RECENT("最近","播放过的视频会出现在这里"),
    ADDED("新增","这里还没有收录视频"),
    VIDEOS("全部视频","这里没有视频"),
    UNPLAYED("未观看","这里没有未观看的视频"),
    FINISHED("已看完","这里没有已看完的视频"),
    INDEX("索引","还没有已收录的视频，请先连接来源并打开视频库"),
    GROUP("片单","此目录中没有片单里的视频，可回到视频库根目录查看");

    final String title,empty;
    Shelf(String title,String empty){this.title=title;this.empty=empty;}
    boolean cached(){return this==CONTINUE||this==INDEX;}
    boolean byTime(){return this==RECENT||this==CONTINUE;}
    boolean fixedOrder(){return byTime()||this==ADDED||this==GROUP;}
    static long number(Map<String,?> marks,String key){
        Object value=marks.get(key);
        return value instanceof Long?(long)value:0;
    }
    static boolean done(Map<String,?> marks,String id){
        // Earlier versions wrote a zero resume point only at end-of-file.
        if(marks.containsKey("done:"+id))return Boolean.TRUE.equals(marks.get("done:"+id));
        return marks.containsKey(id)&&number(marks,id)==0&&number(marks,"length:"+id)>0;
    }
    static boolean favorite(Map<String,?> marks,String id){
        return Boolean.TRUE.equals(marks.get("star:"+id));
    }
    boolean accepts(Item a,Map<String,?> marks){
        if(this==BROWSE)return true;
        if(a.directory())return false;
        switch(this){
            case FAVORITES:return favorite(marks,a.id);
            case CONTINUE:return number(marks,a.id)>0&&!done(marks,a.id);
            case FINISHED:return done(marks,a.id);
            case RECENT:return number(marks,"recent:"+a.id)>0||marks.containsKey(a.id);
            case UNPLAYED:return !done(marks,a.id)&&number(marks,a.id)<=0&&number(marks,"recent:"+a.id)==0;
            default:return true;
        }
    }
    void select(List<Item> source,Search query,Map<String,?> marks,List<Item> out){
        out.clear();
        for(Item a:source)if(accepts(a,marks)&&query.matches(a.title,a.location))out.add(a);
        if(this==ADDED)out.sort(Comparator.comparingLong((Item a)->a.added).thenComparingLong(a->a.time).reversed());
        if(byTime())out.sort(Comparator.comparingLong((Item a)->number(marks,"recent:"+a.id)).reversed());
    }
}
