package ee.studio;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.Face;
import android.opengl.EGLSurface;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Size;
import android.view.Surface;
import androidx.annotation.OptIn;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.camera2.interop.ExperimentalCamera2Interop;
import androidx.camera.core.CameraEffect;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.Preview;
import androidx.camera.core.ProcessingException;
import androidx.camera.core.SurfaceOutput;
import androidx.camera.core.SurfaceProcessor;
import androidx.camera.core.SurfaceRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;

import static android.opengl.GLES20.glDeleteTextures;

/** One CameraX effect upstream of both the viewfinder and the video surface. */
@OptIn(markerClass=ExperimentalCamera2Interop.class)
final class LookProcessor implements SurfaceProcessor {
 private final Studio host;
 private final int rotation;
 private final float aspect;
 private final AutoFraming tracker=new AutoFraming();
 private PersonMask segmenter;
 private boolean maskFailed;
 enum Subject { OFF, STARTING, EMPTY, FOUND, ERROR }
 private Subject status=Subject.OFF;
 private final boolean mirror,detect;
 private final HandlerThread worker=new HandlerThread("Essence-camera-effects");
 private Handler handler;
 private Executor executor;
 private final LookRenderer renderer=new LookRenderer();
 private final Map<SurfaceOutput,EGLSurface> outputs=new LinkedHashMap<>();
 private final float[] source=new float[16],target=new float[16],ellipses=new float[16];
 private final RectF bounds=new RectF();
 private volatile Face[] faces;
 private volatile boolean browsing;
 private long nextSample;
 private int inputs,lastCount=-2;
 private boolean closing,failed;
 volatile CameraLook look;
 private final CameraSetup camera;

 LookProcessor(Studio host,CameraSetup camera,CameraInfo info,int displayRotation,float aspect,boolean mirror,
               Preview.Builder preview,CameraLook look){
  this.host=host;
  this.camera=camera;
  this.look=look;
  this.mirror=mirror;
  this.aspect=aspect;
  rotation=info.getSensorRotationDegrees(displayRotation);
  int[] modes=Camera2CameraInfo.from(info).getCameraCharacteristic(
    CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES);
  int mode=CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF;
  if(modes!=null)for(int m:modes){
   if(m==CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE){mode=m;break;}
   if(m==CaptureRequest.STATISTICS_FACE_DETECT_MODE_FULL)mode=m;
  }
  detect=mode!=CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF;
  if(detect){
   new Camera2Interop.Extender<>(preview)
    .setCaptureRequestOption(CaptureRequest.STATISTICS_FACE_DETECT_MODE,mode);
  }
 }

 void captureMetadata(TotalCaptureResult result){
  if(detect)faces=result.get(CaptureResult.STATISTICS_FACES);
 }

 CameraEffect effect(){
  worker.start();
  handler=new Handler(worker.getLooper());
  executor=handler::post;
  return new CameraEffect(CameraEffect.PREVIEW|CameraEffect.VIDEO_CAPTURE,executor,this,this::fail){};
 }

 void browse(boolean show){browsing=show;}

 private void fail(Throwable error){
  if(closing || failed)return;
  failed=true;
  android.util.Log.w("CameraSetup","Camera effects unavailable",error);
  host.getMainExecutor().execute(()->camera.effectFailed(this));
 }

 @Override public void onInputSurface(SurfaceRequest request) throws ProcessingException {
  if(closing || failed){request.willNotProvideSurface();return;}
  try{
   renderer.init(host.getResources());
   int texture=renderer.texture();
   Size size=request.getResolution();
   SurfaceTexture src=new SurfaceTexture(texture);
   src.setDefaultBufferSize(size.getWidth(),size.getHeight());
   Surface surface=new Surface(src);
   Matrix sensorToBuffer=new Matrix();
   request.setTransformationInfoListener(executor,
     info->sensorToBuffer.set(info.getSensorToBufferTransform()));
   src.setOnFrameAvailableListener(frame->{
    if(closing || failed || src.isReleased())return;
    try{
     frame.updateTexImage();
     render(frame,texture,size,sensorToBuffer);
    }catch(RuntimeException error){
     fail(error);
    }
   },handler);
   inputs++;
   request.provideSurface(surface,executor,result->{
    src.setOnFrameAvailableListener(null);
    surface.release();
    src.release();
    glDeleteTextures(1,new int[]{texture},0);
    inputs--;
    if(inputs==0)endPortrait();
    finishIfIdle();
   });
  }catch(RuntimeException error){
   request.willNotProvideSurface();
   fail(error);
   throw new ProcessingException();
  }
 }

 @Override public void onOutputSurface(SurfaceOutput output) throws ProcessingException {
  if(closing || failed){output.close();return;}
  try{
   renderer.init(host.getResources());
   Surface surface=output.getSurface(executor,event->release(output));
   outputs.put(output,renderer.window(surface));
  }catch(RuntimeException error){
   output.close();
   fail(error);
   throw new ProcessingException();
  }
 }

