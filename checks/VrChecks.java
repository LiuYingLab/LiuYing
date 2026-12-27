package cn.liuying.player;

import static cn.liuying.player.VrFormat.*;

public class VrChecks {
    static void check(boolean ok){if(!ok)throw new AssertionError("VR geometry");}
    public static void main(String[] args){
        float[] rect=new float[4];
        for(int kind=0;kind<4;kind++)for(int pack=0;pack<3;pack++)
        for(int mask=0;mask<8;mask++){
            boolean split=(mask&1)!=0,reverse=(mask&2)!=0,half=(mask&4)!=0;
            VrFormat f=new VrFormat(kind,pack,split,reverse,half,true,25);
            check(f.spacing==15);
            check(f.aspect(2)==(half||pack==MONO?2:pack==SBS?1:4));
            for(int eye=0;eye<2;eye++){
                f.crop(eye,rect);
                boolean second=reverse!=(split&&eye==1);
                check(rect[0]==(pack==SBS&&second?0.5f:0));
                check(rect[1]==(pack==TB&&!second?0.5f:0));
                check(rect[2]==(pack==SBS?0.5f:1));
                check(rect[3]==(pack==TB?0.5f:1));
            }
            check(f.yaw(181)==(kind==FULL?-179:90));
            check(f.yaw(-181)==(kind==FULL?179:-90));
        }
        check(wrap(358)==-2&&wrap(-358)==2&&pitch(190)==89&&pitch(-190)==-89);
        for(int value=0;value<31*256;value++){
            VrFormat saved=fromPreference(value);
            if(((value>>2)&3)>TB)check(saved==null);
            else check(saved!=null&&saved.preference()==value);
        }
        check(fromPreference(-1)==null&&fromPreference(31*256)==null);
        System.out.println("VR geometry (96 combinations), preference round trips and invalid values passed");
    }
}
