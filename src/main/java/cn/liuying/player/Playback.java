package cn.liuying.player;

import java.util.Locale;
import java.util.UUID;
import java.util.List;
import java.util.ArrayList;
import java.util.function.Predicate;
import java.nio.charset.StandardCharsets;

final class Playback {
    static String key(String identity){
        return UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString();
    }
    static String stamp(long ms){
        long seconds=Math.max(0,ms/1000);
        return String.format(Locale.ROOT,"%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60);
    }
    static long skip(long now,long actual,long pending,long until,int direction,long duration){
        long from=pending>=0&&now<until?pending:actual;
        return Math.max(0,Math.min(duration-1,from+direction*10000L));
    }
    static long slide(long from,float portion,long duration){
        long delta=Math.round((double)portion*Math.min(120000L,duration));
        return Math.max(0,Math.min(duration-1,from+delta));
    }
    static float clamp(float value,float min,float max){
        return Math.min(max,Math.max(min,value));
    }
    static float level(float start,float distance,float min){
        return clamp(start+distance/0.8f,min,1f);
    }
    static float zoom(float scale){
        return Math.abs(1f-scale)<0.035f?1f:clamp(scale,0.5f,3f);
    }
    // Freeze list order while the search worker may still be publishing new hits.
    static final class Queue<T> {
        private final List<T> items=new ArrayList<>();
        private int current=-1;
        Queue(List<T> visible,T selected,Predicate<T> playable){
            for(T item:visible){
                if(!playable.test(item))continue;
                if(item==selected)current=items.size();
                items.add(item);
            }
            if(current<0){items.clear();items.add(selected);current=0;}
        }
        int index(){return current;}
        int size(){return items.size();}
        T at(int delta){
            int i=current+delta;
            return i<0||i>=size()?null:items.get(i);
        }
        boolean advance(int delta){
            if((delta!=1&&delta!=-1)||at(delta)==null)return false;
            current+=delta;
            return true;
        }
    }
}
