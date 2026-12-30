package ee.studio;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.PixelFormat;
import android.graphics.SurfaceTexture;
import android.media.Image;
import android.media.ImageReader;
import android.opengl.EGLSurface;
import android.opengl.Matrix;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Size;
import android.view.Surface;
import java.nio.ByteBuffer;
import ee.studio.CameraLook.Filter;

/** Control checks with test fixtures and generated GPU frames. No camera, microphone or recording. */
public final class LookCheck extends Instrumentation {
 private static final Size SIZE=new Size(256,256);
 private static final float[] FACE=new float[16];
 private final LookRenderer renderer=new LookRenderer();
 private final float[] transform=new float[16];
 private ImageReader reader;
 private EGLSurface window;
 private int texture,checks;

 @Override public void onCreate(Bundle args){
  super.onCreate(args);
  start();
 }

 @Override public void onStart(){
  Bundle result=new Bundle();
  boolean passed=false;
  try{
   result.putString("camera_profiles",QualityProbe.inspect(getTargetContext()));
   checkControls();
   renderer.init(getTargetContext().getResources());
   texture=renderer.texture();
   SurfaceTexture input=new SurfaceTexture(texture);
   try(ImageReader output=ImageReader.newInstance(256,256,PixelFormat.RGBA_8888,3)){
    reader=output;
    window=renderer.window(output.getSurface());
    input.setDefaultBufferSize(256,256);
    Surface surface=new Surface(input);
    try{
     Canvas c=surface.lockCanvas(null);
     c.drawColor(Color.rgb(176,114,78));
     Paint mark=new Paint();
     mark.setColor(Color.rgb(150,96,65));
     c.drawRect(127,127,129,129,mark);
     surface.unlockCanvasAndPost(c);
     input.updateTexImage();
     Matrix.setIdentityM(transform,0);
     checkEffects();
     checkFraming();
     checkAutoLight();
     checkBlur(surface,input);
     checkPerson(surface,input);
     passed=true;
    }finally{
     renderer.idle();
     renderer.release(window);
     surface.release();
    }
   }finally{input.release();}
  }catch(Throwable e){
   result.putString("error",android.util.Log.getStackTraceString(e));
  }finally{
   renderer.close();
   result.putInt("gpu_checks",checks);
   finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
  }
 }

 private int[] pixels(CameraLook look,int count){
  renderer.prepare(texture,SIZE,look,count,FACE);
  return readFrame();
 }

 private int[] readFrame(){
  renderer.render(window,SIZE,transform,System.nanoTime());
  renderer.idle();
  for(int i=0;i<100;i++){
   try(Image image=reader.acquireLatestImage()){
    if(image!=null){
     Image.Plane plane=image.getPlanes()[0];
     return new int[]{pixel(plane,12),pixel(plane,127)};
    }
   }
   SystemClock.sleep(5);
  }
  throw new IllegalStateException("No frame");
 }

 private int pixel(Image.Plane plane,int n){
  ByteBuffer b=plane.getBuffer();
  int offset=n*(plane.getRowStride()+plane.getPixelStride());
  return Color.rgb(b.get(offset)&255,b.get(offset+1)&255,b.get(offset+2)&255);
 }

 private void check(boolean ok,String message){
  if(!ok)throw new AssertionError(message);
  checks++;
 }

