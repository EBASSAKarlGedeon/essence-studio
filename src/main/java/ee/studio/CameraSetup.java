package ee.studio;

import android.content.SharedPreferences;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.CaptureRequest;
import android.util.Range;
import android.util.Rational;
import android.view.Surface;
import androidx.annotation.OptIn;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.Camera2CameraControl;
import androidx.camera.camera2.interop.CaptureRequestOptions;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.camera2.interop.ExperimentalCamera2Interop;
import androidx.camera.core.Camera;
import androidx.camera.core.ExposureState;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.MirrorMode;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.DynamicRange;
import androidx.camera.core.Preview;
import androidx.camera.core.UseCaseGroup;
import androidx.camera.core.ViewPort;
import androidx.camera.core.ZoomState;
import androidx.camera.core.resolutionselector.AspectRatioStrategy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.VideoCapture;
import androidx.lifecycle.Observer;
import java.util.ArrayList;
import java.util.List;

/** The preview and the video use case share a lens, a crop and a camera session. */
@OptIn(markerClass=ExperimentalCamera2Interop.class)
final class CameraSetup {
 enum Frame {
  PORTRAIT(9,16), CLASSIC(3,4), SQUARE(1,1);
  final Rational ratio;
  Frame(int w,int h){ratio=new Rational(w,h);}
  String label(){return ratio.getNumerator()+":"+ratio.getDenominator();}
 }
 enum Stabilizer { NONE, VIDEO, OPTICAL }
 record Options(boolean front, Frame frame, Quality quality, int fps, boolean steady, boolean mirror) {}

 static String name(Quality q){
  if(q==Quality.UHD)return "UHD";
  if(q==Quality.FHD)return "FHD";
  if(q==Quality.HD)return "HD";
  return "SD";
 }

 static final class Lens {
  final CameraSelector selector;
  final CameraInfo info;
  final List<Quality> qualities;
  final boolean af,aeLock,codecUhd;
  final Quality defaultQuality;
  final List<Integer> rates=new ArrayList<>();
  final Stabilizer stabilizer;
  Lens(ProcessCameraProvider provider,CameraSelector selector){
   this.selector=selector;
   info=selector.filter(provider.getAvailableCameraInfos()).get(0);
   var capabilities=Recorder.getVideoCapabilities(info);
   var sensor=Camera2CameraInfo.from(info);
   Integer regions=sensor.getCameraCharacteristic(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
   Float distance=sensor.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
   af=regions!=null && regions>0 && distance!=null && distance>0;
   aeLock=Boolean.TRUE.equals(sensor.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE));
   qualities=new ArrayList<>(capabilities.getSupportedQualities(DynamicRange.SDR));
   if(qualities.isEmpty())throw new IllegalArgumentException("No SDR video profile");
   defaultQuality=qualities.get(0);
   // Some front cameras support UHD without a CamcorderProfile. Only offer it if
   // CameraX matches a real stream to a compatible encoder on this specific lens.
   boolean extra=false;
   if(!qualities.contains(Quality.UHD)){
    try{
     extra=Recorder.getVideoCapabilities(info,Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES)
      .getSupportedQualities(DynamicRange.SDR).contains(Quality.UHD);
    }catch(RuntimeException unsupported){
     android.util.Log.d("CameraSetup","No additional codec profiles",unsupported);
    }
   }
   codecUhd=extra;
   if(extra)qualities.add(0,Quality.UHD);
   rates.add(0);
   var ranges=info.getSupportedFrameRateRanges();
   for(int fps:new int[]{24,25,30,48,50,60}){
    if(ranges.contains(new Range<>(fps,fps)))rates.add(fps);
   }
   stabilizer=capabilities.isStabilizationSupported()?Stabilizer.VIDEO:
    hasOpticalStabilization(info)?Stabilizer.OPTICAL:Stabilizer.NONE;
  }
  private static boolean hasOpticalStabilization(CameraInfo info){
   int[] modes=Camera2CameraInfo.from(info).getCameraCharacteristic(
    CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);
   if(modes!=null)for(int value:modes){
    if(value==CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)return true;
   }
   return false;
  }
 }

