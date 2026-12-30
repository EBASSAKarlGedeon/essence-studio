package ee.studio;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.TextureView;
import androidx.camera.view.PreviewView;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Samples the already visible preview. Does not bind another stream or change video quality. */
final class PreviewAnalysis {
 private final Studio host;
 private final CameraAids ui;
 private final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"Essence-preview"));
 private final PalmDetector.Hold hold=new PalmDetector.Hold();
 private final Runnable next=this::sample;
 private final Buffer palmImage=new Buffer(288),subjectImage=new Buffer(144);
 private final SubjectTracker tracker=new SubjectTracker();
 private PalmDetector detector; // worker thread only
 private boolean resumed,pending,palm,tracking,acquiring;
 private int generation;
 private float x,y;
 private long due,missedSince;

 PreviewAnalysis(Studio host,CameraAids ui){
  this.host=host;
  this.ui=ui;
  host.getLifecycle().addObserver((LifecycleEventObserver)(owner,event)->{
   if(event==Lifecycle.Event.ON_RESUME){
    resumed=true;
    ui.updatePalm();
    schedule(100);
   }else if(event==Lifecycle.Event.ON_PAUSE){
    resumed=false;
    ui.clearTarget();
    enablePalm(false);
    host.view.removeCallbacks(next);
    worker.execute(this::releaseDetector);
   }else if(event==Lifecycle.Event.ON_DESTROY){
    worker.execute(this::releaseDetector);
    worker.shutdown();
   }
  });
 }
 private void releaseDetector(){
  if(detector!=null)detector.close();
  detector=null;
 }

 void enablePalm(boolean value){
  if(palm==value)return;
  palm=value;
  hold.cancel();
  generation++;
  due=0;
  if(!value){
   ui.palmProgress(0);
   if(!worker.isShutdown())worker.execute(this::releaseDetector);
  }
  schedule(80);
 }

 void start(float u,float v){
  x=u;
  y=v;
  tracking=acquiring=true;
  generation++;
  schedule(0);
 }

 void stop(){
  if(tracking)generation++;
  tracking=acquiring=false;
  schedule(0);
 }

 private void schedule(long delay){
  host.view.removeCallbacks(next);
  if(resumed && !pending && (tracking || palm))host.view.postDelayed(next,delay);
 }

 private void sample(){
  if(!resumed || pending || (!palm && !tracking))return;
  var view=host.view;
  long now=SystemClock.uptimeMillis();
  boolean gesture=palm && now>=due && ui.palmReady();
  if(!tracking && !gesture){schedule(125);return;}
  TextureView texture=null;
  if(view.getPreviewStreamState().getValue()==PreviewView.StreamState.STREAMING){
   for(int i=0;i<view.getChildCount();i++){
    if(view.getChildAt(i) instanceof TextureView t && t.isAvailable()){texture=t;break;}
   }
  }
  Bitmap image=null;
  if(texture!=null && view.getWidth()>0 && view.getHeight()>0){
   try{
    image=(gesture?palmImage:subjectImage).read(texture,view);
    if(gesture && tracking && image!=null)subjectImage.shrink(image,view);
   }catch(RuntimeException unavailable){
    image=null;
   }
  }
  if(image==null){
   if(missedSince==0)missedSince=now;
   if(now-missedSince>3000 && view.hasWindowFocus()){
    if(tracking)ui.trackingLost();
    if(palm)ui.palmFailed();
    missedSince=0;
   }
   schedule(150);
   return;
  }
  missedSince=0;
  int request=generation;
  boolean track=tracking,first=acquiring;
  float u=x,v=y;
  if(gesture)due=now+215;
  pending=true;
  worker.execute(()->{
   PointF point=null;
   if(track){
    if(first){
     if(tracker.start(subjectImage.frame,u,v))point=new PointF(u,v);
    }else point=tracker.update(subjectImage.frame);
   }
   boolean open=false,error=false;
   if(gesture){
    try{
     if(detector==null)detector=new PalmDetector(host.getApplicationContext());
     open=detector.open(palmImage.frame);
    }catch(RuntimeException | LinkageError failure){
     android.util.Log.w("CameraSetup","Gesture recognizer unavailable",failure);
     error=true;
    }
   }
   PointF target=point;
   boolean seen=open,failed=error;
   host.getMainExecutor().execute(()->{
    pending=false;
    if(resumed && generation==request){
     if(track){
      acquiring=false;
      if(target==null)ui.trackingLost();
      else ui.tracked(target.x,target.y);
     }
     if(gesture && failed)ui.palmFailed();
     else if(gesture && ui.palmReady() && SystemClock.uptimeMillis()-now<550)
      ui.palmProgress(hold.sample(seen,now));
     else if(gesture)hold.cancel();
    }
    schedule(tracking?Math.max(1,105-(SystemClock.uptimeMillis()-now)):120);
   });
  });
 }

 // In COMPATIBLE mode the TextureView has the rotation baked into its bitmap.
 // Apply its layout matrix too, including PreviewView's center crop. Leave host.view's
 // outer scaleX out: the tracking coordinates must match local touch/metering points.
 private static final class Buffer {
  private final int width;
  private final Paint filter=new Paint(Paint.FILTER_BITMAP_FLAG);
  private final RectF bounds=new RectF();
  private Bitmap raw,frame;
  private Canvas canvas;
  Buffer(int width){this.width=width;}
  private void resize(PreviewView view){
   int height=Math.round(width*view.getHeight()/(float)view.getWidth());
   if(frame==null || frame.getHeight()!=height){
    frame=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
    canvas=new Canvas(frame);
   }
  }
  void shrink(Bitmap source,PreviewView view){
   resize(view);
   bounds.set(0,0,width,frame.getHeight());
   canvas.drawBitmap(source,null,bounds,filter);
  }
  Bitmap read(TextureView texture,PreviewView view){
   resize(view);
   bounds.set(0,0,texture.getWidth(),texture.getHeight());
   texture.getMatrix().mapRect(bounds);
   bounds.offset(texture.getLeft(),texture.getTop());
   float scale=width/(float)view.getWidth();
   bounds.set(bounds.left*scale,bounds.top*scale,bounds.right*scale,bounds.bottom*scale);
   int w=Math.round(bounds.width()),h=Math.round(bounds.height());
   if(w<1 || h<1 || w>1024 || h>1024)return null;
   if(raw==null || raw.getWidth()!=w || raw.getHeight()!=h)
    raw=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
   if(texture.getBitmap(raw)==null)return null;
   canvas.drawColor(android.graphics.Color.BLACK);
   canvas.drawBitmap(raw,null,bounds,filter);
   return frame;
  }
 }
}
