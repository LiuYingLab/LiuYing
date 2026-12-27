package cn.liuying.player;

/** Projection, recorded layout and display layout are independent. */
final class VrFormat {
    static final int FLAT=0, HALF=1, FULL=2, FISHEYE=3;
    static final int MONO=0, SBS=1, TB=2;
    final int projection,packing;
    final boolean split,swap,compressed,gyro;
    final int spacing;
    VrFormat(int projection,int packing,boolean split,boolean swap,boolean compressed,boolean gyro,int spacing){
        this.projection=projection;this.packing=packing;this.split=split;this.swap=swap;
        this.compressed=compressed;this.gyro=gyro;this.spacing=Math.max(-15,Math.min(15,spacing));
    }
    // One value per video. Low byte: projection, packing (2 bits each) and four flags.
    // Store the signed eye spacing above it, biased to 0..30. -1 means ordinary playback.
    int preference(){
        return projection | (packing<<2) | (split?16:0) | (swap?32:0) |
            (compressed?64:0) | (gyro?128:0) | ((spacing+15)<<8);
    }
    static VrFormat fromPreference(int value){
        int packing=(value>>2)&3, distance=value>>8;
        if(distance<0||distance>30||packing>TB)return null;
        return new VrFormat(value&3,packing,(value&16)!=0,(value&32)!=0,
            (value&64)!=0,(value&128)!=0,distance-15);
    }
    float aspect(float original){
        if(compressed||packing==MONO)return original;
        return packing==SBS?original/2f:original*2;
    }
    // Coordinates before the decoder's texture transform. First eye is left or top.
    void crop(int side,float[] dst){
        int eye=(split?side:0)^(swap?1:0);
        dst[0]=packing==SBS?eye*0.5f:0;
        dst[1]=packing==TB?(1-eye)*0.5f:0;
        dst[2]=packing==SBS?0.5f:1;
        dst[3]=packing==TB?0.5f:1;
    }
    static float wrap(float angle){
        return angle-360f*(float)Math.floor((angle+180f)/360f);
    }
    float yaw(float angle){
        return projection==FULL?wrap(angle):Math.max(-90f,Math.min(90f,angle));
    }
    static float pitch(float angle){return Math.max(-89f,Math.min(89f,angle));}
}