 private final Studio host;
 private final CameraUi ui;
 final CameraLight light;
 private final SharedPreferences prefs;
 final CameraMemory memory;
 private final Runnable rememberLook=()->saveLook();
 private final Observer<ZoomState> zoomObserver;
 private ProcessCameraProvider provider;
 private Camera bound;
 private Preview preview;
 private Lens front,back;
 private boolean changing;
 private LookProcessor processor;
 private boolean effectError;
 CameraLook look=CameraLook.ORIGINAL;
 private int exposureRequest, focusRequest;
 Options active;

 CameraSetup(Studio host,CameraUi ui){
  this.host=host;
  this.ui=ui;
  light=new CameraLight(host,ui);
  prefs=host.getSharedPreferences("camera-controls",Studio.MODE_PRIVATE);
  memory=new CameraMemory(prefs);
  zoomObserver=ui::zoomChanged;
  host.getLifecycle().addObserver((androidx.lifecycle.LifecycleEventObserver)(owner,event)->{
   if(event==androidx.lifecycle.Lifecycle.Event.ON_PAUSE && active!=null){
    host.view.removeCallbacks(rememberLook);
    saveLook();
   }
   if(event==androidx.lifecycle.Lifecycle.Event.ON_DESTROY && processor!=null){
    processor.close();
    processor=null;
   }
  });
 }

 Lens lens(){return active.front()?front:back;}
 boolean canFlip(){return front!=null && back!=null;}
 boolean editable(){
  return bound!=null && !changing && !host.busy && !host.exporting &&
    host.recording==null && !host.isDestroyed() && !host.isFinishing();
 }

 private Lens find(CameraSelector selector){
  try{return provider.hasCamera(selector)?new Lens(provider,selector):null;}
  catch(Exception unavailable){
   android.util.Log.w("CameraSetup","Could not query lens",unavailable);
   return null;
  }
 }

 void connect(ProcessCameraProvider provider){
  this.provider=provider;
  front=find(CameraSelector.DEFAULT_FRONT_CAMERA);
  back=find(CameraSelector.DEFAULT_BACK_CAMERA);
  if(front==null && back==null)throw new IllegalStateException("No available camera");
  Frame frame=Frame.PORTRAIT;
  for(Frame f:Frame.values())if(f.name().equals(prefs.getString("frame","")))frame=f;
  boolean selfie=front!=null && (back==null || memory.front());
  look=memory.look();
  Options requested=saved(selfie,frame);
  try{
   bind(requested,look.active());
  }catch(RuntimeException unsupported){
   // An old profile can become unavailable after a device update.
   android.util.Log.w("CameraSetup","Retrying with default settings",unsupported);
   look=CameraLook.ORIGINAL;
   saveLook();
   try{bind(requested,false);}
   catch(RuntimeException invalid){
    bind(new Options(selfie,Frame.PORTRAIT,(selfie?front:back).defaultQuality,0,false,false),false);
   }
   save();
  }
  ui.cameraChanged();
  restoreExposure();
 }

 private void saveLook(){memory.look(look);}
 private void restoreExposure(){
  if(active==null || !editable())return;
  int value=memory.exposure(active.front());
  if(value!=0)expose(value);
 }

 private Options saved(boolean selfie,Frame frame){
  Lens lens=selfie?front:back;
  String prefix=selfie?"front.":"rear.";
  Quality quality=lens.qualities.get(0);
  String wanted=prefs.getString(prefix+"quality","");
  for(Quality q:lens.qualities)if(name(q).equals(wanted))quality=q;
  int fps=prefs.getInt(prefix+"fps",0);
  boolean steady=lens.stabilizer!=Stabilizer.NONE &&
    prefs.getBoolean(prefix+"steady",lens.stabilizer==Stabilizer.OPTICAL);
  return new Options(selfie,frame,quality,lens.rates.contains(fps)?fps:0,steady,
    selfie && prefs.getBoolean("front.mirror",false));
 }

