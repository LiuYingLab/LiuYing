package cn.liuying.player;

import android.graphics.SurfaceTexture;
import android.opengl.GLSurfaceView;
import android.view.Surface;
import java.nio.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;
import static android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
import static android.opengl.GLES20.*;

/** VLC decodes to a single external texture. Both eyes consume the very same frame. */
final class VrView extends GLSurfaceView implements GLSurfaceView.Renderer {
    private final VrPlayer owner;
    private final int inputWidth,inputHeight;
    private final FloatBuffer quad=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final float[] matrix=new float[16],crop=new float[4];
    private final AtomicBoolean fresh=new AtomicBoolean();
    private int program,texture,width,height,transform,eye,angles,scale,center,projection;
    private volatile SurfaceTexture input;
    private volatile boolean closed,broken;
    private boolean hasFrame;
    volatile int pictures;
    Surface surface;
    VrView(VrPlayer owner,int w,int h){
        super(owner.a);this.owner=owner;inputWidth=w;inputHeight=h;
        quad.put(new float[]{-1,-1, 1,-1, -1,1, 1,1}).position(0);
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8,8,8,0,0,0);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }
    private int shader(int type,String source){
        int id=glCreateShader(type);
        glShaderSource(id,source);glCompileShader(id);
        int[] ok=new int[1];glGetShaderiv(id,GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(glGetShaderInfoLog(id));
        return id;
    }
    private void fail(Exception e){
        if(broken||closed)return;
        broken=true;
        android.util.Log.w("FlowVR","Cannot render VR surface",e);
        owner.a.ui.post(()->owner.failed(this));
    }
    @Override public void onSurfaceCreated(GL10 gl,EGLConfig config){
        if(closed)return;
        try(java.util.Scanner scanner=new java.util.Scanner(getResources().openRawResource(R.raw.vr_projection),"UTF-8")){
            String fragment=scanner.useDelimiter("\\A").next();
            int vs=shader(GL_VERTEX_SHADER,"attribute vec2 position; varying vec2 point; void main(){point=position;gl_Position=vec4(position,0.,1.);}");
            int fs=shader(GL_FRAGMENT_SHADER,fragment);
            program=glCreateProgram();glAttachShader(program,vs);glAttachShader(program,fs);
            glBindAttribLocation(program,0,"position");glLinkProgram(program);
            glDeleteShader(vs);glDeleteShader(fs);
            int[] result=new int[1];glGetProgramiv(program,GL_LINK_STATUS,result,0);
            if(result[0]==0)throw new IllegalStateException(glGetProgramInfoLog(program));
            glUseProgram(program);glUniform1i(glGetUniformLocation(program,"image"),0);
            transform=glGetUniformLocation(program,"source");eye=glGetUniformLocation(program,"eye");
            angles=glGetUniformLocation(program,"angles");scale=glGetUniformLocation(program,"scale");
            center=glGetUniformLocation(program,"center");projection=glGetUniformLocation(program,"projection");
            glEnableVertexAttribArray(0);glVertexAttribPointer(0,2,GL_FLOAT,false,0,quad);
            glGenTextures(1,result,0);texture=result[0];
            glBindTexture(GL_TEXTURE_EXTERNAL_OES,texture);
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            SurfaceTexture next=new SurfaceTexture(texture);
            next.setDefaultBufferSize(inputWidth,inputHeight);
            next.setOnFrameAvailableListener(s->{
                if(!closed&&input==s){fresh.set(true);requestRender();}
            },owner.a.ui);
            hasFrame=false;fresh.set(false);
            SurfaceTexture prior=input;
            input=next;
            owner.a.ui.post(()->{
                if(!closed&&input==next){
                    if(surface!=null){owner.detach();surface.release();}
                    surface=new Surface(next);owner.attach();
                }
                if(prior!=null)prior.release();
            });
        }catch(RuntimeException e){fail(e);}
    }
    @Override public void onSurfaceChanged(GL10 gl,int w,int h){width=w;height=h;}
    @Override public void onDrawFrame(GL10 gl){
        glClearColor(0,0,0,1);glClear(GL_COLOR_BUFFER_BIT);
        if(closed||broken||input==null||width<=0||height<=0)return;
        try{
            if(fresh.getAndSet(false)){
                input.updateTexImage();input.getTransformMatrix(matrix);hasFrame=true;pictures++;
            }
            VrFormat f=owner.format;
            if(!hasFrame||f==null)return;
            int kind=owner.nativeProjection?VrFormat.FLAT:f.projection;
            int eyes=f.split?2:1,w=width/eyes;
            float aspect=(float)w/height;
            float sx,sy;
            if(kind==VrFormat.FLAT){
                float ratio=owner.nativeProjection?aspect:f.aspect(owner.inputAspect);
                float magnify=owner.nativeProjection?1:owner.zoom;
                sx=Math.max(1,aspect/ratio)/magnify;
                sy=Math.max(1,ratio/aspect)/magnify;
            }else{
                float tangent=(float)Math.tan(Math.toRadians(owner.fov*0.5));
                sy=tangent/(float)Math.sqrt(aspect);sx=sy*aspect;
            }
            double yaw=Math.toRadians(owner.yaw),pitch=Math.toRadians(owner.pitch);
            glUniform4f(angles,(float)Math.sin(yaw),(float)Math.cos(yaw),(float)Math.sin(pitch),(float)Math.cos(pitch));
            glUniformMatrix4fv(transform,1,false,matrix,0);glUniform2f(scale,sx,sy);
            glUniform1i(projection,kind);
            for(int i=0;i<eyes;i++){
                glViewport(i*w,0,w,height);
                f.crop(i,crop);
                glUniform4fv(eye,1,crop,0);
                glUniform1f(center,f.split?(i==0?-1:1)*f.spacing/100f:0);
                glDrawArrays(GL_TRIANGLE_STRIP,0,4);
            }
        }catch(RuntimeException e){fail(e);}
    }
    // Call after detaching the producer. Removing the GLSurfaceView joins its GL thread.
    void close(){
        closed=true;
        owner.a.picture.removeView(this);
        if(surface!=null){surface.release();surface=null;}
        if(input!=null){input.setOnFrameAvailableListener(null);input.release();input=null;}
    }
}
