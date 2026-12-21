package cn.liuying.player;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

// A virtual fast-start MP4: ftyp + rewritten moov + mdat header + the unmodified source.
// Chunk offsets point into the original mdat payloads. No decoded video is stored here.
final class FlatIndex {
    static final class Unsupported extends IOException {
        Unsupported(String reason){super(reason);}
    }
    private static void require(boolean ok)throws IOException{
        if(!ok)throw new Unsupported("分片布局不支持快速索引");
    }
    private static int n(byte[] b,int p){return ByteBuffer.wrap(b).getInt(p);}
    private static byte[] ints(int... values){
        ByteBuffer b=ByteBuffer.allocate(4*values.length);
        for(int v:values)b.putInt(v);
        return b.array();
    }
    private static byte[] box(String type,byte[]... parts)throws IOException{
        ByteArrayOutputStream s=new ByteArrayOutputStream();
        int len=8;
        for(byte[] p:parts)len+=p.length;
        s.write(ints(len));s.write(type.getBytes(StandardCharsets.US_ASCII));
        for(byte[] p:parts)s.write(p);
        return s.toByteArray();
    }
    private static byte[] child(byte[] b,String type)throws IOException{
        for(int p=8;p<=b.length-8;){
            int len=n(b,p);require(len>=8&&len<=b.length-p);
            if(type.equals(new String(b,p+4,4,StandardCharsets.US_ASCII)))return Arrays.copyOfRange(b,p,p+len);
            p+=len;
        }
        throw new Unsupported("缺少 "+type);
    }
    private static List<byte[]> children(byte[] parent,String kind)throws IOException{
        List<byte[]> found=new ArrayList<>();
        for(int p=8;p<parent.length;){
            require(parent.length-p>=8);
            int len=n(parent,p);require(len>=8&&len<=parent.length-p);
            if(kind.equals(new String(parent,p+4,4,StandardCharsets.US_ASCII)))found.add(Arrays.copyOfRange(parent,p,p+len));
            p+=len;
        }
        return found;
    }
    static boolean candidate(byte[] h,int len){
        if(len<32||n(h,4)!=0x66747970)return false;
        int p=n(h,0);
        if(p<8||p>len-16||n(h,p+4)!=0x6d6f6f76)return false;
        int m=n(h,p);
        if(m<8||m>len-p-8)return false;
        int kind=n(h,p+m+4);
        if(kind==0x6d6f6f66)return true;
        if(!ancillary(kind))return false;
        // A normal fast-start MP4 can also have a free box after moov.
        for(int i=p+8;i<=p+m-8;){
            int size=n(h,i);
            if(size<8||size>p+m-i)return false;
            if(n(h,i+4)==0x6d766578)return true;
            i+=size;
        }
        return false;
    }
    static boolean ancillary(int kind){
        switch(kind){
            case 0x73696478:case 0x73747970:case 0x66726565:case 0x736b6970:
            case 0x656d7367:case 0x70726674:case 0x6d667261:return true;
            default:return false;
        }
    }
    private static final class Runs {
        final ByteArrayOutputStream data=new ByteArrayOutputStream();
        int count,value;
        void add(int x)throws IOException{
            if(count>0&&value!=x)flush();
            value=x;count++;
        }
        void flush()throws IOException{
            if(count>0)data.write(ints(count,value));
            count=0;
        }
        // The final duration is provisional until the next decode timestamp arrives.
        // Serialize without changing the runs so an early playback snapshot is independent.
        byte[] table(String name,int version,int last)throws IOException{
            byte[] tail=count>0?ints(count,value):new byte[0];
            if(last>0)tail=count>0&&value==last?ints(count+1,value):
                count==0?ints(1,last):ints(count,value,1,last);
            return box(name,ints(version<<24,(data.size()+tail.length)/8),data.toByteArray(),tail);
        }
    }
    private static final class Track {
        boolean video;
        int scale,id,count,shift,lastDuration;
        long duration,origin;
        final Runs times=new Runs(),composition=new Runs();
        final ByteArrayOutputStream sizes=new ByteArrayOutputStream(),sync=new ByteArrayOutputStream();
        final List<Long> offsets=new ArrayList<>();
        final List<Integer> samples=new ArrayList<>();
        int description=1,defaultDuration,defaultSize,defaultFlags,delay;
        boolean signed;
        long append(byte[] traf,long moof,long previous,long low,long high,TreeMap<Long,Long> ranges)throws IOException{
            require(children(traf,"senc").isEmpty()&&children(traf,"saiz").isEmpty());
            ByteBuffer hd=ByteBuffer.wrap(child(traf,"tfhd"));hd.position(8);
            int flags=hd.getInt();
            require((flags&~0x2003b)==0&&hd.getInt()==id);
            long base=(flags&1)!=0?hd.getLong():((flags&0x20000)!=0?moof:previous);
            require(base>=0&&base<=high);
            require(((flags&2)!=0?hd.getInt():description)==1);
            int dur=(flags&8)!=0?hd.getInt():defaultDuration;
            int bytes=(flags&16)!=0?hd.getInt():defaultSize;
            int sf=(flags&32)!=0?hd.getInt():defaultFlags;
            require(!hd.hasRemaining());
            byte[] tfdt=child(traf,"tfdt");
            require(n(tfdt,8)==0||n(tfdt,8)==0x01000000);
            long start=tfdt[8]==1?ByteBuffer.wrap(tfdt).getLong(12):Integer.toUnsignedLong(n(tfdt,12));
            if(count==0)origin=start;
            require(start>=0&&start>=origin);
            long gap=(start-origin)-duration;
            require(Math.abs(gap)<=2);
            if(count>0){
                long adjusted=lastDuration+gap;
                require(adjusted>0&&adjusted<=Integer.MAX_VALUE);
                lastDuration=(int)adjusted;duration+=gap;
            }
            List<byte[]> runs=children(traf,"trun");
            require(!runs.isEmpty());
            long cursor=base;
            for(byte[] run:runs){
                ByteBuffer r=ByteBuffer.wrap(run);r.position(8);
                int mask=r.getInt(),num=r.getInt();
                require((mask&~0x01000f05)==0&&num>0&&num<=60000&&num<=600000-count);
                require((mask&0x404)!=0x404);
                if((mask&1)!=0)cursor=base+r.getInt();
                int first=(mask&4)!=0?r.getInt():sf;
                require(r.remaining()==num*4*Integer.bitCount(mask&0xf00));
                require(cursor>=low&&cursor<high);
                long at=cursor;
                samples.add(num);offsets.add(at);
                for(int i=0;i<num;i++){
                    int d=(mask&256)!=0?r.getInt():dur;
                    int size=(mask&512)!=0?r.getInt():bytes;
                    int sampleFlags=(mask&1024)!=0?r.getInt():i==0?first:sf;
                    int ct=(mask&2048)!=0?r.getInt():0;
                    require(d>0&&size>0&&size<=high-cursor&&duration+d<=0xffffffffL);
                    if(count>0)times.add(lastDuration);
                    lastDuration=d;duration+=d;cursor+=size;sizes.write(ints(size));count++;
                    if(video){
                        if(ct<0){require(run[8]==1);signed=true;}
                        if((sampleFlags&0x10000)==0&&((sampleFlags>>>24)&3)!=1)sync.write(ints(count));
                        if(count==1){shift=ct;require(sync.size()==4&&shift>=0);}
                        composition.add(ct);
                    }else require(ct==0);
                }
                Map.Entry<Long,Long> prev=ranges.floorEntry(at),next=ranges.ceilingEntry(at);
                require((prev==null||prev.getValue()<=at)&&(next==null||next.getKey()>=cursor));
                ranges.put(at,cursor);
            }
            return cursor;
        }
        byte[] table(byte[] original,int delta)throws IOException{
            require(count>0&&(!video||sync.size()>=4));
            ByteArrayOutputStream chunks=new ByteArrayOutputStream(),positions=new ByteArrayOutputStream();
            DataOutputStream pos=new DataOutputStream(positions);
            for(int i=0;i<samples.size();i++){
                chunks.write(ints(i+1,samples.get(i),1));pos.writeLong(offsets.get(i)+delta);
            }
            return box("stbl",child(original,"stsd"),times.table("stts",0,lastDuration),
                video?composition.table("ctts",signed?1:0,0):new byte[0],
                video?box("stss",ints(0,sync.size()/4),sync.toByteArray()):new byte[0],
                box("stsc",ints(0,samples.size()),chunks.toByteArray()),
                box("stsz",ints(0,0,count),sizes.toByteArray()),
                box("co64",ints(0,offsets.size()),positions.toByteArray()));
        }
    }
    final Map<Integer,Track> tracks=new LinkedHashMap<>();
    int clock;
    byte[] movie;
    private void init()throws IOException{
        byte[] mvhd=child(movie,"mvhd");clock=n(mvhd,20);
        require(mvhd[8]==0&&clock>0);
        for(int i=8;i<=movie.length-8;){
            int size=n(movie,i);require(size>=8&&size<=movie.length-i);
            if(n(movie,i+4)==0x7472616b){
                byte[] trak=Arrays.copyOfRange(movie,i,i+size),md=child(trak,"mdia");
                byte[] tk=child(trak,"tkhd"),mh=child(md,"mdhd"),st=child(child(md,"minf"),"stbl");
                require(tk[8]==0&&mh[8]==0&&n(child(st,"stsz"),16)==0);
                byte[] description=child(st,"stsd");
                require(n(description,12)==1&&n(description,20)!=0x656e6376&&n(description,20)!=0x656e6361);
                Track t=new Track();
                t.id=n(tk,20);t.scale=n(mh,20);
                int kind=n(child(md,"hdlr"),16);
                t.video=kind==0x76696465;
                require((t.video||kind==0x736f756e)&&t.scale>0&&tracks.put(t.id,t)==null);
            }
            i+=size;
        }
        require(!tracks.isEmpty()&&tracks.size()<=2&&tracks.values().stream().filter(t->t.video).count()==1);
        for(byte[] mvex:children(movie,"mvex"))for(byte[] trex:children(mvex,"trex")){
            Track t=tracks.get(n(trex,12));require(t!=null);
            t.description=n(trex,16);t.defaultDuration=n(trex,20);
            t.defaultSize=n(trex,24);t.defaultFlags=n(trex,28);
        }
    }
    private byte[] rewrite(int delta)throws IOException{
        ByteArrayOutputStream result=new ByteArrayOutputStream();
        long longest=0;
        for(int i=8;i<movie.length;){
            int len=n(movie,i);
            if(n(movie,i+4)==0x7472616b){
                byte[] trak=Arrays.copyOfRange(movie,i,i+len),tk=child(trak,"tkhd"),md=child(trak,"mdia"),
                    mh=child(md,"mdhd"),minf=child(md,"minf");
                Track t=tracks.get(n(tk,20));
                long span=t.duration*clock/t.scale;
                require(t.duration<=0xffffffffL&&span>0&&span<=0xffffffffL);
                require(span+t.delay<=0xffffffffL);
                longest=Math.max(span+t.delay,longest);
                ByteBuffer.wrap(tk).putInt(28,(int)(span+t.delay));ByteBuffer.wrap(mh).putInt(24,(int)t.duration);
                byte[] tables=t.table(child(minf,"stbl"),delta);
                byte[] media=box("minf",child(minf,t.video?"vmhd":"smhd"),child(minf,"dinf"),tables);
                byte[] edit=box("edts",box("elst",ints(0,t.delay>0?2:1),
                    t.delay>0?ints(t.delay,-1,65536):new byte[0],ints((int)span,t.shift,65536)));
                result.write(box("trak",tk,edit,box("mdia",mh,child(md,"hdlr"),media)));
            }
            i+=len;
        }
        byte[] mvhd=child(movie,"mvhd");ByteBuffer.wrap(mvhd).putInt(24,(int)longest);
        return box("moov",mvhd,result.toByteArray());
    }
    static int mappedRead(byte[] prefix,long rawLength,Mp4.Read input,long pos,byte[] out,int requested)throws IOException{
        return mappedRead(prefix,rawLength,input,pos,out,0,requested);
    }
    static int mappedRead(byte[] prefix,long rawLength,Mp4.Read input,long pos,byte[] out,int offset,int requested)throws IOException{
        int size=(int)Math.min(requested,Math.max(0,rawLength+prefix.length-pos));
        int head=(int)Math.min(size,Math.max(0,prefix.length-pos));
        if(head>0)System.arraycopy(prefix,(int)pos,out,offset,head);
        if(size>head&&!Mp4.fill(input,pos+head-prefix.length,out,offset+head,size-head))throw new EOFException();
        return size;
    }
    interface Early {
        boolean ready(long playableMs);
        void open(byte[] prefix)throws IOException;
    }
    byte[] build(Mp4.Read read,long length,byte[] head)throws IOException{
        return build(read,length,head,null);
    }
    byte[] build(Mp4.Read read,long length,byte[] head,Early early)throws IOException{
        require(candidate(head,head.length));
        int f=n(head,0),m=n(head,f);
        movie=Arrays.copyOfRange(head,f,f+m);init();
        long p=f+m;
        int fragments=0;
        byte[] h=new byte[8];
        while(p<length){
            require(++fragments<=32768&&length-p>=8&&Mp4.fill(read,p,h,0,8));
            int size=n(h,0),kind=n(h,4);
            require(size>=8&&size<=length-p);
            if(ancillary(kind)){p+=size;continue;}
            require(kind==0x6d6f6f66&&size>=24&&size<=524288&&size+8<=length-p);
            byte[] data=new byte[size];
            require(Mp4.fill(read,p,data,0,size)&&Mp4.fill(read,p+size,h,0,8));
            long mdat=Integer.toUnsignedLong(n(h,0));
            if(mdat==0)mdat=length-p-size;
            require(n(h,4)==0x6d646174&&mdat>8&&mdat<=length-p-size);
            TreeMap<Long,Long> ranges=new TreeMap<>();
            long cursor=p,low=p+size+8,high=p+size+mdat;
            for(byte[] traf:children(data,"traf")){
                Track t=tracks.get(n(child(traf,"tfhd"),12));require(t!=null);
                cursor=t.append(traf,p,cursor,low,high,ranges);
            }
            for(Map.Entry<Long,Long> range:ranges.entrySet()){
                require(range.getKey()==low);low=range.getValue();
            }
            require(low==high);
            p=high;
            if(early!=null&&p<length/2){
                long min=Long.MAX_VALUE,max=0;
                for(Track t:tracks.values()){
                    long ms=t.duration*1000/t.scale;
                    min=Math.min(ms,min);max=Math.max(ms,max);
                }
                if(min>0&&max-min<500&&early.ready(min)){
                    early.open(snapshot(head,f,length));early=null;
                }
            }
        }
        return snapshot(head,f,length);
    }
    byte[] snapshot(byte[] head,int f,long length)throws IOException{
        long start=Long.MAX_VALUE;
        for(Track t:tracks.values()){
            require(t.count>0&&t.origin<=(Long.MAX_VALUE/1000)-t.shift);
            start=Math.min(start,(t.origin+t.shift)*1000/t.scale);
        }
        for(Track t:tracks.values()){
            long lag=(t.origin+t.shift)*1000/t.scale-start;
            require(lag<=500);
            t.delay=(int)(lag*clock/1000);
        }
        int prefix=f+rewrite(0).length+16;
        ByteArrayOutputStream result=new ByteArrayOutputStream(prefix);
        result.write(head,0,f);result.write(rewrite(prefix));result.write(ints(1,0x6d646174));
        new DataOutputStream(result).writeLong(length+16);
        require(result.size()==prefix);
        return result.toByteArray();
    }
}