 private void checkControls() throws Exception {
  checks+=TrackingCheck.run();
  check(HorizonLevel.rollDegrees(0,9.8f)==0 && HorizonLevel.rollDegrees(0,-9.8f)==0,"Vertical");
  check(HorizonLevel.rollDegrees(1,1)==45 && HorizonLevel.rollDegrees(-1,1)==-45,"Tilt");
  check(HorizonLevel.overhead(0.1f,false) && !HorizonLevel.overhead(0.3f,true),"Overhead");
  check(!HorizonLevel.overhead(0.24f,false) && HorizonLevel.overhead(0.24f,true),"Overhead hysteresis");
  check(HorizonLevel.aligned(-1,false) && !HorizonLevel.aligned(-2,true)
    && !HorizonLevel.aligned(1.2f,false) && HorizonLevel.aligned(1.2f,true),"Level tolerance");
  var keys=new ShutterKeys();
  int[] clicks={0};
  Runnable press=()->clicks[0]++;
  for(int key:new int[]{android.view.KeyEvent.KEYCODE_VOLUME_UP,android.view.KeyEvent.KEYCODE_VOLUME_DOWN}){
   var down=new android.view.KeyEvent(0,key);
   var up=new android.view.KeyEvent(1,key);
   var repeat=new android.view.KeyEvent(0,20,0,key,1);
   int count=clicks[0];
   check(!keys.dispatch(down,false,press) && !keys.dispatch(up,false,press),"Volume pass-through");
   check(keys.dispatch(down,true,press) && keys.dispatch(repeat,true,press)
     && keys.dispatch(up,false,press) && clicks[0]==count+1,"One shutter per press");
  }
  var hold=new PalmDetector.Hold();
  check(hold.sample(true,0)<1 && hold.sample(true,350)<1 && hold.sample(false,550)==0,"Ignore wave");
  check(hold.sample(true,700)<1 && hold.sample(true,1100)<1 && hold.sample(true,1550)==1,"Hold to shoot");
  hold.cancel();
  check(hold.sample(true,6000)==0 && hold.sample(true,6300)==0,"No repeat after a take");
  for(long t=6500;t<=7500;t+=250)hold.sample(false,t);
  check(hold.sample(true,7700)>0 && hold.sample(true,8150)<1 && hold.sample(true,8600)==1,"Rearm");
  // Public MediaPipe test data from https://storage.googleapis.com/mediapipe-assets/
  try(var detector=new PalmDetector(getTargetContext())){
   for(String file:new String[]{"right_hands.jpg","fist.jpg","woman_hands.jpg"}){
    try(var input=getContext().getAssets().open(file)){
     var sample=android.graphics.BitmapFactory.decodeStream(input);
     check(detector.open(sample)==file.equals("right_hands.jpg"),"Gesture: "+file);
     var portrait=android.graphics.Bitmap.createBitmap(288,512,android.graphics.Bitmap.Config.ARGB_8888);
     var preview=new Canvas(portrait);
     float scale=254f/sample.getWidth();
     preview.translate(144,256);
     preview.scale(scale,scale);
     preview.drawBitmap(sample,-sample.getWidth()/2f,-sample.getHeight()/2f,null);
     check(detector.open(portrait)==file.equals("right_hands.jpg"),"Portrait gesture: "+file);
     portrait.recycle();
     sample.recycle();
    }
   }
  }
 }

 private void checkAutoLight(){
  CameraLight.Auto meter=new CameraLight.Auto();
  boolean lit=false;
  for(long t=1000;t<=1300;t+=100)lit=meter.evaluate(t,5_000_000_000d,lit);
  check(!lit,"Brief shadow");
  lit=meter.evaluate(1400,5_000_000_000d,lit);
  check(lit,"Light on in sustained darkness");
  for(long t=1500;t<=4000;t+=100)lit=meter.evaluate(t,1_000_000_000d,lit);
  check(lit,"Hold in reflected light");
  for(long t=4100;t<=5500;t+=100)lit=meter.evaluate(t,50_000_000d,lit);
  check(lit,"Brief bright movement");
  for(long t=5600;t<=6100;t+=100)lit=meter.evaluate(t,50_000_000d,lit);
  check(!lit,"Light off in sustained brightness");
  meter.evaluate(6200,4_000_000_000d,false);
  check(!meter.evaluate(8200,4_000_000_000d,false),"Discard stale sample");
  meter.evaluate(8300,4_000_000_000d,false);
  meter.reset();
  check(!meter.evaluate(8700,4_000_000_000d,false),"Reset between lenses");
 }