 private void release(SurfaceOutput output){
  EGLSurface win=outputs.remove(output);
  if(win!=null){
   renderer.release(win);
   output.close();
  }
 }

 // Camera2 rectangles are in sensor coordinates. Normalize before the output crop,
 // rotation and mirroring so the mask and the face always travel together.
 static boolean mapFace(RectF bounds,Size size,Matrix sensorToBuffer,float[] ellipses,int i){
  sensorToBuffer.mapRect(bounds);
  if(bounds.isEmpty() || bounds.right<=0 || bounds.bottom<=0 ||
     bounds.left>=size.getWidth() || bounds.top>=size.getHeight())return false;
  ellipses[i]=bounds.centerX()/size.getWidth();
  ellipses[i+1]=bounds.centerY()/size.getHeight();
  ellipses[i+2]=size.getWidth()/(0.60f*bounds.width());
  ellipses[i+3]=size.getHeight()/(0.60f*bounds.height());
  return true;
 }

 private int faceRegions(Size size,Matrix sensorToBuffer){
  if(!detect)return -1;
  Face[] current=faces;
  if(current==null)return 0;
  int count=0;
  for(Face face:current){
   bounds.set(face.getBounds());
   if(mapFace(bounds,size,sensorToBuffer,ellipses,count*4))count++;
   if(count==ellipses.length/4)break;
  }
  return count;
 }

 AutoFraming.Crop crop(){return tracker.crop;}

 private void subject(Subject value){
  if(status==value)return;
  status=value;
  host.getMainExecutor().execute(()->camera.subject(this,value));
 }

 private void endPortrait(){
  if(segmenter!=null){
   segmenter.close();
   segmenter=null;
  }
  maskFailed=false;
  tracker.reset();
  subject(Subject.OFF);
 }

 private void prepareFrame(int texture,Size size,CameraLook selected,int count){
  if(!selected.portrait()){
   if(segmenter!=null || maskFailed)endPortrait();
   renderer.prepare(texture,size,selected,count,ellipses);
   return;
  }
  long now=SystemClock.uptimeMillis();
  PersonMask.Result mask=null;
  if(!maskFailed){
   try{
    if(segmenter==null)segmenter=new PersonMask();
    mask=segmenter.update(now,renderer,texture,size,rotation);
    if(segmenter.error!=null)throw new IllegalStateException(segmenter.error);
   }catch(RuntimeException failure){
    android.util.Log.w("CameraSetup","Portrait segmentation unavailable",failure);
    if(segmenter!=null)segmenter.close();
    segmenter=null;
    maskFailed=true;
   }
  }
  RectF person=mask==null?null:mask.subject();
  if(maskFailed && (selected.blur()>0 || !detect))subject(Subject.ERROR);
  else if(person!=null || (count>0 && selected.blur()==0))subject(Subject.FOUND);
  else subject(mask==null && !maskFailed?Subject.STARTING:Subject.EMPTY);
  if(selected.autoFrame()){
   float input=size.getWidth()/(float)size.getHeight();
   if(rotation==90 || rotation==270)input=1f/input;
   tracker.update(now,rotation,input,aspect,ellipses,count,person);
  }else tracker.reset();
  renderer.prepare(texture,size,selected,count,ellipses);
  renderer.portrait(size,rotation,tracker.crop,mask,selected.blur());
 }

 private void render(SurfaceTexture frame,int texture,Size size,Matrix sensorToBuffer){
  frame.getTransformMatrix(source);
  CameraLook selected=look;
  int count=faceRegions(size,sensorToBuffer);
  if(count!=lastCount){
   lastCount=count;
   host.getMainExecutor().execute(()->camera.faceCount(this,count));
  }
  prepareFrame(texture,size,selected,count);
  try{
   for(var entry:outputs.entrySet()){
    SurfaceOutput out=entry.getKey();
    out.updateTransformMatrix(target,source);
    renderer.render(entry.getValue(),out.getSize(),target,frame.getTimestamp());
   }
  }finally{
   renderer.idle();
  }
  if(browsing && SystemClock.uptimeMillis()>=nextSample){
   nextSample=SystemClock.uptimeMillis()+800;
   Bitmap sample=renderer.sample(size,rotation,mirror);
   host.getMainExecutor().execute(()->{
    if(browsing)camera.thumbnail(this,sample);
   });
  }
 }

 void close(){
  browsing=false;
  if(executor==null)return;
  executor.execute(()->{
   closing=true;
   finishIfIdle();
  });
 }

 // Never release a texture while CameraX may still be writing to its Surface.
 private void finishIfIdle(){
  if(!closing || inputs!=0)return;
  for(var output:outputs.keySet().toArray(new SurfaceOutput[0]))release(output);
  endPortrait();
  renderer.close();
  worker.quitSafely();
 }
}
