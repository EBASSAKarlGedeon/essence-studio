package ee.studio;

import android.view.KeyEvent;

/** Only consume keys whose initial press was handled here. Never trigger on key repeat. */
final class ShutterKeys {
 private int pressed;

 boolean dispatch(KeyEvent event,boolean enabled,Runnable click){
  int bit=switch(event.getKeyCode()){
   case KeyEvent.KEYCODE_VOLUME_UP -> 1;
   case KeyEvent.KEYCODE_VOLUME_DOWN -> 2;
   default -> 0;
  };
  if(bit==0)return false;
  if(event.getAction()==KeyEvent.ACTION_UP){
   boolean handled=(pressed&bit)!=0;
   pressed&=~bit;
   return handled;
  }
  if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
  if(event.getRepeatCount()>0)return (pressed&bit)!=0;
  pressed&=~bit;
  if(!enabled || event.isCanceled())return false;
  boolean first=pressed==0;
  pressed|=bit;
  if(first)click.run();
  return true;
 }
}