 private void checkFraming(){
  CameraLook combo=CameraLook.ORIGINAL.portrait(true,75).color(Filter.DAWN,28).beauty(30,5);
  check(combo.autoFrame() && combo.blur()==75 && combo.beauty() && combo.colored(),"Independent effects");
  check(!CameraLook.ORIGINAL.portrait(false,0).active(),"Reset portrait");
  AutoFraming framing=new AutoFraming();
  float[] group={0.27f,0.40f,11,12,0.81f,0.42f,11,12};
  AutoFraming.Crop first=framing.update(1000,0,0.5625f,0.5625f,group,1,null);
  check(first.scale()>0.9f && first.scale()<1,"Smooth start");
  for(int t=1033;t<4100;t+=33)framing.update(t,0,0.5625f,0.5625f,group,1,null);
  AutoFraming.Crop one=framing.crop;
  check(one.scale()<0.62f && one.x()<0.33f && one.y()>0.40f,"Pan with headroom");
  check(Math.abs(one.focusX(0.5f,false)-one.x())<0.001f,"Tap follows crop");
  check(Math.abs(one.focusX(0.5f,true)+one.x()-1)<0.001f,"Mirrored tap");
  check(Math.abs(one.focusY(0.5f)-one.y())<0.001f,"Vertical tap");
  for(int t=4100;t<5900;t+=33)framing.update(t,0,0.5625f,0.5625f,group,2,null);
  check(framing.crop.scale()>0.89f && framing.crop.x()>0.49f,"Widen for second subject");
  float together=framing.crop.scale();
  framing.update(6100,0,0.5625f,0.5625f,group,0,null);
  check(Math.abs(together-framing.crop.scale())<0.01f,"Hold through brief dropouts");
  for(int t=6200;t<8700;t+=33)framing.update(t,0,0.5625f,0.5625f,group,0,null);
  check(framing.crop.scale()==1f && framing.crop.x()==0.5f,"Return to full frame");
  RectF body=new RectF(0.55f,0.25f,0.90f,0.83f);
  for(int t=8700;t<11200;t+=33)framing.update(t,90,0.5625f,0.5625f,group,0,body);
  check(framing.crop.x()>0.65f && framing.crop.scale()<0.70f,"Track body without face");
  framing.reset();
  for(int t=1000;t<3700;t+=33)framing.update(t,270,0.5625f,1,group,1,null);
  check(framing.crop.y()>0.55f && framing.crop.visibleHeight()==0.5625f,"Rotated square crop");
  for(int rotation:new int[]{0,90,180,270}){
   float u=AutoFraming.rotatedX(0.17f,0.72f,rotation),v=AutoFraming.rotatedY(0.17f,0.72f,rotation);
   int inverse=(360-rotation)%360;
   check(Math.abs(AutoFraming.rotatedX(u,v,inverse)-0.17f)<0.001f &&
      Math.abs(AutoFraming.rotatedY(u,v,inverse)-0.72f)<0.001f,"Rotation "+rotation);
   var alpha=java.nio.FloatBuffer.allocate(96*64);
   for(int y=8;y<24;y++)for(int x=14;x<44;x++)alpha.put(y*96+x,1f);
   var mask=PersonMask.decode(alpha,96,64,rotation,0);
   float a=AutoFraming.rotatedX(0.3f,0.25f,inverse),b=AutoFraming.rotatedY(0.3f,0.25f,inverse);
   int index=(int)(b*mask.height())*mask.width()+(int)(a*mask.width());
   check((mask.pixels().get(index)&255)==255 && mask.subject().contains(0.3f,0.25f),"Mask rotation "+rotation);
  }
 }

 private int[] blurred(PersonMask.Result mask,int amount){
  renderer.prepare(texture,SIZE,CameraLook.ORIGINAL,0,FACE);
  renderer.portrait(SIZE,0,AutoFraming.Crop.FULL,mask,amount);
  return readFrame();
 }

 private void checkBlur(Surface surface,SurfaceTexture input) throws Exception {
  Canvas c=surface.lockCanvas(null);
  c.drawColor(Color.WHITE);
  Paint stripe=new Paint();
  stripe.setColor(Color.BLACK);
  for(int x=0;x<256;x+=8)c.drawRect(x+3,0,x+7,256,stripe);
  surface.unlockCanvasAndPost(c);
  input.updateTexImage();
  var alpha=java.nio.FloatBuffer.allocate(256*256);
  for(int y=72;y<184;y++)for(int x=72;x<184;x++)alpha.put(y*256+x,1f);
  var mask=PersonMask.decode(alpha,256,256,0,0);
  int[] before=blurred(mask,0),low=blurred(mask,12),high=blurred(mask,100);
  check(Color.red(before[0])<5 && Color.red(high[0])>70,"Blur background detail");
  check(Color.red(low[0])>Color.red(before[0]) && Color.red(low[0])<Color.red(high[0]),"Adjust strength");
  check(Math.abs(Color.red(before[1])-Color.red(high[1]))<2,"Protect portrait");
  check(blurred(null,100)[0]==before[0],"Missing mask stays sharp");
  var empty=PersonMask.decode(java.nio.FloatBuffer.allocate(256*256),256,256,0,0);
  check(blurred(empty,100)[0]==before[0],"No subject stays sharp");
  renderer.prepare(texture,SIZE,CameraLook.ORIGINAL,0,FACE);
  renderer.portrait(SIZE,0,new AutoFraming.Crop(0.34f,0.5f,0.60f,1,1),null,0);
  int[] moved=readFrame();
  check(moved[0]!=before[0] || moved[1]!=before[1],"Apply automatic crop to pixels");
  // Run the actual bundled detector on an artificial pattern, keeping camera and storage closed.
  try(PersonMask model=new PersonMask()){
   check(analyze(model,90).subject()==null,"No person in stripe pattern");
  }
 }

