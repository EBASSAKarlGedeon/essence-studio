package ee.studio;

import android.hardware.camera2.CaptureResult;
import android.os.SystemClock;
import android.view.WindowManager;
import androidx.camera.core.Camera;
import androidx.camera.core.TorchState;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.Observer;

/** Video lighting is continuous. It never uses still-photo capture or changes system brightness. */
final class CameraLight {
 enum Mode { OFF, AUTO, ON }

 private final Studio host;
 private final CameraUi ui;
 private final Auto meter=new Auto();
 private final Observer<Integer> torchObserver;
 private Camera camera;
 private volatile Object session;
 private volatile Mode mode=Mode.OFF;
 private boolean front,lit,requested;
 private int revision;
 private float previousBrightness;

 CameraLight(Studio host,CameraUi ui){
  this.host=host;
  this.ui=ui;
  torchObserver=value->{
   lit=value!=null && value==TorchState.ON;
   ui.lightChanged();
  };
  host.getLifecycle().addObserver((LifecycleEventObserver)(owner,event)->{
   if(event==Lifecycle.Event.ON_PAUSE || event==Lifecycle.Event.ON_DESTROY)clear();
  });
 }

 Mode mode(){return mode;}
 boolean front(){return front;}
 boolean lit(){return lit;}
 boolean available(){return camera!=null && (front || camera.getCameraInfo().hasFlashUnit());}

 void attach(Camera next,boolean selfie,Object token){
  if(selfie!=front)clear();
  camera=next;
  front=selfie;
  session=token;
  if(!available()){clear();return;}
  if(!front){
   camera.getCameraInfo().getTorchState().observe(host,torchObserver);
   if(requested)torch(true);
  }
 }

 void detach(){
  session=null;
  revision++;
  if(camera!=null && !front){
   camera.getCameraInfo().getTorchState().removeObserver(torchObserver);
   if(requested || lit)camera.getCameraControl().enableTorch(false);
   lit=false;
  }
  camera=null;
  meter.reset();
 }

 void clear(){
  mode=Mode.OFF;
  meter.reset();
  apply(false);
 }

 void choose(Mode selection){
  if(!available() || host.busy || host.exporting || host.recording!=null)return;
  if(!host.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED))return;
  mode=selection;
  meter.reset();
  if(mode!=Mode.AUTO)apply(mode==Mode.ON);
  ui.lightChanged();
 }

 private void apply(boolean on){
  if(requested==on && lit==on){ui.lightChanged();return;}
  requested=on;
  if(front){
   if(lit!=on){
    var window=host.getWindow();
    var params=window.getAttributes();
    if(on)previousBrightness=params.screenBrightness;
    params.screenBrightness=on?WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL:previousBrightness;
    window.setAttributes(params);
    lit=on;
    ui.screenLight(on);
   }
  }else if(available()){
   torch(on);
  }
  ui.lightChanged();
 }

 private void torch(boolean on){
  int request=++revision;
  var change=camera.getCameraControl().enableTorch(on);
  change.addListener(()->{
   if(request!=revision || camera==null || host.isDestroyed())return;
   try{
    change.get();
   }catch(InterruptedException interrupted){
    Thread.currentThread().interrupt();
   }catch(java.util.concurrent.ExecutionException | java.util.concurrent.CancellationException error){
    requested=lit=Integer.valueOf(TorchState.ON).equals(camera.getCameraInfo().getTorchState().getValue());
    mode=lit?Mode.ON:Mode.OFF;
    ui.lightChanged();
    ui.feedback("Flash indisponible · réessayez");
   }
  },host.getMainExecutor());
 }

 // Camera2 callbacks are off the UI thread. Only send a few scalar readings per second.
 private volatile long nextSample;
 void sample(Object token,CaptureResult result){
  if(session!=token || mode!=Mode.AUTO)return;
  long now=SystemClock.uptimeMillis();
  if(now<nextSample)return;
  nextSample=now+100;
  Long exposure=result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
  Integer sensitivity=result.get(CaptureResult.SENSOR_SENSITIVITY);
  Float aperture=result.get(CaptureResult.LENS_APERTURE);
  Integer ae=result.get(CaptureResult.CONTROL_AE_STATE);
  if(ae!=null && (ae==CaptureResult.CONTROL_AE_STATE_SEARCHING ||
                 ae==CaptureResult.CONTROL_AE_STATE_PRECAPTURE))return;
  boolean required=ae!=null && ae==CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED;
  if(!required && (exposure==null || sensitivity==null))return;
  float f=aperture!=null && aperture>0?aperture:2f;
  double demand=required?Double.MAX_VALUE:exposure.doubleValue()*sensitivity/(f*f);
  host.getMainExecutor().execute(()->{
   if(session!=token || mode!=Mode.AUTO)return;
   if(host.busy || host.exporting || host.recording!=null){meter.reset();return;}
   boolean desired=meter.evaluate(now,demand,requested);
   if(desired!=requested)apply(desired);
  });
 }

 /** Require sustained darkness and considerably more light to switch back off.
  * This prevents our own light or small exposure changes from repeatedly toggling it. */
 static final class Auto {
  private long since=-1,last=-1;
  void reset(){since=last=-1;}
  boolean evaluate(long now,double demand,boolean on){
   if(now-last>500)reset();
   last=now;
   boolean change=on?demand<110_000_000d:demand>2_000_000_000d;
   if(!change){since=-1;return on;}
   if(since<0)since=now;
   if(now-since<(on?1800:350))return on;
   reset();
   return !on;
  }
 }
}
