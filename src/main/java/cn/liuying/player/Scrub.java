package cn.liuying.player;

// Only the latest finger position is kept. Settle on the exact frame even before release.
final class Scrub {
    static final long INTERVAL=90,SETTLE=340;
    long target=-1,lastSent=-1,changedAt,nextAt;
    boolean precise;
    void begin(){
        target=lastSent=-1;nextAt=0;precise=false;
    }
    void move(long time,long now){
        if(time!=target){target=time;changedAt=now;precise=false;}
    }
    long delay(long now){
        if(target<0||precise)return -1;
        long due=target==lastSent?changedAt+SETTLE:Math.min(nextAt,changedAt+SETTLE);
        return Math.max(0,due-now);
    }
    boolean send(long now){
        precise=now-changedAt>=SETTLE;
        lastSent=target;
        nextAt=now+INTERVAL;
        return !precise;
    }
}
