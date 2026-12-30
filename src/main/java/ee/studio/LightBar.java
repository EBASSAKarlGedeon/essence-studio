package ee.studio;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import ee.studio.CameraLight.Mode;

/** Replaces the shortcut row in place so choosing a light never moves the shutter. */
final class LightBar extends LinearLayout {
 private static final int LIT=0xffffda82,INK=0xff30230b,GLASS=0xd00b1514;
 private final CameraUi ui;
 private final CameraSetup camera;
 private final CameraLight light;
 private final LinearLayout shortcuts,choices;
 private final Button toggle;
 private final Button[] options=new Button[Mode.values().length];

 LightBar(Studio host,CameraUi ui,CameraSetup camera,Button effects){
  super(host);
  this.ui=ui;
  this.camera=camera;
  light=camera.light;
  setGravity(Gravity.CENTER_VERTICAL);
  shortcuts=new LinearLayout(host);
  shortcuts.setGravity(Gravity.CENTER_VERTICAL);
  addView(shortcuts,new LayoutParams(-1,-2));
  toggle=ui.button("",v->ui.showLights(true));
  toggle.setTextSize(14);
  toggle.setCompoundDrawablePadding(ui.dp(6));
  toggle.setPadding(ui.dp(14),0,ui.dp(14),0);
  toggle.setSingleLine();
  shortcuts.addView(toggle,new LayoutParams(-2,-2));
  shortcuts.addView(new View(host),new LayoutParams(ui.dp(8),1,1));
  effects.setSingleLine();
  effects.setEllipsize(android.text.TextUtils.TruncateAt.END);
  shortcuts.addView(effects,new LayoutParams(-2,-2));

  choices=new LinearLayout(host);
  choices.setGravity(Gravity.CENTER_VERTICAL);
  choices.setBackground(ui.surface(0xf6101b1a,0,24));
  choices.setPadding(ui.dp(3),ui.dp(3),ui.dp(3),ui.dp(3));
  choices.setVisibility(GONE);
  addView(choices,new LayoutParams(-1,-2));
  for(Mode mode:Mode.values()){
   Button b=ui.button(label(mode),v->{
    if(camera.editable())light.choose(mode);
    ui.showLights(false);
   });
   b.setTextSize(14);
   b.setPadding(ui.dp(2),0,ui.dp(2),0);
   choices.addView(b,new LayoutParams(0,-2,mode==Mode.OFF?1.25f:1f));
   options[mode.ordinal()]=b;
  }
  Button close=ui.button("",v->ui.showLights(false));
  close.setContentDescription("Fermer le flash");
  close.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_close,0,0,0);
  close.setPadding(ui.dp(12),0,ui.dp(12),0);
  choices.addView(close,new LayoutParams(ui.dp(48),ui.dp(48)));
  refresh();
 }

 private static String label(Mode mode){
  return switch(mode){case OFF->"Désactivé";case AUTO->"Auto";case ON->"Activé";};
 }

 boolean open(){return choices.getVisibility()==VISIBLE;}

 void show(boolean show){
  if(show && (!camera.editable() || !light.available()))return;
  choices.setVisibility(show?VISIBLE:GONE);
  shortcuts.setVisibility(show?GONE:VISIBLE);
  if(show)refresh();
 }

 void refresh(){
  String name=light.front()?"Flash écran":"Flash arrière";
  String title=light.front()?"Écran":"Flash";
  Mode mode=light.mode();
  boolean on=light.lit();
  boolean usable=light.available() && camera.editable();
  int icon=switch(mode){
   case OFF->R.drawable.ic_flash_off;
   case AUTO->R.drawable.ic_flash_auto;
   case ON->R.drawable.ic_flash;
  };
  toggle.setEnabled(usable);
  toggle.setAlpha(usable?1f:0.48f);
  toggle.setSelected(mode!=Mode.OFF);
  toggle.setText(mode==Mode.AUTO?"Auto":title);
  toggle.setContentDescription(name);
  toggle.setStateDescription(!light.available()?"Indisponible":mode==Mode.AUTO?
    (on?"Auto, allumé":"Auto, éteint"):label(mode));
  toggle.setCompoundDrawablesRelativeWithIntrinsicBounds(icon,0,0,0);
  int tint=on?INK:mode==Mode.AUTO?LIT:CameraUi.WHITE;
  toggle.setTextColor(tint);
  toggle.setCompoundDrawableTintList(ColorStateList.valueOf(tint));
  toggle.setBackground(ui.surface(on?LIT:GLASS,0x50ffde90,24));
  choices.setAccessibilityPaneTitle(name);
  for(Mode option:Mode.values()){
   Button b=options[option.ordinal()];
   boolean selected=option==mode;
   b.setSelected(selected);
   b.setContentDescription(name+", "+label(option));
   b.setTextColor(selected?INK:CameraUi.WHITE);
   b.setTypeface(Typeface.DEFAULT,selected?Typeface.BOLD:Typeface.NORMAL);
   b.setBackground(ui.surface(selected?LIT:0x01101b1a,0x50ffde90,22));
  }
 }
}
