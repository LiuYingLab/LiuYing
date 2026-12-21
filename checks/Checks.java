package cn.liuying.player;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

public class Checks {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        String host=Folders.parse("192.168.1.1");
        String base=Folders.parse("smb://192.168.1.1/USB/视频/");
        check(host.equals("smb://192.168.1.1/")&&Folders.server(base).equals(host));
        check(Folders.parent(base,base)==null);
        check(Folders.ancestors(base+"电影/动作/",base).equals(Arrays.asList(base,base+"电影/",base+"电影/动作/")));
        check(Playback.stamp(3723000).equals("1:02:03"));
        check(Playback.key(base).equals(UUID.nameUUIDFromBytes(base.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString()));
        check(Playback.skip(100,3000,-1,0,-1,30000)==0);
        check(Playback.skip(100,3000,13000,200,1,30000)==23000);
        check(Playback.skip(201,3000,13000,200,1,30000)==13000);
        check(Playback.skip(100,28000,-1,0,1,30000)==29999);
        System.out.println("Breadcrumbs, progress and repeated skips passed");
        check(Playback.slide(1000,-0.7f,30000)==0);
        check(Playback.slide(20000,0.5f,30000)==29999);
        check(Playback.slide(100000,0.5f,3600000)==160000);
        check(Playback.slide(100000,-0.5f,3600000)==40000);
        check(Playback.level(0.7f,-1f,0.05f)==0.05f);
        check(Playback.level(0.2f,-1f,0)==0);
        check(Playback.level(0.2f,1f,0)==1);
        check(Playback.zoom(0.2f)==0.5f&&Playback.zoom(1.02f)==1&&Playback.zoom(4)==3);
        List<String> hits=new ArrayList<>(Arrays.asList("dir/","z.mp4","p.mp4","sub/","a.mp4"));
        Playback.Queue<String> queue=new Playback.Queue<>(hits,hits.get(2),v->!v.endsWith("/"));
        hits.clear();
        check(queue.size()==3&&queue.index()==1&&queue.at(0).equals("p.mp4"));
        check(queue.advance(-1)&&queue.at(0).equals("z.mp4")&&!queue.advance(-1));
        check(queue.advance(1)&&queue.advance(1)&&queue.at(0).equals("a.mp4")&&!queue.advance(1));
        check(!queue.advance(0)&&!queue.advance(-2)&&queue.index()==2);
        Playback.Queue<String> solo=new Playback.Queue<>(hits,"only.mp4",v->true);
        check(!solo.advance(1)&&solo.at(-1)==null&&solo.at(0).equals("only.mp4"));
        System.out.println("Gestures and stable playback order passed");
        check(Folders.parent(base+"电影/",base).equals(base));
        check(Folders.parent(host+"USB/",host).equals(host));
        check(Folders.parent(host+"Other/",base)==null);
        try{Folders.parse("192.168.1.1/USB/../");throw new AssertionError();}catch(IllegalArgumentException expected){}
        byte[] sample=new byte[6500031];
        Random random=new Random(17);
        random.nextBytes(sample);
        int[] reads={0};
        BlockReader blocks=new BlockReader(sample.length,(p,b,o,l)->{
            int n=Math.min(4093,l);reads[0]++;
            System.arraycopy(sample,(int)p,b,o,n);return n;
        });
        byte[] output=new byte[110000];
        for(int i=0;i<500;i++){
            int pos=random.nextInt(sample.length);
            int n=Math.min(output.length,sample.length-pos);
            check(Mp4.fill(blocks::read,pos,output,0,n));
            check(Arrays.equals(output,0,n,sample,pos,pos+n));
            int before=reads[0];
            check(Mp4.fill(blocks::read,pos,output,0,n)&&reads[0]==before);
        }
        check(blocks.cache.size()<=48);
        // Exercise the preview callback's nonzero destination offset, crossing the
        // virtual-header boundary, uneven reads, the last block and EOF.
        for(int split:new int[]{0,65571}){
            byte[] prefix=Arrays.copyOf(sample,split);
            int rawSize=sample.length-split;
            BlockReader separate=new BlockReader(rawSize,(p,b,o,n)->{
                int len=Math.min(2053,n);
                System.arraycopy(sample,split+(int)p,b,o,len);return len;
            });
            for(int i=0;i<500;i++){
                int pos=i==0?Math.max(0,split-17):i==1?sample.length:i==2?sample.length-1:random.nextInt(sample.length);
                int size=random.nextInt(output.length-32)+1;
                int offset=1+random.nextInt(30);
                Arrays.fill(output,(byte)123);
                int got=FlatIndex.mappedRead(prefix,rawSize,separate::read,pos,output,offset,size);
                check(got==Math.min(sample.length-pos,size));
                check(Arrays.equals(output,offset,offset+got,sample,pos,pos+got));
                check(output[offset-1]==123&&output[offset+got]==123);
            }
        }
        System.out.println("1000 preview reads: virtual header, plain stream, offsets and EOF passed");
        System.out.println("folder boundaries + 500 random seeks and cache hits passed");
        List<String> names=new ArrayList<>();
        for(int i=9500;i>0;i--)names.add("di"+i+"ji");
        Collections.shuffle(names,new Random(5));
        names.sort(Natural::compare);
        for(int i=1;i<=9500;i++)check(names.get(i-1).equals("di"+i+"ji"));
        System.out.println("9500 ordered");
        File cache=Files.createTempDirectory("liuying-test").toFile();
        for(String path:args){
            byte[] file=Files.readAllBytes(Paths.get(path));
            int[] count={0};
            Mp4.Read reader=(p,d,o,n)->{
                int size=Math.min(73,Math.min(file.length-(int)p,n));
                count[0]+=size;System.arraycopy(file,(int)p,d,o,size);return size;
            };
            String key=UUID.randomUUID().toString();
            Mp4 info=Mp4.prepare(cache,key,reader,file.length);
            check(info!=null&&info.tail==path.contains("tail"));
            check(Arrays.equals(info.bytes,Arrays.copyOfRange(file,(int)info.start,(int)info.start+info.bytes.length)));
            int before=count[0];
            Mp4 cached=Mp4.prepare(cache,key,reader,file.length);
            check(count[0]==before&&Arrays.equals(cached.bytes,info.bytes));
            System.out.println(path+" bytes="+file.length+" moov="+info.start+" read="+before+" cachedRead=0");
            Arrays.fill(file,(byte)0);
            check(Mp4.locate(reader,file.length)==null);
            Arrays.fill(file,(byte)0xff);
            check(Mp4.locate(reader,file.length)==null);
            new File(cache,key+".moov").delete();
        }
        File dir=new File("build/checks");
        File joined=new File(dir,"combined.mp4");
        try(OutputStream out=new FileOutputStream(joined)){
            for(int i=0;i<3;i++)Files.copy(Paths.get(args[i%2]),out);
        }
        Inspect info=Inspect.read(joined);
        check(info.complete&&info.starts.size()==3);
        Inspect.split(dir,joined,info);
        for(int i=0;i<3;i++)check(Files.mismatch(new File(dir,"clip"+i+".mp4").toPath(),Paths.get(args[i%2]))==-1);
        try{Inspect.verify(120000000,4000000,300000,10000,8);throw new AssertionError();}catch(IOException expected){}
        try{Inspect.verify(0,4000000,300000,10000,8);throw new AssertionError();}catch(IOException expected){}
        Inspect.verify(1000000,990000,24000,24000,20);
        System.out.println("3 clips recovered byte-for-byte, short copies rejected");
        Inspect web=Inspect.read(new File("build/checks/web.mp4"));
        check(web.transport&&web.timeline.resets==2&&web.timeline.millis()>29500&&web.timeline.millis()<30100);
        check(!Inspect.read(new File(args[0])).transport);
        Inspect.verify(web.payload,new File("build/checks/clean.mp4").length(),web.timeline.millis(),30000,15);
        try{Inspect.verify(web.payload,web.payload,web.timeline.millis(),10000,5);throw new AssertionError();}catch(IOException expected){}
        System.out.println(web.summary());
        Scrub scrub=new Scrub();scrub.begin();
        int updates=0;
        for(int now=0;now<=1000;now+=5){
            scrub.move(now*100L,now);
            if(scrub.delay(now)==0){
                check(scrub.send(now));updates++;
                check(scrub.lastSent==now*100L);
            }
        }
        check(updates==12&&scrub.delay(1000)==80);
        check(scrub.send(1080)&&scrub.lastSent==100000);
        check(scrub.delay(1080)==260&&!scrub.send(1340)&&scrub.delay(1400)==-1);
        scrub.move(800,1450);
        check(scrub.delay(1450)==0&&scrub.send(1450));
        scrub.begin();check(scrub.delay(1600)==-1);
        System.out.println("Scrub: continuous, settle, reverse and reset passed");
        javax.crypto.KeyGenerator kg=javax.crypto.KeyGenerator.getInstance("AES");
        kg.init(256);
        javax.crypto.SecretKey k=kg.generateKey();
        String path="smb://192.168.1.1/USB/视频/电影/",login="演示",password="p+ass/测试";
        String saved=MountLogin.seal(k,path,login,password);
        check(!saved.contains(password)&&!saved.equals(MountLogin.seal(k,path,login,password)));
        check(password.equals(MountLogin.open(k,path,login,saved)));
        check(password.equals(MountLogin.open(k,path+"子目录/",login,saved)));
        check(MountLogin.open(k,path,login,MountLogin.seal(k,path,login,"")).isEmpty());
        for(int caseId=0;caseId<4;caseId++){
            try{
                MountLogin.open(caseId==0?kg.generateKey():k,caseId==1?"smb://192.168.1.2/USB/":path,
                    caseId==2?"other":login,caseId==3?(saved.startsWith("A")?"B":"A")+saved.substring(1):saved);
                throw new AssertionError();
            }catch(java.security.GeneralSecurityException expected){}
        }
        System.out.println("Mount password: restart, subfolders, empty password and 4 rejection cases passed");
        cache.delete();
    }
}






