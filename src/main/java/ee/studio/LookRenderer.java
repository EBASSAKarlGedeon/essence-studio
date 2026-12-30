package ee.studio;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.opengl.*;
import android.util.Size;
import android.view.Surface;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;

import static android.opengl.EGL14.*;
import static android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
import static android.opengl.GLES20.*;

/** Owned exclusively by the camera effect thread. Filters never read back full-size frames. */
final class LookRenderer {
 private static final int SAMPLE=128,ANALYSIS=320;
 private static final String VERTEX="""
   attribute vec2 position;
   uniform mat4 transform;
   uniform vec3 crop;
   varying vec2 uv;
   void main() {
     gl_Position = vec4(position, 0.0, 1.0);
     vec2 source = (transform * vec4(position * 0.5 + 0.5, 0.0, 1.0)).xy;
     uv = (source - 0.5) * crop.z + crop.xy;
   }
   """;
 private final FloatBuffer corners=ByteBuffer.allocateDirect(8*4)
   .order(ByteOrder.nativeOrder()).asFloatBuffer();
 private final float[] sampleTransform=new float[16];
 private final ByteBuffer samplePixels=ByteBuffer.allocateDirect(ANALYSIS*ANALYSIS*4);
 private BackgroundBlur background;
 private int blur,crop;
 private EGLDisplay display=EGL_NO_DISPLAY;
 private EGLContext context=EGL_NO_CONTEXT;
 private EGLSurface idle=EGL_NO_SURFACE;
 private EGLConfig config;
 private int program,transform,grade,intensity,beauty,radius,faces,faceCount;

 private static void check(boolean ok){
  if(!ok)throw new IllegalStateException("EGL error 0x"+Integer.toHexString(eglGetError()));
 }

