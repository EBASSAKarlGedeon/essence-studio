package ee.studio;

import android.graphics.Bitmap;
import android.graphics.RectF;
import android.util.Size;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.Segmentation;
import com.google.mlkit.vision.segmentation.Segmenter;
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** One small, upright bitmap in flight at most. Never queue camera frames behind inference. */
final class PersonMask implements AutoCloseable {
 record Result(ByteBuffer pixels,int width,int height,RectF subject,long time) {}
 private final Segmenter segmenter=Segmentation.getClient(new SelfieSegmenterOptions.Builder()
    .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE).build());
 private Bitmap bitmap;
 private volatile boolean processing;
 private volatile Result latest;
 private long nextSample;
 volatile Exception error;

 Result update(long now,LookRenderer renderer,int texture,Size size,int rotation){
  if(!processing && now>=nextSample && error==null){
   bitmap=renderer.personImage(texture,bitmap,size,rotation);
   processing=true;
   nextSample=now+65;
   segmenter.process(InputImage.fromBitmap(bitmap,0)).addOnCompleteListener(Runnable::run,task->{
    try{
     if(!task.isSuccessful()){
      error=task.getException()!=null?task.getException():new IllegalStateException("Portrait cancelled");
      return;
     }
     var mask=task.getResult();
     latest=decode(mask.getBuffer().order(ByteOrder.nativeOrder()).asFloatBuffer(),
       mask.getWidth(),mask.getHeight(),rotation,now);
    }catch(RuntimeException ex){
     error=ex;
    }finally{
     processing=false;
    }
   });
  }
  Result result=latest;
  return result!=null && now-result.time()<450?result:null;
 }

 // The GL mask uses the same coordinates as the external texture. Retain upright
 // bounds separately for the framing controller, trimming isolated specks.
 static Result decode(FloatBuffer input,int w,int h,int rotation,long time){
  int[] cols=new int[w],rows=new int[h];
  int total=0;
  boolean sideways=rotation==90 || rotation==270;
  int width=sideways?h:w,height=sideways?w:h;
  ByteBuffer alpha=ByteBuffer.allocateDirect(w*h);
  for(int y=0;y<h;y++){
   for(int x=0;x<w;x++){
    float p=input.get(y*w+x);
    int i=switch(rotation){
     case 90->(w-1-x)*h+y;
     case 180->(h-1-y)*w+w-1-x;
     case 270->x*h+h-1-y;
     default->y*w+x;
    };
    alpha.put(i,(byte)Math.round(p*255));
    if(p>0.68f){cols[x]++;rows[y]++;total++;}
   }
  }
  RectF person=null;
  if(total>w*h/180){
   int trim=total/100;
   person=new RectF(edge(cols,trim,false),edge(rows,trim,false),
     edge(cols,trim,true),edge(rows,trim,true));
  }
  return new Result(alpha,width,height,person,time);
 }

 private static float edge(int[] counts,int trim,boolean end){
  int i=end?counts.length-1:0;
  while(trim>=counts[i]){
   trim-=counts[i];
   i+=end?-1:1;
  }
  return (end?i+1:i)/(float)counts.length;
 }

 @Override public void close(){segmenter.close();}
}
