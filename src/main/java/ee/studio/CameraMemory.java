package ee.studio;

import android.content.SharedPreferences;

/** Preferences that can be forgotten independently, without resetting the video profile. */
final class CameraMemory {
 static final String LENS="keepLens", LOOK="keepEffects", EV="keepExposure";
 private final SharedPreferences prefs;
 CameraMemory(SharedPreferences prefs){this.prefs=prefs;}

 boolean keeps(String key){return prefs.getBoolean(key,true);}
 boolean front(){return !keeps(LENS) || prefs.getBoolean("selfie",true);}
 int exposure(boolean front){
  return keeps(EV)?prefs.getInt(front?"front.ev":"rear.ev",0):0;
 }
 void exposure(boolean front,int value){
  if(keeps(EV))prefs.edit().putInt(front?"front.ev":"rear.ev",value).apply();
 }
 void lens(boolean front){
  if(keeps(LENS))prefs.edit().putBoolean("selfie",front).apply();
 }

 private int amount(String key,int fallback){return Math.max(0,Math.min(100,prefs.getInt(key,fallback)));}
 CameraLook look(){
  if(!keeps(LOOK))return CameraLook.ORIGINAL;
  CameraLook.Filter selected=CameraLook.Filter.ORIGINAL;
  String name=prefs.getString("filter","");
  for(var f:CameraLook.Filter.values())if(f.name().equals(name))selected=f;
  return new CameraLook(selected,amount("intensity",100),amount("smooth",0),amount("glow",0),
    prefs.getBoolean("autoFrame",false),amount("blur",0));
 }
 void look(CameraLook value){
  if(!keeps(LOOK))return;
  prefs.edit().putString("filter",value.filter().name()).putInt("intensity",value.intensity())
    .putInt("smooth",value.smooth()).putInt("glow",value.glow())
    .putBoolean("autoFrame",value.autoFrame()).putInt("blur",value.blur()).apply();
 }

 void keep(String key,boolean enabled,CameraSetup camera){
  var change=prefs.edit().putBoolean(key,enabled);
  if(!enabled){
   switch(key){
    case LENS -> change.remove("selfie");
    case EV -> change.remove("front.ev").remove("rear.ev");
    case LOOK -> change.remove("filter").remove("intensity").remove("smooth").remove("glow")
       .remove("autoFrame").remove("blur");
   }
  }
  change.apply();
  if(enabled){
   switch(key){
    case LENS -> lens(camera.active.front());
    case EV -> exposure(camera.active.front(),camera.exposure().getExposureCompensationIndex());
    case LOOK -> look(camera.look);
   }
  }
 }
}