 void init(Resources resources){
  if(program!=0)return;
  display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
  check(eglInitialize(display,new int[2],0,new int[2],0));
  int[] attrs={EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,
    EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,EGL_SURFACE_TYPE,EGL_WINDOW_BIT|EGL_PBUFFER_BIT,
    0x3142,1,EGL_NONE}; // EGL_RECORDABLE_ANDROID
  EGLConfig[] configs=new EGLConfig[1];
  check(eglChooseConfig(display,attrs,0,configs,0,1,new int[1],0) && configs[0]!=null);
  config=configs[0];
  context=eglCreateContext(display,config,EGL_NO_CONTEXT,
     new int[]{EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE},0);
  check(context!=EGL_NO_CONTEXT);
  idle=eglCreatePbufferSurface(display,config,
     new int[]{EGL_WIDTH,ANALYSIS,EGL_HEIGHT,ANALYSIS,EGL_NONE},0);
  check(idle!=EGL_NO_SURFACE);
  idle();
  StringBuilder fragment=new StringBuilder();
  try(var stream=resources.openRawResource(R.raw.camera_look);
      var reader=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))){
   String line;
   while((line=reader.readLine())!=null)fragment.append(line).append('\n');
  }catch(IOException error){
   throw new IllegalStateException("Cannot load camera shader",error);
  }
  program=program(VERTEX,fragment.toString());
  glUseProgram(program);
  int position=glGetAttribLocation(program,"position");
  corners.put(new float[]{-1,-1,1,-1,-1,1,1,1}).rewind();
  glEnableVertexAttribArray(position);
  glVertexAttribPointer(position,2,GL_FLOAT,false,0,corners);
  glUniform1i(glGetUniformLocation(program,"frame"),0);
  glUniform1i(glGetUniformLocation(program,"person"),1);
  glUniform1i(glGetUniformLocation(program,"background"),2);
  blur=glGetUniformLocation(program,"blur");
  crop=glGetUniformLocation(program,"crop");
  transform=glGetUniformLocation(program,"transform");
  grade=glGetUniformLocation(program,"grade[0]");
  intensity=glGetUniformLocation(program,"intensity");
  beauty=glGetUniformLocation(program,"beauty");
  radius=glGetUniformLocation(program,"radius");
  faces=glGetUniformLocation(program,"faces[0]");
  faceCount=glGetUniformLocation(program,"faceCount");
 }

 static int program(String vertex,String fragment){
  int program=glCreateProgram();
  attach(program,GL_VERTEX_SHADER,vertex);
  attach(program,GL_FRAGMENT_SHADER,fragment);
  glBindAttribLocation(program,0,"position");
  glLinkProgram(program);
  int[] ok=new int[1];
  glGetProgramiv(program,GL_LINK_STATUS,ok,0);
  if(ok[0]==0)throw new IllegalStateException(glGetProgramInfoLog(program));
  return program;
 }

 private static void attach(int program,int type,String source){
  int shader=glCreateShader(type);
  glShaderSource(shader,source);
  glCompileShader(shader);
  int[] ok=new int[1];
  glGetShaderiv(shader,GL_COMPILE_STATUS,ok,0);
  if(ok[0]==0)throw new IllegalStateException(glGetShaderInfoLog(shader));
  glAttachShader(program,shader);
  glDeleteShader(shader);
 }

 EGLSurface window(Surface target){
  EGLSurface window=eglCreateWindowSurface(display,config,target,new int[]{EGL_NONE},0);
  check(window!=EGL_NO_SURFACE);
  return window;
 }

 void release(EGLSurface window){eglDestroySurface(display,window);}
 void idle(){check(eglMakeCurrent(display,idle,idle,context));}

 int texture(){
  int[] name=new int[1];
  glGenTextures(1,name,0);
  glBindTexture(GL_TEXTURE_EXTERNAL_OES,name[0]);
  glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
  glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
  glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
  glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
  return name[0];
 }

 void prepare(int texture,Size input,CameraLook look,int count,float[] ellipses){
  glBindTexture(GL_TEXTURE_EXTERNAL_OES,texture);
  glUniform3f(crop,0.5f,0.5f,1f);
  glUniform1f(blur,0f);
  glUniform4fv(grade,3,look.filter().rows,0);
  glUniform1f(intensity,look.intensity()/100f);
  glUniform2f(beauty,look.smooth()/100f,look.glow()/100f);
  float pixels=Math.max(2f,Math.min(input.getWidth(),input.getHeight())*0.004f);
  glUniform2f(radius,pixels/input.getWidth(),pixels/input.getHeight());
  glUniform1i(faceCount,count);
  if(count>0)glUniform4fv(faces,count,ellipses,0);
 }

 void portrait(Size input,int rotation,AutoFraming.Crop view,PersonMask.Result mask,int level){
  if(level>0 && mask!=null && mask.subject()!=null){
   if(background==null)background=new BackgroundBlur();
   background.apply(input,mask,level/100f);
   glUseProgram(program);
   glUniform1f(blur,Math.min(1f,level/35f));
  }
  // Apply the same crop to every CameraX output in the original sensor coordinates.
  int inverse=(360-rotation)%360;
  glUniform3f(crop,AutoFraming.rotatedX(view.x(),view.y(),inverse),
     AutoFraming.rotatedY(view.x(),view.y(),inverse),view.scale());
 }

 Bitmap personImage(int texture,Bitmap reuse,Size input,int rotation){
  // Analyze the full field, including people just outside a currently zoomed crop.
  glBindTexture(GL_TEXTURE_EXTERNAL_OES,texture);
  glUniform1f(intensity,0f);
  glUniform1f(blur,0f);
  glUniform2f(beauty,0f,0f);
  glUniform3f(crop,0.5f,0.5f,1f);
  int w=input.getWidth(),h=input.getHeight();
  if(rotation==90 || rotation==270){int tmp=w;w=h;h=tmp;}
  float factor=ANALYSIS/(float)Math.max(w,h);
  w=Math.round(w*factor);
  h=Math.round(h*factor);
  Matrix.setIdentityM(sampleTransform,0);
  Matrix.translateM(sampleTransform,0,0.5f,0.5f,0);
  Matrix.rotateM(sampleTransform,0,-rotation,0,0,1);
  Matrix.translateM(sampleTransform,0,-0.5f,-0.5f,0);
  draw(w,h,sampleTransform);
  if(reuse==null || reuse.getWidth()!=w || reuse.getHeight()!=h)
   reuse=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
  return readPixels(reuse);
 }

 private void draw(int width,int height,float[] matrix){
  glViewport(0,0,width,height);
  glUniformMatrix4fv(transform,1,false,matrix,0);
  glDrawArrays(GL_TRIANGLE_STRIP,0,4);
  int err=glGetError();
  if(err!=GL_NO_ERROR)throw new IllegalStateException("GL error 0x"+Integer.toHexString(err));
 }

 void render(EGLSurface window,Size output,float[] matrix,long timestamp){
  check(eglMakeCurrent(display,window,window,context));
  draw(output.getWidth(),output.getHeight(),matrix);
  check(EGLExt.eglPresentationTimeANDROID(display,window,timestamp));
  check(eglSwapBuffers(display,window));
 }

 // Only while browsing filters. Read an ungraded square so presets never stack on thumbnails.
 Bitmap sample(Size input,int rotation,boolean mirror){
  float side=Math.min(input.getWidth(),input.getHeight());
  Matrix.setIdentityM(sampleTransform,0);
  Matrix.translateM(sampleTransform,0,0.5f,0.5f,0);
  Matrix.scaleM(sampleTransform,0,side/input.getWidth(),side/input.getHeight(),1);
  Matrix.rotateM(sampleTransform,0,-rotation,0,0,1);
  Matrix.scaleM(sampleTransform,0,mirror?-1:1,1,1);
  Matrix.translateM(sampleTransform,0,-0.5f,-0.5f,0);
  glUniform1f(intensity,0f);
  draw(SAMPLE,SAMPLE,sampleTransform);
  return readPixels(Bitmap.createBitmap(SAMPLE,SAMPLE,Bitmap.Config.ARGB_8888));
 }

 private Bitmap readPixels(Bitmap image){
  samplePixels.rewind();
  glReadPixels(0,0,image.getWidth(),image.getHeight(),GL_RGBA,GL_UNSIGNED_BYTE,samplePixels);
  samplePixels.rewind();
  image.copyPixelsFromBuffer(samplePixels);
  return image;
 }

 void close(){
  if(display==EGL_NO_DISPLAY)return;
  eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
  if(idle!=EGL_NO_SURFACE)eglDestroySurface(display,idle);
  if(context!=EGL_NO_CONTEXT)eglDestroyContext(display,context);
  eglReleaseThread();
  eglTerminate(display);
 }
}