 private void checkPerson(Surface surface,SurfaceTexture input) throws Exception {
  // This small illustration exercises actual inference without any photographic test data.
  Canvas c=surface.lockCanvas(null);
  Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
  c.drawColor(0xffb8ced4);
  p.setColor(0xffebf1ed);
  for(int i=0;i<256;i+=16)c.drawRect(i,0,i+7,256,p);
  p.setColor(0xff293957);
  c.drawOval(20,181,236,313,p);
  p.setColor(0xffab6749);
  c.drawRoundRect(103,134,153,203,22,16,p);
  p.setColor(0xff392a24);
  c.drawOval(72,27,184,151,p);
  p.setColor(0xffcf8661);
  c.drawOval(72,93,91,130,p);
  c.drawOval(165,93,184,130,p);
  p.setColor(0xffe8a379);
  c.drawOval(81,44,175,172,p);
  p.setColor(0xff392a24);
  c.drawOval(75,23,171,73,p);
  for(int x:new int[]{109,147}){
   p.setColor(0xff5b3426);
   c.drawRoundRect(x-13,86,x+13,91,2,2,p);
   p.setColor(0xfff8efe7);
   c.drawOval(x-11,97,x+11,105,p);
   p.setColor(0xff312823);
   c.drawCircle(x,101,5,p);
  }
  p.setColor(0xffbe7656);
  c.drawOval(123,104,133,125,p);
  p.setColor(0xff9f4840);
  c.drawArc(111,127,145,145,0,180,true,p);
  surface.unlockCanvasAndPost(c);
  input.updateTexImage();
  try(PersonMask model=new PersonMask()){
   PersonMask.Result mask=analyze(model,0);
   check(mask.subject()!=null && mask.subject().contains(0.5f,0.5f),"Find illustrated person");
   int[] clear=blurred(mask,0),portrait=blurred(mask,100);
   check(Math.abs(Color.red(clear[1])-Color.red(portrait[1]))<4,"Portrait stays sharp");
   check(Math.abs(Color.red(clear[0])-Color.red(portrait[0]))>5,"Background softens behind person");
  }
 }

 private PersonMask.Result analyze(PersonMask model,int rotation) throws Exception {
  long deadline=SystemClock.uptimeMillis()+12000;
  PersonMask.Result result=null;
  while(result==null && SystemClock.uptimeMillis()<deadline){
   result=model.update(1000,renderer,texture,SIZE,rotation);
   if(model.error!=null)throw model.error;
   SystemClock.sleep(15);
  }
  check(result!=null && result.width()>0 && result.height()>0,"On-device segmentation");
  return result;
 }

 private void checkEffects(){
  // A 4:3 sensor cropped to a square should map its center to the center of the shader.
  android.graphics.Matrix mapping=new android.graphics.Matrix();
  mapping.setRectToRect(new RectF(128,0,896,768),new RectF(0,0,256,256),
    android.graphics.Matrix.ScaleToFit.FILL);
  RectF center=new RectF(352,224,672,544),outside=new RectF(4,40,84,180);
  check(!LookProcessor.mapFace(outside,SIZE,mapping,FACE,0),"Ignore cropped faces");
  check(LookProcessor.mapFace(center,SIZE,mapping,FACE,0),"Detect centered face");
  check(Math.abs(FACE[0]-0.5f)<0.001f && Math.abs(FACE[1]-0.5f)<0.001f,"Face center");
  check(Math.abs(FACE[2]-4)<0.001f && Math.abs(FACE[3]-4)<0.001f,"Face size");
  int[] neutral=pixels(CameraLook.ORIGINAL,1);
  check(Math.abs(Color.red(neutral[0])-176)<3,"Original color");
  check(Math.abs(Color.red(neutral[1])-150)<3,"Detail");
  for(Filter filter:Filter.values()){
   int full=pixels(new CameraLook(filter,100,0,0),1)[0];
   int half=pixels(new CameraLook(filter,50,0,0),1)[0];
   int zero=pixels(new CameraLook(filter,0,0,0),1)[0];
   check(zero==neutral[0],"Zero intensity "+filter);
   if(filter!=Filter.ORIGINAL)check(full!=zero,"Unchanged "+filter);
   for(int shift:new int[]{0,8,16}){
    float mid=(((full>>shift)&255)+((zero>>shift)&255))/2f;
    check(Math.abs(((half>>shift)&255)-mid)<=2,"Strength "+filter);
   }
   if(filter==Filter.MONO)check(Math.abs(Color.red(full)-Color.blue(full))<2,"Mono");
  }
  CameraLook smooth=new CameraLook(Filter.ORIGINAL,100,100,0);
  CameraLook glow=new CameraLook(Filter.ORIGINAL,100,0,100);
  int[] soft=pixels(smooth,1),bright=pixels(glow,1);
  check(Color.red(soft[1])>Color.red(neutral[1])+4,"Smooth detail");
  check(Color.red(bright[1])>Color.red(neutral[1])+8,"Glow");
  check(neutral[0]==bright[0],"Keep background");
  check(pixels(glow,0)[1]==neutral[1],"No face");
  check(pixels(glow,-1)[1]==bright[1],"Fallback");
  int combo=pixels(new CameraLook(Filter.MONO,100,100,100),1)[1];
  check(Math.abs(Color.red(combo)-Color.blue(combo))<2 && Color.red(combo)>Color.green(neutral[1])+15,
    "Combined filter and beauty");
 }
}
