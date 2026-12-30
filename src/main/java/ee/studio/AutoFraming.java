package ee.studio;

import android.graphics.RectF;

/** Tracks a group in upright, normalized coordinates, before display mirroring. */
final class AutoFraming {
 record Crop(float x,float y,float scale,float visibleWidth,float visibleHeight){
  static final Crop FULL=new Crop(0.5f,0.5f,1f,1f,1f);

  // PreviewView's local coordinate system is mirrored on the front lens.
  float focusX(float x,boolean front){
   return clamp(0.5f+(x-0.5f)*scale+(front?-1:1)*(this.x-0.5f)/visibleWidth,0,1);
  }
  float focusY(float y){
   return clamp(0.5f+(y-0.5f)*scale+(this.y-0.5f)/visibleHeight,0,1);
  }
 }

 private static float clamp(float x,float low,float high){return Math.max(low,Math.min(high,x));}

 // Camera2 supplies rectangles in sensor space. Rotation is clockwise in image coordinates.
 static float rotatedX(float x,float y,int degrees){
  return switch(degrees){case 90->1-y;case 180->1-x;case 270->y;default->x;};
 }
 static float rotatedY(float x,float y,int degrees){
  return switch(degrees){case 90->x;case 180->1-y;case 270->1-x;default->y;};
 }

 private final RectF group=new RectF();
 private float targetX=0.5f,targetY=0.5f,targetScale=1;
 private long previous,lastSeen;
 volatile Crop crop=Crop.FULL;

 void reset(){
  targetX=targetY=0.5f;
  targetScale=1;
  previous=lastSeen=0;
  crop=Crop.FULL;
 }

 Crop update(long now,int rotation,float inputAspect,float outputAspect,float[] faces,int count,RectF person){
  float width=Math.min(1f,outputAspect/inputAspect);
  float height=Math.min(1f,inputAspect/outputAspect);
  group.setEmpty();
  for(int i=0;i<count*4;i+=4){
   float x=rotatedX(faces[i],faces[i+1],rotation);
   float y=rotatedY(faces[i],faces[i+1],rotation);
   float rx=1f/faces[i+2],ry=1f/faces[i+3];
   if(rotation==90 || rotation==270){float t=rx;rx=ry;ry=t;}
   group.union(x-rx,y-ry,x+rx,y+ry);
  }
  boolean usingFaces=!group.isEmpty();
  if(!usingFaces && person!=null)group.set(person);
  if(!group.isEmpty()){
   lastSeen=now;
   // Leave room above faces and for shoulders. Widen for people joining at the edges.
   float fitX=group.width()/(width*(usingFaces?(count>1?0.78f:0.48f):0.88f));
   float fitY=group.height()/(height*(usingFaces?(count>1?0.48f:0.32f):0.94f));
   float scale=clamp(Math.max(fitX,fitY),0.55f,1f);
   float cx=group.centerX();
   float cy=group.centerY()+(usingFaces?0.12f*height*scale:0f);
   // Small detector movements should not cause the crop to drift.
   if(Math.abs(scale-targetScale)>0.025f)targetScale=scale;
   // A 1:1 or 3:4 viewport can pan through unused sensor rows even at 1x.
   float edgeX=targetScale*width*0.5f,edgeY=targetScale*height*0.5f;
   cx=clamp(cx,edgeX,1-edgeX);
   cy=clamp(cy,edgeY,1-edgeY);
   if(Math.abs(cx-targetX)>0.015f)targetX=cx;
   if(Math.abs(cy-targetY)>0.015f)targetY=cy;
  }else if(now-lastSeen>650){
   targetX=targetY=0.5f;
   targetScale=1f;
  }
  long dt=previous==0?33:Math.max(1,Math.min(100,now-previous));
  previous=now;
  Crop old=crop;
  float zoom=1f-(float)Math.exp(-dt/(targetScale>old.scale?220f:480f));
  float pan=1f-(float)Math.exp(-dt/265f);
  float scale=old.scale+(targetScale-old.scale)*zoom;
  if(Math.abs(targetScale-scale)<0.001f)scale=targetScale;
  float edgeX=scale*width*0.5f,edgeY=scale*height*0.5f;
  float cx=clamp(old.x+(targetX-old.x)*pan,edgeX,1-edgeX);
  float cy=clamp(old.y+(targetY-old.y)*pan,edgeY,1-edgeY);
  crop=new Crop(cx,cy,scale,width,height);
  return crop;
 }
}