 private void save(){
  String prefix=active.front()?"front.":"rear.";
  memory.lens(active.front());
  var edit=prefs.edit();
  if(active.front())edit.putBoolean("front.mirror",active.mirror());
  edit.putString("frame",active.frame().name())
    .putString(prefix+"quality",name(active.quality()))
    .putInt(prefix+"fps",active.fps()).putBoolean(prefix+"steady",active.steady()).apply();
 }

 void flip(){
  if(editable() && canFlip())apply(saved(!active.front(),active.frame()));
 }

 boolean startEffects(){
  if(!editable())return false;
  if(processor==null)apply(active,true);
  return processor!=null;
 }

 void browse(boolean show){
  if(processor!=null)processor.browse(show);
 }

 void finishEffects(){
  browse(false);
  if(!look.active() && processor!=null)apply(active,false);
 }

 void select(CameraLook selection){
  if(!editable() || processor==null)return;
  look=selection;
  processor.look=selection;
  host.view.removeCallbacks(rememberLook);
  host.view.postDelayed(rememberLook,250);
 }

 void thumbnail(LookProcessor source,android.graphics.Bitmap image){
  if(source==processor)ui.thumbnail(image);
 }

 void faceCount(LookProcessor source,int count){
  if(source==processor)ui.faceCount(count);
 }

 void subject(LookProcessor source,LookProcessor.Subject state){
  if(source!=processor)return;
  ui.subject(state);
  if(state==LookProcessor.Subject.ERROR)ui.feedback("Détection de la silhouette indisponible");
 }

 void setFraming(boolean enabled){
  if(!editable() || !startEffects())return;
  select(look.portrait(enabled,look.blur()));
  ui.effectLabel();
  if(!look.active())finishEffects();
 }

 void effectFailed(LookProcessor source){
  if(source!=processor || host.isDestroyed())return;
  effectError=true;
  ui.feedback("Effets indisponibles · retour à l’original");
  restorePreviewIfNeeded();
 }

 void restorePreviewIfNeeded(){
  if(!effectError || !editable())return;
  effectError=false;
  look=CameraLook.ORIGINAL;
  saveLook();
  ui.dismissEffects();
  if(processor!=null)apply(active,false);
 }

 void apply(Options next){apply(next,processor!=null);}

 private void apply(Options next,boolean process){
  boolean previousEffect=processor!=null;
  if(!editable() || (next.equals(active) && process==previousEffect))return;
  Options previous=active;
  float previousZoom=zoom();
  int previousExposure=exposure().getExposureCompensationIndex();
  changing=true;
  try{
   bind(next,process);
   save();
  }catch(RuntimeException rejected){
   android.util.Log.w("CameraSetup","Incompatible camera settings",rejected);
   try{
    if(bound==null)bind(previous,previousEffect);
    ui.feedback("Réglage indisponible · paramètres précédents rétablis");
   }catch(RuntimeException unavailable){
    android.util.Log.e("CameraSetup","Could not restore camera",unavailable);
    light.clear();
    host.reset("Caméra indisponible · réessayez");
    return;
   }
  }finally{
   changing=false;
   ui.cameraChanged();
  }
  if(active.front()==previous.front()){
   zoomTo(previousZoom);
   if(previousExposure!=0)expose(previousExposure);
  }else restoreExposure();
 }

