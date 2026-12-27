#extension GL_OES_EGL_image_external : require
precision highp float;
varying vec2 point;
uniform samplerExternalOES image;
uniform mat4 source;
uniform vec4 eye;      // source offset and extent in bottom-left texture coordinates
uniform vec4 angles;   // sine/cosine of yaw, sine/cosine of pitch
uniform vec2 scale;
uniform float center;
uniform int projection;
const float PI=3.14159265359;
void main(){
    vec2 p=vec2(point.x-center, point.y)*scale;
    vec2 uv;
    if(projection==0){
        uv=0.5+0.5*p;
    }else{
        // A rectilinear camera ray rotated into the panorama, keeping the horizon level.
        float z=angles.w-angles.z*p.y;
        vec3 ray=normalize(vec3(angles.y*p.x+angles.x*z,
                                angles.w*p.y+angles.z,
                                angles.y*z-angles.x*p.x));
        if(projection==3){
            // Equidistant 180 degree fisheye with the circle inscribed in each eye.
            float r=length(ray.xy);
            uv=0.5+ray.xy*(acos(clamp(ray.z,-1.0,1.0))/(PI*max(r,0.000001)));
            if(ray.z<0.0){gl_FragColor=vec4(0.,0.,0.,1.);return;}
        }else{
            float longitude=atan(ray.x,ray.z)/PI;
            uv=vec2(0.5+longitude*(projection==2?0.5:1.0),
                    0.5+asin(clamp(ray.y,-1.0,1.0))/PI);
        }
    }
    if(uv.x<0.0||uv.y<0.0||uv.x>1.0||uv.y>1.0){
        gl_FragColor=vec4(0.,0.,0.,1.);return;
    }
    // Clamp inside each eye before applying the decoder's crop and vertical flip.
    vec2 st=eye.xy+clamp(uv,0.001,0.999)*eye.zw;
    gl_FragColor=texture2D(image,(source*vec4(st,0.,1.)).xy);
}
