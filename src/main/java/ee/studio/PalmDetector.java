package ee.studio;

import android.content.Context;
import android.graphics.Bitmap;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer;

/** Offline MediaPipe Gesture Recognizer, confined to the preview analysis thread.
 * Model: https://storage.googleapis.com/mediapipe-models/gesture_recognizer/gesture_recognizer/float16/1/gesture_recognizer.task
 */
final class PalmDetector implements AutoCloseable {
 private final GestureRecognizer recognizer;

 PalmDetector(Context context){
  var base=BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").build();
  var options=GestureRecognizer.GestureRecognizerOptions.builder()
   .setBaseOptions(base).setNumHands(1).setMinHandDetectionConfidence(0.6f)
   .setMinHandPresenceConfidence(0.65f).build();
  recognizer=GestureRecognizer.createFromOptions(context,options);
 }

 boolean open(Bitmap frame){
  // Closing an MPImage transfers/recycles its bitmap. Keep the sampler's buffer separate.
  try(var image=new BitmapImageBuilder(frame.copy(Bitmap.Config.ARGB_8888,false)).build()){
   var result=recognizer.recognize(image);
   for(var hand:result.gestures()){
    if(!hand.isEmpty() && "Open_Palm".equals(hand.get(0).categoryName()) && hand.get(0).score()>=0.55f)
     return true;
   }
   // A fully extended hand can score as "None" if seen from the reverse side.
   // Require four straight, spread fingers plus the thumb in that case.
   for(var points:result.worldLandmarks()){
    if(points.size()!=21)continue;
    float width=distance(points.get(5),points.get(17));
    boolean open=width>0 && distance(points.get(4),points.get(5))>width*0.8f
      && distance(points.get(8),points.get(20))>width*1.25f;
    for(int tip=8;open && tip<=20;tip+=4){
     var base=points.get(tip-3);
     var end=points.get(tip);
     var joint=points.get(tip-2);
     open=distance(points.get(0),end)>1.38f*distance(points.get(0),base)
       && distance(base,end)>0.96f*(distance(base,joint)+distance(joint,end));
    }
    if(open)return true;
   }
   return false;
  }
 }
 private static float distance(com.google.mediapipe.tasks.components.containers.Landmark a,
                               com.google.mediapipe.tasks.components.containers.Landmark b){
  float x=a.x()-b.x(),y=a.y()-b.y(),z=a.z()-b.z();
  return (float)Math.sqrt(x*x+y*y+z*z);
 }
 @Override public void close(){recognizer.close();}

 // Require a sustained gesture, then a clear interval with no palm before rearming.
 static final class Hold {
  private long start=-1,last=-1,clear=-1;
  private boolean fired;
  void cancel(){start=last=clear=-1;}
  float sample(boolean open,long now){
   if(now-last>600)cancel();
   last=now;
   if(!open){
    start=-1;
    if(clear<0)clear=now;
    if(now-clear>=900)fired=false;
    return 0;
   }
   clear=-1;
   if(fired)return 0;
   if(start<0)start=now;
   float amount=(now-start)/800f;
   if(amount>=1){fired=true;return 1;}
   return Math.max(0.01f,amount);
  }
 }
}