 private void bind(Options options,boolean process){
  Lens lens=options.front()?front:back;
  var display=host.view.getDisplay();
  int rotation=display==null?Surface.ROTATION_0:display.getRotation();
  Preview.Builder previewBuilder=new Preview.Builder().setTargetRotation(rotation)
    .setResolutionSelector(new ResolutionSelector.Builder()
      .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY).build());
  var recorderBuilder=new Recorder.Builder().setQualitySelector(QualitySelector.from(options.quality()));
  if(options.quality()==Quality.UHD && lens.codecUhd)
   recorderBuilder.setVideoCapabilitiesSource(Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES);
  Recorder recorder=recorderBuilder.build();
  var videoBuilder=new VideoCapture.Builder<>(recorder).setTargetRotation(rotation);
  if(options.front() && options.mirror())videoBuilder.setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY);
  if(options.fps()>0)videoBuilder.setTargetFrameRate(new Range<>(options.fps(),options.fps()));
  if(lens.stabilizer==Stabilizer.VIDEO){
   videoBuilder.setVideoStabilizationEnabled(options.steady());
  }else if(lens.stabilizer==Stabilizer.OPTICAL){
   // Some Samsung lenses expose optical stabilization but no video EIS mode.
   new Camera2Interop.Extender<>(previewBuilder).setCaptureRequestOption(
    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,options.steady()?
     CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON:CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF);
  }
  var capture=videoBuilder.build();
  LookProcessor effects=process?
    new LookProcessor(host,this,lens.info,rotation,options.frame().ratio.floatValue(),
      options.mirror(),previewBuilder,look):null;
  // Camera2Interop has a single capture callback slot. Share it with portrait effects.
  Object token=new Object();
  new Camera2Interop.Extender<>(previewBuilder).setSessionCaptureCallback(
    new CameraCaptureSession.CaptureCallback(){
     @Override public void onCaptureCompleted(CameraCaptureSession session,CaptureRequest request,
                                               TotalCaptureResult result){
      if(effects!=null)effects.captureMetadata(result);
      light.sample(token,result);
     }
    });
  Preview nextPreview=previewBuilder.build();
  nextPreview.setSurfaceProvider(host.view.getSurfaceProvider());
  var viewport=new ViewPort.Builder(options.frame().ratio,rotation)
    .setScaleType(ViewPort.FILL_CENTER).build();
  var group=new UseCaseGroup.Builder().setViewPort(viewport)
    .addUseCase(nextPreview).addUseCase(capture);
  if(bound!=null){
   ui.aids.clearTarget();
   exposureRequest++;
   bound.getCameraInfo().getZoomState().removeObserver(zoomObserver);
   light.detach();
   provider.unbind(preview,host.camera);
   if(processor!=null)processor.close();
   processor=null;
   bound=null;
   host.camera=null;
  }
  try{
   if(effects!=null)group.addEffect(effects.effect());
   bound=provider.bindToLifecycle(host,lens.selector,group.build());
  }catch(RuntimeException failure){
   provider.unbind(nextPreview,capture);
   if(effects!=null)effects.close();
   throw failure;
  }
  processor=effects;
  active=options;
  host.camera=capture;
  preview=nextPreview;
  light.attach(bound,options.front(),token);
  bound.getCameraInfo().getZoomState().observe(host,zoomObserver);
 }

 ExposureState exposure(){
  return bound==null?null:bound.getCameraInfo().getExposureState();
 }

 void expose(int index){
  if(!editable() || !exposure().isExposureCompensationSupported())return;
  int value=exposure().getExposureCompensationRange().clamp(index);
  int request=++exposureRequest;
  var change=bound.getCameraControl().setExposureCompensationIndex(value);
  change.addListener(()->{
   if(request!=exposureRequest || !editable())return;
   try{
    change.get();
    memory.exposure(active.front(),value);
   }catch(InterruptedException interrupted){
    Thread.currentThread().interrupt();
   }catch(java.util.concurrent.ExecutionException | java.util.concurrent.CancellationException failed){
    ui.feedback("Exposition indisponible");
   }
   ui.exposureChanged();
  },host.getMainExecutor());
 }

 // PreviewView maps from local (before the view's scaleX) into the current sensor crop.
 private androidx.camera.core.MeteringPoint point(float x,float y){
  if(processor!=null && look.autoFrame() && host.view.getWidth()>0 && host.view.getHeight()>0){
   var crop=processor.crop();
   x=crop.focusX(x/host.view.getWidth(),active.front())*host.view.getWidth();
   y=crop.focusY(y/host.view.getHeight())*host.view.getHeight();
  }
  return host.view.getMeteringPointFactory().createPoint(x,y);
 }

 private boolean frozen;
 void releaseFocus(){
  ++focusRequest;
  if(bound==null)return;
  var control=bound.getCameraControl();
  if(frozen)Camera2CameraControl.from(control).clearCaptureRequestOptions();
  frozen=false;
  control.cancelFocusAndMetering();
 }

 // Only a subject already selected in the preview may continue to move the focus during a take.
 void follow(float x,float y){
  if(bound==null || changing || frozen || host.exporting)return;
  var action=new FocusMeteringAction.Builder(point(x,y),FocusMeteringAction.FLAG_AF)
   .setAutoCancelDuration(3,java.util.concurrent.TimeUnit.SECONDS).build();
  if(bound.getCameraInfo().isFocusMeteringSupported(action))
   bound.getCameraControl().startFocusAndMetering(action);
 }

 boolean focus(float x,float y,boolean hold){
  if(!editable())return false;
  int request=++focusRequest;
  var target=point(x,y);
  var builder=new FocusMeteringAction.Builder(target,FocusMeteringAction.FLAG_AF | FocusMeteringAction.FLAG_AE);
  if(hold)builder.disableAutoCancel();
  else builder.setAutoCancelDuration(5,java.util.concurrent.TimeUnit.SECONDS);
  var action=builder.build();
  if(!bound.getCameraInfo().isFocusMeteringSupported(action)){
   ui.aids.focusResult(false);
   ui.feedback("Mise au point indisponible sur cette caméra");
   return false;
  }
  var focus=bound.getCameraControl().startFocusAndMetering(action);
  focus.addListener(()->{
   if(request!=focusRequest || host.isDestroyed())return;
   boolean acquired=false;
   try{
    acquired=focus.get().isFocusSuccessful();
   }catch(InterruptedException interrupted){
    Thread.currentThread().interrupt();
   }catch(java.util.concurrent.ExecutionException | java.util.concurrent.CancellationException failed){
    android.util.Log.d("CameraSetup","Metering interrupted",failed);
   }
   if(!hold){ui.aids.focusResult(acquired);return;}
   if(!acquired && lens().af){
    releaseFocus();
    ui.aids.lockFailed("Mise au point impossible · réessayez sur un détail");
    return;
   }
   if(!lens().aeLock){
    if(lens().af)ui.aids.locked(true,false);
    else{
     releaseFocus();
     ui.aids.lockFailed("Verrouillage indisponible");
    }
    return;
   }
   // Keep the AF trigger latched. Freeze the exposure only after metering the selected area.
   frozen=true;
   var lock=Camera2CameraControl.from(bound.getCameraControl()).addCaptureRequestOptions(
     new CaptureRequestOptions.Builder().setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK,true).build());
   lock.addListener(()->{
    if(request!=focusRequest || host.isDestroyed())return;
    try{
     lock.get();
     ui.aids.locked(lens().af,true);
    }catch(InterruptedException interrupted){
     Thread.currentThread().interrupt();
     releaseFocus();
     ui.aids.lockFailed("Verrouillage interrompu");
    }catch(java.util.concurrent.ExecutionException | java.util.concurrent.CancellationException failed){
     releaseFocus();
     ui.aids.lockFailed("Verrouillage indisponible");
    }
   },host.getMainExecutor());
  },host.getMainExecutor());
  return true;
 }

 ZoomState zoomState(){
  return bound==null?null:bound.getCameraInfo().getZoomState().getValue();
 }
 float zoom(){
  ZoomState state=zoomState();
  return state==null?1f:state.getZoomRatio();
 }
 void zoomTo(float ratio){
  if(!editable())return;
  ZoomState state=zoomState();
  if(state==null)return;
  float value=Math.max(state.getMinZoomRatio(),Math.min(state.getMaxZoomRatio(),ratio));
  if(Math.abs(state.getZoomRatio()-value)<0.001f)return;
  ui.aids.clearTarget();
  bound.getCameraControl().setZoomRatio(value);
 }
}
