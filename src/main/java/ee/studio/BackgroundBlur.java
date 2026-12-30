package ee.studio;

import android.util.Size;
import static android.opengl.GLES20.*;

/** Downsample once and blur the background in two directions. All textures live in the effect EGL context. */
final class BackgroundBlur {
 private static final String VERTEX="""
   attribute vec2 position;
   varying vec2 uv;
   void main() {
     gl_Position = vec4(position, 0.0, 1.0);
     uv = position * 0.5 + 0.5;
   }
   """;
 // Store weighted color and weight together, so the subject cannot bleed into the background.
 private static final String ISOLATE="""
   #extension GL_OES_EGL_image_external : require
   precision highp float;
   uniform samplerExternalOES frame;
   uniform sampler2D person;
   varying vec2 uv;
   void main() {
     float background = 1.0 - smoothstep(0.08, 0.62, texture2D(person, uv).r);
     gl_FragColor = vec4(texture2D(frame, uv).rgb, 1.0) * background;
   }
   """;
 private static final String GAUSSIAN="""
   precision highp float;
   uniform sampler2D source;
   uniform vec2 stride;
   varying vec2 uv;
   void main() {
     vec4 sum = texture2D(source, uv) * 0.133176;
     for (int i = 1; i <= 8; ++i) {
       float n = float(i);
       vec2 delta = n * stride;
       sum += (texture2D(source, uv - delta) + texture2D(source, uv + delta))
              * (0.133176 * exp(-n * n / 18.0));
     }
     gl_FragColor = sum;
   }
   """;
 private final int isolate=LookRenderer.program(VERTEX,ISOLATE);
 private final int gaussian=LookRenderer.program(VERTEX,GAUSSIAN);
 private final int stride=glGetUniformLocation(gaussian,"stride");
 private final int[] textures=new int[3],buffers=new int[2];
 private int width,height;
 private PersonMask.Result uploaded;

 BackgroundBlur(){
  glUseProgram(isolate);
  glUniform1i(glGetUniformLocation(isolate,"frame"),0);
  glUniform1i(glGetUniformLocation(isolate,"person"),1);
  glUseProgram(gaussian);
  glUniform1i(glGetUniformLocation(gaussian,"source"),2);
  glGenTextures(3,textures,0);
  glGenFramebuffers(2,buffers,0);
  for(int i=0;i<3;i++){
   glActiveTexture(GL_TEXTURE1+i);
   glBindTexture(GL_TEXTURE_2D,textures[i]);
   glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
   glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
   glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
   glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
  }
 }

 private void resize(Size size){
  int w=size.getWidth(),h=size.getHeight();
  float factor=Math.min(1f,480f/Math.max(w,h));
  w=Math.round(w*factor);
  h=Math.round(h*factor);
  if(w==width && h==height)return;
  width=w;
  height=h;
  for(int i=0;i<2;i++){
   glBindTexture(GL_TEXTURE_2D,textures[1+i]);
   glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,w,h,0,GL_RGBA,GL_UNSIGNED_BYTE,null);
   glBindFramebuffer(GL_FRAMEBUFFER,buffers[i]);
   glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,textures[1+i],0);
   if(glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)
    throw new IllegalStateException("Portrait framebuffer unavailable");
  }
 }

 void apply(Size size,PersonMask.Result mask,float amount){
  glActiveTexture(GL_TEXTURE1);
  if(uploaded!=mask){
   glBindTexture(GL_TEXTURE_2D,textures[0]);
   glPixelStorei(GL_UNPACK_ALIGNMENT,1);
   glTexImage2D(GL_TEXTURE_2D,0,GL_LUMINANCE,mask.width(),mask.height(),0,
     GL_LUMINANCE,GL_UNSIGNED_BYTE,mask.pixels());
   glPixelStorei(GL_UNPACK_ALIGNMENT,4);
   uploaded=mask;
  }
  glActiveTexture(GL_TEXTURE2);
  resize(size);
  glViewport(0,0,width,height);
  glUseProgram(isolate);
  glBindFramebuffer(GL_FRAMEBUFFER,buffers[0]);
  glDrawArrays(GL_TRIANGLE_STRIP,0,4);

  float delta=(0.25f+1.55f*amount);
  glUseProgram(gaussian);
  for(int i=0;i<2;i++){
   glBindFramebuffer(GL_FRAMEBUFFER,buffers[1-i]);
   glBindTexture(GL_TEXTURE_2D,textures[1+i]);
   glUniform2f(stride,i==0?delta/width:0,i==1?delta/height:0);
   glDrawArrays(GL_TRIANGLE_STRIP,0,4);
  }
  glBindFramebuffer(GL_FRAMEBUFFER,0);
  glBindTexture(GL_TEXTURE_2D,textures[1]);
  glActiveTexture(GL_TEXTURE0);
 }
}
